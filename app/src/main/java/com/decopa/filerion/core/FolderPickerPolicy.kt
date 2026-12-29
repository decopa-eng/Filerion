package com.decopa.filerion.core

/** Decide whether a system folder result may replace the current navigation context. */
internal sealed interface FolderSelection<out T> {
    data class Selected<T>(val root: T) : FolderSelection<T>
    data object Cancelled : FolderSelection<Nothing>
    data object Denied : FolderSelection<Nothing>
}

/** Single explicit system-picker result. ClipData may be absent or contain
 * exactly the same URI; never substitute it for missing data or choose from
 * multiple/conflicting items. Inspect at most one clip item. */
internal object SinglePickerResult {
    fun <T : Any> resolve(data: T?, clipCount: Int?, clipItem: () -> T?): T? {
        if (data == null) return null
        if (clipCount == null) return data
        return if (clipCount == 1 && clipItem() == data) data else null
    }
}

internal object FolderPickerPolicy {
    fun <T : Any> resolve(success: Boolean, candidate: T?, readFlag: Boolean,
                          validate: (T) -> Boolean): FolderSelection<T> {
        if (!success) return FolderSelection.Cancelled
        if (candidate == null || !readFlag || !validate(candidate)) return FolderSelection.Denied
        return FolderSelection.Selected(candidate)
    }
}
