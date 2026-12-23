package com.fileapex.platform

/** iOS has no volume trash, so removed items go to the app trash, restorable from the storage tools. */
actual fun trashLocalEntries(absolutePaths: List<String>): Boolean {
    trashIntoApp(absolutePaths)
    return true
}

actual fun trashLocalEntriesQuietly(absolutePaths: List<String>) {
    trashLocalEntries(absolutePaths)
}
