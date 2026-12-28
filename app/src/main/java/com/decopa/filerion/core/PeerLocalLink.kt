package com.decopa.filerion.core

import java.io.IOException
import java.net.Inet4Address
import java.net.InetAddress
import java.net.NetworkInterface

/** Conservative directly attached IPv4 subnet policy; not proof of the
 * actual route, VPN status, server identity or network trust. */
internal object PeerSubnet {
    private fun numeric(address: InetAddress): Long? {
        if (address !is Inet4Address || address.isLoopbackAddress ||
            !PeerSocketOpening.localAddress(address)) return null
        return address.address.fold(0L) { value, byte -> (value shl 8) or (byte.toLong() and 255L) }
    }

    private fun mask(prefix: Int): Long = (0xffffffffL shl (32-prefix)) and 0xffffffffL

    fun localHost(local: InetAddress, prefix: Int): Boolean {
        if (prefix !in 1..30) return false
        val ip = numeric(local) ?: return false
        val host = ip and (mask(prefix) xor 0xffffffffL)
        return host != 0L && host != (mask(prefix) xor 0xffffffffL)
    }

    fun admits(local: InetAddress, prefix: Int, remote: InetAddress): Boolean {
        if (!localHost(local,prefix) || !localHost(remote,prefix) || local == remote) return false
        val subnetMask = mask(prefix)
        return (requireNotNull(numeric(local)) and subnetMask) ==
            (requireNotNull(numeric(remote)) and subnetMask)
    }
}

/** Best-effort address/interface/prefix continuity guard for one foreground
 * transfer. Samples locally without additional network traffic or threads.
 * Terminal on observed change or ambiguous inventory. An unchanged snapshot
 * does not establish actual route/VPN/network identity. */
internal class PeerLocalLink(private val address: InetAddress) {
    private data class Snapshot(val name: String, val index: Int, val prefix: Int)

    private fun sample(): Snapshot {
        val iface = NetworkInterface.getByInetAddress(address)
            ?: throw IOException("Selected local interface missing")
        if (!iface.isUp || iface.isLoopback) throw IOException("Selected local interface unavailable")
        val entries = iface.interfaceAddresses
        if (entries.size > 256) throw IOException("Interface address inventory exceeds bound")
        val matches = entries.filter { it.address == address }
        val prefix = matches.singleOrNull()?.networkPrefixLength?.toInt()
            ?: throw IOException("Selected subnet unavailable or ambiguous")
        if (!PeerSubnet.localHost(address,prefix)) throw IOException("Selected subnet rejected")
        return Snapshot(iface.name,iface.index,prefix)
    }

    private val approved = sample()
    private var lastSample = System.nanoTime()
    private var lost = false

    fun admitsRemote(remote: InetAddress): Boolean =
        PeerSubnet.admits(address,approved.prefix,remote)

    @Synchronized fun stopped(): Boolean {
        if (lost) return true
        val now = System.nanoTime()
        if (now-lastSample < 500_000_000L) return false
        lastSample = now
        lost = try { sample() != approved } catch (_: Exception) { true }
        return lost
    }
}
