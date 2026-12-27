package com.decopa.filerion.core

import java.io.IOException
import java.net.Inet4Address
import java.net.InetAddress
import java.net.InetSocketAddress
import java.net.NetworkInterface
import java.net.SocketTimeoutException
import javax.net.ssl.SSLContext
import javax.net.ssl.SSLServerSocket
import javax.net.ssl.SSLSocket

/**
 * Explicit numeric local-network endpoints; no DNS, discovery, proxy,
 * wildcard bind, background listener or retry. Addresses constrain routing,
 * not authentication. The TLS carrier still authenticates the pinned leaf.
 */
internal object PeerSocketOpening {
    private const val CONNECT_MS = 5_000
    private const val ACCEPT_MS = 15_000
    private const val POLL_MS = 250

    internal fun localAddress(address: InetAddress): Boolean {
        if (address !is Inet4Address) return false
        val bytes = address.address
        val first = bytes[0].toInt() and 255
        val second = bytes[1].toInt() and 255
        return first == 10 || first == 127 ||
            (first == 172 && second in 16..31) ||
            (first == 192 && second == 168) ||
            (first == 169 && second == 254)
    }

    /** Local interface inventory only, no probing, DNS or discovery.
     * Loopback remains available for host fixtures but is not offered to users.
     * Fail closed on unavailable or excessive inventory rather than guessing.
     */
    fun availableLocalAddresses(): List<InetAddress> {
        val interfaces = NetworkInterface.getNetworkInterfaces() ?: return emptyList()
        val result = LinkedHashSet<InetAddress>()
        var count = 0
        var addresses = 0
        while (interfaces.hasMoreElements()) {
            if (++count > 64) throw IOException("Interface inventory exceeds bound")
            val iface = interfaces.nextElement()
            if (!iface.isUp || iface.isLoopback) continue
            val entries = iface.inetAddresses
            while (entries.hasMoreElements()) {
                if (++addresses > 256) throw IOException("Address inventory exceeds bound")
                val address = entries.nextElement()
                if (!address.isLoopbackAddress && localAddress(address)) result.add(address)
            }
        }
        if (result.size > 32) throw IOException("Too many local addresses")
        return result.sortedBy { it.hostAddress }
    }

    private fun check(stopped: () -> Boolean) {
        if (Thread.currentThread().isInterrupted || stopped()) throw StagedCopy.Cancelled()
    }

    fun connect(context: SSLContext, endpoint: InetSocketAddress,
                local: InetAddress? = null, stopped: () -> Boolean): SSLSocket {
        val address = endpoint.address ?: throw IOException("Unresolved peer endpoint")
        if (!localAddress(address) || endpoint.port !in 1..65535 ||
            (local != null && (!localAddress(local) || local.isLoopbackAddress != address.isLoopbackAddress)))
            throw IOException("Peer endpoint rejected")
        check(stopped)
        val socket = context.socketFactory.createSocket() as SSLSocket
        try {
            socket.useClientMode = true
            socket.enabledProtocols = arrayOf("TLSv1.3")
            if (local != null) socket.bind(InetSocketAddress(local,0))
            socket.connect(endpoint,CONNECT_MS)
            check(stopped)
            if (local != null && socket.localAddress != local)
                throw IOException("Local source address changed")
            return socket
        } catch (failure: Exception) {
            try { socket.close() } catch (_: Exception) {}
            if (failure is StagedCopy.Cancelled) throw failure
            throw IOException("Peer connection failed")
        }
    }

    /** Explicit one-shot listener. Port zero selects an ephemeral port.
     * Callback is trusted, bounded, nonblocking and local-only.
     * A mismatched remote address terminates the attempt; no second accept.
     */
    fun accept(context: SSLContext, local: InetSocketAddress, expectedRemote: InetAddress,
               stopped: () -> Boolean, advertise: ((Int) -> AutoCloseable)? = null,
               onListening: (Int) -> Unit): SSLSocket {
        val address = local.address ?: throw IOException("Unresolved local endpoint")
        if (!localAddress(address) || !localAddress(expectedRemote))
            throw IOException("Peer listener endpoint rejected")
        check(stopped)
        val listener = context.serverSocketFactory.createServerSocket() as SSLServerSocket
        var announcement: AutoCloseable? = null
        fun stopAnnouncement() {
            val owned = announcement
            announcement = null
            try { owned?.close() } catch (_: Exception) {}
        }
        try {
            listener.useClientMode = false
            listener.needClientAuth = true
            listener.enabledProtocols = arrayOf("TLSv1.3")
            listener.bind(local,1)
            listener.soTimeout = POLL_MS
            val started = System.nanoTime()
            check(stopped)
            announcement = advertise?.invoke(listener.localPort)
            check(stopped)
            onListening(listener.localPort)
            while (true) {
                check(stopped)
                if (System.nanoTime()-started >= ACCEPT_MS*1_000_000L)
                    throw IOException("Peer accept deadline exceeded")
                val socket = try { listener.accept() as SSLSocket }
                    catch (_: SocketTimeoutException) { continue }
                try {
                    check(stopped)
                    if (System.nanoTime()-started >= ACCEPT_MS*1_000_000L ||
                        socket.inetAddress != expectedRemote)
                        throw IOException("Peer connection rejected")
                    listener.close()
                    stopAnnouncement()
                    return socket
                } catch (failure: Exception) {
                    try { socket.close() } catch (_: Exception) {}
                    throw failure
                }
            }
        } catch (failure: Exception) {
            if (failure is StagedCopy.Cancelled) throw failure
            throw IOException("Peer listener failed")
        } finally {
            try { listener.close() } catch (_: Exception) {}
            stopAnnouncement()
        }
    }
}
