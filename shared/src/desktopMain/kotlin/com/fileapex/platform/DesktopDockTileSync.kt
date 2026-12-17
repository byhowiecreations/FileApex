package com.fileapex.platform

import com.fileapex.di.FileApexServices
import com.fileapex.domain.transfer.TransferActivityGuard
import com.fileapex.notice.NoticeCoordinator
import com.fileapex.notice.NoticeIndicators
import com.fileapex.update.AppUpdateCoordinator
import java.awt.Window
import java.awt.event.WindowAdapter
import java.awt.event.WindowEvent
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.FlowPreview
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.filter
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.sample
import kotlinx.coroutines.flow.take
import kotlinx.coroutines.launch

/** Feeds the Mac Dock tile: transfer progress and one badge per pending category, only while the setting is on. */
internal object DesktopDockTileSync {
    private const val PROGRESS_SAMPLE_MS = 250L
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private val acknowledgement = DockFocusAcknowledgement()
    private val focusTick = MutableStateFlow(0)
    private val latestTokens = MutableStateFlow<Pair<String?, String?>>(null to null)
    private var started = false
    private val settings get() = FileApexServices.settings

    /** A negative progress hides the transfer indicator; a zero badge count clears the badge. */
    private fun push(state: DockTileState) {
        DesktopMacTrayBridge.native?.fileapex_tray_set_dock_state(state.style.nativeCode, state.progress?.toDouble() ?: -1.0, state.badgeCount)
    }

    fun start(window: Window) {
        if (started) return
        started = true
        window.addWindowFocusListener(object : WindowAdapter() {
            override fun windowGainedFocus(e: WindowEvent) {
                val (critical, update) = latestTokens.value
                acknowledgement.onFocus(critical, update)
                focusTick.value++
            }
        })
        scope.launch {
            settings.dockIcon.enabled.filter { it }.take(1).collect {
                DesktopMacTrayBridge.native?.fileapex_tray_request_dock_badge_permission()
            }
        }
        scope.launch {
            try {
                collectDockState(window)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                DesktopLifecycleLog.log("DesktopDockTileSync failed: ${e::class.simpleName} ${e.message}")
                throw e
            }
        }
    }

    @OptIn(ExperimentalCoroutinesApi::class, FlowPreview::class)
    private suspend fun collectDockState(window: Window) {
        val unread = FileApexServices.bulletinUnread.filterNotNull().flatMapLatest { it.unread }
        val criticalToken = NoticeCoordinator.notices.map { visible ->
            if (NoticeIndicators.showsAlert(visible)) {
                visible.firstOrNull { NoticeIndicators.showsAlert(listOf(it)) }?.notice?.id
            } else {
                null
            }
        }
        val updateToken = AppUpdateCoordinator.pendingUpdate.map { it?.remoteVersion?.takeIf(String::isNotBlank) }
        val transfer = TransferActivityGuard.statsFlow.map { it.isActive to it.progress }.sample(PROGRESS_SAMPLE_MS)
        val switches = combine(
            settings.notifications.fileTransferEnabled,
            settings.notifications.notesEnabled,
            settings.noticeSettings.enabled,
            settings.updateCheck.enabled
        ) { transferOn, notesOn, criticalOn, updatesOn -> listOf(transferOn, notesOn, criticalOn, updatesOn) }
        val pending = combine(unread, criticalToken, updateToken, focusTick) { count, critical, update, _ ->
            latestTokens.value = critical to update
            if (window.isFocused) acknowledgement.onFocus(critical, update)
            Triple(count, critical, update)
        }
        combine(settings.dockIcon.enabled, settings.dockIcon.style, switches, transfer, pending) { on, style, flags, active, items ->
            if (!on) {
                DockTileState.Empty
            } else {
                DockTileState.of(
                    DockTileInputs(
                        transferActive = active.first,
                        transferProgress = active.second,
                        transferEnabled = flags[0],
                        criticalToken = items.second,
                        criticalEnabled = flags[2],
                        updateToken = items.third,
                        updateEnabled = flags[3],
                        bulletinUnread = items.first,
                        bulletinEnabled = flags[1],
                        style = style
                    ),
                    acknowledgement
                )
            }
        }.distinctUntilChanged()
            .collect { push(it) }
    }
}
