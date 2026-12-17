package com.fileapex.util

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** Browsing from a home folder with drives beside it: each drive is its own top, and the home folder sits above all of them. */
class PathDrivesTest {
    private val home = "/Users/cliff"
    private val drives = listOf("/Volumes/Backup", "/Volumes/Photos")

    @Test
    fun aPathInsideADriveStaysWhereItIs() {
        assertEquals("/Volumes/Backup/2026", PathUtils.resolveWithinRoots("/Volumes/Backup/2026", home, drives))
    }

    @Test
    fun aPathInsideNeitherFallsBackToTheHomeFolder() {
        assertEquals(home, PathUtils.resolveWithinRoots("/Volumes/Other/x", home, drives))
        assertEquals(home, PathUtils.resolveWithinRoots("/etc", home, drives))
    }

    @Test
    fun aDriveNameIsNotMatchedByItsPrefix() {
        assertEquals(home, PathUtils.resolveWithinRoots("/Volumes/Backup2/x", home, drives))
    }

    @Test
    fun upFromADriveRootGoesToTheHomeFolder() {
        assertEquals(home, PathUtils.parentWithinRoots("/Volumes/Backup", home, drives))
    }

    @Test
    fun upInsideADriveStopsAtItsRoot() {
        assertEquals("/Volumes/Backup/a", PathUtils.parentWithinRoots("/Volumes/Backup/a/b", home, drives))
        assertEquals("/Volumes/Backup", PathUtils.parentWithinRoots("/Volumes/Backup/a", home, drives))
    }

    @Test
    fun upFromTheHomeFolderIsNowhere() {
        assertNull(PathUtils.parentWithinRoots(home, home, drives))
    }

    @Test
    fun upInsideHomeBehavesAsBefore() {
        assertEquals(home, PathUtils.parentWithinRoots("$home/Documents", home, drives))
    }

    @Test
    fun windowsDriveLettersWork() {
        val winHome = "C:\\Users\\cliff"
        val winDrives = listOf("C:\\", "D:\\")
        assertEquals("D:/Photos", PathUtils.resolveWithinRoots("D:\\Photos", winHome, winDrives))
        assertEquals(winHome.replace('\\', '/'), PathUtils.parentWithinRoots("D:\\", winHome, winDrives))
        assertEquals("D:/Photos", PathUtils.parentWithinRoots("D:/Photos/2026", winHome, winDrives))
    }

    @Test
    fun withinAnyRootChecksHomeAndEveryDrive() {
        assertTrue(PathUtils.isWithinAnyRoot("/Volumes/Photos/a", home, drives))
        assertTrue(PathUtils.isWithinAnyRoot("$home/a", home, drives))
        assertFalse(PathUtils.isWithinAnyRoot("/Volumes/Nope/a", home, drives))
    }
}
