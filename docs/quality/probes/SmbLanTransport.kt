package com.decopa.filerion.core

import java.io.IOException

/** Isolated trusted-LAN candidate. NTLMv2 is not independent server identity
 * verification. Explicit per-operation password and exact approved scope. */
internal class SmbLanTransport private constructor(
    val approvedSpec:SmbConnectionSpec,private val permitted:()->Boolean,
    private val binder:SmbEncryptedTransportCandidate.SocketBinder
): SmbReadTransport, AutoCloseable {
    private val continuity=SmbServerContinuity()
    fun serverCurrent()=continuity.current()
    override fun close() { continuity.close() }
    companion object {
        fun validScope(spec:SmbConnectionSpec):Boolean {
            if(!SmbReadScopeCandidate.lanHost(spec.host)) return false
            return try { SmbReadScopeCandidate(spec.host,spec.share,spec.root.joinToString("\\")); true }
            catch(_:Exception) { false }
        }
        fun create(spec:SmbConnectionSpec,permitted:()->Boolean,
                   approval:SmbNetworkApproval): SmbLanTransport? {
            if(!validScope(spec) || !approval.allows(spec.host)) return null
            return SmbLanTransport(spec,permitted,approval)
        }
    }
    private val credential=ThreadLocal<CharArray>()
    fun acceptsPassword(password:CharArray)=password.size in 1..1024 && password.all { it.code in 33..126 }
    fun execute(work:SmbBrowserSession.Work,password:CharArray):Boolean {
        try {
            if(credential.get()!=null || !acceptsPassword(password) || !permitted() || !serverCurrent())
                throw IOException("SMB credential rejected")
            credential.set(password)
            try { return work.run() } finally { credential.remove() }
        } finally { password.fill('\u0000') }
    }
    override fun open(spec:SmbConnectionSpec,cancelled:()->Boolean):SmbReadChannel {
        if(spec!==approvedSpec) throw IOException("SMB approval mismatch")
        val password=credential.get() ?: throw IOException("Missing one-shot credential")
        credential.remove()
        try {
            if(cancelled() || Thread.currentThread().isInterrupted || !permitted() || !serverCurrent()) throw StagedCopy.Cancelled()
            val adapter=SmbLoopbackTransport.createLan(spec,password,permitted,binder,continuity)
                ?: throw IOException("SMB candidate rejected")
            return adapter.use { it.open(spec,cancelled) }
        } finally { password.fill('\u0000') }
    }
    override fun toString()="SmbLanTransport(redacted)"
}
