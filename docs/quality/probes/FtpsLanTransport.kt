package com.decopa.filerion.core

import java.io.IOException
import java.io.InputStream
import java.net.InetAddress

/** Isolated FTPS candidate: explicit private IPv4, platform TLS trust,
 * per-worker one-shot password, no persisted credential or DNS. */
internal class FtpsLanTransport private constructor(
    val approvedSpec: FtpsConnectionSpec,private val address: InetAddress,
    private val permitted: ()->Boolean
): FtpsReadTransport {
    companion object {
        fun create(origin: String,account: String,folder: String,
                   permitted: ()->Boolean): FtpsLanTransport? {
            val spec=FtpsConnectionSpec.create(origin,account,folder) ?: return null
            val address=PeerTransferCard.address(spec.host) ?: return null
            if(!FtpsReadChannelCandidate.lanEndpoint(spec.host,address,spec.port)) return null
            return FtpsLanTransport(spec,address,permitted)
        }
    }
    private val credential=ThreadLocal<CharArray>()

    /** UI preflight without exposing the package-private Java carrier. */
    fun acceptsPassword(password: CharArray): Boolean =
        FtpsReadChannelCandidate.validCredential(approvedSpec.username,password)

    /** Always consumes and clears the caller's password array. */
    fun execute(work: FtpsBrowserSession.Work,password: CharArray): Boolean {
        try {
            if(credential.get()!=null || !permitted() || work.cancelled ||
                !FtpsReadChannelCandidate.validCredential(approvedSpec.username,password))
                throw IOException("FTPS credential rejected")
            credential.set(password)
            try { return work.run() }
            finally { credential.remove() }
        } finally { password.fill('\u0000') }
    }

    override fun open(spec: FtpsConnectionSpec,cancelled: ()->Boolean): FtpsReadChannel {
        if(spec!==approvedSpec) throw IOException("FTPS approval mismatch")
        val password=credential.get() ?: throw IOException("Missing one-shot credential")
        credential.remove()
        fun stopped()=cancelled() || Thread.currentThread().isInterrupted || !permitted()
        val carrier=try {
            if(stopped()) throw StagedCopy.Cancelled()
            FtpsReadChannelCandidate.openLan(spec.host,address,spec.port,spec.username,password) { stopped() }
        } catch(_: Exception) {
            if(stopped()) throw StagedCopy.Cancelled()
            throw IOException("FTPS candidate unavailable")
        } finally { password.fill('\u0000') }
        return object: FtpsReadChannel {
            override fun mlst(path: String)=carrier.mlst(path)
            override fun mlsd(path: String,visit: (String)->Unit) { carrier.mlsd(path) { visit(it) } }
            override fun openRead(path: String): InputStream=carrier.openRead(path)
            override fun completeRead()=carrier.completeRead()
            override fun close()=carrier.close()
        }
    }
    override fun toString()="FtpsLanTransport(redacted)"
}
