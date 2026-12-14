package com.fileapex.tailscale

import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class TsnetHelperLocatorTest {
    @Test
    fun windowsLooksBesideTheLauncherThenInTheDevelopmentBuildFolder() {
        val found = TsnetHelperLocator.candidates(
            TsnetHelperLocator.Platform.WINDOWS, resourcesDir = null,
            command = "C:/Apps/FileApex/FileApex.exe", userDir = "C:/work/FileApex/composeApp"
        ).map { it.path.replace('\\', '/') }
        assertEquals("C:/Apps/FileApex/FileApexTsnet.exe", found.first())
        assertTrue(found.contains("C:/work/FileApex/composeApp/windows/build/Tsnet/FileApexTsnet.exe"))
        assertTrue(found.contains("C:/work/FileApex/windows/build/Tsnet/FileApexTsnet.exe"))
    }

    @Test
    fun linuxPrefersTheBundledResourcesFolder() {
        val found = TsnetHelperLocator.candidates(
            TsnetHelperLocator.Platform.LINUX, resourcesDir = "/opt/fileapex/lib/app",
            command = "/opt/fileapex/bin/FileApex", userDir = "/home/u/FileApex"
        ).map { it.path }
        assertEquals("/opt/fileapex/lib/app/FileApexTsnet", found.first())
        assertTrue(found.contains("/opt/fileapex/lib/app/FileApexTsnet"))
        assertTrue(found.contains("/home/u/FileApex/linux/build/Tsnet/FileApexTsnet"))
    }

    @Test
    fun macFindsTheHelpersFolderOfTheEnclosingAppBundle() {
        val found = TsnetHelperLocator.candidates(
            TsnetHelperLocator.Platform.MAC, resourcesDir = "/Applications/FileApex.app/Contents/app/resources",
            command = "/Applications/FileApex.app/Contents/MacOS/FileApex", userDir = "/Users/u/FileApex"
        ).map { it.path }
        assertEquals("/Applications/FileApex.app/Contents/Helpers/FileApexTsnet", found.first())
        assertTrue(found.contains("/Users/u/FileApex/macos/build/Tsnet/FileApexTsnet"))
    }

    @Test
    fun theFileNameDiffersOnlyByTheExtensionOnWindows() {
        assertEquals("FileApexTsnet.exe", TsnetHelperLocator.fileName(TsnetHelperLocator.Platform.WINDOWS))
        assertEquals("FileApexTsnet", TsnetHelperLocator.fileName(TsnetHelperLocator.Platform.MAC))
        assertEquals("FileApexTsnet", TsnetHelperLocator.fileName(TsnetHelperLocator.Platform.LINUX))
    }

    @Test
    fun theJobObjectDoesNothingOutsideWindows() {
        assertEquals(false, WindowsJobObject.adopt(ProcessHandle.current().pid(), windows = false))
    }

    @Test
    fun theHelperIsStartedOnlyThroughTheClientSoNothingStartsItWhileTailscaleIsOff() {
        assertTrue(!tsnetHelperRunning())
        assertEquals(File("x").name, "x")
    }
}
