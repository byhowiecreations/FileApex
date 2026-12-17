package com.fileapex.platform

import com.fileapex.util.cancellableCatching
import java.awt.Component
import java.awt.Window

/** Resolves the AppKit NSWindow pointer for a Compose/AWT desktop window (macOS only). */
object DesktopMacNativeWindow {
    fun nsWindowPointer(window: Window): Long? {
        if (!DesktopPlatformPaths.isMacOs()) {
            return null
        }
        return cancellableCatching("DesktopMacNativeWindow nsWindowPointer") { resolvePointer(window) }
            .getOrNull()
    }

    /**
     * The AppKit window itself: the platform window's own `ptr`. [nsWindowPointer] tries `getLayerPtr` first, which on
     * current JDKs is the content layer and does not answer window messages, so the overlay asks for this one.
     */
    fun appKitWindowPointer(window: Window): Long? {
        if (!DesktopPlatformPaths.isMacOs()) return null
        return cancellableCatching("DesktopMacNativeWindow appKitWindowPointer") {
            readPtrField(platformWindowOf(window))
        }.getOrNull()
    }

    private fun platformWindowOf(window: Window): Any {
        val peer = resolvePeer(window)
            ?: error("AWT window peer unavailable")
        return peer.javaClass.methods
            .firstOrNull { it.name == "getPlatformWindow" && it.parameterCount == 0 }
            ?.invoke(peer)
            ?: peer
    }

    private fun resolvePointer(window: Window): Long {
        val platformWindow = platformWindowOf(window)

        val pointerMethods = listOf(
            "getLayerPtr",
            "getNSWindowPtr",
            "getNSWindow",
            "getContentWindow"
        )
        for (methodName in pointerMethods) {
            val method = platformWindow.javaClass.methods
                .firstOrNull { it.name == methodName && it.parameterCount == 0 }
                ?: continue
            when (val value = method.invoke(platformWindow)) {
                is Long -> if (value != 0L) return value
                is Number -> {
                    val longValue = value.toLong()
                    if (longValue != 0L) return longValue
                }
            }
        }

        readPtrField(platformWindow)?.let { return it }

        error("NSWindow pointer not found on ${platformWindow.javaClass.name}")
    }

    private fun readPtrField(platformWindow: Any): Long? {
        var type: Class<*> = platformWindow.javaClass
        while (type != Any::class.java) {
            val value = cancellableCatching("DesktopMacNativeWindow readPtrField") {
                val field = type.getDeclaredField("ptr")
                field.isAccessible = true
                field.getLong(platformWindow)
            }.getOrNull()
            if (value != null && value != 0L) return value
            type = type.superclass ?: break
        }
        return null
    }

    private fun resolvePeer(component: Component): Any? {
        resolvePeerViaAwtAccessor(component)?.let { return it }
        component.javaClass.methods
            .firstOrNull { it.name == "getPeer" && it.parameterCount == 0 }
            ?.let { method ->
                cancellableCatching("DesktopMacNativeWindow resolvePeer") { method.invoke(component) }.getOrNull()?.let { return it }
            }
        return cancellableCatching("DesktopMacNativeWindow resolvePeer 2") {
            val peerField = Component::class.java.getDeclaredField("peer")
            peerField.isAccessible = true
            peerField.get(component)
        }.getOrNull()
    }

    private fun resolvePeerViaAwtAccessor(component: Component): Any? {
        return cancellableCatching("DesktopMacNativeWindow resolvePeerViaAwtAccessor") {
            val accessorClass = Class.forName("sun.awt.AWTAccessor")
            val componentAccessor = accessorClass.getMethod("getComponentAccessor").invoke(null)
            componentAccessor.javaClass.getMethod("getPeer", Component::class.java)
                .invoke(componentAccessor, component)
        }.getOrNull()
    }
}
