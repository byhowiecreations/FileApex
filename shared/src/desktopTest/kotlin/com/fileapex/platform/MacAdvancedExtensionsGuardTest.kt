package com.fileapex.platform

import java.io.File
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Guards the Developer-ID-gated macOS extensions (AppIntents and WidgetKit) and ensures no FileProvider
 * extension is bundled alongside FileApexFinderMenu (Finder forcibly disables FinderSync when both exist).
 */
class MacAdvancedExtensionsGuardTest {
    private val embedScript = File("../macos/scripts/embed_extensions.sh").readText()
    private val signDevIdScript = File("../macos/scripts/sign_developer_id.sh").readText()

    @Test fun intentsExtensionFilesAndEntitlementsExist() {
        val swift = File("../macos/IntentsExtension/FileApexIntentsExtension.swift")
        val plist = File("../macos/IntentsExtension/Info.plist")
        val ents = File("../macos/IntentsExtension/IntentsExtension.entitlements")
        assertTrue(swift.isFile && plist.isFile && ents.isFile)
        val src = swift.readText()
        assertTrue(src.contains("SendFileToDeviceIntent"))
        assertTrue(src.contains("PostToBulletinIntent"))
        assertTrue(src.contains("SendClipboardToDeviceIntent"))
        assertTrue(src.contains("AppShortcutsProvider"))
        assertTrue(ents.readText().contains("75R57SAG7F.group.com.fileapex"))
    }

    @Test fun widgetExtensionFilesAndEntitlementsExist() {
        val swift = File("../macos/WidgetExtension/FileApexWidgetBundle.swift")
        val plist = File("../macos/WidgetExtension/Info.plist")
        val ents = File("../macos/WidgetExtension/WidgetExtension.entitlements")
        assertTrue(swift.isFile && plist.isFile && ents.isFile)
        val src = swift.readText()
        assertTrue(src.contains("PairedDevicesWidget"))
        assertTrue(src.contains("BulletinBoardWidget"))
        assertTrue(plist.readText().contains("com.apple.widgetkit-extension"))
        assertTrue(ents.readText().contains("75R57SAG7F.group.com.fileapex"))
    }

    @Test fun fileProviderIsNotBundledAlongsideFinderMenu() {
        assertFalse("FileProviderExtension must not exist alongside FileApexFinderMenu", File("../macos/FileProviderExtension").exists())
        assertFalse("sign_developer_id.sh must not sign FileApexFileProviderExtension", signDevIdScript.contains("FileApexFileProviderExtension.appex"))
    }

    @Test fun buildEmbedAndSignScriptsGateAdvancedExtensionsOnDeveloperIdMode() {
        val buildAdv = File("../macos/scripts/build_advanced_extensions.sh")
        assertTrue("build_advanced_extensions.sh missing", buildAdv.isFile)
        assertTrue("embed_extensions.sh must call build_advanced_extensions.sh", embedScript.contains("build_advanced_extensions.sh"))
        for (name in listOf("FileApexIntentsExtension.appex", "FileApexWidgetExtension.appex")) {
            assertTrue("sign_developer_id.sh must sign $name when present", signDevIdScript.contains(name))
        }
    }
}
