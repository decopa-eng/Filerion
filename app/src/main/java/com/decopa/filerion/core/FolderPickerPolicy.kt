package com.decopa.filerion.core

/** Decide whether a system folder result may replace the current navigation context. */
internal sealed interface FolderSelection<out T> {
    data class Selected<T>(val root: T) : FolderSelection<T>
    data object Cancelled : FolderSelection<Nothing>
    data object Denied : FolderSelection<Nothing>
}

internal object FolderPickerPolicy {
    fun <T : Any> resolve(success: Boolean, candidate: T?, readFlag: Boolean,
                          validate: (T) -> Boolean): FolderSelection<T> {
        if (!success) return FolderSelection.Cancelled
        if (candidate == null || !readFlag || !validate(candidate)) return FolderSelection.Denied
        return FolderSelection.Selected(candidate)
    }
}
