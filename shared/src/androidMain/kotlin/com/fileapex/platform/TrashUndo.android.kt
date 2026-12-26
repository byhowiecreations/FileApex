package com.fileapex.platform

actual fun prepareTrashUndo(absolutePaths: List<String>): () -> TrashUndo? = indexedTrashUndo(absolutePaths)
