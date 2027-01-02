package com.fileapex.platform

import android.accessibilityservice.AccessibilityService
import android.content.Intent
import android.net.Uri
import android.os.Handler
import android.os.Looper
import android.provider.Settings
import android.view.accessibility.AccessibilityEvent
import android.view.accessibility.AccessibilityNodeInfo
import com.fileapex.data.settings.androidAppContextOrNull
import com.fileapex.di.FileApexServices
import com.fileapex.platform.log.Log
import com.fileapex.util.cancellableCatching
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import java.lang.ref.WeakReference

/**
 * Optional GitHub/F-Droid accessibility helper that walks through selected apps' Settings pages
 * and taps only "Clear cache" (never "Clear storage" or "Clear data"). Never active on Play builds.
 */
internal object AppCacheAccessibilityAutomator {
    private const val TAG = "AppCacheAuto"
    private const val PER_APP_TIMEOUT_MS = 6_000L
    private const val STEP_DELAY_MS = 450L

    private val handler = Handler(Looper.getMainLooper())
    private val ioScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private var serviceRef: WeakReference<AccessibilityService>? = null
    private var queue: List<AppCacheEntry> = emptyList()
    private var index = -1
    private var clearedCount = 0
    private val skippedEntries = ArrayList<AppCacheEntry>()
    private var clickedStorageForCurrent = false
    private var clickedClearForCurrent = false
    private var timeoutRunnable: Runnable? = null

    fun attachService(service: AccessibilityService) {
        serviceRef = WeakReference(service)
    }

    fun detachService(service: AccessibilityService) {
        if (serviceRef?.get() === service) {
            serviceRef = null
        }
        if (isRunning()) stop()
    }

    fun isRunning(): Boolean = AppCacheEvents.progress.value != null

    fun start(entries: List<AppCacheEntry>): Boolean {
        if (FileApexServices.isPlayStoreBuild) return false
        if (entries.isEmpty()) return false
        if (!ClipboardAccessibilityHealth.isBound()) return false
        if (serviceRef?.get() == null) return false

        handler.post {
            clearCallbacks()
            queue = entries.toList()
            index = -1
            clearedCount = 0
            skippedEntries.clear()
            AppCacheEvents.lastResult.value = null
            advance()
        }
        return true
    }

    fun stop() {
        handler.post {
            finish(returnToApp = false)
        }
    }

    fun onAccessibilityEvent(service: AccessibilityService, event: AccessibilityEvent) {
        if (FileApexServices.isPlayStoreBuild || !isRunning()) return
        val pkg = event.packageName?.toString()
        if (!AppCacheNodeMatcher.isSettingsPackage(pkg)) return
        if (clickedClearForCurrent) return

        val root = cancellableCatching("AppCacheAuto rootInActiveWindow") { service.rootInActiveWindow }.getOrNull() ?: return
        try {
            val clearNode = findMatchingNode(root, AppCacheNodeMatcher::isClearCacheLabel)
            if (clearNode != null) {
                clickedClearForCurrent = true
                if (clearNode.isEnabled) {
                    clickNodeOrParent(clearNode)
                }
                clearedCount++
                scheduleNextApp()
                return
            }
            if (!clickedStorageForCurrent) {
                val storageNode = findMatchingNode(root, AppCacheNodeMatcher::isStorageEntryLabel)
                if (storageNode != null) {
                    clickedStorageForCurrent = true
                    clickNodeOrParent(storageNode)
                }
            }
        } catch (t: Throwable) {
            Log.w(TAG, "Accessibility cache step failed", t)
        }
    }

    private fun advance() {
        clearCallbacks()
        index++
        if (index >= queue.size) {
            finish(returnToApp = true)
            return
        }
        val current = queue[index]
        clickedStorageForCurrent = false
        clickedClearForCurrent = false
        AppCacheEvents.progress.value = AppCacheAutoProgress(
            currentIndex = index + 1,
            total = queue.size,
            currentAppName = current.appName,
        )
        val context = androidAppContextOrNull()
        if (context == null) {
            finish(returnToApp = false)
            return
        }
        val intent = Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS).apply {
            data = Uri.fromParts("package", current.packageName, null)
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP)
        }
        val opened = cancellableCatching("AppCacheAuto openAppSettings") {
            context.startActivity(intent)
            true
        }.getOrDefault(false)
        if (!opened) {
            skippedEntries += current
            scheduleNextApp()
            return
        }
        val watchdog = Runnable {
            if (!clickedClearForCurrent) {
                skippedEntries += current
            }
            advance()
        }
        timeoutRunnable = watchdog
        handler.postDelayed(watchdog, PER_APP_TIMEOUT_MS)
    }

    private fun scheduleNextApp() {
        clearCallbacks()
        val next = Runnable { advance() }
        timeoutRunnable = next
        handler.postDelayed(next, STEP_DELAY_MS)
    }

    private fun finish(returnToApp: Boolean) {
        clearCallbacks()
        val requested = queue.size
        val cleared = clearedCount
        val skipped = skippedEntries.toList()
        val before = queue.toList()
        queue = emptyList()
        index = -1
        clearedCount = 0
        skippedEntries.clear()
        clickedStorageForCurrent = false
        clickedClearForCurrent = false
        AppCacheEvents.progress.value = null
        if (requested > 0) {
            ioScope.launch {
                val after = cancellableCatching("AppCacheAuto postScan") { queryAppCaches().entries }.getOrDefault(emptyList())
                val freed = computeFreedBytes(before, after, before.map { it.packageName }.toSet())
                AppCacheEvents.lastResult.value = AppCacheClearResult(
                    requestedCount = requested,
                    clearedCount = cleared,
                    freedBytes = freed,
                    skippedEntries = skipped,
                )
                StorageToolsEvents.changed.tryEmit(Unit)
            }
        } else {
            StorageToolsEvents.changed.tryEmit(Unit)
        }
        if (returnToApp) {
            val context = androidAppContextOrNull()
            val launch = context?.packageManager?.getLaunchIntentForPackage(context.packageName)
            if (launch != null) {
                launch.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP)
                cancellableCatching("AppCacheAuto returnToApp") { context.startActivity(launch) }
            }
        }
    }

    private fun clearCallbacks() {
        timeoutRunnable?.let { handler.removeCallbacks(it) }
        timeoutRunnable = null
    }

    private fun findMatchingNode(
        root: AccessibilityNodeInfo,
        matcher: (String?) -> Boolean,
    ): AccessibilityNodeInfo? {
        val stack = ArrayDeque<AccessibilityNodeInfo>()
        stack.addLast(root)
        var visited = 0
        while (stack.isNotEmpty() && visited < 250) {
            val node = stack.removeLast()
            visited++
            val label = node.text?.toString() ?: node.contentDescription?.toString()
            if (matcher(label)) return node
            for (i in 0 until node.childCount) {
                node.getChild(i)?.let { stack.addLast(it) }
            }
        }
        return null
    }

    private fun clickNodeOrParent(node: AccessibilityNodeInfo): Boolean {
        var current: AccessibilityNodeInfo? = node
        var depth = 0
        while (current != null && depth < 5) {
            if (current.isClickable && current.isEnabled) {
                return current.performAction(AccessibilityNodeInfo.ACTION_CLICK)
            }
            current = current.parent
            depth++
        }
        return node.performAction(AccessibilityNodeInfo.ACTION_CLICK)
    }
}
