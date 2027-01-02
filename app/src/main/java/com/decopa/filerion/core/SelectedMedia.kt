package com.decopa.filerion.core

import java.io.IOException
import java.io.InputStream

/** Exact selection, not a collection listing. Never authorizes mutation,
 * absence of unselected media, or stable physical identity. */
internal object SelectedMedia {
    const val MAX_ITEMS = 8
    const val MAX_ITEM_BYTES = ExportPolicy.MAX_BYTES
    const val MAX_TOTAL_BYTES = 64L * 1024 * 1024
    data class Result(val mime: String,val evidence: StagedCopyEvidence)
    fun <T : Any> resolve(data: T?,clipCount: Int?,clipItem: (Int) -> T?,
                          valid: (T) -> Boolean): List<T>? {
        val rows = if (clipCount == null) listOf(data ?: return null) else {
            if (clipCount !in 1..MAX_ITEMS) return null
            val items = (0 until clipCount).map { clipItem(it) ?: return null }
            if (data != null && (items.size != 1 || data != items.single())) return null
            items
        }
        if (rows.toSet().size != rows.size || !rows.all(valid)) return null
        return java.util.Collections.unmodifiableList(rows)
    }
    fun <T : Any> inspect(rows: List<T>,granted: (T) -> Boolean,mime: (T) -> String?,
                          open: (T,Long) -> InputStream,cancelled: () -> Boolean): List<Result> {
        if (rows.size !in 1..MAX_ITEMS || rows.toSet().size != rows.size)
            throw IOException("Invalid selected media scope")
        val buffer = ByteArray(64*1024)
        fun check() {
            if (cancelled() || Thread.currentThread().isInterrupted) throw StagedCopy.Cancelled()
            if (!rows.all(granted)) throw SecurityException("Selected media grant revoked")
            if (cancelled() || Thread.currentThread().isInterrupted) throw StagedCopy.Cancelled()
        }
        try {
            var remaining = MAX_TOTAL_BYTES
            val results = rows.map { row ->
                check()
                val type = mime(row) ?: throw IOException("Missing media representation")
                if (!ExportPolicy.validMime(type) || !(type.startsWith("image/") || type.startsWith("video/")))
                    throw IOException("Unsupported media representation")
                check()
                val limit = minOf(MAX_ITEM_BYTES,remaining)
                val evidence = ScopedInputObservation.consume(::check,{ open(row,limit) }) { source ->
                    StagedCopy.hashBounded(source,limit,buffer,cancelled)
                }
                check()
                if (mime(row) != type) throw IOException("Media representation changed")
                check()
                remaining -= evidence.bytes
                Result(type,evidence)
            }
            check()
            return java.util.Collections.unmodifiableList(results)
        } finally { buffer.fill(0) }
    }
}
