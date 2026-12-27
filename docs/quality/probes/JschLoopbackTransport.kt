package com.decopa.filerion.core

import com.jcraft.jsch.JSch
import com.jcraft.jsch.SftpATTRS
import java.io.IOException
import java.io.InputStream
import java.net.InetAddress
import java.util.Base64

/**
 * Isolated Android compile/package candidate. No UI, automatic authentication,
 * production endpoint or credential storage. Factory creates a fresh exclusively
 * owned JSch instance for each open using a disposable test identity.
 * Fingerprint and spec are created together; no caller-provided mismatched spec.
 */
internal class JschLoopbackTransport private constructor(
    val approvedSpec: SftpConnectionSpec,
    private val pin: ByteArray,
    private val newFixtureClient: () -> JSch
) : SftpReadTransport {
    companion object {
        fun create(port: Int, account: String, folder: String, fingerprint: String,
                   newFixtureClient: () -> JSch): JschLoopbackTransport? {
            if (port !in 1024..65535) return null
            val spec = SftpConnectionSpec.create("sftp://127.0.0.1:$port",account,folder,fingerprint)
                ?: return null
            val pin = Base64.getDecoder().decode(fingerprint.substringAfter(':'))
            return JschLoopbackTransport(spec,pin,newFixtureClient)
        }

        private fun attributes(raw: SftpATTRS): SftpAttributes {
            val flags = raw.flags
            val kind = if (flags and SftpATTRS.SSH_FILEXFER_ATTR_PERMISSIONS == 0) SftpNodeKind.OTHER
                else when {
                    raw.isLink -> SftpNodeKind.LINK
                    raw.isDir -> SftpNodeKind.DIRECTORY
                    raw.isReg -> SftpNodeKind.FILE
                    else -> SftpNodeKind.OTHER
                }
            return SftpAttributes(kind,
                if (flags and SftpATTRS.SSH_FILEXFER_ATTR_SIZE != 0) raw.size else null,
                if (flags and SftpATTRS.SSH_FILEXFER_ATTR_ACMODTIME != 0)
                    raw.mTime.toLong() and 0xffff_ffffL else null)
        }
    }

    override fun open(spec: SftpConnectionSpec, cancelled: () -> Boolean): SftpReadChannel {
        if (spec !== approvedSpec) throw IOException("SFTP approval mismatch")
        if (cancelled() || Thread.currentThread().isInterrupted) throw StagedCopy.Cancelled()
        val client = newFixtureClient()
        val carrier = try {
            val host = "127.0.0.1"
            JschReadChannelCandidate.open(client,spec.username,host,
                InetAddress.getByAddress(byteArrayOf(127,0,0,1)),spec.port,
                JschReadChannelCandidate.Pin(host,spec.port,pin)) { cancelled() }
        } catch (_: Exception) {
            try { client.removeAllIdentity() } catch (_: Exception) {}
            if (cancelled() || Thread.currentThread().isInterrupted) throw StagedCopy.Cancelled()
            throw IOException("SFTP candidate unavailable")
        }
        return object : SftpReadChannel {
            override fun lstat(path: String) = attributes(carrier.lstat(path))
            override fun realpath(path: String) = carrier.realpath(path)
            override fun list(path: String, visit: (String,SftpAttributes) -> Unit) {
                carrier.list(path) { name, raw -> visit(name,attributes(raw)) }
            }
            override fun openRead(path: String): InputStream = carrier.openRead(path)
            override fun close() {
                try { carrier.close() }
                finally { client.removeAllIdentity() }
            }
        }
    }
    override fun toString() = "JschLoopbackTransport(redacted)"
}
