package com.decopa.filerion.core
fun main() {
    var checks = 0
    fun verify(value: Boolean) { check(value); checks++ }
    for (success in listOf(false,true)) for (candidate in listOf(null,Any())) for (read in listOf(false,true)) for (valid in listOf(false,true)) {
        var calls = 0
        val result = FolderPickerPolicy.resolve(success,candidate,read) { calls++; valid }
        verify(calls == if(success && candidate != null && read) 1 else 0)
        verify(when {
            !success -> result === FolderSelection.Cancelled
            candidate == null || !read || !valid -> result === FolderSelection.Denied
            else -> (result as FolderSelection.Selected).root === candidate
        })
    }
    var trail = FolderTrail.root()
    for (i in 0 until FolderTrail.MAX_DEPTH) {
        val e = DirectoryEntry("id$i", "folder$i", "vnd.android.document/directory", null, null)
        val listing = DirectoryResult.Entries(listOf(e), true)
        verify(trail.enter(e.copy(),listing) == null)
        trail = requireNotNull(trail.enter(e,listing))
        verify(trail.currentId == e.documentId)
    }
    val extra = DirectoryEntry("extra","extra","vnd.android.document/directory",null,null)
    verify(trail.enter(extra,DirectoryResult.Entries(listOf(extra),true)) == null)
    repeat(FolderTrail.MAX_DEPTH) { trail = requireNotNull(trail.up()) }
    verify(trail.depth == 0 && trail.up() == null)
    println("LOCAL_PICKER_ASSERTIONS $checks passed")
}
