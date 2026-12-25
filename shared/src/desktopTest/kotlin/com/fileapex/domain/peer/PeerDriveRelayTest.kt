package com.fileapex.domain.peer

import java.io.File
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** The iPhone app has no Google Drive, so a file for it never goes there and never opens a Google sign-in. */
class PeerDriveRelayTest {
    @Test fun onlyAnIphoneOrIpadCannotReceiveThroughDrive() {
        for (os in listOf("iOS", "ios 27.2", "iPadOS")) assertFalse(os, PeerPlatform.receivesThroughDrive(os))
        assertFalse(PeerPlatform.receivesThroughDrive("", "iOS"))
        for (os in listOf("Android", "macOS", "Windows", "Linux", "")) assertTrue(os, PeerPlatform.receivesThroughDrive(os))
    }

    @Test fun onlyAnIphoneOrIpadMustAnswerBeforeASend() {
        for (os in listOf("iOS", "iPadOS")) assertTrue(os, PeerPlatform.mustAnswerBeforeSending(os))
        for (os in listOf("Android", "macOS", "Windows", "Linux", "")) assertFalse(os, PeerPlatform.mustAnswerBeforeSending(os))
    }

    @Test fun theQueueAsksBeforeItUsesDrive() {
        val drain = File("src/commonMain/kotlin/com/fileapex/domain/transfer/TransferQueueCoordinator.kt").readText().substringAfter("private suspend fun drainOne")
        val drive = drain.substringAfter("val offLanIds =").substringBefore("dao.upsert(")
        assertTrue(drive, drive.contains("receivesThroughDrive(") && drive.contains("shouldAttempt(routableTargets.size, offLanIds.size, driveAccountLinked)"))
    }
}
