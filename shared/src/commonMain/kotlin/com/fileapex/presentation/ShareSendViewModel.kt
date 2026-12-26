package com.fileapex.presentation

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.fileapex.di.FileApexServices
import com.fileapex.i18n.AppI18n
import com.fileapex.i18n.UserFacingErrors
import com.fileapex.domain.share.IncomingShareFile
import com.fileapex.domain.share.IncomingSharePayload
import com.fileapex.domain.share.hasResolvedPaths
import com.fileapex.domain.share.BulletinSharePost
import com.fileapex.domain.share.isReady
import com.fileapex.domain.share.isText
import com.fileapex.data.settings.ShareTargetOrder
import com.fileapex.domain.clipboard.ClipboardShareCoordinator
import com.fileapex.domain.transfer.MultiCopyDeviceOption
import com.fileapex.domain.transfer.MultiCopySource
import com.fileapex.domain.transfer.verifiedFromDisk
import com.fileapex.domain.transfer.ShareStagingCleanup
import com.fileapex.platform.recordDirectShareTargetUsed
import com.fileapex.util.cancellableCatching
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

data class ShareSendUiState(
    val fileNames: List<String> = emptyList(),
    val isPreparing: Boolean = true,
    val options: List<MultiCopyDeviceOption> = emptyList(),
    val selectedDeviceIds: Set<String> = emptySet(),
    val bulletinSelected: Boolean = false,
    val onlineDeviceIds: Set<String> = emptySet(),
    val isSending: Boolean = false,
    val statusMessage: String? = null,
    val errorMessage: String? = null,
    val sendCompleted: Boolean = false,
    val isDirectSend: Boolean = false,
    val filesReady: Boolean = false
)

/**
 * Android system Share sheet → device picker or one-tap Direct Share shortcut send.
 * All outbound work goes through [com.fileapex.domain.transfer.TransferManager].
 */
class ShareSendViewModel(
    payload: IncomingSharePayload,
    private val directTargetDeviceId: String? = null
) : ViewModel() {
    private val transferManager = FileApexServices.transferManager
    private var payload: IncomingSharePayload = payload
    private var directSendStarted = false
    private val bulletinPost = BulletinSharePost()

    private val _uiState = MutableStateFlow(
        ShareSendUiState(
            fileNames = payload.files.map { it.fileName },
            isPreparing = true,
            isDirectSend = !directTargetDeviceId.isNullOrBlank(),
            filesReady = payload.isReady
        )
    )
    val uiState: StateFlow<ShareSendUiState> = _uiState.asStateFlow()

    init {
        val targetId = directTargetDeviceId?.trim().orEmpty()
        if (targetId.isEmpty()) {
            prepareDestinations()
        } else if (payload.isReady) {
            directSendStarted = true
            sendDirectToDevice(targetId)
        }
    }

    /** Staging finishes after the sheet is already on screen. Paths arrive here. */
    fun updatePayload(next: IncomingSharePayload) {
        payload = next
        val ready = next.isReady
        _uiState.update { it.copy(fileNames = next.files.map { file -> file.fileName }, filesReady = ready) }
        val targetId = directTargetDeviceId?.trim().orEmpty()
        if (ready && targetId.isNotEmpty() && !directSendStarted) {
            directSendStarted = true
            sendDirectToDevice(targetId)
        }
    }

    fun onStagingFailed(message: String) {
        _uiState.update {
            it.copy(
                isPreparing = false,
                isSending = false,
                filesReady = false,
                errorMessage = message
            )
        }
    }

    fun toggleDevice(deviceId: String) {
        _uiState.update { state ->
            val next = if (deviceId in state.selectedDeviceIds) {
                state.selectedDeviceIds - deviceId
            } else {
                state.selectedDeviceIds + deviceId
            }
            state.copy(selectedDeviceIds = next)
        }
    }

    fun toggleBulletin() {
        _uiState.update { it.copy(bulletinSelected = !it.bulletinSelected) }
    }

    fun send() {
        val state = _uiState.value
        if (state.isSending) return
        val selected = state.options.filter { it.deviceId in state.selectedDeviceIds }
        if (selected.isEmpty() && !state.bulletinSelected) return
        _uiState.update { it.copy(isSending = true, errorMessage = null, statusMessage = AppI18n.t("sending")) }
        viewModelScope.launch {
            if (state.bulletinSelected && !postToBulletin(finishes = selected.isEmpty())) return@launch
            when {
                selected.isEmpty() -> Unit
                payload.isText -> sendText(selected)
                else -> runSend(selected)
            }
        }
    }

    private suspend fun postToBulletin(finishes: Boolean): Boolean =
        cancellableCatching("ShareSendViewModel postToBulletin") { bulletinPost.post(payload) }.fold(
            onSuccess = {
                recordDirectShareTargetUsed(ShareTargetOrder.BULLETIN_BOARD)
                _uiState.update {
                    it.copy(
                        bulletinSelected = false,
                        isSending = !finishes,
                        sendCompleted = finishes,
                        statusMessage = AppI18n.t("posted_to_bulletin")
                    )
                }
                true
            },
            onFailure = { error ->
                _uiState.update {
                    it.copy(isSending = false, statusMessage = null, errorMessage = UserFacingErrors.message(error, "could_not_post_bulletin"))
                }
                false
            }
        )

    private suspend fun sendText(selected: List<MultiCopyDeviceOption>) {
        var failure: String? = null
        val failedIds = mutableSetOf<String>()
        selected.forEach { option ->
            cancellableCatching("ShareSendViewModel sendText") {
                ClipboardShareCoordinator.sendPlaintextToDevice(option.deviceId, payload.text)
            }.onFailure { error ->
                failedIds += option.deviceId
                failure = UserFacingErrors.message(error, "send_failed")
            }
        }
        ShareSendUsageTracker.recordSuccessfulPeerSends(selected, failedIds)
        _uiState.update {
            it.copy(
                isSending = false,
                selectedDeviceIds = failedIds,
                sendCompleted = failedIds.isEmpty(),
                statusMessage = AppI18n.t("sent").takeIf { failedIds.isEmpty() },
                errorMessage = failure
            )
        }
    }

    fun cancelCleanup() {
        if (!_uiState.value.sendCompleted) {
            cleanupStaging()
        }
    }

    private fun prepareDestinations() {
        viewModelScope.launch {
            _uiState.update {
                it.copy(isPreparing = true, errorMessage = null, statusMessage = AppI18n.t("preparing"))
            }
            cancellableCatching("ShareSendViewModel prepareDestinations") {
                transferManager.awaitReady()
                val onlineIds = FileApexServices.presenceMonitor.onlineDeviceIds.value
                val options = transferManager.buildShareSheetDeviceOptions()
                onlineIds to options
            }.fold(
                onSuccess = { (onlineIds, options) ->
                    _uiState.update {
                        it.copy(
                            isPreparing = false,
                            options = options,
                            onlineDeviceIds = onlineIds,
                            statusMessage = listOfNotNull(
                                AppI18n.plural("file_count", payload.files.size, payload.files.size.toString()).takeUnless { payload.isText },
                                AppI18n.plural("n_paired_devices", options.size, options.size.toString())
                            ).joinToString(" · ")
                        )
                    }
                },
                onFailure = { error ->
                    _uiState.update {
                        it.copy(
                            isPreparing = false,
                            options = emptyList(),
                            errorMessage = UserFacingErrors.message(error, "could_not_load_devices")
                        )
                    }
                }
            )
        }
    }

    private fun sendDirectToDevice(deviceId: String) {
        viewModelScope.launch {
            _uiState.update {
                it.copy(
                    isPreparing = true,
                    isSending = true,
                    errorMessage = null,
                    statusMessage = AppI18n.t("sending")
                )
            }
            cancellableCatching("ShareSendViewModel sendDirectToDevice") {
                transferManager.awaitReady()
                transferManager.resolveRemoteDeviceOptionsForImmediateSend(listOf(deviceId))
            }.fold(
                onSuccess = { selected ->
                    if (payload.isText) {
                        sendText(selected)
                    } else {
                        runSend(
                            selected,
                            recordDirectShareOnSuccess = deviceId,
                            skipTransferPrepare = true
                        )
                    }
                },
                onFailure = { error ->
                    _uiState.update {
                        it.copy(
                            isPreparing = false,
                            isSending = false,
                            errorMessage = UserFacingErrors.message(error, "send_failed")
                        )
                    }
                }
            )
        }
    }

    private suspend fun runSend(
        selected: List<MultiCopyDeviceOption>,
        recordDirectShareOnSuccess: String? = null,
        skipTransferPrepare: Boolean = false
    ) {
        _uiState.update {
            it.copy(isSending = true, errorMessage = null, statusMessage = AppI18n.t("sending"))
        }
        cancellableCatching("ShareSendViewModel runSend") {
            check(payload.hasResolvedPaths) { AppI18n.t("preparing_shared_files") }
            transferManager.awaitReady()
            val sources = payload.files.map { it.toSource().verifiedFromDisk() }
            FileApexServices.transferQueue.sendOrQueue(sources, selected, skipTransferPrepare)
        }.fold(
            onSuccess = { outcome ->
                if (!outcome.hadQueue) {
                    cleanupStaging()
                }
                val batch = outcome.batch
                if (batch != null && !batch.allFailed) {
                    val succeededIds = batch.results.flatMap { it.succeededDeviceIds }.toSet()
                    val failedIds = selected.map { it.deviceId }.toSet() - succeededIds
                    if (recordDirectShareOnSuccess != null) {
                        recordDirectShareTargetUsed(recordDirectShareOnSuccess)
                    } else {
                        ShareSendUsageTracker.recordSuccessfulPeerSends(selected, failedIds)
                    }
                } else if (outcome.hadQueue || outcome.hadRelay) {
                    ShareSendUsageTracker.recordSuccessfulPeerSends(selected, emptySet())
                }
                val allFailed = batch?.allFailed == true && !outcome.hadQueue && !outcome.hadRelay
                val confirmOnly = outcome.needsCellularConfirm
                _uiState.update {
                    it.copy(
                        isPreparing = false,
                        isSending = false,
                        sendCompleted = !allFailed && !confirmOnly,
                        statusMessage = outcome.message,
                        errorMessage = outcome.message.takeIf { allFailed && !confirmOnly }
                    )
                }
            },
            onFailure = { error ->
                _uiState.update {
                    it.copy(
                        isPreparing = false,
                        isSending = false,
                        errorMessage = UserFacingErrors.message(error, "send_failed")
                    )
                }
            }
        )
    }

    private fun IncomingShareFile.toSource(): MultiCopySource.Local =
        MultiCopySource.Local(
            fileName = fileName,
            sizeBytes = sizeBytes,
            absolutePath = absolutePath
        )

    private fun cleanupStaging() {
        if (bulletinPost.holdsFiles) return
        ShareStagingCleanup.deleteSessionRootsForPaths(
            payload.files.map { it.absolutePath }
        )
    }
}

internal object ShareSendUsageTracker {
    fun recordSuccessfulPeerSends(
        selected: List<MultiCopyDeviceOption>,
        failedDeviceIds: Set<String>,
        recorder: (String) -> Unit = ::recordDirectShareTargetUsed
    ) {
        selected.asSequence()
            .filter { !it.isLocal && it.deviceId !in failedDeviceIds }
            .map { it.deviceId }
            .distinct()
            .forEach(recorder)
    }
}
