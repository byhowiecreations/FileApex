package com.fileapex.ui

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.fileapex.i18n.UserFacingErrors
import com.fileapex.platform.AppCacheEvents
import com.fileapex.platform.AppCacheState
import com.fileapex.platform.DuplicateGroup
import com.fileapex.platform.FolderScanner
import com.fileapex.platform.StorageScan
import com.fileapex.platform.StorageToolsEvents
import com.fileapex.platform.TrashedEntry
import com.fileapex.platform.appCacheToolsSupported
import com.fileapex.platform.defaultStorageRoot
import com.fileapex.platform.fileDigest
import com.fileapex.platform.findDuplicateGroups
import com.fileapex.platform.folderScanner
import com.fileapex.platform.listTrashed
import com.fileapex.platform.queryAppCaches
import com.fileapex.platform.scanStorage
import com.fileapex.platform.without
import com.fileapex.util.cancellableCatching
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.IO
import kotlinx.coroutines.Job
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** What Storage Tools has read and shows. [scope] ends when Tools is closed, so a scan goes on through a layout change. */
internal class StorageToolsSession(
    val scope: CoroutineScope,
    /** Null where Tools reads the whole device. */
    val scanner: FolderScanner? = folderScanner,
    private val readDevice: () -> Pair<StorageScan, List<TrashedEntry>> = { scanStorage() to listTrashed() },
    private val digest: (path: String, maxBytes: Long) -> String? = ::fileDigest,
    private val io: CoroutineDispatcher = Dispatchers.IO,
    private val readAppCaches: () -> AppCacheState = ::queryAppCaches,
) {
    private val shown = mutableStateOf<ToolsPage>(ToolsPage.Home)
    var page: ToolsPage
        get() = shown.value
        set(value) {
            shown.value = value
            lookForDuplicates()
            if (value == ToolsPage.AppCaches && appCaches == null) {
                refreshAppCaches()
            }
        }
    var root by mutableStateOf(defaultStorageRoot().trimEnd('/'))
        private set
    var folderPath by mutableStateOf(root)
    var scan by mutableStateOf<StorageScan?>(null)
        private set
    var trash by mutableStateOf<List<TrashedEntry>>(emptyList())
        private set
    var duplicates by mutableStateOf<List<DuplicateGroup>?>(null)
        private set
    var appCaches by mutableStateOf<AppCacheState?>(null)
        private set
    var appCachesLoading by mutableStateOf(false)
        private set
    var loading by mutableStateOf(scanner == null)
        private set
    var filesRead by mutableStateOf(0)
        private set
    var error by mutableStateOf<String?>(null)

    private var started = false
    private var scanning: Job? = null
    private var comparing: Job? = null
    private var readingCaches: Job? = null

    /** Called by each layout that shows Tools; only the first one reads. */
    fun start() {
        if (started) return
        started = true
        reload()
        if (scanner == null && appCacheToolsSupported()) refreshAppCaches()
        scope.launch {
            StorageToolsEvents.changed.collect {
                reload()
                if ((scanner == null && appCacheToolsSupported()) || page == ToolsPage.AppCaches) refreshAppCaches()
            }
        }
        scope.launch {
            AppCacheEvents.resumed.collect {
                if (page == ToolsPage.AppCaches) refreshAppCaches()
            }
        }
    }

    fun refreshAppCaches() {
        readingCaches?.cancel()
        readingCaches = scope.launch {
            appCachesLoading = true
            try {
                val result = withContext(io) { cancellableCatching("StorageToolsSession refreshAppCaches") { readAppCaches() } }
                result.onSuccess { appCaches = it }
                    .onFailure { error = UserFacingErrors.message(it, "storage_scan_failed") }
            } finally {
                appCachesLoading = false
            }
        }
    }

    fun reload() {
        if (scanner != null) return
        scope.launch {
            loading = true
            val result = withContext(io) { cancellableCatching("StorageToolsSession reload") { readDevice() } }
            result.onSuccess { (fresh, trashed) ->
                trash = trashed
                error = null
                show(fresh)
            }.onFailure { error = UserFacingErrors.message(it, "storage_scan_failed") }
            loading = false
        }
    }

    fun readFolder(picked: String) {
        val reader = scanner ?: return
        root = picked.replace('\\', '/').trimEnd('/')
        folderPath = root
        filesRead = 0
        loading = true
        error = null
        scanning = scope.launch {
            try {
                val result = withContext(io) { cancellableCatching("StorageToolsSession readFolder") { reader.scan(picked) { filesRead = it } } }
                result.onSuccess(::show).onFailure { error = UserFacingErrors.message(it, "storage_scan_failed") }
            } finally {
                loading = false
            }
        }
    }

    fun cancelScan() {
        scanning?.cancel()
    }

    fun onTrashed(paths: Set<String>) = if (scanner == null) reload() else onTrashedHere(paths)

    /** Takes [paths] out of what is shown, without reading the folder again. */
    fun onTrashedHere(paths: Set<String>) {
        scan = scan?.without(paths)
        duplicates = duplicates?.mapNotNull { group -> group.copy(files = group.files.filterNot { it.path in paths }).takeIf { it.files.size > 1 } }
    }

    /** @return false when there is nothing left to go back to. */
    fun goBack(): Boolean {
        when {
            page == ToolsPage.Home && scanner != null && scan != null -> scan = null
            page == ToolsPage.Home -> return false
            page == ToolsPage.Folders && folderPath != root -> folderPath = folderPath.substringBeforeLast('/')
            else -> page = ToolsPage.Home
        }
        return true
    }

    private fun show(fresh: StorageScan) {
        scan = fresh
        duplicates = null
        lookForDuplicates()
    }

    private fun lookForDuplicates() {
        comparing?.cancel()
        val current = scan
        if (page != ToolsPage.Duplicates || duplicates != null || current == null) return
        comparing = scope.launch {
            duplicates = withContext(io) {
                val here = scanner?.heldHere(current.everything) ?: current.everything
                findDuplicateGroups(here, { path, bytes -> ensureActive(); digest(path, bytes) })
            }
        }
    }
}
