package com.decopa.filerion.core

import java.io.IOException
import java.net.InetAddress
import java.net.NetworkInterface

/**
 * Best-effort address/interface continuity guard for one foreground transfer.
 * Samples locally, without network traffic or an additional monitoring thread.
 * Once the selected address disappears, moves interface, or inventory fails,
 * this attempt is terminal. This is not a route/VPN/network identity guarantee.
 */
internal class PeerLocalLink(private val address: InetAddress) {
    private val name: String
    private val index: Int
    private var lastSample: Long
    private var lost = false

    init {
        val iface = NetworkInterface.getByInetAddress(address)
            ?: throw IOException("Selected local interface missing")
        if (!iface.isUp || iface.isLoopback || address.isLoopbackAddress ||
            !PeerSocketOpening.localAddress(address))
            throw IOException("Selected local interface unavailable")
        name = iface.name
        index = iface.index
        lastSample = System.nanoTime()
    }

    @Synchronized fun stopped(): Boolean {
        if (lost) return true
        val now = System.nanoTime()
        if (now-lastSample < 500_000_000L) return false
        lastSample = now
        lost = try {
            val iface = NetworkInterface.getByInetAddress(address)
            iface == null || !iface.isUp || iface.isLoopback ||
                iface.name != name || iface.index != index
        } catch (_: Exception) { true }
        return lost
    }
}
