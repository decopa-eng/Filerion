package com.decopa.filerion.core

import android.content.Context
import android.net.ConnectivityManager
import android.net.LinkProperties
import android.net.Network
import android.net.NetworkCapabilities
import java.io.IOException
import java.net.InetAddress
import java.net.Socket
import java.util.concurrent.atomic.AtomicBoolean

/** Foreground-only approval of an exact directly attached private IPv4 endpoint
 * on one default Wi-Fi/Ethernet network. Network loss/change is terminal; no
 * reconnect, process-wide binding, or trust claim about the remote server. */
internal class SmbNetworkApproval private constructor(
    private val manager:ConnectivityManager,private val network:Network,
    private val target:InetAddress,private val snapshot:LinkKey,
    private val invalidated:(SmbNetworkApproval)->Unit
): AutoCloseable,SmbEncryptedTransportCandidate.SocketBinder {
    private data class LinkKey(val iface:String,val addresses:List<String>,val routes:List<String>)
    companion object {
        private fun accepted(c:NetworkCapabilities?):Boolean {
            if(c==null || !c.hasCapability(NetworkCapabilities.NET_CAPABILITY_NOT_VPN) ||
                c.hasTransport(NetworkCapabilities.TRANSPORT_VPN) ||
                c.hasTransport(NetworkCapabilities.TRANSPORT_CELLULAR)) return false
            return c.hasTransport(NetworkCapabilities.TRANSPORT_WIFI) xor
                c.hasTransport(NetworkCapabilities.TRANSPORT_ETHERNET)
        }
        private fun key(p:LinkProperties?,target:InetAddress):LinkKey? {
            if(p==null) return null
            val iface=p.interfaceName ?: return null
            val links=p.linkAddresses.filter { it.address.address.size==4 }
            if(links.none { SmbReadScopeCandidate.onLinkHost(target,it.address,it.prefixLength) } ||
                links.any { it.address==target }) return null
            val routes=p.routes.filter { it.destination.address.address.size==4 }
            val matching=routes.filter { it.destination.contains(target) }
            val longest=matching.maxOfOrNull { it.destination.prefixLength } ?: return null
            val best=matching.filter { it.destination.prefixLength==longest }
            // No routed/private-over-VPN destination, ambiguous best route,
            // or route through another interface.
            if(best.size!=1 || longest !in 1..30 || best[0].hasGateway() ||
                best[0].`interface`!=iface || (android.os.Build.VERSION.SDK_INT>=33 &&
                    best[0].type!=android.net.RouteInfo.RTN_UNICAST)) return null
            return LinkKey(iface,links.map { it.toString() }.sorted(),
                routes.map { it.toString() }.sorted())
        }
        fun capture(context:Context,host:String,invalidated:(SmbNetworkApproval)->Unit):SmbNetworkApproval? {
            var approval:SmbNetworkApproval?=null
            try {
                if(!SmbReadScopeCandidate.lanHost(host)) return null
                val target=SmbReadScopeCandidate.numericAddress(host) ?: return null
                val manager=context.getSystemService(ConnectivityManager::class.java) ?: return null
                val network=manager.activeNetwork ?: return null
                if(!accepted(manager.getNetworkCapabilities(network))) return null
                val snapshot=key(manager.getLinkProperties(network),target) ?: return null
                val candidate=SmbNetworkApproval(manager,network,target,snapshot,invalidated)
                approval=candidate
                manager.registerDefaultNetworkCallback(candidate.callback)
                candidate.registered.set(true)
                if(!candidate.fullCheck()) { candidate.close(); return null }
                return candidate
            } catch(_:Exception) { approval?.close(); return null }
        }
    }
    private val dead=AtomicBoolean()
    private val registered=AtomicBoolean()
    // Signal exactly once, on the detecting thread. Consumer posts to main
    // and verifies approval identity; explicit close is silent.
    private fun invalidate() {
        if(dead.compareAndSet(false,true)) invalidated(this)
    }
    fun allows(host:String):Boolean =
        SmbReadScopeCandidate.numericAddress(host)==target && isCurrent()
    private val callback=object:ConnectivityManager.NetworkCallback() {
        override fun onAvailable(n:Network) { if(n!=network) invalidate() }
        override fun onLost(n:Network) { if(n==network) invalidate() }
        override fun onBlockedStatusChanged(n:Network,blocked:Boolean) {
            if(n!=network || blocked) invalidate()
        }
        override fun onCapabilitiesChanged(n:Network,c:NetworkCapabilities) {
            if(n!=network || !accepted(c)) invalidate()
        }
        override fun onLinkPropertiesChanged(n:Network,p:LinkProperties) {
            if(n!=network || key(p,target)!=snapshot) invalidate()
        }
    }
    fun isCurrent():Boolean {
        if(dead.get() || !registered.get()) return false
        try {
            if(manager.activeNetwork!=network) invalidate()
        } catch(_:Exception) { invalidate() }
        return !dead.get()
    }
    private fun fullCheck():Boolean {
        if(!isCurrent()) return false
        try {
            if(!accepted(manager.getNetworkCapabilities(network)) ||
                key(manager.getLinkProperties(network),target)!=snapshot) invalidate()
        } catch(_:Exception) { invalidate() }
        return !dead.get()
    }
    override fun bind(socket:Socket) {
        if(socket.isConnected || socket.isClosed || !fullCheck()) throw IOException("SMB network approval expired")
        try { network.bindSocket(socket) }
        catch(_:Exception) { invalidate(); throw IOException("SMB network binding failed") }
        if(!fullCheck()) throw IOException("SMB network approval expired")
    }
    override fun close() {
        dead.set(true)
        if(registered.compareAndSet(true,false)) {
            try { manager.unregisterNetworkCallback(callback) } catch(_:Exception) {}
        }
    }
    override fun toString()="SmbNetworkApproval(redacted)"
}
