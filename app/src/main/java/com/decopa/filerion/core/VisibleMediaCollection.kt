package com.decopa.filerion.core

import java.io.IOException

/** Collection metadata visibility is independent of picker item grants.
 * A page is never evidence of global absence or authority to open/write. */
internal object VisibleMediaCollection {
    const val PAGE_SIZE = 32
    enum class Kind { IMAGES, VIDEOS }
    data class Stamp(val version: String,val generation: Long) {
        init { require(version.isNotBlank() && version.length <= 1024 && generation >= 0) }
    }
    data class Row(val id: Long,val name: String,val mime: String?,val bytes: Long?) {
        init {
            require(id > 0 && name.isNotEmpty() && name.length <= 4096)
            require(mime == null || ExportPolicy.validMime(mime))
            require(bytes == null || bytes >= 0)
        }
    }
    data class Page(val kind: Kind,val stamp: Stamp?,val rows: List<Row>,
                    val moreObserved: Boolean) {
        val nextAfter: Long? get() = if (moreObserved && stamp != null) rows.lastOrNull()?.id else null
    }
    fun collect(kind: Kind,after: Long,expected: Stamp?,before: Stamp?,
                rows: Sequence<Row>,cancelled: () -> Boolean,finish: () -> Stamp?): Page {
        require(after >= 0)
        if (after > 0 && (expected == null || expected != before))
            throw IOException("Collection changed; restart listing")
        val items = ArrayList<Row>(PAGE_SIZE)
        var previous = after
        var more = false
        val iterator = rows.iterator()
        while (true) {
            if (cancelled()) throw StagedCopy.Cancelled()
            val hasNext = iterator.hasNext()
            if (cancelled()) throw StagedCopy.Cancelled()
            if (!hasNext) break
            val row = iterator.next()
            if (row.id <= previous) throw IOException("Collection identity/order changed")
            previous = row.id
            if (items.size == PAGE_SIZE) { more = true; break }
            items.add(row)
        }
        if (cancelled()) throw StagedCopy.Cancelled()
        if (before != finish()) throw IOException("Collection changed during listing")
        if (cancelled()) throw StagedCopy.Cancelled()
        return Page(kind,before,java.util.Collections.unmodifiableList(items),more)
    }
}
