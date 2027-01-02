package com.fileapex.platform

import com.fileapex.di.FileApexServices
import com.fileapex.friends.FriendsHub
import com.fileapex.friends.transfer.filesBeingSent
import com.fileapex.i18n.AppI18n
import com.fileapex.i18n.UserFacingErrors
import com.fileapex.presentation.TransferDropUri
import com.fileapex.presentation.explorer.downloadDroppedFile
import com.fileapex.util.cancellableCatching
import java.io.File
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.emitAll
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.launch
import kotlinx.coroutines.swing.Swing
import kotlinx.coroutines.withContext

/** Where a file was dropped. Files staged in the app window outlive the tray box; the box's own go when it closes. */
enum class DropShelfSurface { TrayBox, AppWindow }

data class DropShelfState(
    val entries: List<DesktopStagedEntry> = emptyList(),
    val selectedPaths: Set<String> = emptySet(),
    val targetIds: List<String> = emptyList(),
    val devices: List<DesktopTrayDeviceSnapshot> = emptyList(),
    val isSending: Boolean = false,
    val isPinned: Boolean = false
)

/**
 * The one Drop Files list of this computer. The tray box and the panel in the app window both show [state] and change
 * it only through here. [install] and [updateDevices] may come from any thread, every other call comes in on [scope]'s
 * thread (Swing in the app); the disk is read on [io].
 */
class DesktopDropShelfStore(
    private val scope: CoroutineScope,
    private val holding: DesktopDropHolding,
    val dragOutMoves: StateFlow<Boolean>,
    private val setDragOutMoves: (Boolean) -> Unit,
    private val deliver: suspend (deviceIds: List<String>, paths: List<String>) -> DropSendResult,
    private val download: suspend (payload: String, folder: File) -> String,
    /** The files queued sends still read, or null when that cannot be told. */
    private val filesInUse: Flow<Set<String>?>,
    private val io: CoroutineDispatcher = Dispatchers.IO,
    private val now: () -> Long = System::currentTimeMillis
) {
    private val staging = DesktopDropBoxStagingState(now)
    private val shown = MutableStateFlow(DropShelfState())
    val state: StateFlow<DropShelfState> = shown.asStateFlow()
    val holdingRoot: File get() = holding.root

    private var devices: List<DesktopTrayDeviceSnapshot> = emptyList()
    private var keptByApp = false
    private var expiryJob: Job? = null
    private var locateJob: Job? = null
    private var sendJob: Job? = null
    @Volatile
    private var notify: (TrayActionMessage) -> Unit = {}
    @Volatile
    private var keepAwake: suspend (suspend () -> Unit) -> Unit = { it() }

    /** Holding copies no item needs any more; each goes once no send reads it. */
    private val released = LinkedHashSet<String>()
    /** Files handed to a send that may not have queued them yet. */
    private var handedOver: Set<String> = emptySet()

    private val holdingReady = scope.launch {
        cancellableCatching("DesktopDropShelfStore open holding") { withContext(io) { holding.open() } }.onSuccess(released::addAll)
    }

    init {
        scope.launch {
            holdingReady.join()
            cancellableCatching("DesktopDropShelfStore watch sends") { filesInUse.collect { deleteReleased() } }
        }
    }

    /** [onMessage] shows a result (Mac toast, tray balloon); [aroundSend] keeps the Mac awake while sending. */
    fun install(onMessage: (TrayActionMessage) -> Unit, aroundSend: suspend (suspend () -> Unit) -> Unit = { it() }) {
        notify = onMessage
        keepAwake = aroundSend
    }

    fun showMessage(message: TrayActionMessage) = notify(message)

    fun updateDevices(latest: List<DesktopTrayDeviceSnapshot>) {
        scope.launch {
            devices = latest
            val known = latest.mapTo(HashSet()) { it.id }
            staging.setTargets(staging.targetDeviceIds.filter { it in known })
            publish()
        }
    }

    /** The tray box opens, empty unless the app window staged files. No [deviceIds]: the last choice. */
    fun openTrayBox(deviceIds: List<String>, byDrag: Boolean) {
        staging.beginBoxSession(byDrag)
        if (staging.stagedEntries.isEmpty() || deviceIds.isNotEmpty() || staging.targetDeviceIds.isEmpty()) {
            staging.setTargets(staging.targetsForOpen(deviceIds, devices))
        }
        if (!byDrag) staging.rememberTargets()
        publish()
    }

    /** The box was already open and is asked for again, so the end of a drag no longer closes it. */
    fun keepTrayBoxOpen() {
        staging.openedByDrag = false
    }

    /** The drag that may have opened the tray box ended; true when the box should close again. */
    fun fileDragEnded(pointerInside: Boolean, closeSetting: Boolean): Boolean {
        val closes = staging.closesWhenDragEnds(pointerInside, closeSetting)
        staging.openedByDrag = false
        return closes
    }

    fun trayBoxClosed() {
        staging.openedByDrag = false
        if (!keptByApp) clear()
    }

    fun appPanelOpened() {
        keptByApp = staging.stagedEntries.isNotEmpty()
        if (staging.targetDeviceIds.isEmpty()) staging.setTargets(staging.targetsForSummon(devices))
        publish()
        refresh()
    }

    /** Stages dropped paths. A file dragged from another device's pane is fetched into the holding folder first. */
    fun stage(payloads: List<String>, surface: DropShelfSurface) {
        scope.launch {
            val (remote, local) = payloads.partition { TransferDropUri.parse(it)?.isLocal == false }
            add(local.map { TransferDropUri.parse(it)?.path ?: it }, surface)
            for (payload in remote) fetch(payload)?.let { add(listOf(it), surface) }
        }
    }

    private suspend fun add(paths: List<String>, surface: DropShelfSurface) {
        if (paths.isEmpty()) return
        staging.append(withContext(io) { DesktopDropBoxStagingState.inspect(paths, now()) })
        if (surface == DropShelfSurface.AppWindow) keptByApp = true
        publish()
    }

    private suspend fun fetch(payload: String): String? {
        holdingReady.join()
        return cancellableCatching("DesktopDropShelfStore fetch") {
            withContext(io) {
                val folder = holding.newDropFolder()
                var arrived = false
                try {
                    download(payload, folder).also { arrived = true }
                } finally {
                    if (!arrived) holding.release(folder.path)
                }
            }
        }.onFailure { notify(TrayActionMessage(UserFacingErrors.message(it, "download_failed"), true)) }.getOrNull()
    }

    fun select(path: String, toggle: Boolean, range: Boolean) {
        staging.select(path, toggle, range)
        publish()
    }

    fun setTargets(ids: List<String>) {
        staging.setTargets(ids)
        publish()
    }

    fun toggleTarget(id: String) {
        staging.toggleTarget(id)
        publish()
    }

    fun togglePin() {
        staging.isPinned = !staging.isPinned
        publish()
    }

    fun unpin() {
        staging.isPinned = false
        publish()
    }

    fun changeDragOutMoves(moves: Boolean) = setDragOutMoves(moves)

    fun dragOutPaths(path: String): List<String> = staging.dragOutPaths(path)

    fun remove(path: String) = take(staging.stagedEntries.filter { it.path == path })

    fun clear() {
        releaseCopies(staging.stagedPaths)
        staging.clear()
        publish()
    }

    /** Stops this list's own running send and keeps its files, or else empties the list; true when the surface should close. */
    fun cancel(): Boolean {
        if (staging.isSending) {
            sendJob?.cancel()
            return false
        }
        clear()
        return !staging.isPinned
    }

    /**
     * [onSent] runs when everything left the list and it is not pinned, so the surface that sent can close. After a
     * failure the files stay, with only the devices that did not get them still chosen.
     */
    fun send(onChooseDevices: () -> Unit, onSent: () -> Unit) {
        val ids = staging.targetDeviceIds
        if (staging.isSending || staging.stagedEntries.isEmpty()) return
        if (ids.isEmpty()) return onChooseDevices()
        staging.rememberTargets()
        staging.isSending = true
        publish()
        val job = scope.launch(start = CoroutineStart.LAZY) {
            var sending = emptyList<DesktopStagedEntry>()
            var result: DropSendResult? = null
            var notFound: String? = null
            try {
                locateJob?.join()
                val lost = followFiles() + dropMissing()
                if (lost.isNotEmpty()) notFound = AppI18n.t("picked_files_unavailable", lost.joinToString(", "))
                sending = staging.stagedEntries
                handedOver = handedOver + sending.map { it.path }
                if (sending.isNotEmpty()) keepAwake { result = deliver(ids, sending.map { it.path }) }
            } finally {
                handedOver = handedOver - sending.mapTo(HashSet()) { it.path }
                if (sendJob === coroutineContext[Job]) {
                    staging.isSending = false
                    publish()
                }
                scope.launch { deleteReleased() }
            }
            val outcome = result ?: return@launch notFound?.let { notify(TrayActionMessage(it, true)) } ?: Unit
            notify(outcome.message.copy(text = listOfNotNull(outcome.message.text, notFound).joinToString(" ")))
            if (outcome.unsentIds.isNotEmpty()) return@launch setTargets(outcome.unsentIds)
            take(sending)
            if (staging.stagedEntries.isEmpty() && !staging.isPinned) onSent()
        }
        sendJob = job
        job.start()
    }

    /**
     * A file dragged out in Move mode is gone from its place once the file manager moved it; it leaves the list then.
     * A lookup started during the drag may already have followed it to where it was moved, so it is matched by
     * identity as well as by path.
     */
    fun afterDragOut(paths: List<String>) {
        val dragged = staging.stagedEntries.filter { it.path in paths }
        scope.launch {
            locateJob?.join()
            val gone = withContext(io) { DesktopDropBoxStagingState.missing(dragged.map { it.path }) }.toSet()
            val goneKeys = dragged.filter { it.path in gone }.mapNotNullTo(HashSet()) { it.identity?.key }
            take(staging.stagedEntries.filter { entry -> entry.path in gone || entry.identity?.key?.let(goneKeys::contains) == true })
        }
    }

    /** Drops expired items and follows renamed or moved files; the pointer coming in runs it before any drag out. */
    fun refresh() {
        dropExpiredItems()
        if (locateJob?.isActive == true || staging.stagedEntries.none { it.identity != null }) return
        locateJob = scope.launch { followFiles() }
    }

    /** Returns the names of files that are gone. */
    private suspend fun followFiles(): List<String> {
        val entries = staging.stagedEntries
        val found = withContext(io) { DesktopDropBoxStagingState.locate(entries) }
        val gone = staging.applyWhereabouts(found)
        releaseCopies(gone.map { it.path })
        publish()
        return gone.map { it.name }
    }

    /** Items whose place on disk could not be remembered are not followed; the ones that are gone leave the list here. */
    private suspend fun dropMissing(): List<String> {
        val entries = staging.stagedEntries
        val missing = withContext(io) { DesktopDropBoxStagingState.missing(entries.map { it.path }) }.toSet()
        val gone = entries.filter { it.path in missing }
        take(gone)
        return gone.map { it.name }
    }

    /** Items that left the list: their holding copies go. Files anywhere else are never touched. */
    private fun take(entries: List<DesktopStagedEntry>) {
        if (entries.isEmpty()) return
        val paths = entries.map { it.path }
        releaseCopies(paths)
        staging.removePaths(paths)
        publish()
    }

    fun releaseCopies(paths: List<String>) {
        val copies = paths.filter(holding::owns)
        if (copies.isEmpty()) return
        released += copies
        scope.launch { deleteReleased() }
    }

    /** The candidates are taken before the queue is read, so a send that queues its files meanwhile keeps them. */
    private suspend fun deleteReleased() {
        val candidates = released - handedOver
        if (candidates.isEmpty()) return
        val inUse = cancellableCatching("DesktopDropShelfStore read sends") { filesInUse.first() }.getOrNull() ?: return
        val unused = candidates.filter { copy -> inUse.none { File(it).startsWith(File(copy)) } }
        released -= unused.toSet()
        withContext(io) {
            unused.forEach { path -> cancellableCatching("DesktopDropShelfStore release holding copy") { holding.release(path) } }
        }
    }

    private fun publish() {
        if (staging.stagedEntries.isEmpty()) keptByApp = false
        shown.value = DropShelfState(
            entries = staging.stagedEntries,
            selectedPaths = staging.selectedPaths,
            targetIds = staging.targetDeviceIds,
            devices = devices,
            isSending = staging.isSending,
            isPinned = staging.isPinned
        )
        scheduleExpiry()
    }

    /** Wakes when the oldest item's hour is up. A sleeping computer pauses this wait, so [refresh] drops expired items too. */
    private fun scheduleExpiry() {
        expiryJob?.cancel()
        val due = staging.nextExpiryMs() ?: return
        expiryJob = scope.launch {
            delay((due - now()).coerceAtLeast(0L))
            dropExpiredItems()
        }
    }

    private fun dropExpiredItems() {
        val expired = staging.dropExpired(now())
        if (expired.isEmpty()) return
        releaseCopies(expired.map { it.path })
        publish()
    }

    companion object {
        val app: DesktopDropShelfStore by lazy {
            val settings = FileApexServices.settings.dropFiles
            DesktopDropShelfStore(
                scope = CoroutineScope(SupervisorJob() + Dispatchers.Swing),
                holding = DesktopDropHolding.app,
                dragOutMoves = settings.dragOutMoves,
                setDragOutMoves = settings::setDragOutMoves,
                deliver = { ids, paths -> withContext(Dispatchers.Default) { sendTrayDropFiles(ids, paths) } },
                download = { payload, folder -> downloadDroppedFile(payload, folder.path) },
                filesInUse = flow {
                    FileApexServices.awaitDatabase()
                    emitAll(combine(FileApexServices.transferQueue.filesInUse, FriendsHub.transfers) { queued, toFriends -> queued?.plus(filesBeingSent(toFriends)) }.distinctUntilChanged())
                }
            )
        }
    }
}
