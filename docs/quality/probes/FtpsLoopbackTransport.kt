package com.decopa.filerion.core

import java.io.IOException
import java.io.InputStream
import javax.net.ssl.SSLContext

/** Isolated compilation candidate only. Fixture credentials and explicit
 * fixture trust; not a production TLS trust or authentication interface. */
internal class FtpsLoopbackTransport private constructor(
    val approvedSpec: FtpsConnectionSpec, private val trust: SSLContext
): FtpsReadTransport {
    companion object {
        fun create(port: Int,trust: SSLContext): FtpsLoopbackTransport? {
            if(port !in 1024..65535) return null
            val spec=FtpsConnectionSpec.create("ftps://127.0.0.1:$port","fixture","/") ?: return null
            return FtpsLoopbackTransport(spec,trust)
        }
    }
    override fun open(spec: FtpsConnectionSpec,cancelled: ()->Boolean): FtpsReadChannel {
        if(spec!==approvedSpec) throw IOException("FTPS approval mismatch")
        if(cancelled() || Thread.currentThread().isInterrupted) throw StagedCopy.Cancelled()
        val carrier=FtpsReadChannelCandidate.open(trust,spec.port) { cancelled() }
        return object: FtpsReadChannel {
            override fun mlst(path: String)=carrier.mlst(path)
            override fun mlsd(path: String,visit: (String)->Unit) {
                carrier.mlsd(path) { visit(it) }
            }
            override fun openRead(path: String): InputStream=carrier.openRead(path)
            override fun completeRead()=carrier.completeRead()
            override fun close()=carrier.close()
        }
    }
    override fun toString()="FtpsLoopbackTransport(redacted)"
}
