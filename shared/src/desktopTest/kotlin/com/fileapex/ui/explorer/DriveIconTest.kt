package com.fileapex.ui.explorer

import com.fileapex.platform.DriveKind
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertSame
import org.junit.Test

class DriveIconTest {
    @Test
    fun everyBuiltInKindHasItsOwnGlyphAndRemovableAlwaysWearsTheFlashDrive() {
        val glyphs = listOf(DriveKind.Unknown, DriveKind.Hdd, DriveKind.Ssd, DriveKind.Nvme).map { driveIcon(it, removable = false).name }
        assertEquals(4, glyphs.toSet().size)
        assertSame(driveIcon(DriveKind.Ssd, true), driveIcon(DriveKind.Unknown, true))
        assertNotEquals(driveIcon(DriveKind.Ssd, true).name, driveIcon(DriveKind.Ssd, false).name)
    }
}
