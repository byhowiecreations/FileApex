package com.fileapex.update

import org.junit.Assert.assertEquals
import org.junit.Test

/** Install is offered for local packages on Android builds that may install; FileApex's own package takes the checked update path. */
class ApkInstallPolicyTest {
    private fun route(name: String, local: Boolean = true, android: Boolean = true, store: Boolean = false) =
        ApkInstallPolicy.route(name, isLocal = local, isAndroid = android, managedByStore = store)

    @Test fun anyOtherPackageInstallsAsAPackage() {
        assertEquals(ApkInstallRoute.Package, route("Signal.apk"))
        assertEquals(ApkInstallRoute.Package, route("tool.APK"))
    }

    @Test fun fileApexItselfGoesThroughTheUpdateChecks() {
        assertEquals(ApkInstallRoute.FileApexUpdate, route("FileApex-v0.23.0.apk"))
        assertEquals(ApkInstallRoute.FileApexUpdate, route("FileApex-v0.23.0 (1).apk"))
    }

    @Test fun nothingIsOfferedForOtherFilesRemoteFilesDesktopsOrStoreBuilds() {
        assertEquals(ApkInstallRoute.None, route("notes.txt"))
        assertEquals(ApkInstallRoute.None, route("Signal.apk", local = false))
        assertEquals(ApkInstallRoute.None, route("Signal.apk", android = false))
        assertEquals(ApkInstallRoute.None, route("Signal.apk", store = true))
        assertEquals(ApkInstallRoute.None, route("FileApex-v0.23.0.apk", store = true))
    }

    @Test fun tappingAPackageInstallsItButFileApexAsksForTheInstallCommand() {
        assertEquals(ApkTapAction.InstallPackage, ApkInstallPolicy.onTap("Signal.apk", managedByStore = false))
        assertEquals(ApkTapAction.ExplainInstall, ApkInstallPolicy.onTap("FileApex-v0.23.0.apk", managedByStore = false))
    }

    @Test fun storeBuildsOpenPackagesAndLeaveFileApexToTheStore() {
        assertEquals(ApkTapAction.Open, ApkInstallPolicy.onTap("Signal.apk", managedByStore = true))
        assertEquals(ApkTapAction.Ignore, ApkInstallPolicy.onTap("FileApex-v0.23.0.apk", managedByStore = true))
        assertEquals(ApkTapAction.Open, ApkInstallPolicy.onTap("photo.jpg", managedByStore = false))
    }
}
