package com.fileapex.platform

import com.sun.jna.Callback
import com.sun.jna.Function
import com.sun.jna.NativeLibrary
import com.sun.jna.Pointer

private class MacHapticWork(private val work: () -> Unit) : Callback {
    @Suppress("unused")
    fun invoke(context: Pointer?) = work()
}

/**
 * Triggers a Force Touch trackpad haptic tap on macOS via NSHapticFeedbackManager.
 * Safe no-op on non-macOS systems or hardware without Force Touch.
 */
internal object MacHaptics {
    private const val PATTERN_ALIGNMENT = 1L
    private const val PERFORMANCE_TIME_NOW = 1L

    private val objc: NativeLibrary by lazy { NativeLibrary.getInstance("objc") }
    private val system: NativeLibrary by lazy { NativeLibrary.getInstance("System") }
    private val pending = java.util.concurrent.ConcurrentLinkedQueue<MacHapticWork>()

    fun triggerArrivalTap() {
        if (!DesktopPlatformPaths.isMacOs()) return
        try {
            val getClass = objc.getFunction("objc_getClass")
            val register = objc.getFunction("sel_registerName")
            val msgSend = objc.getFunction("objc_msgSend")
            val managerClass = getClass.invokePointer(arrayOf("NSHapticFeedbackManager")) ?: return
            val defaultPerformerSel = register.invokePointer(arrayOf("defaultPerformer"))
            val performSel = register.invokePointer(arrayOf("performFeedbackPattern:performanceTime:"))
            onMainThread {
                try {
                    val performer = msgSend.invokePointer(arrayOf(managerClass, defaultPerformerSel)) ?: return@onMainThread
                    msgSend.invokeVoid(arrayOf(performer, performSel, PATTERN_ALIGNMENT, PERFORMANCE_TIME_NOW))
                } catch (_: UnsatisfiedLinkError) {
                    // Hardware or AppKit unavailable
                } catch (_: IllegalArgumentException) {
                    // Unsupported selector signature
                }
            }
        } catch (_: UnsatisfiedLinkError) {
            // Non-macOS or missing objc
        }
    }

    private fun onMainThread(block: () -> Unit) {
        lateinit var work: MacHapticWork
        work = MacHapticWork {
            try {
                block()
            } finally {
                pending.remove(work)
            }
        }
        pending.add(work)
        val mainQueue: Pointer = system.getGlobalVariableAddress("_dispatch_main_q")
        Function.getFunction("System", "dispatch_async_f").invokeVoid(arrayOf(mainQueue, null, work))
    }
}
