package com.fileapex.platform

import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Guards macOS Dock drop / Open With (CFBundleDocumentTypes), macOS Services / Finder Quick Actions (NSServices),
 * and their Swift-to-Kotlin bridge wiring.
 */
class MacOsIntegrationsGuardTest {
    private val buildGradle = File("../composeApp/build.gradle.kts").readText()
    private val trayBuildScript = File("../macos/scripts/build_tray_bridge.sh").readText()
    private val lifecycleSwift = File("../macos/Tray/MacApplicationLifecycle.swift").readText()
    private val trayBridgeSwift = File("../macos/Tray/FileApexTrayBridge.swift").readText()
    private val trayNativeKt = File("../shared/src/desktopMain/kotlin/com/fileapex/platform/DesktopMacTrayNative.kt").readText()

    @Test fun infoPlistDeclaresDocumentTypesForDockDropAndOpenWith() {
        assertTrue("CFBundleDocumentTypes missing", buildGradle.contains("<key>CFBundleDocumentTypes</key>"))
        assertTrue("public.item missing", buildGradle.contains("<string>public.item</string>"))
        assertTrue("public.folder missing", buildGradle.contains("<string>public.folder</string>"))
        assertTrue("LSHandlerRank must be Alternate so FileApex never hijacks defaults", buildGradle.contains("<string>Alternate</string>"))
    }

    @Test fun infoPlistDeclaresMacServicesForSendAndBulletin() {
        assertTrue("NSServices missing", buildGradle.contains("<key>NSServices</key>"))
        assertTrue("sendFilesService message missing", buildGradle.contains("<string>sendFilesService</string>"))
        assertTrue("postBulletinService message missing", buildGradle.contains("<string>postBulletinService</string>"))
        assertTrue("NSSendFileTypes missing", buildGradle.contains("<key>NSSendFileTypes</key>"))
    }

    @Test fun swiftServicesProviderIsBuiltAndRegisteredOnLifecycleInstall() {
        val providerFile = File("../macos/Tray/MacServicesProvider.swift")
        assertTrue("MacServicesProvider.swift missing", providerFile.isFile)
        val swift = providerFile.readText()
        assertTrue(swift.contains("func sendFilesService("))
        assertTrue(swift.contains("func postBulletinService("))
        assertTrue("build_tray_bridge.sh must compile MacServicesProvider.swift", trayBuildScript.contains("MacServicesProvider.swift"))
        assertTrue("MacApplicationLifecycle must set NSApp.servicesProvider", lifecycleSwift.contains("servicesProvider = MacServicesProvider.shared"))
    }

    @Test fun nativeServiceCallbackMatchesAcrossSwiftAndKotlin() {
        val symbol = "fileapex_tray_set_service_send_files_callback"
        assertTrue("Swift export missing: $symbol", trayBridgeSwift.contains("@_cdecl(\"$symbol\")"))
        assertTrue("Kotlin JNA declaration missing: $symbol", trayNativeKt.contains("fun $symbol("))
    }

    @Test fun decodeServiceFilePathsJsonHandlesValidAndInvalidPayloads() {
        assertEquals(
            listOf("/Users/cliff/a.txt", "/Users/cliff/folder with spaces/b.pdf"),
            DesktopMacTrayBridge.decodeServiceFilePathsJson("""["/Users/cliff/a.txt", "", "/Users/cliff/folder with spaces/b.pdf"]""")
        )
        assertEquals(emptyList<String>(), DesktopMacTrayBridge.decodeServiceFilePathsJson(""))
        assertEquals(emptyList<String>(), DesktopMacTrayBridge.decodeServiceFilePathsJson("not-json"))
    }
}
