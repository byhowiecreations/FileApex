package com.fileapex

import android.app.Activity
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import com.fileapex.di.FileApexServices
import com.fileapex.domain.clipboard.ClipboardImageCapturePolicy
import com.fileapex.domain.clipboard.ClipboardShareCoordinator
import com.fileapex.platform.ClipboardShareSuppressor
import com.fileapex.platform.FileApexAndroidBootstrap
import com.fileapex.platform.PlatformClipboard
import com.fileapex.util.cancellableCatching
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.util.concurrent.atomic.AtomicBoolean

/**
 * Short-lived invisible proxy Activity that reads the clipboard after a copy in another app on Android 10+,
 * where only a focused window can read it. It tells a picture from text, which the service cannot.
 */
class ClipboardImageCaptureActivity : Activity() {
    private val started = AtomicBoolean(false)
    private val finished = AtomicBoolean(false)
    private val safetyHandler = Handler(Looper.getMainLooper())
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)

    private val safetyTimeout = Runnable { finishSafely() }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        disableOpenAnimation()
        if (FileApexServices.isPlayStoreBuild || ClipboardShareSuppressor.isApplyingRemote) {
            finishSafely()
            return
        }
        if (!FileApexAndroidBootstrap.ensureInitialized(this)) {
            finishSafely()
            return
        }
        safetyHandler.postDelayed(safetyTimeout, ClipboardImageCapturePolicy.SAFETY_TIMEOUT_MS)
    }

    override fun onWindowFocusChanged(hasFocus: Boolean) {
        super.onWindowFocusChanged(hasFocus)
        if (!hasFocus || !started.compareAndSet(false, true)) return
        safetyHandler.removeCallbacks(safetyTimeout)
        safetyHandler.postDelayed(safetyTimeout, ClipboardImageCapturePolicy.IMAGE_READ_SAFETY_TIMEOUT_MS)
        scope.launch {
            try {
                if (ClipboardShareSuppressor.isApplyingRemote) return@launch
                val sensitive = withContext(Dispatchers.IO) {
                    PlatformClipboard.isSystemClipboardSensitive()
                }
                if (sensitive) return@launch
                val imageBytes = withContext(Dispatchers.IO) {
                    PlatformClipboard.getSystemClipboardImageBytes()
                }
                if (ClipboardShareSuppressor.isApplyingRemote) return@launch
                if (imageBytes != null && imageBytes.isNotEmpty()) {
                    ClipboardShareCoordinator.onLocalClipboardImage(imageBytes)
                } else {
                    PlatformClipboard.getSystemClipboardText()?.let(ClipboardShareCoordinator::onLocalClipboardChanged)
                }
            } finally {
                finishSafely()
            }
        }
    }

    private fun finishSafely() {
        if (!finished.compareAndSet(false, true)) return
        safetyHandler.removeCallbacks(safetyTimeout)
        finish()
    }

    override fun finish() {
        super.finish()
        disableCloseAnimation()
    }

    override fun onDestroy() {
        safetyHandler.removeCallbacks(safetyTimeout)
        scope.cancel()
        super.onDestroy()
    }

    private fun disableOpenAnimation() {
        cancellableCatching("ClipboardImageCaptureActivity disableOpenAnimation") {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
                overrideActivityTransition(OVERRIDE_TRANSITION_OPEN, 0, 0)
            } else {
                Activity::class.java
                    .getMethod("overridePendingTransition", Int::class.javaPrimitiveType, Int::class.javaPrimitiveType)
                    .invoke(this, 0, 0)
            }
        }
    }

    private fun disableCloseAnimation() {
        cancellableCatching("ClipboardImageCaptureActivity disableCloseAnimation") {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
                overrideActivityTransition(OVERRIDE_TRANSITION_CLOSE, 0, 0)
            } else {
                Activity::class.java
                    .getMethod("overridePendingTransition", Int::class.javaPrimitiveType, Int::class.javaPrimitiveType)
                    .invoke(this, 0, 0)
            }
        }
    }
}
