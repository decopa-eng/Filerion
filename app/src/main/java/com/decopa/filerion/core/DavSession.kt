package com.decopa.filerion.core

import java.util.UUID
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicReference

/** Main-thread session coordinator; exactly one outstanding worker task.
 * Work.run is worker-only, once per ticket. UI polls progress and delivers finish
 * on its own thread. Cancellation is cooperative; a slot remains occupied until
 * worker completion. On executor rejection, call abandon before any run starts.
 * No credential storage, automatic retry, publication or default network transport.
 */
internal class DavSession private constructor(
    private val endpoint: HttpsEndpoint, private val navigation: DavNavigation,
    private val client: DavFolderClient, private val importer: DavFileImporter,
    private val authMode: DavAuthMode,
    private val access: Access
) {
    /** Exact session-local admission. A single observed loss or account change
     * permanently retires this instance, even if permission later returns.
     * No raw username, password or reusable account tag is persisted. */
    internal class Access(private val live: () -> Boolean) {
        private val nonce = ByteArray(32).also { java.security.SecureRandom().nextBytes(it) }
        private var tag: ByteArray? = null
        private var retired = false

        @Synchronized fun permitted(): Boolean {
            if (retired) return false
            val allowed = try { live() } catch (_: Exception) { false }
            if (!allowed) retire()
            return !retired
        }

        @Synchronized fun bind(credential: DavBasicCredential): Boolean {
            if (!permitted()) return false
            val candidate = credential.accountTag(nonce) ?: return false
            try {
                val existing = tag
                if (existing == null) {
                    tag = candidate.copyOf()
                    return true
                }
                if (!java.security.MessageDigest.isEqual(existing,candidate)) {
                    retire()
                    return false
                }
                return true
            } finally { candidate.fill(0) }
        }

        @Synchronized fun retire() {
            retired = true
            tag?.fill(0)
            tag = null
            nonce.fill(0)
        }
    }
    companion object {
        fun start(endpoint: HttpsEndpoint, root: List<String>, client: DavFolderClient,
                  importer: DavFileImporter, authMode: DavAuthMode = DavAuthMode.ANONYMOUS,
                  live: () -> Boolean = { true }): DavSession? {
            val navigation = DavNavigation.start(endpoint,root) ?: return null
            val access = Access(live)
            if (!access.permitted()) return null
            return DavSession(endpoint,navigation,client,importer,authMode,access)
        }

        fun start(spec: DavConnectionSpec, client: DavFolderClient,
                  importer: DavFileImporter, live: () -> Boolean = { true }): DavSession? =
            start(spec.endpoint,spec.root,client,importer,spec.authMode,live)
    }

    internal sealed interface Outcome {
        data class Listed(val value: DavNavigation.Loaded) : Outcome
        data class Staged(val receipt: PrivateStageReceipt) : Outcome
        data object Failed : Outcome
        data object Cancelled : Outcome
    }
    internal enum class Status { LISTED, STAGED, FAILED, CANCELLED }
    internal data class Completion(val status: Status, val operationId: UUID? = null,
                                   val receipt: PrivateStageReceipt? = null)

    internal class Work internal constructor(
        internal val load: DavNavigation.Load?, val operationId: UUID?,
        val target: java.net.URI, val authMode: DavAuthMode,
        private val access: Access,
        private val makeCredential: (CharArray, CharArray) -> DavBasicCredential?,
        private val execute: (DavBasicCredential?, () -> Boolean, (TransferProgress) -> Unit) -> Outcome
    ) {
        private val started = AtomicBoolean(false)
        private val cancellation = AtomicBoolean(false)
        private val result = AtomicReference<Outcome?>(null)
        private val sample = AtomicReference<TransferProgress?>(null)
        val progress: TransferProgress? get() = sample.get()
        val cancelled: Boolean get() = cancellation.get() || !access.permitted()
        internal fun cancel() { cancellation.set(true) }
        internal fun outcome(): Outcome? = result.get()

        /** A supplied factory is explicit authentication: it must create a fresh,
         * exclusively owned credential for this exact request or throw. No fallback
         * to anonymous on failure. Factory is invoked once, on the worker, and
         * not stored. Caller must clear any captured input buffers.
         */
        fun run(credentialFactory: (() -> DavBasicCredential)? = null): Boolean {
            if (!started.compareAndSet(false,true)) return false
            fun stopped() = cancelled || Thread.currentThread().isInterrupted
            val outcome = try {
                if (stopped()) Outcome.Cancelled
                else if ((authMode == DavAuthMode.BASIC) != (credentialFactory != null)) Outcome.Failed
                else {
                    val credential = credentialFactory?.invoke()
                    credential.use {
                        if (stopped() || (credential != null && !access.bind(credential))) Outcome.Cancelled
                        else if (stopped()) Outcome.Cancelled
                        else execute(credential,::stopped) { sample.set(it) }
                    }
                }
            } catch (_: Exception) {
                if (stopped()) Outcome.Cancelled else Outcome.Failed
            }
            result.set(if (stopped()) Outcome.Cancelled else outcome)
            return true
        }

        /** Worker takes exclusive ownership of these arrays on entry, and clears
         * them even on cancellation, invalid credentials or duplicate dispatch.
         * If the UI never dispatches this call, it must clear its own arrays.
         */
        fun runBasic(username: CharArray, password: CharArray): Boolean {
            try {
                return run {
                    try {
                        makeCredential(username,password) ?: throw java.io.IOException("Invalid credentials")
                    } finally {
                        username.fill('\u0000')
                        password.fill('\u0000')
                    }
                }
            } finally {
                username.fill('\u0000')
                password.fill('\u0000')
            }
        }

        override fun toString(): String = "DavSession.Work(redacted)"

        /** Only the never-started ticket can be abandoned synchronously. */
        internal fun abandon(): Boolean {
            if (!started.compareAndSet(false,true)) return false
            cancellation.set(true)
            result.set(Outcome.Cancelled)
            return true
        }
    }

    private var active: Work? = null
    private var closed = false
    val admitted: Boolean get() = !closed && access.permitted()
    val current: DavNavigation.View? get() = if (admitted) navigation.current else null
    val depth: Int get() = navigation.depth
    val busy: Boolean get() = active != null
    val progress: TransferProgress? get() = active?.progress
    val cancelling: Boolean get() = active?.cancelled == true

    private fun listing(start: () -> DavNavigation.Load?): Work? {
        if (!admitted || busy) return null
        val ticket = start() ?: return null
        val target = requireNotNull(endpoint.resource(ticket.path,true))
        return Work(ticket,null,target,authMode,access,{ user,pass ->
            DavBasicCredential.create(endpoint,ticket.path,user,pass)
        }) { credential, cancelled, _ ->
            Outcome.Listed(ticket.read(client,credential,cancelled))
        }.also { active = it }
    }

    fun refresh(): Work? = listing(navigation::refresh)
    fun enter(view: DavNavigation.View, entry: DavEntry): Work? =
        listing { navigation.enter(view,entry) }
    fun ancestor(depth: Int): Work? = listing { navigation.ancestor(depth) }
    fun up(): Work? = listing(navigation::up)

    fun canStage(view: DavNavigation.View, entry: DavEntry): Boolean =
        admitted && !busy && navigation.canRead(view,entry)

    fun stage(view: DavNavigation.View, entry: DavEntry): Work? {
        if (!canStage(view,entry) || !navigation.consumeRead(view,entry)) return null
        val id = UUID.randomUUID()
        return Work(null,id,entry.resource,authMode,access,{ user,pass ->
            DavBasicCredential.createForFile(endpoint,view.path+entry.name,user,pass)
        }) { credential, cancelled, progress ->
            val receipt = if (credential == null)
                importer.stage(endpoint,view.path,view.listing,entry,id,cancelled,progress)
            else importer.stageAuthenticated(endpoint,view.path,view.listing,entry,id,credential,cancelled,progress)
            Outcome.Staged(receipt)
        }.also { active = it }
    }

    fun cancel(): Boolean {
        val work = active ?: return false
        work.cancel()
        return true
    }

    fun abandon(work: Work): Completion? {
        if (closed || active !== work || !work.abandon()) return null
        return finish(work)
    }

    /** A late cancellation wins even if a private stage has already verified.
     * No receipt is delivered in that case; its operation ID remains available
     * for explicit recovery. Never delete an artifact on the UI thread.
     */
    fun finish(work: Work): Completion? {
        if (closed || active !== work) return null
        val result = work.outcome() ?: return null
        active = null
        val ticket = work.load
        if (work.cancelled || result === Outcome.Cancelled) {
            if (ticket != null) navigation.fail(ticket)
            return Completion(Status.CANCELLED,work.operationId)
        }
        return when (result) {
            is Outcome.Listed -> {
                if (ticket != null && navigation.accept(result.value)) Completion(Status.LISTED)
                else {
                    if (ticket != null) navigation.fail(ticket)
                    Completion(Status.FAILED)
                }
            }
            is Outcome.Staged -> {
                if (ticket == null && result.receipt.operationId == work.operationId)
                    Completion(Status.STAGED,work.operationId,result.receipt)
                else Completion(Status.FAILED,work.operationId)
            }
            else -> {
                if (ticket != null) navigation.fail(ticket)
                Completion(Status.FAILED,work.operationId)
            }
        }
    }

    fun close() {
        closed = true
        access.retire()
        active?.cancel()
        active = null
        navigation.close()
    }
}
