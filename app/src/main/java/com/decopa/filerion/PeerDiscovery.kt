package com.decopa.filerion

import android.annotation.SuppressLint
import android.content.Context
import android.net.nsd.DiscoveryRequest
import android.net.nsd.NsdManager
import android.net.nsd.NsdServiceInfo
import android.os.Build
import android.os.PatternMatcher
import android.os.SystemClock
import android.os.ext.SdkExtensions
import com.decopa.filerion.core.PeerTransferCard
import com.decopa.filerion.core.PeerDiscoveryHint
import java.net.InetAddress
import com.decopa.filerion.core.StagedCopy
import java.io.IOException
import java.net.InetSocketAddress
import java.util.UUID
import java.util.concurrent.Executor
import java.util.concurrent.atomic.AtomicBoolean

/**
 * Optional foreground DNS-SD hint for a single approved transfer. No stable
 * device identifier, fingerprint, file metadata or token is advertised.
 * Discovery is not identity: explicit endpoint confirmation and pinned TLS
 * remain mandatory. Android owns mDNS and asynchronous unregister cleanup.
 */
internal object PeerDiscovery {
    private const val TYPE = "_filerion._tcp"
    private const val FIND_MS = 3_000L

    fun supported(): Boolean =
        Build.VERSION.SDK_INT >= 37 ||
            (Build.VERSION.SDK_INT >= 34 && SdkExtensions.getExtensionVersion(Build.VERSION_CODES.TIRAMISU) >= 22)

    private fun manager(context: Context): NsdManager {
        if (!supported() || !LocalNetworkAccess.granted(context))
            throw IOException("Local discovery unavailable")
        return context.getSystemService(NsdManager::class.java)
            ?: throw IOException("Local discovery unavailable")
    }

    @Suppress("DEPRECATION")
    fun advertise(context: Context, session: UUID, port: Int,
                  stopped: () -> Boolean): AutoCloseable {
        if (port !in 1024..65535) throw IOException("Invalid discovery port")
        val manager = manager(context)
        val name = PeerTransferCard.discoveryName(session)
        val closed = AtomicBoolean(false)
        fun denied(): Boolean = try {
            stopped() || !LocalNetworkAccess.granted(context)
        } catch (_: Exception) { true }
        if (denied()) throw StagedCopy.Cancelled()
        val listener = object : NsdManager.RegistrationListener {
            private fun unregister() {
                try { manager.unregisterService(this) } catch (_: Exception) {}
            }
            override fun onServiceRegistered(info: NsdServiceInfo) {
                if (closed.get() || denied() || info.serviceName != name ||
                    info.serviceType.trimEnd('.') != TYPE || info.port != port) {
                    closed.set(true)
                    unregister()
                }
            }
            override fun onRegistrationFailed(info: NsdServiceInfo, errorCode: Int) { closed.set(true) }
            override fun onServiceUnregistered(info: NsdServiceInfo) { closed.set(true) }
            override fun onUnregistrationFailed(info: NsdServiceInfo, errorCode: Int) { closed.set(true) }
        }
        val info = NsdServiceInfo().apply {
            serviceName = name
            serviceType = TYPE
            this.port = port
        }
        val registration = AutoCloseable {
            if (closed.compareAndSet(false,true)) {
                try { manager.unregisterService(listener) } catch (_: Exception) {}
            }
        }
        try {
            if (denied()) throw StagedCopy.Cancelled()
            manager.registerService(info,NsdManager.PROTOCOL_DNS_SD,listener)
            if (denied()) throw StagedCopy.Cancelled()
            return registration
        } catch (failure: Exception) {
            registration.close()
            throw failure
        }
    }

    /** The combined discovery/resolution callback and name filter are API 37 /
     * T extension 22 APIs, checked by manager(). No legacy multicast lock.
     * Return one unambiguous numeric routing hint, never start a connection.
     */
    @SuppressLint("NewApi")
    fun find(context: Context, session: UUID, admits: (InetAddress) -> Boolean,
             stopped: () -> Boolean): InetSocketAddress? {
        val manager = manager(context)
        val name = PeerTransferCard.discoveryName(session)
        val request = DiscoveryRequest.Builder(TYPE)
            .setServiceNameFilter(PatternMatcher(name,PatternMatcher.PATTERN_LITERAL))
            .build()
        val hint = PeerDiscoveryHint(admits)
        val callback = object : NsdManager.ServiceInfoCallback {
            override fun onServiceInfoCallbackRegistrationFailed(errorCode: Int) { hint.invalidate() }
            override fun onServiceInfoCallbackUnregistered() { hint.invalidate() }
            override fun onServiceLost() { hint.invalidate() }
            override fun onServiceLost(info: NsdServiceInfo) {
                if (info.serviceName == name) hint.invalidate()
            }
            override fun onServiceUpdated(info: NsdServiceInfo) {
                if (info.serviceName != name) return
                if (info.serviceType.trimEnd('.') != TYPE) {
                    hint.invalidate()
                    return
                }
                hint.update(info.hostAddresses,info.port)
            }
        }
        val started = SystemClock.elapsedRealtime()
        fun check() {
            if (Thread.currentThread().isInterrupted || stopped() || !LocalNetworkAccess.granted(context))
                throw StagedCopy.Cancelled()
        }
        check()
        try {
            manager.registerServiceInfoCallback(request,Executor { it.run() },callback)
            while (SystemClock.elapsedRealtime()-started < FIND_MS) {
                check()
                if (hint.failed()) return null
                try { Thread.sleep(100L) }
                catch (_: InterruptedException) { Thread.currentThread().interrupt(); throw StagedCopy.Cancelled() }
            }
            check()
            return hint.finish()
        } finally {
            hint.invalidate()
            try { manager.unregisterServiceInfoCallback(callback) } catch (_: Exception) {}
        }
    }
}
