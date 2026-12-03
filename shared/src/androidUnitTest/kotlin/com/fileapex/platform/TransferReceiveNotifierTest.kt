package com.fileapex.platform

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class TransferReceiveNotifierTest {

    @Test
    fun aSingleReceivedPackageInstallsFromTheNotification() {
        assertEquals(
            "/data/Download/tool.apk",
            packageToInstallFromNotification(listOf("tool.apk"), listOf("/data/Download/tool.apk"), managedByStore = false)
        )
    }

    @Test
    fun nothingInstallsFromTheNotificationUnlessOnePackageWasReceived() {
        assertNull(packageToInstallFromNotification(listOf("a.apk", "b.apk"), listOf("/a.apk", "/b.apk"), false))
        assertNull(packageToInstallFromNotification(listOf("notes.txt"), listOf("/notes.txt"), false))
        assertNull(packageToInstallFromNotification(listOf("tool.apk"), emptyList(), false))
        assertNull(packageToInstallFromNotification(listOf("FileApex-v0.21.16.apk"), listOf("/FileApex-v0.21.16.apk"), false))
    }

    @Test
    fun storeBuildsNeverInstallFromTheNotification() {
        assertNull(packageToInstallFromNotification(listOf("tool.apk"), listOf("/tool.apk"), managedByStore = true))
    }
}
