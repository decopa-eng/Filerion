package com.decopa.filerion.core

import java.net.InetAddress
import org.junit.Assert.*
import org.junit.Test

class PeerSubnetTest {
    private fun ip(vararg bytes: Int) = InetAddress.getByAddress(ByteArray(bytes.size) { bytes[it].toByte() })

    @Test fun onlyDistinctUsablePrivateHostsWithinSelectedPrefixAreAdmitted() {
        val local = ip(192,168,12,9)
        fun admits(remote: InetAddress, prefix: Int = 24) = PeerSubnet.admits(local,prefix,remote)
        assertTrue(admits(ip(192,168,12,254)))
        assertTrue(admits(ip(192,168,15,1),20))
        assertFalse(admits(ip(192,168,13,1)))
        assertFalse(admits(local))
        assertFalse(admits(ip(192,168,12,0)))
        assertFalse(admits(ip(192,168,12,255)))
        assertFalse(admits(ip(192,168,12,8),30))
        assertTrue(admits(ip(192,168,12,10),30))
        assertFalse(admits(ip(192,168,12,11),30))
        for (prefix in listOf(-1,0,31,32,33)) assertFalse(admits(ip(192,168,12,10),prefix))
        assertFalse(admits(ip(127,0,0,1),1))
        assertFalse(admits(ip(8,8,8,8),1))
        assertFalse(admits(InetAddress.getByAddress(ByteArray(16))))
        assertFalse(PeerSubnet.admits(ip(192,168,12,0),24,local))
        assertFalse(PeerSubnet.admits(ip(192,168,12,255),24,local))
        assertTrue(PeerSubnet.admits(ip(169,254,5,1),16,ip(169,254,9,2)))
        assertTrue(PeerSubnet.admits(ip(10,128,0,1),9,ip(10,255,255,254)))
        assertFalse(PeerSubnet.admits(ip(10,128,0,1),9,ip(10,127,255,254)))
    }
}
