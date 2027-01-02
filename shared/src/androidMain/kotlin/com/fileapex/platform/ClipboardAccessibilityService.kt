package com.fileapex.platform

import android.accessibilityservice.AccessibilityService
import android.accessibilityservice.AccessibilityServiceInfo
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.content.pm.ApplicationInfo
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.provider.Settings
import android.util.LruCache
import com.fileapex.platform.log.Log
import android.view.accessibility.AccessibilityEvent
import android.view.accessibility.AccessibilityNodeInfo
import android.view.accessibility.AccessibilityWindowInfo
import com.fileapex.di.FileApexServices
import com.fileapex.domain.clipboard.ClipboardAccessibilityEventFilter
import com.fileapex.domain.clipboard.ClipboardCopyMemory
import com.fileapex.domain.clipboard.ClipboardCopySignals
import com.fileapex.domain.clipboard.ClipboardImageCapturePolicy
import com.fileapex.domain.clipboard.ClipboardShareCoordinator
import com.fileapex.util.cancellableCatching
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicInteger

class ClipboardAccessibilityService : AccessibilityService() {
    private val copyMemory = ClipboardCopyMemory()
    private val pendingClipRetry = AtomicBoolean(false)
    private val gameAppCache = LruCache<String, Boolean>(128)
    @Volatile
    private var lastCaptureLaunchMs = 0L
    @Volatile
    private var lastPublishMs = 0L
    private val mainHandler = Handler(Looper.getMainLooper())
    private var clipListener: ClipboardManager.OnPrimaryClipChangedListener? = null
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)

    override fun onServiceConnected() {
        super.onServiceConnected()
        if (FileApexServices.isPlayStoreBuild) {
            cancellableCatching("ClipboardAccessibilityService onServiceConnected") { disableSelf() }
            return
        }
        serviceInfo = (serviceInfo ?: AccessibilityServiceInfo()).apply {
            eventTypes = CAPTURE_EVENT_TYPES
            flags = flags or
                AccessibilityServiceInfo.FLAG_REPORT_VIEW_IDS or
                AccessibilityServiceInfo.FLAG_RETRIEVE_INTERACTIVE_WINDOWS or
                AccessibilityServiceInfo.FLAG_INCLUDE_NOT_IMPORTANT_VIEWS
            // 0 = no coalescing. 100ms was dropping copy clicks next to selection events.
            notificationTimeout = 0
        }
        FileApexAndroidBootstrap.ensureInitialized(this)
        ClipboardAccessibilityHealth.onBound()
        AppCacheAccessibilityAutomator.attachService(this)
        followCaptureSetting()
        val clipboard = getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager ?: return
        val listener = ClipboardManager.OnPrimaryClipChangedListener {
            if (ClipboardShareSuppressor.isApplyingRemote) return@OnPrimaryClipChangedListener
            // API 34+/35: listener still fires, primaryClip is redacted without window focus.
            onCopyActionDetected(sourcePackage = null)
        }
        clipListener = listener
        clipboard.addPrimaryClipChangedListener(listener)
        Log.i(TAG, "clipboard a11y connected sdk=${Build.VERSION.SDK_INT}")
    }

    /** Event types wake this process for every tap and keystroke in every app, so they are off while sharing is off. */
    private fun followCaptureSetting() {
        if (!FileApexServices.isDatabaseReady()) return
        val settings = FileApexServices.settings
        scope.launch {
            combine(
                settings.clipboard.sharingEnabled,
                settings.clipboard.accessibilityEnabled,
                AppCacheEvents.progress.map { it != null },
            ) { sharing, accessibility, clearingCache ->
                val clipboardMask = if (sharing && accessibility) CAPTURE_EVENT_TYPES else 0
                val cacheMask = if (clearingCache) {
                    AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED or AccessibilityEvent.TYPE_WINDOW_CONTENT_CHANGED
                } else {
                    0
                }
                clipboardMask or cacheMask
            }.distinctUntilChanged().collect { mask ->
                cancellableCatching("ClipboardAccessibilityService followCaptureSetting") {
                    serviceInfo = serviceInfo?.apply { eventTypes = mask }
                }.onFailure { Log.w(TAG, "Could not change accessibility event types", it) }
            }
        }
    }

    override fun onAccessibilityEvent(event: AccessibilityEvent?) {
        if (event == null) return
        cancellableCatching("ClipboardAccessibilityService onAccessibilityEvent") {
            if (AppCacheAccessibilityAutomator.isRunning()) {
                AppCacheAccessibilityAutomator.onAccessibilityEvent(this, event)
            }
            if (!isCaptureEnabled()) {
                FileApexAndroidBootstrap.ensureInitialized(this)
                if (!isCaptureEnabled()) return
            }
            if (shouldIgnoreEvent(event)) return
            when (event.eventType) {
                AccessibilityEvent.TYPE_VIEW_CLICKED,
                AccessibilityEvent.TYPE_VIEW_LONG_CLICKED,
                AccessibilityEvent.TYPE_VIEW_CONTEXT_CLICKED -> {
                    if (isCopyAction(event)) onCopyActionDetected(event.packageName?.toString(), isCopyImageAction(event))
                }
                AccessibilityEvent.TYPE_VIEW_TEXT_SELECTION_CHANGED -> rememberSelectedRange(event)
                AccessibilityEvent.TYPE_VIEW_TEXT_CHANGED -> rememberTypedText(event)
                AccessibilityEvent.TYPE_VIEW_FOCUSED -> rememberTypedText(event)
                AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED -> {
                    if (
                        ClipboardCopySignals.isOemClipboardOverlay(
                            event.packageName?.toString(),
                            event.className?.toString()
                        )
                    ) {
                        onCopyActionDetected(event.packageName?.toString())
                    }
                }
            }
        }.onFailure { error ->
            Log.w(TAG, "Failed handling accessibility event", error)
        }
    }

    override fun onInterrupt() = Unit

    override fun onUnbind(intent: android.content.Intent?): Boolean {
        AppCacheAccessibilityAutomator.detachService(this)
        ClipboardAccessibilityHealth.onUnbound()
        return super.onUnbind(intent)
    }

    override fun onDestroy() {
        AppCacheAccessibilityAutomator.detachService(this)
        scope.cancel()
        mainHandler.removeCallbacksAndMessages(null)
        pendingClipRetry.set(false)
        val clipboard = getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager
        clipListener?.let { listener ->
            cancellableCatching("ClipboardAccessibilityService onDestroy") { clipboard?.removePrimaryClipChangedListener(listener) }
        }
        clipListener = null
        ClipboardAccessibilityHealth.onUnbound()
        super.onDestroy()
    }

    /**
     * One copy is reported up to twice, by the button and by the clipboard. What was selected is the copy itself; without
     * a selection the clipboard is read through [launchCaptureProxy], and typed text is only the last guess.
     */
    private fun onCopyActionDetected(sourcePackage: String?, isImage: Boolean = false) {
        val nowMs = SystemClock.elapsedRealtime()
        if (lastCaptureLaunchMs > 0L && nowMs - lastCaptureLaunchMs < ClipboardImageCapturePolicy.DEBOUNCE_MS) return
        if (isImage && launchCaptureProxy(nowMs)) return
        if (publishClipboardPayload(sourcePackage, allowTyped = false)) return
        if (launchCaptureProxy(nowMs)) return
        if (publishClipboardPayload(sourcePackage)) return
        scheduleClipRetries(sourcePackage)
    }

    /** True when the invisible activity was started and reads this copy, text or picture. */
    private fun launchCaptureProxy(nowMs: Long): Boolean {
        if (!FileApexServices.isDatabaseReady()) return false
        val clipboardSettings = FileApexServices.settings.clipboard
        val allowed = ClipboardImageCapturePolicy.shouldLaunchCaptureActivity(
            sharingEnabled = clipboardSettings.sharingEnabled.value,
            accessibilityEnabled = clipboardSettings.accessibilityEnabled.value,
            imagesEnabled = clipboardSettings.imagesEnabled.value,
            isPlayStoreBuild = FileApexServices.isPlayStoreBuild,
            isApplyingRemote = ClipboardShareSuppressor.isApplyingRemote,
            hasWindowFocus = ClipboardChangeMonitor.hasWindowFocus(),
            nowMs = nowMs,
            lastLaunchMs = maxOf(lastCaptureLaunchMs, lastPublishMs)
        )
        if (!allowed) return false
        return cancellableCatching("ClipboardAccessibilityService launchImageCaptureProxy") {
            val intent = Intent().apply {
                setClassName(packageName, IMAGE_CAPTURE_ACTIVITY_CLASS)
                flags = Intent.FLAG_ACTIVITY_NEW_TASK or
                    Intent.FLAG_ACTIVITY_NO_ANIMATION or
                    Intent.FLAG_ACTIVITY_SINGLE_TOP or
                    Intent.FLAG_ACTIVITY_EXCLUDE_FROM_RECENTS
            }
            startActivity(intent)
            lastCaptureLaunchMs = nowMs
        }.onFailure { error ->
            Log.w(TAG, "Failed to launch clipboard image capture proxy", error)
        }.isSuccess
    }

    private fun scheduleClipRetries(sourcePackage: String? = null) {
        if (!pendingClipRetry.compareAndSet(false, true)) return
        CLIP_READ_RETRY_MS.forEach { delayMs ->
            mainHandler.postDelayed({
                if (publishClipboardPayload(sourcePackage)) {
                    mainHandler.removeCallbacksAndMessages(null)
                    pendingClipRetry.set(false)
                }
            }, delayMs)
        }
        mainHandler.postDelayed({
            pendingClipRetry.set(false)
        }, CLIP_READ_RETRY_MS.last() + 50L)
    }

    private fun publishClipboardPayload(sourcePackage: String? = null, allowTyped: Boolean = true): Boolean {
        if (!isCaptureEnabled()) return false
        if (ClipboardShareSuppressor.isApplyingRemote) return false
        if (!FileApexAndroidBootstrap.ensureInitialized(this)) return false
        val text = resolvePayloadText(sourcePackage, allowTyped) ?: return false
        copyMemory.published()
        lastPublishMs = SystemClock.elapsedRealtime()
        ClipboardShareCoordinator.onLocalClipboardChanged(text)
        return true
    }

    private fun resolvePayloadText(sourcePackage: String?, allowTyped: Boolean): String? {
        val clipboard = { ClipboardCopySignals.usableText(readServiceClipboardText()) }
        val shizuku = { ClipboardCopySignals.usableText(ClipboardShizukuAccess.tryReadText()) }
        val apps = setOfNotNull(sourcePackage?.takeIf { it.isNotBlank() }, activeWindowPackage())
        val selected = { copyMemory.selection(apps, SystemClock.elapsedRealtime()) ?: ClipboardCopySignals.usableText(extractSelectedTextFromActiveWindow()) }
        val read = if (ClipboardCopySignals.preferCachedNodeOverClipboard(ClipboardChangeMonitor.hasWindowFocus())) {
            selected() ?: shizuku() ?: clipboard()
        } else {
            clipboard() ?: selected() ?: shizuku()
        }
        return read ?: if (allowTyped) copyMemory.typed(apps) else null
    }

    private fun activeWindowPackage(): String? = cancellableCatching("ClipboardAccessibilityService activeWindowPackage") {
        val root = rootInActiveWindow ?: return@cancellableCatching null
        root.packageName?.toString().also { recycleNode(root) }
    }.getOrNull()

    private fun readServiceClipboardText(): String? {
        return PlatformClipboard.readClipboardText(this)?.trim()?.takeIf { it.isNotEmpty() }
    }

    private fun extractSelectedTextFromActiveWindow(): String? {
        val root = cancellableCatching("ClipboardAccessibilityService extractSelectedTextFromActiveWindow") { rootInActiveWindow }.getOrNull() ?: return null
        val visited = AtomicInteger(0)
        return try {
            findSelectedText(root, depth = 0, visited = visited)
                ?.trim()
                ?.takeIf { ClipboardCopySignals.isUsablePayload(it) }
        } finally {
            recycleNode(root)
        }
    }

    private fun findSelectedText(
        node: AccessibilityNodeInfo,
        depth: Int,
        visited: AtomicInteger
    ): String? {
        if (depth > MAX_TREE_DEPTH || visited.incrementAndGet() > MAX_TREE_NODES) return null
        if (node.isPassword) return null
        val text = node.text?.toString().orEmpty()
        val start = node.textSelectionStart
        val end = node.textSelectionEnd
        if (start >= 0 && end > start && end <= text.length) {
            val slice = ClipboardCopySignals.selectedSlice(text, start, end)
            if (ClipboardCopySignals.isUsablePayload(slice)) return slice
        }
        for (index in 0 until node.childCount) {
            val child = node.getChild(index) ?: continue
            val found = try {
                findSelectedText(child, depth + 1, visited)
            } finally {
                recycleNode(child)
            }
            if (found != null) return found
        }
        return null
    }

    private fun isCopyAction(event: AccessibilityEvent): Boolean {
        if (ClipboardCopySignals.isCopyLabel(event.contentDescription?.toString()) ||
            labelsLookLikeCopy(event.text)
        ) {
            return true
        }
        val source = event.source ?: return false
        return try {
            nodeLooksLikeCopy(source) || source.parent?.let { parent ->
                try {
                    nodeLooksLikeCopy(parent)
                } finally {
                    recycleNode(parent)
                }
            } == true
        } finally {
            recycleNode(source)
        }
    }

    private fun nodeLooksLikeCopy(node: AccessibilityNodeInfo): Boolean {
        return ClipboardCopySignals.isCopyLabel(node.text?.toString()) ||
            ClipboardCopySignals.isCopyLabel(node.contentDescription?.toString()) ||
            ClipboardCopySignals.isCopyViewId(node.viewIdResourceName)
    }

    private fun isCopyImageAction(event: AccessibilityEvent): Boolean =
        ClipboardCopySignals.isCopyImageLabel(event.contentDescription?.toString()) ||
            event.text.orEmpty().any { ClipboardCopySignals.isCopyImageLabel(it?.toString()) }

    private fun labelsLookLikeCopy(labels: List<CharSequence?>?): Boolean {
        if (labels.isNullOrEmpty()) return false
        return labels.any { ClipboardCopySignals.isCopyLabel(it?.toString()) }
    }

    private fun rememberSelectedRange(event: AccessibilityEvent) {
        if (event.isPassword) return
        val source = event.source
        try {
            if (source?.isPassword == true) return
            val selected = ClipboardCopySignals.selectedRange(
                source = source?.text?.toString(),
                eventTexts = event.text.mapNotNull { it?.toString() },
                fromIndex = event.fromIndex,
                toIndex = event.toIndex,
                selectionStart = source?.textSelectionStart ?: -1,
                selectionEnd = source?.textSelectionEnd ?: -1
            )
            if (selected != null) {
                copyMemory.selected(event.packageName?.toString(), selected)
            } else {
                copyMemory.selectionEnded(SystemClock.elapsedRealtime())
            }
        } finally {
            if (source != null) recycleNode(source)
        }
    }

    private fun rememberTypedText(event: AccessibilityEvent) {
        ClipboardCopySignals.usableText(nodeEventText(event))?.let { copyMemory.typed(event.packageName?.toString(), it) }
    }

    private fun nodeEventText(event: AccessibilityEvent): String? {
        if (event.isPassword) return null
        val source = event.source
        return try {
            if (source?.isPassword == true) return null
            ClipboardCopySignals.textFromNodeEvent(
                eventTexts = event.text.mapNotNull { it?.toString() },
                sourceText = source?.text?.toString(),
                fromIndex = event.fromIndex,
                toIndex = event.toIndex,
                selectionStart = source?.textSelectionStart ?: -1,
                selectionEnd = source?.textSelectionEnd ?: -1
            )
        } finally {
            if (source != null) recycleNode(source)
        }
    }

    private fun isCaptureEnabled(): Boolean {
        if (!FileApexServices.isDatabaseReady()) return false
        val settings = FileApexServices.settings
        return settings.clipboard.sharingEnabled.value && settings.clipboard.accessibilityEnabled.value
    }

    private fun shouldIgnoreEvent(event: AccessibilityEvent): Boolean {
        val pkg = event.packageName?.toString()
        val inImeWindow = cancellableCatching("ClipboardAccessibilityService isImeWindow") {
            windows.firstOrNull { it.id == event.windowId }?.type == AccessibilityWindowInfo.TYPE_INPUT_METHOD
        }.getOrDefault(false)
        val defaultIme = cancellableCatching("ClipboardAccessibilityService defaultIme") {
            Settings.Secure.getString(contentResolver, Settings.Secure.DEFAULT_INPUT_METHOD)
        }.getOrNull()
        val isGame = !pkg.isNullOrBlank() && isGameApp(pkg)
        return ClipboardAccessibilityEventFilter.shouldIgnore(
            isImeWindow = inImeWindow,
            eventPackage = pkg,
            defaultInputMethod = defaultIme,
            isGameApp = isGame
        )
    }

    private fun isGameApp(packageName: String): Boolean {
        gameAppCache.get(packageName)?.let { return it }
        val isGame = cancellableCatching("ClipboardAccessibilityService isGameApp") {
            Build.VERSION.SDK_INT >= Build.VERSION_CODES.O &&
                packageManager.getApplicationInfo(packageName, 0).category == ApplicationInfo.CATEGORY_GAME
        }.getOrDefault(false)
        gameAppCache.put(packageName, isGame)
        return isGame
    }

    private fun recycleNode(node: AccessibilityNodeInfo) {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU) {
            cancellableCatching("ClipboardAccessibilityService recycleNode") {
                val method = node.javaClass.getMethod("recycle")
                method.invoke(node)
            }
        }
    }

    private companion object {
        const val TAG = "ClipboardA11y"
        const val IMAGE_CAPTURE_ACTIVITY_CLASS = "com.fileapex.ClipboardImageCaptureActivity"
        const val MAX_TREE_DEPTH = 12
        const val MAX_TREE_NODES = 80
        val CLIP_READ_RETRY_MS = longArrayOf(80L, 250L, 600L)
        const val CAPTURE_EVENT_TYPES =
            AccessibilityEvent.TYPE_VIEW_CLICKED or
                AccessibilityEvent.TYPE_VIEW_LONG_CLICKED or
                AccessibilityEvent.TYPE_VIEW_CONTEXT_CLICKED or
                AccessibilityEvent.TYPE_VIEW_TEXT_CHANGED or
                AccessibilityEvent.TYPE_VIEW_FOCUSED or
                AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED or
                AccessibilityEvent.TYPE_VIEW_TEXT_SELECTION_CHANGED
    }
}
