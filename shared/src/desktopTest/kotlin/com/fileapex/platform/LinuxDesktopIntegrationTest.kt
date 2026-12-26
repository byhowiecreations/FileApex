package com.fileapex.platform

import java.io.File
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class LinuxDesktopIntegrationTest {
    @get:Rule val temp = TemporaryFolder()
    private val launcher = "/opt/File Apex/FileApex"

    private fun layout() = LinuxDesktopIntegration.Layout(
        home = temp.newFolder("home"), dataHome = temp.newFolder("data"), desktop = null,
        supportDirectory = temp.newFolder("support"), icon = null, packagedMenuEntry = File(temp.root, "usr/fileapex-FileApex.desktop")
    )

    @Test fun anOldMarkerWithoutTheUriHandlerIsRewrittenAndRegistered() {
        val layout = layout()
        val marker = File(layout.supportDirectory, ".desktop-integration").apply { writeText(launcher) }
        LinuxDesktopIntegration.install(layout, launcher, appImage = true)
        val menu = File(layout.dataHome, "applications/fileapex.desktop")
        assertTrue(menu.readText().contains("MimeType=x-scheme-handler/fileapex;"))
        assertEquals(LinuxDesktopIntegration.desktopEntry(launcher, "fileapex"), marker.readText())
    }

    @Test fun aCurrentMarkerSkipsTheInstall() {
        val layout = layout()
        File(layout.supportDirectory, ".desktop-integration").writeText(LinuxDesktopIntegration.desktopEntry(launcher, "fileapex"))
        LinuxDesktopIntegration.install(layout, launcher, appImage = true)
        assertFalse(File(layout.dataHome, "applications/fileapex.desktop").exists())
    }

    @Test fun aMovedLauncherIsRegisteredAgain() {
        val layout = layout()
        LinuxDesktopIntegration.install(layout, launcher, appImage = true)
        LinuxDesktopIntegration.install(layout, "/opt/other/FileApex", appImage = true)
        assertTrue(File(layout.dataHome, "applications/fileapex.desktop").readText().contains("Exec=\"/opt/other/FileApex\" %U"))
    }

    private val packaged = "/opt/fileapex/bin/FileApex"
    private fun menuOf(layout: LinuxDesktopIntegration.Layout) = File(layout.dataHome, "applications/fileapex.desktop")
    private fun installedPackage(layout: LinuxDesktopIntegration.Layout) = layout.packagedMenuEntry.apply { parentFile.mkdirs(); writeText("[Desktop Entry]\n") }

    @Test fun anInstalledPackageRemovesTheMenuEntryAnAppImageLeft() {
        val layout = layout(); installedPackage(layout)
        LinuxDesktopIntegration.install(layout, "/home/u/FileApex-v0.24.4-x86_64.AppImage", appImage = true)
        assertTrue(menuOf(layout).isFile)
        LinuxDesktopIntegration.install(layout, packaged, appImage = false)
        assertFalse("it opens the old AppImage, also for fileapex links", menuOf(layout).exists())
    }

    @Test fun itIsRemovedEvenWhenThePackageRanBefore() {
        val layout = layout(); installedPackage(layout)
        LinuxDesktopIntegration.install(layout, packaged, appImage = false)
        menuOf(layout).apply { parentFile.mkdirs(); writeText(LinuxDesktopIntegration.desktopEntry("/home/u/FileApex.AppImage", "fileapex")) }
        LinuxDesktopIntegration.install(layout, packaged, appImage = false)
        assertFalse(menuOf(layout).exists())
    }

    @Test fun anEntryThePersonWroteOrOneWithoutAPackageStays() {
        val own = "[Desktop Entry]\nName=My FileApex\nExec=/home/u/start-fileapex.sh\n"
        val layout = layout(); installedPackage(layout)
        menuOf(layout).apply { parentFile.mkdirs(); writeText(own) }
        LinuxDesktopIntegration.install(layout, packaged, appImage = false)
        assertEquals(own, menuOf(layout).readText())

        layout.packagedMenuEntry.delete()
        val fromAppImage = LinuxDesktopIntegration.desktopEntry("/home/u/FileApex.AppImage", "fileapex")
        menuOf(layout).writeText(fromAppImage)
        LinuxDesktopIntegration.install(layout, "/usr/bin/java", appImage = false)
        assertEquals("nothing else is in the menu then", fromAppImage, menuOf(layout).readText())
    }

    @Test fun aSystemWithoutADesktopFolderGetsNoShortcutInTheHomeFolder() {
        val plain = layout()
        val layout = LinuxDesktopIntegration.Layout(plain.home, plain.dataHome, File(plain.home.path + "/"), plain.supportDirectory, null, plain.packagedMenuEntry)
        val shortcut = File(plain.home, "FileApex.desktop").apply { writeText(LinuxDesktopIntegration.desktopEntry(packaged, "fileapex")) }
        LinuxDesktopIntegration.install(layout, packaged, appImage = false)
        assertFalse("the one an older version put there goes too", shortcut.exists())
    }

    @Test fun aRealDesktopFolderStillGetsItsShortcut() {
        val plain = layout()
        val desktop = File(plain.home, "Desktop").apply { mkdirs() }
        LinuxDesktopIntegration.install(LinuxDesktopIntegration.Layout(plain.home, plain.dataHome, desktop, plain.supportDirectory, null, plain.packagedMenuEntry), packaged, appImage = false)
        assertTrue(File(desktop, "FileApex.desktop").readText().contains("Exec=\"$packaged\" %U"))
    }
}
