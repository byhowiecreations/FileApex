package com.fileapex.platform

import java.io.File
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Guards the FileApex top-level Finder right-click submenu extension (FileApexFinderMenu.appex)
 * across both Developer ID and self-signed modes.
 */
class MacFinderMenuGuardTest {
    private val menuSource = File("../macos/FinderMenuExtension/FileApexFinderMenu.swift").readText()
    private val embedScript = File("../macos/scripts/embed_extensions.sh").readText()
    private val signDevIdScript = File("../macos/scripts/sign_developer_id.sh").readText()
    private val buildGradle = File("../composeApp/build.gradle.kts").readText()
    private val registrarKt = File("../shared/src/desktopMain/kotlin/com/fileapex/platform/MacOsExtensionRegistrar.kt").readText()

    @Test fun finderMenuExtensionSourcePlistAndDualEntitlementsExist() {
        val swift = File("../macos/FinderMenuExtension/FileApexFinderMenu.swift")
        val plist = File("../macos/FinderMenuExtension/Info.plist")
        val selfEnts = File("../macos/FinderMenuExtension/FinderMenuExtension.entitlements")
        val devEnts = File("../macos/FinderMenuExtension/FinderMenuExtensionDeveloperId.entitlements")
        val buildScript = File("../macos/scripts/build_finder_menu.sh")

        assertTrue(swift.isFile && plist.isFile && selfEnts.isFile && devEnts.isFile && buildScript.isFile)
        val src = swift.readText()
        assertTrue(src.contains("FIFinderSync"))
        assertTrue(src.contains("menu(for menuKind: FIMenuKind)"))
        assertTrue(plist.readText().contains("com.apple.FinderSync"))
        assertTrue(plist.readText().contains("com.fileapex.FinderMenu"))
        assertTrue("self-signed entitlements must keep temporary-exception", selfEnts.readText().contains("temporary-exception"))
        assertTrue("developer-id entitlements must use App Group", devEnts.readText().contains("75R57SAG7F.group.com.fileapex"))
        assertTrue("developer-id entitlements must allow read-only local-api.json lookup", devEnts.readText().contains("temporary-exception.files.home-relative-path.read-only"))
        assertFalse("developer-id entitlements must not request read-write temporary-exception", devEnts.readText().contains("temporary-exception.files.home-relative-path.read-write"))
    }

    /** Finder hands the clicked item back as a copy that can lose representedObject, so a device is found again by its tag. */
    @Test fun clickedDeviceIsFoundByTagNotByRepresentedObject() {
        assertFalse("representedObject can be gone when the click arrives", menuSource.contains("representedObject"))
        assertTrue("each device row must carry its tag", menuSource.contains("item.tag = targets.tag(for: device.deviceId)"))
        assertTrue("the click must look the device up by tag", menuSource.contains("targets.deviceId(forTag: sender.tag)"))
    }

    /** The sandboxed menu has no grant to look at the selected files; the app reads and checks them. */
    @Test fun menuDoesNotLookAtTheFilesItself() {
        assertFalse(menuSource.contains("regularFileURLs"))
        assertFalse(menuSource.contains("fileExists"))
    }

    @Test fun aSendOrPostThatFailsIsShown() {
        assertFalse("a failed request must not be swallowed", Regex("""try\? await FileApexLocalApi\.(send|postBulletin)""").containsMatchIn(menuSource))
        assertTrue("an answer of not ok must be shown", menuSource.contains("reply.ok"))
        assertTrue(menuSource.contains("showFailure("))
    }

    @Test fun finderMenuIsEmbeddedSignedAndRegisteredInBothModes() {
        assertTrue("embed_extensions.sh must build and embed FileApexFinderMenu.appex", embedScript.contains("build_finder_menu.sh"))
        assertTrue("embed_extensions.sh must select DeveloperId entitlements when not self-signed", embedScript.contains("FinderMenuExtensionDeveloperId.entitlements"))
        assertTrue("composeApp/build.gradle.kts must sign FileApexFinderMenu.appex in self-signed mode", buildGradle.contains("FileApexFinderMenu.appex"))
        assertTrue("sign_developer_id.sh must sign FileApexFinderMenu.appex in developer-id mode", signDevIdScript.contains("FileApexFinderMenu.appex"))
        assertTrue("MacOsExtensionRegistrar must register com.fileapex.FinderMenu", registrarKt.contains("com.fileapex.FinderMenu"))
    }
}
