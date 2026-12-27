package com.decopa.filerion.core

import java.io.IOException
import java.io.InputStream
import java.util.Collections
import java.util.UUID

internal enum class SmbNodeKind { DIRECTORY, FILE, OTHER }

/** Observed session properties, supplied by a trusted adapter, not server
 * assertions alone. signingRequired denotes configured and negotiated signing
 * policy, not a redundant signature on a session-mandatory AEAD frame.
 * Required encryption covers both directions of all tree
 * and file operations; a negotiated capability or preference is insufficient.
 */
internal data class SmbSessionSecurity(
    val dialect: Int,
    val authenticated: Boolean,
    val guest: Boolean,
    val anonymous: Boolean,
    val signingRequired: Boolean,
    val encryptedRequests: Boolean,
    val encryptedResponses: Boolean,
    val referralsDisabled: Boolean
) {
    fun admitted(): Boolean = dialect in setOf(0x0300,0x0302,0x0311) &&
        authenticated && !guest && !anonymous && signingRequired &&
        encryptedRequests && encryptedResponses && referralsDisabled
}

/** File ID is a canonical server file-index observation, not an open-handle
 * token or a cross-server globally unique ID. Times are observed FILETIME
 * ticks; retain change and write times, not access time.
 */
internal data class SmbAttributes(val kind: SmbNodeKind,val reparsePoint: Boolean,
    val bytes: Long?,val fileId: String?,val writeTicks: Long?,val changeTicks: Long?) {
    fun valid(): Boolean = (bytes==null || bytes>=0) &&
        (fileId==null || (fileId.length==16 && fileId.all { it in '0'..'9' || it in 'a'..'f' })) &&
        (writeTicks==null || writeTicks>=0) && (changeTicks==null || changeTicks>=0)
    fun readable(): Boolean = valid() && kind==SmbNodeKind.FILE && !reparsePoint &&
        bytes!=null && fileId!=null && fileId!="0000000000000000" &&
        writeTicks!=null && changeTicks!=null
}

/** A single exclusively owned read-only file handle opened without following
 * a final reparse point. Attribute queries and stream must refer to this exact
 * handle; no reopening a path, automatic reconnect or write access.
 */
internal interface SmbReadHandle : AutoCloseable {
    fun attributes(): SmbAttributes
    fun openStream(): InputStream
}

/** Trusted adapter contract: exact approved host/account/share, authenticated
 * SMB3, required signing, bidirectional encryption, no DFS/referrals/guest,
 * no reparse following, bounded packet/list/I/O and cancellation. Check actual
 * negotiated and enforced properties; never fabricate security evidence from
 * configuration flags. Paths are literal share-relative names. All list
 * callbacks synchronous, failures propagated. No mutation capability.
 */
internal interface SmbReadChannel : AutoCloseable {
    fun security(): SmbSessionSecurity
    fun observe(path: String,directory: Boolean): SmbAttributes
    fun list(path: String,visit: (String,SmbAttributes)->Unit)
    fun openRead(path: String): SmbReadHandle
}
internal fun interface SmbReadTransport {
    fun open(spec: SmbConnectionSpec,cancelled: ()->Boolean): SmbReadChannel
}

/** Private-stage bridge; no default network adapter. Prefix observations
 * detect observed reparse points, not atomic ancestor containment. Require
 * a restricted read-only server account and share. Same-handle observations
 * narrow file replacement races but do not prove an immutable remote version.
 */
internal class SmbReadOnly(private val spec: SmbConnectionSpec,
    private val transport: SmbReadTransport,private val stager: PrivateCopyStager) {
    companion object {
        const val MAX_ENTRIES=512
        const val MAX_BYTES=32L*1024*1024
        private fun reject(): Nothing=throw IOException("SMB read rejected")
        private fun check(cancelled: ()->Boolean) {
            if(Thread.currentThread().isInterrupted || cancelled()) throw StagedCopy.Cancelled()
        }
        private fun <T> frozen(values: List<T>): List<T> =
            Collections.unmodifiableList(ArrayList(values))
    }
    internal class Entry internal constructor(val name: String,val attributes: SmbAttributes) {
        override fun toString()="SmbReadOnly.Entry(redacted)"
    }
    internal class Listing internal constructor(private val owner: Any,val relative: List<String>,
        val entries: List<Entry>,val skipped: Int) {
        internal fun belongsTo(token: Any)=owner===token
        override fun toString()="SmbReadOnly.Listing(redacted)"
    }
    private val owner=Any()
    private fun secure(channel: SmbReadChannel,cancelled: ()->Boolean) {
        check(cancelled)
        if(!channel.security().admitted()) reject()
        check(cancelled)
    }
    private fun observe(channel: SmbReadChannel,relative: List<String>,directory: Boolean,
        cancelled: ()->Boolean): SmbAttributes {
        spec.resource(relative,directory) ?: reject()
        secure(channel,cancelled)
        val parts=spec.root+relative
        var path=""
        var result: SmbAttributes?=null
        for(i in 0..parts.size) {
            check(cancelled)
            if(i>0) path=if(i==1) parts[0] else path+"\\"+parts[i-1]
            val kind=if(i==parts.size && !directory) SmbNodeKind.FILE else SmbNodeKind.DIRECTORY
            val attrs=channel.observe(path,kind==SmbNodeKind.DIRECTORY)
            if(!attrs.valid() || attrs.kind!=kind || attrs.reparsePoint) reject()
            result=attrs
        }
        secure(channel,cancelled)
        return result ?: reject()
    }
    private fun <T> withChannel(cancelled: ()->Boolean,body: (SmbReadChannel)->T): T {
        try {
            check(cancelled)
            val result=transport.open(spec,cancelled).use {
                secure(it,cancelled)
                val value=body(it)
                secure(it,cancelled)
                value
            }
            check(cancelled)
            return result
        } catch(_: StagedCopy.Cancelled) {
            throw StagedCopy.Cancelled()
        } catch(_: Exception) {
            check(cancelled)
            reject()
        }
    }
    fun list(relative: List<String>,cancelled: ()->Boolean={false}): Listing {
        check(cancelled)
        if(relative.size>32-spec.root.size) reject()
        val folder=frozen(relative)
        val path=spec.resource(folder,true) ?: reject()
        return withChannel(cancelled) { channel ->
            observe(channel,folder,true,cancelled)
            val entries=ArrayList<Entry>()
            val names=HashSet<String>()
            var count=0
            var skipped=0
            channel.list(path) visit@{ name,attrs ->
                check(cancelled)
                if(++count>MAX_ENTRIES) reject()
                if(name=="." || name=="..") return@visit
                if(!attrs.valid()) reject()
                val directory=attrs.kind==SmbNodeKind.DIRECTORY
                if(attrs.reparsePoint || (!directory && !attrs.readable()) ||
                    spec.resource(folder+name,directory)==null) skipped++
                else {
                    if(!names.add(DestinationNamePolicy.key(name))) reject()
                    entries.add(Entry(name,attrs))
                }
            }
            observe(channel,folder,true,cancelled)
            Listing(owner,folder,frozen(entries),skipped)
        }
    }
    fun stage(listing: Listing,entry: Entry,id: UUID,cancelled: ()->Boolean={false},
        progress: (TransferProgress)->Unit={}): PrivateStageReceipt {
        check(cancelled)
        if(!listing.belongsTo(owner) || listing.entries.none { it===entry } ||
            !entry.attributes.readable()) reject()
        val bytes=entry.attributes.bytes ?: reject()
        if(bytes !in 0..MAX_BYTES) reject()
        val relative=listing.relative+entry.name
        val path=spec.resource(relative,false) ?: reject()
        return stager.stageScopedObserved(id,MAX_BYTES,bytes,cancelled,progress) { consume ->
            withChannel(cancelled) { channel ->
                if(observe(channel,relative,false,cancelled)!=entry.attributes) reject()
                channel.openRead(path).use { handle ->
                    secure(channel,cancelled)
                    if(handle.attributes()!=entry.attributes) reject()
                    consume({ check(cancelled); handle.openStream() },cancelled)
                    secure(channel,cancelled)
                    if(handle.attributes()!=entry.attributes ||
                        observe(channel,relative,false,cancelled)!=entry.attributes) reject()
                }
            }
            // Both handle and authenticated channel closed before VERIFIED.
        }
    }
}
