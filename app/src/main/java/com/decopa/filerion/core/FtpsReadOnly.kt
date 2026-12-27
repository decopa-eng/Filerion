package com.decopa.filerion.core

import java.io.IOException
import java.io.InputStream
import java.util.Collections
import java.util.UUID

/** Trusted adapter: explicit AUTH TLS, validated control/data hostname and
 * trust, EPSV only, same peer/leaf, PBSZ 0/PROT P, binary RETR. Bounded strict
 * UTF-8 framing, replies, I/O and cancellation. No LIST or mutation fallback.
 * MLST returns the single fact line with protocol indentation removed;
 * MLSD delivers synchronous fact lines and requires terminal success.
 * completeRead checks the RETR terminal reply after the stream closes.
 */
internal interface FtpsReadChannel : AutoCloseable {
    fun mlst(path: String): String
    fun mlsd(path: String,visit: (String)->Unit)
    fun openRead(path: String): InputStream
    fun completeRead()
}
internal fun interface FtpsReadTransport {
    fun open(spec: FtpsConnectionSpec,cancelled: ()->Boolean): FtpsReadChannel
}

/** Independent lexical scope and observed identity checks. FTP facts are
 * server assertions: MLST cannot establish atomic no-follow traversal or
 * immutable file versions. Require a server-confined read-only account.
 */
internal class FtpsReadOnly(private val spec: FtpsConnectionSpec,
                           private val transport: FtpsReadTransport,
                           private val stager: PrivateCopyStager) {
    companion object {
        const val MAX_ENTRIES=512
        const val MAX_LIST_BYTES=512*1024
        const val MAX_BYTES=32L*1024*1024
        private fun reject(): Nothing=throw IOException("FTPS read rejected")
        private fun check(cancelled: ()->Boolean) {
            if (Thread.currentThread().isInterrupted || cancelled()) throw StagedCopy.Cancelled()
        }
        private fun <T> frozen(values: List<T>): List<T> =
            Collections.unmodifiableList(ArrayList(values))
    }

    internal class Entry internal constructor(val name: String,val attributes: FtpsMachineFacts.Attributes) {
        override fun toString()="FtpsReadOnly.Entry(redacted)"
    }
    internal class Listing internal constructor(private val owner: Any,val relative: List<String>,
                                                val entries: List<Entry>,val skipped: Int) {
        internal fun belongsTo(token: Any)=owner===token
        override fun toString()="FtpsReadOnly.Listing(redacted)"
    }

    private val owner=Any()
    private fun observe(channel: FtpsReadChannel,relative: List<String>,directory: Boolean,
                        cancelled: ()->Boolean): FtpsMachineFacts.Attributes {
        spec.resource(relative,directory) ?: reject()
        val parts=spec.root+relative
        var path="/"
        var observed: FtpsMachineFacts.Attributes?=null
        for (i in 0..parts.size) {
            check(cancelled)
            if (i>0) path=if (i==1) "/"+parts[0] else path+"/"+parts[i-1]
            val row=FtpsMachineFacts.parse(channel.mlst(path)) ?: reject()
            val expected=if (i==parts.size && !directory) FtpsMachineFacts.Kind.FILE
                else FtpsMachineFacts.Kind.DIRECTORY
            // Deliberately require absolute exact MLST names, not inferred aliases.
            if (row.name!=path || row.attributes.kind!=expected) reject()
            observed=row.attributes
        }
        check(cancelled)
        return observed ?: reject()
    }

    private fun <T> withChannel(cancelled: ()->Boolean,body: (FtpsReadChannel)->T): T {
        try {
            check(cancelled)
            val result=transport.open(spec,cancelled).use {
                check(cancelled)
                body(it)
            }
            check(cancelled)
            return result
        } catch (_: StagedCopy.Cancelled) {
            throw StagedCopy.Cancelled()
        } catch (_: Exception) {
            check(cancelled)
            reject()
        }
    }

    fun list(relative: List<String>,cancelled: ()->Boolean={false}): Listing {
        check(cancelled)
        if (relative.size>32-spec.root.size) reject()
        val folder=frozen(relative)
        val path=spec.resource(folder,true) ?: reject()
        return withChannel(cancelled) { channel ->
            observe(channel,folder,true,cancelled)
            val entries=ArrayList<Entry>()
            val names=HashSet<String>()
            var count=0
            var total=0
            var skipped=0
            channel.mlsd(path) visit@{ line ->
                check(cancelled)
                if (++count>MAX_ENTRIES || line.length>FtpsMachineFacts.MAX_LINE_BYTES) reject()
                total+=line.toByteArray(Charsets.UTF_8).size+2
                if (total>MAX_LIST_BYTES) reject()
                val row=FtpsMachineFacts.parse(line) ?: reject()
                val kind=row.attributes.kind
                if (kind==FtpsMachineFacts.Kind.CURRENT || kind==FtpsMachineFacts.Kind.PARENT) return@visit
                val directory=kind==FtpsMachineFacts.Kind.DIRECTORY
                if ((!directory && kind!=FtpsMachineFacts.Kind.FILE) ||
                    spec.resource(folder+row.name,directory)==null ||
                    (!directory && (row.attributes.bytes==null || row.attributes.modified==null))) {
                    skipped++
                } else {
                    if (!names.add(DestinationNamePolicy.key(row.name))) reject()
                    entries.add(Entry(row.name,row.attributes))
                }
            }
            observe(channel,folder,true,cancelled)
            Listing(owner,folder,frozen(entries),skipped)
        }
    }

    fun stage(listing: Listing,entry: Entry,id: UUID,cancelled: ()->Boolean={false},
              progress: (TransferProgress)->Unit={}): PrivateStageReceipt {
        check(cancelled)
        if (!listing.belongsTo(owner) || listing.entries.none { it===entry } ||
            entry.attributes.kind!=FtpsMachineFacts.Kind.FILE || entry.attributes.modified==null) reject()
        val bytes=entry.attributes.bytes ?: reject()
        if (bytes !in 0..MAX_BYTES) reject()
        val relative=listing.relative+entry.name
        val path=spec.resource(relative,false) ?: reject()
        return stager.stageScopedObserved(id,MAX_BYTES,bytes,cancelled,progress) { consume ->
            withChannel(cancelled) { channel ->
                if (observe(channel,relative,false,cancelled)!=entry.attributes) reject()
                consume({ check(cancelled); channel.openRead(path) },cancelled)
                check(cancelled)
                channel.completeRead()
                if (observe(channel,relative,false,cancelled)!=entry.attributes) reject()
            }
        }
    }
}
