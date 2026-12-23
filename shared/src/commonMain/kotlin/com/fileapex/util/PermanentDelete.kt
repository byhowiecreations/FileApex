package com.fileapex.util

import com.fileapex.io.*

/** Deletes chosen items for good, for when the trash cannot take them. Links are removed, never followed out of the item. */
object PermanentDelete {
    fun run(absolutePaths: List<String>) {
        for (path in absolutePaths) remove(File(path))
    }

    private fun remove(file: File) {
        if (!file.exists() && !file.isSymbolicLink) return
        if (file.isDirectory && !file.isSymbolicLink) file.listFiles()?.forEach(::remove)
        file.deleteIfExists()
    }
}
