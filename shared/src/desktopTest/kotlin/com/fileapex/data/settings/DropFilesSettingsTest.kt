package com.fileapex.data.settings

import com.fileapex.notice.MapKvStore
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class DropFilesSettingsTest {
    private val kv = MapKvStore()

    @Test
    fun opensOnlyFromTheTrayUntilTheOwnerTurnsDragOpeningOn() {
        val s = BaseAppSettings(kv)
        assertEquals(DropFilesDragMode.Off, s.dropFiles.dragMode.value)
        assertEquals(0, s.dropFiles.showDelayMs.value)
        assertTrue(s.dropFiles.closeWhenDragEndsElsewhere.value)
    }

    @Test
    fun theWaitStaysBetweenNoneAndThreeSecondsInHalfSecondSteps() {
        val s = BaseAppSettings(kv)
        s.dropFiles.setShowDelayMs(1_240)
        assertEquals(1_000, s.dropFiles.showDelayMs.value)
        s.dropFiles.setShowDelayMs(1_260)
        assertEquals(1_500, s.dropFiles.showDelayMs.value)
        s.dropFiles.setShowDelayMs(9_000)
        assertEquals(3_000, s.dropFiles.showDelayMs.value)
        s.dropFiles.setShowDelayMs(-5)
        assertEquals(0, s.dropFiles.showDelayMs.value)
    }

    @Test
    fun choicesSurviveARestartAndResetToDefaultsClearsThem() {
        val s = BaseAppSettings(kv)
        s.dropFiles.setDragMode(DropFilesDragMode.OnShake)
        s.dropFiles.setShowDelayMs(2_500)
        s.dropFiles.setCloseWhenDragEndsElsewhere(false)

        val reopened = BaseAppSettings(kv)
        assertEquals(DropFilesDragMode.OnShake, reopened.dropFiles.dragMode.value)
        assertEquals(2_500, reopened.dropFiles.showDelayMs.value)
        assertEquals(false, reopened.dropFiles.closeWhenDragEndsElsewhere.value)

        s.resetToDefaults()
        assertEquals(DropFilesDragMode.Off, s.dropFiles.dragMode.value)
        assertEquals(0, s.dropFiles.showDelayMs.value)
        assertTrue(s.dropFiles.closeWhenDragEndsElsewhere.value)
        assertEquals(DropFilesDragMode.Off, BaseAppSettings(kv).dropFiles.dragMode.value)
    }

    @Test
    fun draggingOutCopiesUntilThePersonSwitchesToMoveAndTheChoiceIsKept() {
        val s = BaseAppSettings(kv)
        assertEquals(false, s.dropFiles.dragOutMoves.value)
        s.dropFiles.setDragOutMoves(true)
        assertEquals(true, BaseAppSettings(kv).dropFiles.dragOutMoves.value)
        s.resetToDefaults()
        assertEquals(false, s.dropFiles.dragOutMoves.value)
    }

    @Test
    fun anUnknownStoredModeReadsAsOff() {
        kv.putString(BaseAppSettings.KEY_DROP_FILES_DRAG_MODE, "wiggle-v0")
        assertEquals(DropFilesDragMode.Off, BaseAppSettings(kv).dropFiles.dragMode.value)
    }

    @Test
    fun theTrayMenuIsFullUntilThePersonPicksSimpleAndTheChoiceIsKept() {
        val s = BaseAppSettings(kv)
        assertEquals(TrayMenuStyle.Full, s.dropFiles.trayMenuStyle.value)
        s.dropFiles.setTrayMenuStyle(TrayMenuStyle.Simple)
        assertEquals(TrayMenuStyle.Simple, BaseAppSettings(kv).dropFiles.trayMenuStyle.value)
        s.resetToDefaults()
        assertEquals(TrayMenuStyle.Full, s.dropFiles.trayMenuStyle.value)
        assertEquals(TrayMenuStyle.Full, BaseAppSettings(kv).dropFiles.trayMenuStyle.value)
    }
}
