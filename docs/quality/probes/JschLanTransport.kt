package com.decopa.filerion.core

import com.jcraft.jsch.JSch
import com.jcraft.jsch.SftpATTRS
import java.io.IOException
import java.io.InputStream
import java.net.InetAddress
import java.util.Base64

/** Isolated candidate only. One fresh exclusively owned key per worker ticket.
 * No persisted credential, DNS, password login, identity fallback or public IP. */
internal class JschLanTransport private constructor(
    val approvedSpec: SftpConnectionSpec, private val address: InetAddress,
    private val pin: ByteArray, private val permitted: () -> Boolean
) : SftpReadTransport, AutoCloseable {
    private val keyBinding = SftpClientKeyBinding()
    fun keyCurrent(): Boolean = keyBinding.current()
    override fun close() { keyBinding.close() }
    companion object {
        const val MAX_KEY_BYTES = 65536
        fun create(origin: String, account: String, folder: String, fingerprint: String,
                   permitted: () -> Boolean): JschLanTransport? {
            val spec = SftpConnectionSpec.create(origin,account,folder,fingerprint) ?: return null
            val address = PeerTransferCard.address(spec.host) ?: return null
            if (!JschReadChannelCandidate.lanEndpoint(spec.host,address,spec.port)) return null
            return JschLanTransport(spec,address,Base64.getDecoder().decode(fingerprint.substringAfter(':')),permitted)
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
    private class Key(val bytes: ByteArray,val phrase: ByteArray)
    private val current = ThreadLocal<Key>()

    /** Takes ownership of both arrays even on duplicate dispatch or failure. */
    fun execute(work: SftpBrowserSession.Work, bytes: ByteArray, phrase: ByteArray): Boolean {
        try {
            if (current.get()!=null || bytes.size !in 1..MAX_KEY_BYTES || phrase.size>1024)
                throw IOException("Invalid SSH identity")
            current.set(Key(bytes,phrase))
            try { return work.run() }
            finally { current.remove() }
        } finally { bytes.fill(0); phrase.fill(0) }
    }

    override fun open(spec: SftpConnectionSpec,cancelled: () -> Boolean): SftpReadChannel {
        if (spec !== approvedSpec) throw IOException("SFTP approval mismatch")
        val key = current.get() ?: throw IOException("Missing one-shot SSH identity")
        current.remove()
        fun stopped() = cancelled() || Thread.currentThread().isInterrupted || !permitted() || !keyCurrent()
        val client = JSch()
        val carrier = try {
            if (stopped()) throw StagedCopy.Cancelled()
            try {
                client.addIdentity("filerion-operation",key.bytes,null,key.phrase.takeIf { it.isNotEmpty() })
            } finally { key.bytes.fill(0); key.phrase.fill(0) }
            val identities = client.identityRepository.identities
            if (identities.size!=1 || identities[0].isEncrypted ||
                identities[0].algName!="ecdsa-sha2-nistp256") throw IOException("Unsupported SSH identity")
            // Public blob from the decrypted exact identity, before any socket.
            // Bind the first attempted identity; changing it requires disconnect.
            if (!keyBinding.bind(identities[0].publicKeyBlob)) throw StagedCopy.Cancelled()
            if (stopped()) throw StagedCopy.Cancelled()
            JschReadChannelCandidate.openLan(client,spec.username,spec.host,address,spec.port,
                JschReadChannelCandidate.Pin(spec.host,spec.port,pin)) { stopped() }
        } catch (_: Exception) {
            try { client.removeAllIdentity() } catch (_: Exception) {}
            if (stopped()) throw StagedCopy.Cancelled()
            throw IOException("SFTP candidate unavailable")
        }
        return object : SftpReadChannel {
            override fun lstat(path: String) = attributes(carrier.lstat(path))
            override fun realpath(path: String) = carrier.realpath(path)
            override fun list(path: String,visit: (String,SftpAttributes)->Unit) {
                carrier.list(path) { name,raw -> visit(name,attributes(raw)) }
            }
            override fun openRead(path: String): InputStream = carrier.openRead(path)
            override fun close() {
                try { carrier.close() } finally { client.removeAllIdentity() }
            }
        }
    }
    override fun toString() = "JschLanTransport(redacted)"
}
