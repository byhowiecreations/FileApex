package com.fileapex.platform

import com.sun.jna.Callback
import com.sun.jna.Library
import com.sun.jna.Native
import com.sun.jna.NativeLibrary
import com.sun.jna.Pointer
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit

/**
 * The Dock icon of the background service. A service with no window is an accessory app with no Dock icon; it becomes a
 * regular app while its window is open. AppKit takes the change only on the main thread.
 */
class MacActivationPolicy(private val apply: (Long) -> Boolean) {
    fun hideDockIcon(): Boolean = apply(ACCESSORY)

    fun showDockIcon(): Boolean = apply(REGULAR)

    private interface ObjC : Library {
        fun objc_getClass(name: String): Pointer
        fun sel_registerName(name: String): Pointer
        fun objc_msgSend(receiver: Pointer, selector: Pointer): Pointer
        fun objc_msgSend(receiver: Pointer, selector: Pointer, policy: Long): Boolean
    }

    private interface Dispatch : Library {
        fun dispatch_async_f(queue: Pointer, context: Pointer?, work: Work)
    }

    private fun interface Work : Callback {
        fun invoke(context: Pointer?)
    }

    companion object {
        private const val REGULAR = 0L
        private const val ACCESSORY = 1L
        private const val MAIN_THREAD_TIMEOUT_SECONDS = 5L

        fun forThisProcess(): MacActivationPolicy = MacActivationPolicy { policy ->
            val objc = Native.load("objc", ObjC::class.java)
            val dispatch = Native.load("System", Dispatch::class.java)
            val mainQueue = NativeLibrary.getInstance("System").getGlobalVariableAddress("_dispatch_main_q")
            val done = CountDownLatch(1)
            var accepted = false
            val work = Work {
                // sharedApplication is read here on the main thread; touching it elsewhere trips AppKit's main-queue assertion once AWT starts its loop.
                val app = objc.objc_msgSend(objc.objc_getClass("NSApplication"), objc.sel_registerName("sharedApplication"))
                accepted = objc.objc_msgSend(app, objc.sel_registerName("setActivationPolicy:"), policy)
                done.countDown()
            }
            dispatch.dispatch_async_f(mainQueue, null, work)
            done.await(MAIN_THREAD_TIMEOUT_SECONDS, TimeUnit.SECONDS) && accepted
        }
    }
}
