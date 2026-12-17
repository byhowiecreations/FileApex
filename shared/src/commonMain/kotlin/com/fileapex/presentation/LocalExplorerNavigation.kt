package com.fileapex.presentation

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/** Asks the app shell to switch to the local file screen, optionally at a folder. The shell clears the request once handled. */
object LocalExplorerNavigation {
    sealed interface Request {
        /** The file screen as the user left it (launcher shortcut, widget). */
        data object Files : Request
        data class Folder(val path: String) : Request
    }

    private val _request = MutableStateFlow<Request?>(null)
    val request: StateFlow<Request?> = _request.asStateFlow()

    fun showFiles() {
        _request.value = Request.Files
    }

    fun showFile(absolutePath: String) {
        val folder = parentOf(absolutePath)
        if (folder.isNotEmpty()) _request.value = Request.Folder(folder)
    }

    fun showFolder(absolutePath: String) {
        val folder = absolutePath.trim().trimEnd('/', '\\')
        if (folder.isNotEmpty()) _request.value = Request.Folder(folder)
    }

    fun clear(handled: Request) {
        _request.compareAndSet(handled, null)
    }

    private fun parentOf(absolutePath: String): String {
        val trimmed = absolutePath.trim().trimEnd('/', '\\')
        val slash = maxOf(trimmed.lastIndexOf('/'), trimmed.lastIndexOf('\\'))
        return if (slash > 0) trimmed.substring(0, slash) else trimmed
    }
}
