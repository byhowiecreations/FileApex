package com.fileapex.presentation.explorer

import com.fileapex.di.FileApexServices
import com.fileapex.domain.transfer.FolderCompare
import com.fileapex.domain.transfer.FolderDifference
import com.fileapex.domain.transfer.FolderMatch
import com.fileapex.domain.transfer.LocalTransferTree
import com.fileapex.domain.transfer.MultiCopyDeviceOption
import com.fileapex.domain.transfer.MultiCopySource
import com.fileapex.domain.transfer.TransferBatchResult
import com.fileapex.i18n.AppI18n
import com.fileapex.i18n.UserFacingErrors
import com.fileapex.platform.fileDigest
import com.fileapex.presentation.BrowseTarget
import com.fileapex.util.cancellableCatching
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.IO
import kotlinx.coroutines.Job
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** One of the two folders in split view. */
data class FolderSide(val target: BrowseTarget, val path: String) {
    val folderName: String get() = path.trimEnd('/', '\\').substringAfterLast('/').substringAfterLast('\\').ifEmpty { path }
}

sealed interface FolderCompareWork {
    data object Listing : FolderCompareWork
    data class Checking(val done: Int, val total: Int) : FolderCompareWork
    data object Copying : FolderCompareWork
}

data class FolderCompareState(
    val rows: List<FolderDifference> = emptyList(),
    val work: FolderCompareWork? = FolderCompareWork.Listing,
    /** What went wrong, or the outcome of a copy. */
    val message: String? = null,
    val listed: Boolean = false
)

/** What reads and copies files, so a test can stand in for two devices. */
internal class FolderCompareCalls(
    val walk: suspend (FolderSide) -> List<MultiCopySource> = ::walkSide,
    val digest: suspend (MultiCopySource) -> String? = ::digestOf,
    val send: suspend (List<MultiCopySource>, MultiCopyDeviceOption) -> TransferBatchResult = { sources, device ->
        FileApexServices.transferManager.sendToDevices(sources, listOf(device))
    }
)

/** Compares the two folders of split view and copies what is missing. It never deletes or replaces, and only runs when asked. */
internal class FolderCompareSession(
    val first: FolderSide,
    val second: FolderSide,
    private val scope: CoroutineScope,
    private val calls: FolderCompareCalls = FolderCompareCalls()
) {
    private val _state = MutableStateFlow(FolderCompareState())
    val state: StateFlow<FolderCompareState> = _state.asStateFlow()
    private var job: Job? = null

    fun refresh() = run(FolderCompareWork.Listing) { list() }

    /** Reads every file of equal size on both sides, which can take long; nothing is changed. */
    fun checkContents() {
        val rows = _state.value.rows
        val total = rows.count { it.match == FolderMatch.SameSize }
        if (total == 0) return
        run(FolderCompareWork.Checking(0, total)) {
            val checked = FolderCompare.verify(rows, calls.digest) { done ->
                _state.update { it.copy(work = FolderCompareWork.Checking(done, total)) }
            }
            _state.update { it.copy(rows = checked) }
        }
    }

    fun copyMissing(toSecond: Boolean, toFirst: Boolean) {
        val rows = _state.value.rows
        val batches = buildList {
            if (toSecond) add(FolderCompare.missingInSecond(rows) to second)
            if (toFirst) add(FolderCompare.missingInFirst(rows) to first)
        }.filter { it.first.isNotEmpty() }
        if (batches.isEmpty()) return
        run(FolderCompareWork.Copying) {
            val outcomes = batches.map { (sources, side) -> calls.send(sources, side.asDestination()).summaryMessage }
            list()
            _state.update { it.copy(message = outcomes.joinToString("\n")) }
        }
    }

    /** Closing the view stops listing and checking; a copy goes on like any other send. */
    fun close() {
        if (_state.value.work != FolderCompareWork.Copying) job?.cancel()
    }

    private suspend fun list() {
        val rows = coroutineScope {
            val a = async { calls.walk(first) }
            val b = async { calls.walk(second) }
            FolderCompare.compare(a.await(), b.await())
        }
        _state.update { it.copy(rows = rows, listed = true) }
    }

    private fun run(work: FolderCompareWork, block: suspend () -> Unit) {
        if (job?.isActive == true) return
        _state.update { it.copy(work = work, message = null) }
        job = scope.launch {
            val failure = withContext(Dispatchers.IO) { cancellableCatching("FolderCompareSession") { block() } }.exceptionOrNull()
            _state.update { it.copy(work = null, message = failure?.let { error -> UserFacingErrors.message(error, "unable_to_open_folder") } ?: it.message) }
        }
    }

    private fun FolderSide.asDestination() = MultiCopyDeviceOption(
        deviceId = target.deviceId,
        deviceName = target.displayName,
        isLocal = target !is BrowseTarget.Remote,
        host = (target as? BrowseTarget.Remote)?.host.orEmpty(),
        port = (target as? BrowseTarget.Remote)?.port ?: 0,
        destinationRoot = path
    )
}

private suspend fun walkSide(side: FolderSide): List<MultiCopySource> {
    val remote = side.target as? BrowseTarget.Remote
    val found = if (remote != null) {
        FileApexServices.transferService.listRemoteRecursively(remote.host, remote.port, side.path, side.folderName)
    } else {
        LocalTransferTree.expandAbsolutePaths(listOf(side.path))
    }
    return found.ifEmpty { error(AppI18n.t("unable_to_open_folder")) }
}

private suspend fun digestOf(source: MultiCopySource): String? = when (source) {
    is MultiCopySource.Local -> fileDigest(source.absolutePath, -1L)
    is MultiCopySource.Remote -> FileApexServices.client.downloads.remoteDigest(source.host, source.port, source.absolutePath)
}
