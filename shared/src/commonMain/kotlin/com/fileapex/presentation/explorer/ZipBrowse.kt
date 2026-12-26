package com.fileapex.presentation.explorer

import com.fileapex.data.files.LocalZipSource
import com.fileapex.data.files.RemoteZipSource
import com.fileapex.data.files.ZipItem
import com.fileapex.data.files.ZipPeek
import com.fileapex.data.files.ZipSource
import com.fileapex.di.FileApexServices
import com.fileapex.domain.model.RemoteFileItem
import com.fileapex.i18n.UserFacingErrors
import com.fileapex.platform.DownloadsPaths
import com.fileapex.platform.defaultDownloadsDir
import com.fileapex.presentation.BrowseTarget
import com.fileapex.util.cancellableCatching
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.IO
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

data class ZipBrowseState(
    val folder: String = "",
    val shown: List<ZipItem> = emptyList(),
    val loading: Boolean = true,
    /** The file being saved and how much of it is there, 0 to 1. */
    val saving: Pair<String, Float>? = null,
    val savedPath: String? = null,
    val error: String? = null
)

/** Walks through one archive and saves single files from it: beside a local archive, or in Downloads from another device. */
internal class ZipBrowse(
    private val source: ZipSource,
    private val scope: CoroutineScope,
    private val destinationFor: (String) -> String
) {
    private val _state = MutableStateFlow(ZipBrowseState())
    val state: StateFlow<ZipBrowseState> = _state.asStateFlow()
    private var items: List<ZipItem> = emptyList()
    private var saving: Job? = null

    fun load() {
        scope.launch {
            withContext(Dispatchers.IO) { cancellableCatching("ZipBrowse load") { ZipPeek.list(source) } }
                .onSuccess { found ->
                    items = found
                    open("")
                }
                .onFailure { error -> _state.update { it.copy(loading = false, error = UserFacingErrors.message(error, "unable_to_open_folder")) } }
        }
    }

    fun open(folder: String) = _state.update { it.copy(folder = folder, shown = ZipPeek.childrenOf(items, folder), loading = false, error = null, savedPath = null) }

    fun up() = open(_state.value.folder.substringBeforeLast('/', ""))

    fun save(item: ZipItem) {
        if (item.isFolder || item.locked || saving?.isActive == true) return
        _state.update { it.copy(saving = item.path to 0f, savedPath = null, error = null) }
        saving = scope.launch {
            val outcome = withContext(Dispatchers.IO) {
                cancellableCatching("ZipBrowse save") {
                    ZipPeek.takeOut(source, item, destinationFor(item.name)) { done ->
                        _state.update { it.copy(saving = item.path to done.toFloat() / item.sizeBytes.coerceAtLeast(1L)) }
                    }
                }
            }
            _state.update {
                it.copy(
                    saving = null,
                    savedPath = outcome.getOrNull(),
                    error = outcome.exceptionOrNull()?.let { error -> UserFacingErrors.message(error, "download_failed") }
                )
            }
        }
    }

    companion object {
        fun offers(item: RemoteFileItem, target: BrowseTarget?): Boolean =
            !item.isDirectory && target !is BrowseTarget.Demo && item.name.endsWith(".zip", ignoreCase = true)

        fun of(item: RemoteFileItem, target: BrowseTarget?, scope: CoroutineScope): ZipBrowse =
            if (target is BrowseTarget.Remote) {
                val source = RemoteZipSource(target.host, target.port, item.absolutePath, item.sizeBytes, FileApexServices.client.downloads)
                ZipBrowse(source, scope) { name -> DownloadsPaths.landingFolder(name, defaultDownloadsDir()) }
            } else {
                ZipBrowse(LocalZipSource(item.absolutePath), scope) { item.absolutePath.removeSuffix(item.name) }
            }
    }
}
