package com.fileapex.platform

import org.junit.Test
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue

class AndroidVolumeMapperTest {
    private fun raw(
        path: String?,
        label: String = "",
        primary: Boolean = false,
        state: String = "mounted"
    ) = AndroidVolumeMapper.Raw(path, label, primary, state)

    private val stat: (String) -> Pair<Long, Long> = { 1000L to 400L }

    @Test
    fun primaryVolumeIsSkippedBecauseItIsHome() {
        val volumes = AndroidVolumeMapper.map(listOf(raw("/storage/emulated/0", "Internal", primary = true)), stat)
        assertTrue(volumes.isEmpty())
    }

    @Test
    fun mountedSdCardAndUsbStickAreListed() {
        val volumes = AndroidVolumeMapper.map(
            listOf(
                raw("/storage/emulated/0", primary = true),
                raw("/storage/1A2B-3C4D", "SD card"),
                raw("/storage/9F8E-7D6C", "USB drive")
            ),
            stat
        )
        assertEquals(listOf("/storage/1A2B-3C4D", "/storage/9F8E-7D6C"), volumes.map { it.path })
        assertEquals(listOf("SD card", "USB drive"), volumes.map { it.label })
        assertTrue(volumes.none { it.isHome })
        assertEquals(1000L, volumes[0].totalBytes)
        assertEquals(400L, volumes[0].freeBytes)
    }

    @Test
    fun readOnlyMountIsListedButUnmountedAndUnknownPathsAreNot() {
        val volumes = AndroidVolumeMapper.map(
            listOf(
                raw("/storage/AAAA-0001", "Locked", state = "mounted_ro"),
                raw("/storage/AAAA-0002", "Ejecting", state = "ejecting"),
                raw("/storage/AAAA-0003", "Gone", state = "unmounted"),
                raw("/storage/AAAA-0004", "Bad fs", state = "unmountable"),
                raw(null, "No path")
            ),
            stat
        )
        assertEquals(listOf("/storage/AAAA-0001"), volumes.map { it.path })
    }

    @Test
    fun blankLabelFallsBackToTheFolderName() {
        val volumes = AndroidVolumeMapper.map(listOf(raw("/storage/1A2B-3C4D", "  ")), stat)
        assertEquals("1A2B-3C4D", volumes.single().label)
    }

    @Test
    fun volumeWhoseStatFailsIsDroppedInsteadOfShownBroken() {
        val volumes = AndroidVolumeMapper.map(listOf(raw("/storage/1A2B-3C4D", "SD card"))) { throw IllegalArgumentException("not mounted") }
        assertTrue(volumes.isEmpty())
    }
}
