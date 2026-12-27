package com.decopa.filerion.core

import java.io.IOException

/** Isolated trusted-LAN candidate. NTLMv2 is not independent server identity
 * verification. Explicit per-operation password and exact approved scope. */
internal class SmbLanTransport private constructor(
    val approvedSpec:SmbConnectionSpec,private val permitted:()->Boolean
): SmbReadTransport {
    companion object {
        fun create(origin:String,share:String,domain:String,account:String,folder:String,
                   permitted:()->Boolean): SmbLanTransport? {
            val spec=SmbConnectionSpec.create(origin,share,domain,account,folder) ?: return null
            if(!SmbReadScopeCandidate.lanHost(spec.host)) return null
            try { SmbReadScopeCandidate(spec.host,spec.share,spec.root.joinToString("\\")) }
            catch(_:Exception) { return null }
            return SmbLanTransport(spec,permitted)
        }
    }
    private val credential=ThreadLocal<CharArray>()
    fun acceptsPassword(password:CharArray)=password.size in 1..1024 && password.all { it.code in 33..126 }
    fun execute(work:SmbBrowserSession.Work,password:CharArray):Boolean {
        try {
            if(credential.get()!=null || !acceptsPassword(password) || !permitted())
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
            if(cancelled() || Thread.currentThread().isInterrupted || !permitted()) throw StagedCopy.Cancelled()
            val adapter=SmbLoopbackTransport.createLan(spec,password,permitted)
                ?: throw IOException("SMB candidate rejected")
            return adapter.use { it.open(spec,cancelled) }
        } finally { password.fill('\u0000') }
    }
    override fun toString()="SmbLanTransport(redacted)"
}
