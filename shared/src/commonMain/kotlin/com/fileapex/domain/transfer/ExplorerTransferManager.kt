package com.fileapex.domain.transfer

import com.fileapex.data.clipboard.TransferClipboard
import com.fileapex.data.files.NameConflictChoice
import com.fileapex.data.files.NameConflicts
import com.fileapex.data.identity.LocalIdentity
import com.fileapex.di.FileApexServices
import com.fileapex.domain.model.RemoteFileItem
import com.fileapex.i18n.AppI18n
import com.fileapex.util.NetworkUtils
import com.fileapex.presentation.BrowseTarget

/**
 * Explorer-facing transfer actions. All work goes through [TransferManager] (M7).
 */
class ExplorerTransferManager(
    private val target: BrowseTarget,
    private val transferManager: TransferManager,
    private val identityProvider: () -> LocalIdentity
) {
    /** [cut] applies to this device's files only: another device's files are copied. */
    fun copySelected(items: List<RemoteFileItem>, cut: Boolean = false): String {
        require(items.isNotEmpty()) { AppI18n.t("select_at_least_one_file_to_copy") }
        when (target) {
            is BrowseTarget.Local -> {
                val host = NetworkUtils.preferredLanIpv4()
                transferManager.copyLocalFiles(identityProvider(), items, host, cut)
                if (cut) return AppI18n.plural("cut_items_paste_hint", items.size)
            }
            is BrowseTarget.Remote -> {
                transferManager.copyRemoteFiles(
                    sourceDeviceId = target.deviceId,
                    sourceDeviceName = target.displayName,
                    host = target.host,
                    port = target.port,
                    items = items,
                    cut = cut
                )
                if (cut) return AppI18n.plural("cut_items_paste_hint", items.size)
            }
            is BrowseTarget.Demo -> {
                // In-memory demo simulation
            }
        }
        return if (items.size == 1) {
            AppI18n.t("copied_file_paste_hint", items.first().name)
        } else {
            AppI18n.t("copied_files_paste_hint", items.size.toString())
        }
    }

    /** Clipboard names already taken in [currentPath]; only a local folder asks (remote paste keeps the device's own rules). */
    fun pasteClashes(currentPath: String): List<String> =
        if (target is BrowseTarget.Local) NameConflicts.clashes(currentPath, TransferClipboard.peekAll().map { it.fileName }.distinct()) else emptyList()

    suspend fun pasteInto(currentPath: String, choices: Map<String, NameConflictChoice> = emptyMap()): List<String> {
        return when (target) {
            is BrowseTarget.Local -> transferManager.pasteIntoLocal(currentPath, choices)
            is BrowseTarget.Remote -> transferManager.pasteIntoRemote(
                host = target.host,
                port = target.port,
                targetDirectory = currentPath
            )
            is BrowseTarget.Demo -> emptyList()
        }
    }

    suspend fun downloadRemote(
        items: List<RemoteFileItem>,
        onProgress: ((Long, Long) -> Unit)? = null
    ): List<String> {
        if (target is BrowseTarget.Demo) {
            kotlinx.coroutines.coroutineScope {
                items.forEach { item ->
                    com.fileapex.domain.demo.DemoModeState.simulateTransfer(item, this)
                }
            }
            return items.map { it.name }
        }
        val remote = target as? BrowseTarget.Remote
            ?: error(AppI18n.t("download_remote_only"))
        require(items.isNotEmpty()) { AppI18n.t("select_at_least_one_file_to_download") }
        return transferManager.downloadRemoteToDownloads(remote.host, remote.port, items, onProgress)
    }

    suspend fun buildMultiCopyOptions(): List<MultiCopyDeviceOption> {
        val sourceDeviceId = when (val browseTarget = target) {
            is BrowseTarget.Local -> identityProvider().deviceId
            is BrowseTarget.Remote -> browseTarget.deviceId
            is BrowseTarget.Demo -> browseTarget.deviceId
        }
        return transferManager.buildInAppDeviceOptions(sourceDeviceId)
    }

    suspend fun sourcesFrom(items: List<RemoteFileItem>): List<MultiCopySource> {
        val result = mutableListOf<MultiCopySource>()
        for (item in items) {
            when (target) {
                is BrowseTarget.Local -> {
                    if (item.isDirectory) {
                        result.addAll(LocalTransferTree.expandAbsolutePaths(listOf(item.absolutePath)))
                    } else {
                        result.add(
                            MultiCopySource.Local(
                                fileName = item.name,
                                sizeBytes = item.sizeBytes,
                                absolutePath = item.absolutePath,
                                isDirectory = false,
                                relativeDestPath = item.name
                            )
                        )
                    }
                }
                is BrowseTarget.Remote -> {
                    if (item.isDirectory) {
                        result.addAll(
                            FileApexServices.transferService.listRemoteRecursively(
                                host = target.host,
                                port = target.port,
                                baseRemotePath = item.absolutePath,
                                relativePrefix = item.name
                            )
                        )
                    } else {
                        result.add(
                            MultiCopySource.Remote(
                                fileName = item.name,
                                sizeBytes = item.sizeBytes,
                                absolutePath = item.absolutePath,
                                host = target.host,
                                port = target.port,
                                isDirectory = false,
                                relativeDestPath = item.name,
                                modifiedEpochMs = item.lastModified
                            )
                        )
                    }
                }
                is BrowseTarget.Demo -> {
                    // Demo mode does not expand multi-copy network sources
                }
            }
        }
        return result
    }

    suspend fun sendToDevices(
        sources: List<MultiCopySource>,
        destinations: List<MultiCopyDeviceOption>
    ): TransferBatchResult = transferManager.sendToDevices(sources, destinations)

    suspend fun sendOrQueue(
        sources: List<MultiCopySource>,
        destinations: List<MultiCopyDeviceOption>
    ): QueueAwareSendResult =
        com.fileapex.di.FileApexServices.transferQueue.sendOrQueue(sources, destinations)

    fun clipboardLabel(): String? = TransferClipboard.label()

    fun clipboardHasContent(): Boolean = TransferClipboard.hasContent()
}
