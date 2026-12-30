package com.fileapex.watch

import android.view.inputmethod.EditorInfo
import java.io.File
import javax.xml.parsers.DocumentBuilderFactory
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.w3c.dom.Element

class WatchNewNoteUxTest {
    @Test
    fun floatingNewNoteShowsOnlyAfterTopActionsScrollAway() {
        assertFalse(shouldShowFloatingNewNote(emptySet()))
        assertFalse(shouldShowFloatingNewNote(setOf("title", BOARD_ACTIONS_KEY, "p1")))
        assertFalse(shouldShowFloatingNewNote(setOf(BOARD_ACTIONS_KEY)))
        assertTrue(shouldShowFloatingNewNote(setOf("p1", "p2")))
    }

    @Test
    fun complicationCancelClosesActivityWhenNoNoteWasSubmitted() {
        assertTrue(shouldFinishAfterNoteResult(launchedFromShortcut = true, submittedText = null))
        assertTrue(shouldFinishAfterNoteResult(launchedFromShortcut = true, submittedText = "   "))
        assertFalse(shouldFinishAfterNoteResult(launchedFromShortcut = true, submittedText = "buy milk"))
        assertFalse(shouldFinishAfterNoteResult(launchedFromShortcut = false, submittedText = null))
    }

    @Test
    fun noteInputDisablesEmojisAndUsesSendAction() {
        val policy = noteInputPolicy()
        assertFalse(policy.emojisAllowed)
        assertEquals(EditorInfo.IME_ACTION_SEND, policy.inputActionType)
    }

    @Test
    fun complicationServiceIsDeclaredForShortTextAndIconSlotsWithZeroBackgroundUpdates() {
        val doc = DocumentBuilderFactory.newInstance().newDocumentBuilder().parse(File("src/main/AndroidManifest.xml"))
        val services = doc.getElementsByTagName("service")
        val service = (0 until services.length)
            .map { services.item(it) as Element }
            .firstOrNull { it.getAttribute("android:name") == ".NewNoteComplicationService" }
        assertNotNull("NewNoteComplicationService must be declared in AndroidManifest.xml", service)
        assertEquals("true", service!!.getAttribute("android:exported"))
        assertEquals("com.google.android.wearable.permission.BIND_COMPLICATION_PROVIDER", service.getAttribute("android:permission"))

        val metas = service.getElementsByTagName("meta-data")
        val metaMap = (0 until metas.length)
            .map { metas.item(it) as Element }
            .associate { it.getAttribute("android:name") to it.getAttribute("android:value") }

        val supportedTypes = metaMap["android.support.wearable.complications.SUPPORTED_TYPES"]
            .orEmpty().split(",").map { it.trim() }.toSet()
        assertTrue("SHORT_TEXT missing", "SHORT_TEXT" in supportedTypes)
        assertTrue("SMALL_IMAGE missing", "SMALL_IMAGE" in supportedTypes)
        assertTrue("MONOCHROMATIC_IMAGE missing", "MONOCHROMATIC_IMAGE" in supportedTypes)
        assertEquals("0", metaMap["android.support.wearable.complications.UPDATE_PERIOD_SECONDS"])

        val iconFile = File("src/main/res/drawable/ic_complication_note.xml")
        assertTrue("ic_complication_note.xml must exist", iconFile.isFile)
        assertTrue(iconFile.readText().contains("<vector"))
    }
}
