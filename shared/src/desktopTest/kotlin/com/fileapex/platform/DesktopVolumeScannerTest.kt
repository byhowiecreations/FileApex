package com.fileapex.platform

import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class DesktopVolumeScannerTest {
    private fun mount(point: String, type: String) = "36 25 8:17 / $point rw,relatime shared:1 - $type /dev/sdb1 rw"

    @Test
    fun linuxListsRemovableAndMntMountsOfThisUser() {
        val lines = listOf(
            mount("/", "ext4"),
            mount("/run/media/cliff/Backup", "ext4"),
            mount("/media/cliff/USB", "vfat"),
            mount("/mnt/data", "xfs")
        )
        val found = DesktopVolumeScanner.linux(lines, "cliff")
        assertEquals(listOf("/run/media/cliff/Backup", "/media/cliff/USB", "/mnt/data"), found.map { it.path })
        assertEquals(listOf("Backup", "USB", "data"), found.map { it.label })
    }

    @Test
    fun linuxSkipsOtherUsersPseudoFilesystemsAndNestedMounts() {
        val lines = listOf(
            mount("/run/media/other/Stick", "ext4"),
            mount("/mnt/ramdisk", "tmpfs"),
            mount("/mnt/data/inner", "ext4"),
            mount("/proc", "proc"),
            mount("/media/cliff", "ext4")
        )
        assertTrue(DesktopVolumeScanner.linux(lines, "cliff").isEmpty())
    }

    @Test
    fun linuxDecodesOctalSpacesInMountPoints() {
        val found = DesktopVolumeScanner.linux(listOf(mount("/media/cliff/My\\040Disk", "exfat")), "cliff")
        assertEquals("/media/cliff/My Disk", found.single().path)
        assertEquals("My Disk", found.single().label)
    }

    @Test
    fun linuxIgnoresMalformedLines() {
        assertTrue(DesktopVolumeScanner.linux(listOf("", "garbage", "1 2 3"), "cliff").isEmpty())
    }

    @Test
    fun macListsVolumesButNotTheLinkBackToTheBootDisk() {
        val entries = listOf("/Volumes/Macintosh HD", "/Volumes/Backup", "/Volumes/Photos")
        val found = DesktopVolumeScanner.mac(entries) { it.endsWith("Macintosh HD") }
        assertEquals(listOf("/Volumes/Backup", "/Volumes/Photos"), found.map { it.path })
        assertEquals(listOf("Backup", "Photos"), found.map { it.label })
    }

    @Test
    fun macLeavesOutVolumesTheSystemHidesFromUsers() {
        val mountOutput = listOf(
            "/dev/disk3s1s1 on / (apfs, sealed, local, read-only, journaled)",
            "/dev/disk3s3 on /Volumes/Recovery (apfs, local, journaled, nobrowse)",
            "/dev/disk5s1 on /Volumes/ADATA (exfat, local, nodev, nosuid, noowners)",
            "/dev/disk6s1 on /Volumes/My Disk (apfs, local, journaled)",
            "map auto_home on /System/Volumes/Data/home (autofs, automounted, nobrowse)"
        )
        val hidden = DesktopVolumeScanner.macHiddenMountPoints(mountOutput)
        assertEquals(setOf("/Volumes/Recovery", "/System/Volumes/Data/home"), hidden)
        val entries = listOf("/Volumes/Recovery", "/Volumes/ADATA", "/Volumes/My Disk")
        val found = DesktopVolumeScanner.mac(entries, hidden) { false }
        assertEquals(listOf("/Volumes/ADATA", "/Volumes/My Disk"), found.map { it.path })
    }

    @Test
    fun windowsListsReadyDrivesAndLabelsThemWithTheLetter() {
        val roots = listOf(File("C:\\"), File("D:\\"), File("E:\\"))
        val found = DesktopVolumeScanner.windows(roots, { it.path != "E:\\" }) { false }
        assertEquals(listOf("C:\\", "D:\\"), found.map { it.path })
        assertEquals(listOf("C:", "D:"), found.map { it.label })
    }

    @Test
    fun linuxCallsMediaMountsRemovableAndMntMountsInternal() {
        val lines = listOf(mount("/run/media/cliff/Backup", "ext4"), mount("/mnt/data", "ext4"))
        assertEquals(listOf(true, false), DesktopVolumeScanner.linux(lines, "cliff").map { it.isRemovable })
    }

    @Test
    fun macVolumesAreExternalAndWindowsFollowsTheDriveKind() {
        assertTrue(DesktopVolumeScanner.mac(listOf("/Volumes/ADATA")) { false }.single().isRemovable)
        val roots = listOf(java.io.File("C:\\"), java.io.File("F:\\"))
        val found = DesktopVolumeScanner.windows(roots, { true }) { it.path.startsWith("F") }
        assertEquals(listOf(false, true), found.map { it.isRemovable })
    }
}
