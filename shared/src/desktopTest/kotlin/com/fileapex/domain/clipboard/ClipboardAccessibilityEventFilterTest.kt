package com.fileapex.domain.clipboard

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

class ClipboardAccessibilityEventFilterTest {

    @Test
    fun extractsPackageFromDefaultInputMethodComponent() {
        assertEquals(
            "com.google.android.inputmethod.latin",
            ClipboardAccessibilityEventFilter.extractImePackage(
                "com.google.android.inputmethod.latin/com.android.inputmethod.latin.LatinIME"
            )
        )
        assertEquals(
            "com.samsung.android.honeyboard",
            ClipboardAccessibilityEventFilter.extractImePackage("com.samsung.android.honeyboard")
        )
        assertNull(ClipboardAccessibilityEventFilter.extractImePackage(null))
        assertNull(ClipboardAccessibilityEventFilter.extractImePackage("   "))
    }

    @Test
    fun ignoresImeWindowEvents() {
        assertTrue(
            ClipboardAccessibilityEventFilter.shouldIgnore(
                isImeWindow = true,
                eventPackage = "com.example.notes",
                defaultInputMethod = "com.google.android.inputmethod.latin/.LatinIME",
                isGameApp = false
            )
        )
    }

    @Test
    fun ignoresDefaultImePackageEvents() {
        assertTrue(
            ClipboardAccessibilityEventFilter.shouldIgnore(
                isImeWindow = false,
                eventPackage = "com.google.android.inputmethod.latin",
                defaultInputMethod = "com.google.android.inputmethod.latin/com.android.inputmethod.latin.LatinIME",
                isGameApp = false
            )
        )
    }

    @Test
    fun ignoresGameAppEvents() {
        assertTrue(
            ClipboardAccessibilityEventFilter.shouldIgnore(
                isImeWindow = false,
                eventPackage = "com.example.game",
                defaultInputMethod = "com.google.android.inputmethod.latin/.LatinIME",
                isGameApp = true
            )
        )
    }

    @Test
    fun allowsNormalAppEvents() {
        assertFalse(
            ClipboardAccessibilityEventFilter.shouldIgnore(
                isImeWindow = false,
                eventPackage = "com.android.chrome",
                defaultInputMethod = "com.google.android.inputmethod.latin/.LatinIME",
                isGameApp = false
            )
        )
    }
}
