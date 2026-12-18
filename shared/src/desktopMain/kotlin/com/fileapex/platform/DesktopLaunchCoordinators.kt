package com.fileapex.platform

import com.fileapex.cloud.GoogleLinkCoordinator
import com.fileapex.cloud.drive.DriveRelayCoordinator
import com.fileapex.notice.NoticeCoordinator
import com.fileapex.update.AppUpdateCoordinator
import com.fileapex.util.cancellableCatching
import java.util.concurrent.atomic.AtomicBoolean

/**
 * The work an app launch starts once per process: update and notice checks, Google link, Drive relay, old handoff cleanup.
 * A window app runs it when its services are ready and a background service runs it at start, so a service that never opens
 * a window still checks for updates, and reopening the window does not start it again.
 */
class DesktopLaunchCoordinators(private val steps: List<() -> Unit>) {
    private val started = AtomicBoolean(false)

    fun runOnce() {
        if (!started.compareAndSet(false, true)) return
        steps.forEach { step -> cancellableCatching("DesktopLaunchCoordinators step") { step() }.onFailure { println("DesktopLaunchCoordinators: a step failed (${it::class.simpleName})") } }
    }

    companion object {
        val shared = DesktopLaunchCoordinators(
            listOf(
                AppUpdateCoordinator::onAppLaunch,
                NoticeCoordinator::onAppLaunch,
                GoogleLinkCoordinator::onAppLaunch,
                DriveRelayCoordinator::onAppLaunch,
                LegacyHandoffCleanup::run
            )
        )
    }
}
