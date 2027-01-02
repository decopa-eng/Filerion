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
    @Test fun approvedLinkCannotRebindAfterObservedInterfaceChangeOrPermissionRetirement() {
        val local = ip(192,168,12,9)
        val remote = ip(192,168,12,10)
        val initial = PeerLocalLink.Snapshot("fixture0",1,24)
        var observation = initial
        var now = 0L
        var failObservation = false
        fun link() = PeerLocalLink(local,{
            if (failObservation) throw java.io.IOException("Interface unavailable")
            observation
        },{ now })
        val approved = link()
        assertTrue(approved.admitsRemote(remote))
        observation = initial.copy(index=2)
        // Throttled I/O observation may not sample yet, but action admission must.
        assertFalse(approved.stopped())
        assertTrue(approved.stopped(force=true))
        observation = initial
        assertTrue(approved.stopped(force=true))
        assertFalse(approved.admitsRemote(remote))
        val periodic = link()
        observation = initial.copy(prefix=25)
        now += 500_000_000L
        assertTrue(periodic.stopped())
        observation = initial
        val unavailable = link()
        failObservation = true
        assertTrue(unavailable.stopped(force=true))
        failObservation = false
        assertTrue(unavailable.stopped(force=true))
        val retired = link()
        retired.retire()
        assertTrue(retired.stopped(force=true))
        assertFalse(retired.admitsRemote(remote))
        assertTrue(link().admitsRemote(remote))
    }

    @Test fun discoveryHintRejectsWithdrawnAmbiguousOrChangedEndpointWithoutRevival() {
        val local = ip(192,168,12,9)
        val first = ip(192,168,12,10)
        val second = ip(192,168,12,11)
        val outside = ip(192,168,13,10)
        fun hint() = PeerDiscoveryHint { PeerSubnet.admits(local,24,it) }
        val valid = hint()
        valid.update(listOf(first,first,outside),47473)
        valid.update(listOf(first),47473)
        assertEquals(java.net.InetSocketAddress(first,47473),valid.finish())
        valid.update(listOf(first),47473)
        assertNull(valid.finish())
        for ((addresses,port) in listOf(
            emptyList<InetAddress>() to 47473,
            listOf(outside) to 47473,
            listOf(first,second) to 47473,
            listOf(second) to 47473,
            listOf(first) to 47474,
            listOf(first) to 0,
            List(9) { first } to 47473)) {
            val stale = hint()
            stale.update(listOf(first),47473)
            stale.update(addresses,port)
            assertTrue(stale.failed())
            stale.update(listOf(first),47473)
            assertNull(stale.finish())
        }
        val lost = hint()
        lost.update(listOf(first),47473)
        lost.invalidate()
        assertNull(lost.finish())
        val unavailable = PeerDiscoveryHint { throw SecurityException("Scope unavailable") }
        unavailable.update(listOf(first),47473)
        assertTrue(unavailable.failed())
    }

}
