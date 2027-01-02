package com.decopa.filerion.core

import com.hierynomus.smbj.SMBClient
import com.hierynomus.smbj.auth.AuthenticationContext
import com.hierynomus.smbj.connection.Connection
import com.hierynomus.smbj.session.Session
import com.hierynomus.smbj.share.Share
import com.hierynomus.smbj.share.DiskEntry
import com.hierynomus.smbj.share.Directory
import com.hierynomus.smbj.share.File
import java.io.IOException
import java.io.InputStream
import java.util.concurrent.atomic.AtomicBoolean

/** Isolated one-operation candidate, exact approved numeric host:445 only.
 * Loopback factory retained for prior compile fixtures.
 * Explicit fixture credentials, one-shot per open; no default trust, no
 * production enrollment or credential persistence. */
internal class SmbLoopbackTransport private constructor(
    val approvedSpec: SmbConnectionSpec,private val supplied: CharArray,
    private val permitted: ()->Boolean,
    private val binder:SmbEncryptedTransportCandidate.SocketBinder?,
    private val continuity:SmbServerContinuity? = null
): SmbReadTransport,AutoCloseable {
    companion object {
        fun create(spec: SmbConnectionSpec,password: CharArray): SmbLoopbackTransport? {
            try {
                if(spec.host!="127.0.0.1" || spec.port!=445 ||
                    password.size !in 1..1024 || password.any { it.code !in 33..126 }) return null
                // Enforce the stricter carrier's literal root and share policy.
                SmbReadScopeCandidate(spec.share,spec.root.joinToString("\\"))
                return SmbLoopbackTransport(spec,password.copyOf(),{ true },null)
            } catch(_: Exception) { return null }
            finally { password.fill('\u0000') }
        }
        /** Used only by the isolated LAN UI with explicit foreground approval. */
        fun createLan(spec:SmbConnectionSpec,password:CharArray,permitted:()->Boolean,
                      binder:SmbEncryptedTransportCandidate.SocketBinder,
                      continuity:SmbServerContinuity? = null):SmbLoopbackTransport? {
            try {
                if(!permitted() || !SmbReadScopeCandidate.lanHost(spec.host) || spec.port!=445 ||
                    password.size !in 1..1024 || password.any { it.code !in 33..126 }) return null
                SmbReadScopeCandidate(spec.host,spec.share,spec.root.joinToString("\\"))
                return SmbLoopbackTransport(spec,password.copyOf(),permitted,binder,continuity)
            } catch(_:Exception) { return null }
            finally { password.fill('\u0000') }
        }
        private fun rejected(): Nothing=throw IOException("SMB candidate rejected")
        private fun fileId(value: Long): String=java.lang.Long.toUnsignedString(value,16).padStart(16,'0')
        private fun kind(flags: Long)=if(flags and 0x10L!=0L) SmbNodeKind.DIRECTORY else SmbNodeKind.FILE
        private fun attrs(entry: DiskEntry): SmbAttributes {
            val info=entry.fileInformation
            val flags=info.basicInformation.fileAttributes
            if(info.standardInformation.isDeletePending) rejected()
            val type=kind(flags)
            if((type==SmbNodeKind.DIRECTORY)!=info.standardInformation.isDirectory) rejected()
            return SmbAttributes(type,flags and 0x400L!=0L,info.standardInformation.endOfFile,
                fileId(info.internalInformation.indexNumber),info.basicInformation.lastWriteTime.windowsTimeStamp,
                info.basicInformation.changeTime.windowsTimeStamp)
        }
    }
    private val claimed=AtomicBoolean()
    override fun close() { synchronized(supplied) { claimed.set(true); supplied.fill('\u0000') } }

    override fun open(spec: SmbConnectionSpec,cancelled: ()->Boolean): SmbReadChannel {
        val secret=synchronized(supplied) {
            if(spec!==approvedSpec || !claimed.compareAndSet(false,true)) rejected()
            supplied.copyOf().also { supplied.fill('\u0000') }
        }
        fun stopped()=cancelled() || Thread.currentThread().isInterrupted || !permitted() ||
            continuity?.current()==false
        val scope=SmbReadScopeCandidate(spec.host,spec.share,spec.root.joinToString("\\"))
        val factory=SmbEncryptedTransportCandidate(spec.port,{ stopped() },scope,binder)
        var client: SMBClient?=null
        var connection: Connection?=null
        var session: Session?=null
        var share: Share?=null
        try {
            if(stopped()) throw StagedCopy.Cancelled()
            val openedClient=SMBClient(factory.config()); client=openedClient
            val connected=openedClient.connect(spec.host,spec.port); connection=connected
            val negotiatedGuid=if(continuity!=null) connected.connectionContext.serverGuid else null
            if(stopped() || continuity?.beforeAuthentication(negotiatedGuid)==false)
                throw StagedCopy.Cancelled()
            val auth=AuthenticationContext(spec.username,secret,spec.domain)
            val authenticated=try { connected.authenticate(auth) }
                finally { auth.password.fill('\u0000'); secret.fill('\u0000') }
            session=authenticated
            if(stopped()) throw StagedCopy.Cancelled()
            factory.seal(authenticated)
            if(continuity?.authenticated(negotiatedGuid,connected.connectionContext.serverGuid)==false ||
                stopped()) throw StagedCopy.Cancelled()
            val tree=authenticated.connectShare(spec.share); share=tree
            val disk=SmbScopedDiskCandidate(authenticated,tree,scope)
            if(stopped()) throw StagedCopy.Cancelled()
            return Channel(spec,openedClient,connected,authenticated,tree,disk,factory,::stopped)
        } catch(_: Exception) {
            // Failed admission: close the raw transport first, no additional commands.
            runCatching { factory.closeOwnedTransport() }
            runCatching { connection?.close(true) }
            runCatching { client?.close() }
            if(stopped()) throw StagedCopy.Cancelled()
            rejected()
        } finally { secret.fill('\u0000') }
    }

    private class Channel(
        private val spec:SmbConnectionSpec,private val client:SMBClient,
        private val connection:Connection,private val session:Session,private val share:Share,
        private val disk:SmbScopedDiskCandidate,private val factory:SmbEncryptedTransportCandidate,
        private val cancelled:()->Boolean
    ): SmbReadChannel {
        private val owner=Thread.currentThread()
        private var closed=false
        private fun check() {
            if(cancelled() || Thread.currentThread().isInterrupted) throw StagedCopy.Cancelled()
            if(closed || Thread.currentThread()!==owner || !factory.sealedSession(session) || !share.isConnected)
                rejected()
        }
        override fun security(): SmbSessionSecurity {
            check()
            val negotiated=connection.connectionContext
            val signing=negotiated.isServerRequiresSigning &&
                (session.isSigningRequired || session.sessionContext.isEncryptData)
            return SmbSessionSecurity(0x0311,true,session.isGuest,session.isAnonymous,signing,
                true,true,true) // seal verified exact dialect/keys; live gate + LOCAL resolver enforce these.
        }
        override fun observe(path:String,directory:Boolean): SmbAttributes {
            check()
            return disk.open(path,directory).use { attrs(it) }.also { check() }
        }
        override fun list(path:String,visit:(String,SmbAttributes)->Unit) {
            check()
            val root=spec.root.joinToString("\\")
            if(root.isNotEmpty() && path!=root && !path.startsWith(root+"\\")) rejected()
            (disk.open(path,true) as Directory).use { directory ->
                var count=0
                for(row in directory) {
                    check()
                    if(++count>SmbReadOnly.MAX_ENTRIES) rejected()
                    val flags=row.fileAttributes
                    val name=row.fileName
                    val supported=SmbReadScopeCandidate.component(name)
                    val type=if(supported) kind(flags) else SmbNodeKind.OTHER
                    visit(name,SmbAttributes(type,flags and 0x400L!=0L,row.endOfFile,
                        fileId(row.fileId),row.lastWriteTime.windowsTimeStamp,row.changeTime.windowsTimeStamp))
                }
            }
            check()
        }
        override fun openRead(path:String): SmbReadHandle {
            check()
            val file=disk.open(path,false) as File
            return object:SmbReadHandle {
                private var released=false
                private var opened=false
                private var streamClosed=false
                override fun attributes():SmbAttributes {
                    check(); if(released || (opened && !streamClosed)) rejected()
                    return attrs(file)
                }
                override fun openStream():InputStream {
                    check(); if(released || opened) rejected()
                    opened=true
                    return object:InputStream() {
                        private var offset=0L
                        private var eof=false
                        override fun read():Int {
                            val one=ByteArray(1)
                            return if(read(one,0,1)<0) -1 else one[0].toInt() and 255
                        }
                        override fun read(b:ByteArray,off:Int,len:Int):Int {
                            check()
                            if(released || streamClosed) rejected()
                            if(off<0 || len<0 || off>b.size || len>b.size-off) throw IndexOutOfBoundsException()
                            if(len==0) return 0
                            if(eof) return -1
                            val n=minOf(len.toLong(),65536L,SmbReadOnly.MAX_BYTES-offset+1).toInt()
                            if(n<=0) rejected()
                            val got=file.read(b,offset,off,n)
                            check()
                            if(got==-1) { eof=true; return -1 }
                            if(got !in 1..n || got>SmbReadOnly.MAX_BYTES-offset) rejected()
                            offset+=got
                            return got
                        }
                        override fun close() { streamClosed=true }
                    }
                }
                override fun close() {
                    if(released) return
                    released=true; file.close()
                }
            }
        }
        override fun close() {
            if(closed) return
            closed=true
            var failed=false
            fun step(action:()->Unit) { try { action() } catch(_:Exception) { failed=true } }
            step { share.close() }; step { session.close() }
            step { connection.close(true) }; step { factory.closeOwnedTransport() }; step { client.close() }
            if(failed) rejected()
        }
    }
    override fun toString()="SmbLoopbackTransport(redacted)"
}
