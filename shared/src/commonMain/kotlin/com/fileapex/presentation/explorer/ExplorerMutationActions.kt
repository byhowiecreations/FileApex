package com.fileapex.presentation.explorer

import com.fileapex.presentation.PermanentDeleteOffer
import com.fileapex.util.PermanentDelete
import androidx.lifecycle.viewModelScope
import com.fileapex.data.clipboard.TransferClipboard
import com.fileapex.di.FileApexServices
import com.fileapex.domain.browse.BrowserCoordinator
import com.fileapex.domain.model.RemoteFileItem
import com.fileapex.domain.transfer.MultiCopyDeviceOption
import com.fileapex.domain.transfer.MultiCopySource
import com.fileapex.domain.transfer.TransferBatchResult
import com.fileapex.i18n.AppI18n
import com.fileapex.i18n.UserFacingErrors
import com.fileapex.platform.createLocalFolder
import com.fileapex.platform.moveLocalEntryInto
import com.fileapex.platform.renameLocalEntry
import com.fileapex.network.RemoteTrashUnavailableException
import com.fileapex.platform.isValidEntryName
import com.fileapex.platform.TrashUndo
import com.fileapex.platform.prepareTrashUndo
import com.fileapex.platform.trashLocalEntries
import com.fileapex.platform.trashLocalEntriesQuietly
import com.fileapex.platform.unzipLocalEntry
import com.fileapex.platform.zipLocalEntries
import com.fileapex.presentation.BrowseTarget
import com.fileapex.presentation.ExplorerUiState
import com.fileapex.presentation.ExplorerUndo
import com.fileapex.util.PathUtils
import com.fileapex.data.files.BulkRename
import com.fileapex.data.files.NameConflictChoice
import com.fileapex.data.files.NameConflicts
import com.fileapex.data.files.RenameStep
import com.fileapex.util.cancellableCatching
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.IO
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

internal class ExplorerMutationActions(
    private val _uiState: MutableStateFlow<ExplorerUiState>,
    private val viewModelScope: CoroutineScope,
    private val target: BrowseTarget,
    private val browser: BrowserCoordinator,
    private val browseRoot: String,
    private val remoteDeviceId: String?,
    private val refresh: () -> Unit,
    private val selectedItems: () -> List<RemoteFileItem>,
    private val trashLocal: (List<String>) -> Boolean = ::trashLocalEntries,
    private val trashUndo: (List<String>) -> () -> TrashUndo? = ::prepareTrashUndo,
    private val replaceTrash: (List<String>) -> Unit = ::trashLocalEntriesQuietly,
    private val permanentDelete: (List<String>) -> Unit = PermanentDelete::run,
    private val remoteCalls: RemoteFileCalls = RemoteFileCalls(),
    private val sendToDevices: suspend (List<MultiCopySource>, List<MultiCopyDeviceOption>) -> TransferBatchResult =
        { sources, devices -> FileApexServices.transferManager.sendToDevices(sources, devices) },
    private val copyLocal: suspend (paths: List<String>, folder: String, choices: Map<String, NameConflictChoice>) -> List<String> =
        { paths, folder, choices -> FileApexServices.transferService.copyLocalInto(paths, folder, choices) }
) {
    val conflicts = NameConflictPrompt()

    fun renameItem(item: RemoteFileItem, newName: String) = renameItems(listOf(item to newName))

    /** Renames all of [wanted] or, when one of them fails, none. */
    fun renameItems(wanted: List<Pair<RemoteFileItem, String>>) {
        val allowed = changeable(wanted.map { it.first }).mapTo(HashSet()) { it.id }
        val steps = wanted.filter { it.first.id in allowed }.map { (item, name) -> RenameStep(item.absolutePath, name.trim()) }
        if (steps.isEmpty() || target is BrowseTarget.Demo) return
        if (steps.any { !isValidEntryName(it.newName, it.path) }) return refuseName()
        viewModelScope.launch {
            val renamed = withContext(Dispatchers.IO) {
                cancellableCatching("ExplorerMutationActions renameItems") {
                    if (target is BrowseTarget.Remote) browser.ensureBrowseAccess()
                    BulkRename.run(steps, ::renameOnTarget)
                }
            }
            renamed.onSuccess { back ->
                _uiState.update {
                    it.copy(
                        isSelectionMode = false,
                        selectedFileIds = emptySet(),
                        canDownloadSelection = false,
                        undo = ExplorerUndo.Rename(back).takeIf { back.isNotEmpty() },
                        statusMessage = if (back.isEmpty()) null else AppI18n.t("renamed_ok")
                    )
                }
            }.onFailure { error ->
                _uiState.update { it.copy(errorMessage = UserFacingErrors.message(error, "unable_to_open_folder")) }
            }
            afterMutation()
        }
    }

    private suspend fun renameOnTarget(path: String, newName: String) {
        if (target is BrowseTarget.Remote) remoteCalls.rename(target, path, newName) else renameLocalEntry(path, newName)
    }

    private fun refuseName() = _uiState.update { it.copy(errorMessage = AppI18n.t("remote_invalid_name")) }

    /** One request to another device off the main thread, then a refresh whether it worked or not so the list shows what the device really has. */
    private fun runRemote(remote: BrowseTarget.Remote, what: String, onSuccess: () -> Unit = {}, call: suspend () -> Unit) {
        viewModelScope.launch {
            val outcome = withContext(Dispatchers.IO) {
                cancellableCatching("ExplorerMutationActions $what") {
                    browser.ensureBrowseAccess()
                    call()
                }
            }
            outcome.onSuccess { onSuccess() }.onFailure { error ->
                _uiState.update { it.copy(errorMessage = UserFacingErrors.message(error, "unable_to_open_folder")) }
            }
            afterMutation()
        }
    }

    fun compressItem(item: RemoteFileItem) = compress(ticked(item))

    fun compressSelected() = compress(selectedItems())

    /** One archive beside the items: named after a single item, or "Archive" for several. */
    private fun compress(items: List<RemoteFileItem>) {
        if (target !is BrowseTarget.Local || items.isEmpty()) return
        val folder = parentOf(items.first().absolutePath)
        val baseName = items.singleOrNull()?.name ?: AppI18n.t("archive_name")
        viewModelScope.launch {
            val zipped = withContext(Dispatchers.IO) {
                cancellableCatching("ExplorerMutationActions compress") { zipLocalEntries(items.map { it.absolutePath }, folder, baseName) }
            }
            zipped.onSuccess {
                _uiState.update { it.copy(isSelectionMode = false, selectedFileIds = emptySet(), canDownloadSelection = false) }
                afterMutation()
            }.onFailure { error ->
                _uiState.update { it.copy(errorMessage = UserFacingErrors.message(error, "unable_to_open_folder")) }
            }
        }
    }

    /** An item menu acts on the whole selection when the item is ticked, else just the item. */
    private fun ticked(item: RemoteFileItem): List<RemoteFileItem> =
        if (item.id in _uiState.value.selectedFileIds) selectedItems().ifEmpty { listOf(item) } else listOf(item)

    fun uncompressItem(item: RemoteFileItem) {
        if (target !is BrowseTarget.Local) return
        viewModelScope.launch {
            val unpacked = withContext(Dispatchers.IO) {
                cancellableCatching("ExplorerMutationActions uncompressItem") { unzipLocalEntry(item.absolutePath) }
            }
            unpacked.onSuccess { afterMutation() }
                .onFailure { error ->
                    _uiState.update { it.copy(errorMessage = UserFacingErrors.message(error, "unable_to_open_folder")) }
                }
        }
    }

    /** Refreshes this folder and tells the Tools lists their data changed. */
    private fun afterMutation() {
        refresh()
        com.fileapex.platform.StorageToolsEvents.changed.tryEmit(Unit)
    }

    /** The items the explorer may rename, move or delete. A drive is only opened here, and pictures belong to the Photos app. */
    private fun changeable(items: List<RemoteFileItem>): List<RemoteFileItem> {
        val allowed = items.filterNot { browser.isDriveRoot(it.absolutePath) || browser.isInPhotos(it.absolutePath) }
        if (allowed.isEmpty() && items.any { browser.isInPhotos(it.absolutePath) }) {
            _uiState.update { it.copy(statusMessage = AppI18n.t("media_read_only")) }
        }
        return allowed
    }

    fun moveItem(item: RemoteFileItem, destination: String) = moveItems(ticked(item), destination)

    fun moveSelected(destination: String) = moveItems(selectedItems(), destination)

    private fun moveItems(requested: List<RemoteFileItem>, destination: String) {
        val items = changeable(requested)
        if (target !is BrowseTarget.Local || items.isEmpty()) return
        viewModelScope.launch { moveIntoFolder(items.map { it.absolutePath }, destination) }
    }

    /** Paste of a cut set: a move into the shown folder; the clipboard empties once the move ran (not when the prompt was cancelled). */
    fun pasteCut() {
        if (target is BrowseTarget.Remote) return pasteCutOnDevice(target)
        if (target !is BrowseTarget.Local) {
            _uiState.update { it.copy(errorMessage = AppI18n.t("cut_paste_local_only")) }
            return
        }
        val paths = TransferClipboard.peekAll().filter { it.isLocalSource }.map { it.remoteAbsolutePath }
        viewModelScope.launch {
            if (moveIntoFolder(paths, _uiState.value.currentPath)) TransferClipboard.clear()
        }
    }

    /** Cut items of this same device move inside it; items cut elsewhere are never moved here. */
    private fun pasteCutOnDevice(remote: BrowseTarget.Remote) {
        val cut = TransferClipboard.peekAll()
        if (cut.isEmpty() || cut.any { it.isLocalSource || it.sourceDeviceId != remote.deviceId }) {
            _uiState.update { it.copy(errorMessage = AppI18n.t("cut_paste_local_only")) }
            return
        }
        val folder = _uiState.value.currentPath.ifBlank { browseRoot }
        val moving = cut.map { it.remoteAbsolutePath }.filter { parentOf(it) != folder.trimEnd('/', '\\') }
        val shown = _uiState.value.contentFiles.filter { parentOf(it.absolutePath) == folder.trimEnd('/', '\\') }.map { it.name }.toSet()
        val clashes = moving.map { it.substringAfterLast('/') }.distinct().filter { it in shown }
        viewModelScope.launch {
            val choices = if (clashes.isEmpty()) emptyMap() else conflicts.choose(clashes) ?: return@launch
            runRemote(remote, "pasteCutRemote", onSuccess = {
                TransferClipboard.clear()
                // Another name over there is not known here, and a replaced item is in that device's trash.
                val plain = choices.values.all { it == NameConflictChoice.Skip }
                val moved = moving.filter { choices[it.substringAfterLast('/')] == null }.map { PathUtils.join(folder, it.substringAfterLast('/')) to it }
                _uiState.update {
                    it.copy(
                        canPaste = false,
                        clipboardLabel = null,
                        statusMessage = AppI18n.t("moved_ok"),
                        undo = ExplorerUndo.Move(moved).takeIf { plain && moved.isNotEmpty() }
                    )
                }
            }) {
                for (path in moving) {
                    val choice = choices[path.substringAfterLast('/')]
                    if (choice != NameConflictChoice.Skip) remoteCalls.move(remote, path, folder, choice)
                }
            }
        }
    }

    /** Moves local entries, asking about clashing names first; a move that replaced nothing can be undone. False when the prompt was cancelled. */
    private suspend fun moveIntoFolder(paths: List<String>, destination: String): Boolean {
        val moving = arriving(paths, destination)
        if (moving.isEmpty()) {
            refresh()
            return true
        }
        val clashes = withContext(Dispatchers.IO) { NameConflicts.clashes(destination, moving.map { it.second }.distinct()) }
        val choices = if (clashes.isEmpty()) emptyMap() else conflicts.choose(clashes) ?: return false
        val outcome = withContext(Dispatchers.IO) {
            cancellableCatching("ExplorerMutationActions moveIntoFolder") {
                val moved = mutableListOf<Pair<String, String>>()
                var replaced = false
                for ((path, name) in moving) {
                    val choice = choices[name]
                    val landed = NameConflicts.landingPath(destination, name, choice, moved.map { it.first }.toSet()) ?: continue
                    moveLocalEntryInto(path, destination, landed.substringAfterLast('/').substringAfterLast('\\'))
                    val finalPath = if (choice == NameConflictChoice.Replace) {
                        PathUtils.join(destination, name).also { NameConflicts.finishReplace(landed, it, replaceTrash) }
                    } else {
                        landed
                    }
                    replaced = replaced || choice == NameConflictChoice.Replace
                    moved += finalPath to path
                }
                moved.toList() to replaced
            }
        }
        outcome.onSuccess { (moved, replaced) ->
            _uiState.update {
                it.copy(
                    isSelectionMode = false,
                    selectedFileIds = emptySet(),
                    canDownloadSelection = false,
                    // Undo would leave the replaced item in the trash, so only a plain move offers it.
                    undo = ExplorerUndo.Move(moved).takeIf { moved.isNotEmpty() && !replaced },
                    statusMessage = if (moved.isEmpty()) null else AppI18n.t("moved_ok")
                )
            }
            afterMutation()
        }.onFailure { error ->
            _uiState.update { it.copy(errorMessage = UserFacingErrors.message(error, "unable_to_open_folder")) }
            afterMutation()
        }
        return true
    }

    /** The paths with their names, without entries already in [destination]: those stay, so they are no clash either. */
    private fun arriving(paths: List<String>, destination: String): List<Pair<String, String>> =
        paths.map { it to it.substringAfterLast('/').substringAfterLast('\\') }
            .filter { (path, name) -> path.replace('\\', '/').trimEnd('/') != PathUtils.join(destination, name).replace('\\', '/') }

    private suspend fun copyIntoFolder(paths: List<String>, destination: String) {
        val copying = arriving(paths, destination)
        if (copying.isEmpty()) return refresh()
        val clashes = withContext(Dispatchers.IO) { NameConflicts.clashes(destination, copying.map { it.second }.distinct()) }
        val choices = if (clashes.isEmpty()) emptyMap() else conflicts.choose(clashes) ?: return
        cancellableCatching("ExplorerMutationActions copyIntoFolder") { copyLocal(copying.map { it.first }, destination, choices) }
            .onSuccess { copies ->
                if (copies.isNotEmpty()) _uiState.update { it.copy(statusMessage = AppI18n.t("pasted_files", copies.size)) }
            }
            .onFailure { error -> _uiState.update { it.copy(errorMessage = UserFacingErrors.message(error, "paste_failed")) } }
        afterMutation()
    }

    /** The snackbar Undo: moved entries go back to their folder, renamed ones get their old name. */
    fun undo(undo: ExplorerUndo) {
        _uiState.update { if (it.undo == undo) it.copy(undo = null) else it }
        viewModelScope.launch {
            val outcome = withContext(Dispatchers.IO) {
                cancellableCatching("ExplorerMutationActions undo") {
                    if (target is BrowseTarget.Remote) browser.ensureBrowseAccess()
                    when (undo) {
                        is ExplorerUndo.Move -> undoMove(undo.moved)
                        is ExplorerUndo.Trash -> undo.undo.putBack()
                        is ExplorerUndo.RemoteTrash -> if (target is BrowseTarget.Remote) eachOnItsOwn(undo.tokens) { remoteCalls.restore(target, it) }
                        is ExplorerUndo.Rename -> BulkRename.undo(undo.back, ::renameOnTarget)
                    }
                }
            }
            outcome.onFailure { error ->
                _uiState.update { it.copy(errorMessage = UserFacingErrors.message(error, "unable_to_open_folder")) }
            }
            afterMutation()
        }
    }

    private suspend fun undoMove(moved: List<Pair<String, String>>) = eachOnItsOwn(moved.asReversed()) { (now, before) ->
        if (target is BrowseTarget.Remote) remoteCalls.move(target, now, parentOf(before), null)
        else moveLocalEntryInto(now, parentOf(before), before.substringAfterLast('/').substringAfterLast('\\'))
    }

    /** One that cannot go back does not keep the others away; the first reason is thrown at the end. */
    private suspend fun <T> eachOnItsOwn(items: List<T>, putBack: suspend (T) -> Unit) {
        val failures = items.mapNotNull { cancellableCatching("ExplorerMutationActions undo one") { putBack(it) }.exceptionOrNull() }
        failures.firstOrNull()?.let { throw it }
    }

    fun createFolder(name: String) {
        val parent = _uiState.value.currentPath.ifBlank { browseRoot }
        if (target is BrowseTarget.Remote) {
            if (!isValidEntryName(name, parent)) return refuseName()
            return runRemote(target, "createFolderRemote") { remoteCalls.createFolder(target, PathUtils.join(parent, name.trim())) }
        }
        if (target !is BrowseTarget.Local) return
        viewModelScope.launch {
            val created = withContext(Dispatchers.IO) {
                cancellableCatching("ExplorerMutationActions createFolder") { createLocalFolder(parent, name) }
            }
            created.onSuccess { afterMutation() }
                .onFailure { error ->
                    _uiState.update { it.copy(errorMessage = UserFacingErrors.message(error, "unable_to_open_folder")) }
                }
        }
    }

    private fun parentOf(path: String): String {
        val trimmed = path.trimEnd('/', '\\')
        val slash = maxOf(trimmed.lastIndexOf('/'), trimmed.lastIndexOf('\\'))
        return if (slash > 0) trimmed.substring(0, slash) else trimmed
    }

    private fun deleteRemoteItems(remote: BrowseTarget.Remote, items: List<RemoteFileItem>) {
        viewModelScope.launch {
            var done = 0
            val tokens = mutableListOf<String?>()
            val outcome = withContext(Dispatchers.IO) {
                cancellableCatching("ExplorerMutationActions deleteRemoteItems") {
                    browser.ensureBrowseAccess()
                    items.forEach {
                        tokens += remoteCalls.delete(remote, it.absolutePath, false)
                        done++
                    }
                }
            }
            outcome.onSuccess { finishRemoteDelete(items, tokens.filterNotNull()) }.onFailure { error ->
                if (error is RemoteTrashUnavailableException) {
                    val left = items.drop(done)
                    _uiState.update {
                        it.afterDeleting(items.take(done).map { gone -> gone.absolutePath }).copy(
                            permanentDeleteOffer = PermanentDeleteOffer(left.map { item -> item.absolutePath }, left.map { item -> item.name }, error.message.orEmpty())
                        )
                    }
                } else {
                    // Some of a multi-selection may already be gone, so show what the device really has.
                    _uiState.update { it.copy(errorMessage = UserFacingErrors.message(error, "trash_failed")) }
                }
                refresh()
            }
        }
    }

    /** [undoTokens] has one for each item only when all of them can come back. */
    private fun finishRemoteDelete(items: List<RemoteFileItem>, undoTokens: List<String>) {
        _uiState.update {
            it.afterDeleting(items.map { gone -> gone.absolutePath }).copy(
                isSelectionMode = false,
                selectedFileIds = emptySet(),
                canDownloadSelection = false,
                undo = ExplorerUndo.RemoteTrash(undoTokens).takeIf { undoTokens.size == items.size },
                statusMessage = AppI18n.t("remote_deleted")
            )
        }
        refresh()
    }

    fun deleteItem(item: RemoteFileItem) = deleteItems(ticked(item))

    /** From the selection bar: every ticked item. */
    fun deleteSelected() {
        val items = selectedItems()
        if (items.isNotEmpty()) deleteItems(items)
    }

    private fun deleteItems(requested: List<RemoteFileItem>) {
        val items = changeable(requested)
        if (items.isEmpty()) return
        (target as? BrowseTarget.Remote)?.let { return deleteRemoteItems(it, items) }
        if (target !is BrowseTarget.Local) return
        viewModelScope.launch {
            val outcome = withContext(Dispatchers.IO) {
                cancellableCatching("ExplorerMutationActions deleteItems") {
                    val paths = items.map { it.absolutePath }
                    val undoAfter = trashUndo(paths)
                    val finished = trashLocal(paths)
                    finished to if (finished) undoAfter() else null
                }
            }
            outcome.onSuccess { (finished, undo) ->
                TransferClipboard.dropPaths(items.map { it.absolutePath }.toSet())
                _uiState.update {
                    it.copy(
                        isSelectionMode = false,
                        selectedFileIds = emptySet(),
                        canDownloadSelection = false,
                        statusMessage = if (finished) AppI18n.t("moved_to_trash") else null,
                        undo = undo?.let(ExplorerUndo::Trash),
                        clipboardLabel = TransferClipboard.label(),
                        canPaste = TransferClipboard.hasContent()
                    )
                }
                if (finished) {
                    _uiState.update { it.afterDeleting(items.map { gone -> gone.absolutePath }) }
                    afterMutation()
                }
            }.onFailure { error ->
                val reason = UserFacingErrors.message(error, "trash_failed")
                _uiState.update { it.copy(permanentDeleteOffer = PermanentDeleteOffer(items.map { item -> item.absolutePath }, items.map { item -> item.name }, reason)) }
            }
        }
    }

    fun dismissPermanentDeleteOffer() = _uiState.update { it.copy(permanentDeleteOffer = null) }

    /** After the user agreed in the question the trash failure raised. */
    fun deletePermanently() {
        val offer = _uiState.value.permanentDeleteOffer ?: return
        val remote = target as? BrowseTarget.Remote
        _uiState.update { it.copy(permanentDeleteOffer = null) }
        viewModelScope.launch {
            val outcome = withContext(Dispatchers.IO) {
                cancellableCatching("ExplorerMutationActions deletePermanently") {
                    if (remote != null) offer.paths.forEach { remoteCalls.delete(remote, it, true) } else permanentDelete(offer.paths)
                }
            }
            outcome.onSuccess {
                TransferClipboard.dropPaths(offer.paths.toSet())
                _uiState.update {
                    it.afterDeleting(offer.paths).copy(
                        isSelectionMode = false,
                        selectedFileIds = emptySet(),
                        canDownloadSelection = false,
                        statusMessage = AppI18n.t("deleted_permanently"),
                        clipboardLabel = TransferClipboard.label(),
                        canPaste = TransferClipboard.hasContent()
                    )
                }
                afterMutation()
            }.onFailure { error ->
                _uiState.update { it.copy(errorMessage = UserFacingErrors.message(error, "delete_failed")) }
                refresh()
            }
        }
    }

    /** Local paths move into a folder of this device, or with [copy] are copied. */
    fun importDropped(paths: List<String>, destinationDirectory: String? = null, copy: Boolean = false) {
        if (paths.isEmpty()) return
        val destination = destinationDirectory?.takeIf { it.isNotBlank() }
            ?: _uiState.value.currentPath.ifBlank { browseRoot }
        viewModelScope.launch {
            val dropped = withContext(Dispatchers.IO) { DroppedFiles(target, sendToDevices).bringIn(paths, destination) }
            dropped.failure?.let { error ->
                _uiState.update { it.copy(errorMessage = UserFacingErrors.message(error, "unable_to_open_folder")) }
            }
            when {
                dropped.localPaths.isEmpty() -> refresh()
                copy -> copyIntoFolder(dropped.localPaths, destination)
                else -> moveIntoFolder(dropped.localPaths, destination)
            }
        }
    }
}
