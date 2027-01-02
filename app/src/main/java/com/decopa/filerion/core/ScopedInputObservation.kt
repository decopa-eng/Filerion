package com.decopa.filerion.core

import java.io.FilterInputStream
import java.io.IOException
import java.io.InputStream

/** A synchronous scoped observation, not an OS permission lease. Recheck
 * access around each actual stream operation; never retain the factory or
 * a live stream after the consumer returns. A seen failure is sticky even
 * if a permission later reappears. No extra provider metadata queries. */
internal object ScopedInputObservation {
    fun <T> consume(checkAccess: () -> Unit, open: () -> InputStream,
                    action: (() -> InputStream) -> T): T =
        Scope(checkAccess,open).use { scope ->
            scope.check()
            action(scope::open).also { scope.check() }
        }

    private class Scope(private val checkAccess: () -> Unit,
                        private val factory: () -> InputStream) : AutoCloseable {
        private val owner = Thread.currentThread()
        private var active = true
        private var failed = false
        private var live: InputStream? = null

        fun check() {
            if (!active || Thread.currentThread() !== owner || failed)
                throw IOException("Inactive or failed scoped observation")
            try { checkAccess() }
            catch (failure: Exception) { failed = true; throw failure }
        }

        fun open(): InputStream {
            check()
            if (live != null) {
                failed = true
                throw IOException("Concurrent scoped stream")
            }
            val raw = try { factory() }
                catch (failure: Exception) { failed = true; throw failure }
            val stream = object : FilterInputStream(raw) {
                private var closed = false
                private fun <T> observed(action: () -> T): T {
                    if (closed) throw IOException("Closed scoped stream")
                    check()
                    try { return action().also { check() } }
                    catch (failure: Exception) { failed = true; throw failure }
                }
                override fun read(): Int = observed { raw.read() }
                override fun read(b: ByteArray,off: Int,len: Int): Int =
                    observed { raw.read(b,off,len) }
                override fun skip(n: Long): Long = observed { raw.skip(n) }
                override fun available(): Int = observed { raw.available() }
                override fun markSupported(): Boolean = raw.markSupported()
                override fun mark(readlimit: Int) { observed { raw.mark(readlimit) } }
                override fun reset() { observed { raw.reset() } }
                override fun close() {
                    if (closed) return
                    closed = true
                    try { raw.close() }
                    catch (failure: Exception) { failed = true; throw failure }
                    finally { live = null }
                }
            }
            live = stream
            try { check() }
            catch (failure: Exception) {
                try { stream.close() } catch (cleanup: Exception) {
                    if (cleanup !== failure) failure.addSuppressed(cleanup)
                }
                throw failure
            }
            return stream
        }

        override fun close() {
            active = false
            val leaked = live
            if (leaked != null) {
                val failure = IOException("Scoped stream escaped consumer")
                try { leaked.close() } catch (cleanup: Exception) {
                    failure.addSuppressed(cleanup)
                }
                throw failure
            }
            if (failed) throw IOException("Scoped observation failed")
        }
    }
}
