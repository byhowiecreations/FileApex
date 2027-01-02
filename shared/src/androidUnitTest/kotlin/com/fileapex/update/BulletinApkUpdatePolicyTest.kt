package com.fileapex.update

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class BulletinApkUpdatePolicyTest {

    @Test
    fun browsingOrPickingAPackageDoesNotInstallIt() {
        assertFalse(BulletinApkUpdatePolicy.installsWhenOpening("FileApex-v0.19.7.apk", receivedFromPeer = false))
        assertTrue(BulletinApkUpdatePolicy.installsWhenOpening("FileApex-v0.19.7.apk", receivedFromPeer = true))
        assertFalse(BulletinApkUpdatePolicy.installsWhenOpening("notes.txt", receivedFromPeer = true))
    }

    @Test
    fun matchesValidFileApexApkPattern() {
        assertTrue(BulletinApkUpdatePolicy.matchesAutoUpdateApk("FileApex-v0.9.8a.apk"))
        assertTrue(BulletinApkUpdatePolicy.matchesAutoUpdateApk("FileApex-v1.0.0.apk"))
        assertTrue(BulletinApkUpdatePolicy.matchesAutoUpdateApk("FileApex-v12.34.56.apk"))
        assertTrue(BulletinApkUpdatePolicy.matchesAutoUpdateApk("FileApex-v0.9.7a.apk"))
        assertTrue(BulletinApkUpdatePolicy.matchesAutoUpdateApk("FileApex-v2.1.0BETA.apk"))
        assertTrue(BulletinApkUpdatePolicy.matchesAutoUpdateApk("FileApex-v0.10.10d (1).apk"))
        assertTrue(BulletinApkUpdatePolicy.matchesAutoUpdateApk("FileApex-v1.2.3 (42).apk"))
    }

    @Test
    fun rejectsNonMatchingFilesAndApks() {
        assertFalse(BulletinApkUpdatePolicy.matchesAutoUpdateApk(null))
        assertFalse(BulletinApkUpdatePolicy.matchesAutoUpdateApk(""))
        assertFalse(BulletinApkUpdatePolicy.matchesAutoUpdateApk("   "))
        assertFalse(BulletinApkUpdatePolicy.matchesAutoUpdateApk("app-debug.apk"))
        assertFalse(BulletinApkUpdatePolicy.matchesAutoUpdateApk("FileApex-0.9.8.apk")) // missing 'v'
        assertFalse(BulletinApkUpdatePolicy.matchesAutoUpdateApk("FileApex-v1.0.apk")) // 2 digits instead of 3
        assertFalse(BulletinApkUpdatePolicy.matchesAutoUpdateApk("FileApex-v1.0.0.zip"))
        assertFalse(BulletinApkUpdatePolicy.matchesAutoUpdateApk("FileApex-v1.0.0.dmg"))
        assertFalse(BulletinApkUpdatePolicy.matchesAutoUpdateApk(".DS_Store"))
        assertFalse(BulletinApkUpdatePolicy.matchesAutoUpdateApk("FileApex-v1.0.0-release.apk"))
        assertFalse(BulletinApkUpdatePolicy.matchesAutoUpdateApk("FileApex-v1.0.0.apk.part"))
        assertFalse(BulletinApkUpdatePolicy.matchesAutoUpdateApk("FileApex-v12.34.56rc1.apk")) // 'rc1' has digit after 3rd number
    }

    @Test
    fun extractsVersionProperly() {
        assertEquals("v0.9.8a", BulletinApkUpdatePolicy.extractVersionFromApkName("FileApex-v0.9.8a.apk"))
        assertEquals("v1.0.0", BulletinApkUpdatePolicy.extractVersionFromApkName("FileApex-v1.0.0.apk"))
        assertEquals("v2.1.0BETA", BulletinApkUpdatePolicy.extractVersionFromApkName("FileApex-v2.1.0BETA.apk"))
        assertEquals("v0.10.10d", BulletinApkUpdatePolicy.extractVersionFromApkName("FileApex-v0.10.10d (1).apk"))
        assertNull(BulletinApkUpdatePolicy.extractVersionFromApkName("app-debug.apk"))
    }

    @Test
    fun shouldAutoUpdateChecksNoteAndSignatureStatus() {
        assertTrue(BulletinApkUpdatePolicy.shouldAutoUpdateNote("FileApex-v0.9.9a.apk", "note-1", 1000L, 5000L))
        
        val sig = BulletinApkUpdatePolicy.buildFileSignature("FileApex-v0.9.9a.apk", 5000L, 1000L)
        PendingUpdateStore.markProcessedNote("note-1", 1000L, sig)
        
        // Same noteId or signature -> already processed
        assertFalse(BulletinApkUpdatePolicy.shouldAutoUpdateNote("FileApex-v0.9.9a.apk", "note-1", 1000L, 5000L))
        
        // New note with different noteId and newer timestamp -> should update even for same version
        assertTrue(BulletinApkUpdatePolicy.shouldAutoUpdateNote("FileApex-v0.9.9a.apk", "note-2", 2000L, 5050L))
        
        // Recalling note-1 cleans up tracker
        PendingUpdateStore.removeProcessedNote("note-1")
        PendingUpdateStore.removeProcessedFile(sig)
        assertTrue(BulletinApkUpdatePolicy.shouldAutoUpdateNote("FileApex-v0.9.9a.apk", "note-1", 3000L, 5000L))
    }

    @Test
    fun saveNullDoesNotClearProcessedTracking() {
        val sig = BulletinApkUpdatePolicy.buildFileSignature("FileApex-v0.9.10a.apk", 6000L, 2000L)
        PendingUpdateStore.markProcessedNote("note-preserved", 2000L, sig)
        
        // Clearing pending offer must NOT wipe processed note tracking
        PendingUpdateStore.save(null)
        
        assertFalse(BulletinApkUpdatePolicy.shouldAutoUpdateNote("FileApex-v0.9.10a.apk", "note-preserved", 2000L, 6000L))
        assertNull(PendingUpdateStore.load())
    }

    @Test
    fun updateInFlightTracksNoteId() {
        assertFalse(BulletinApkUpdateCoordinator.isUpdateInFlight(""))
        assertFalse(BulletinApkUpdateCoordinator.isUpdateInFlight("note-flight-test"))
    }

    @Test
    fun noteInstallStatusTracksAndSuppressesAutoUpdate() {
        val noteId = "note-install-test-123"
        val fileName = "FileApex-v0.9.13a.apk"
        assertNull(PendingUpdateStore.getNoteInstallStatus(noteId))
        assertFalse(PendingUpdateStore.isNoteInstalled(noteId))

        PendingUpdateStore.setNoteInstallStatus(noteId, "NOT_INSTALLED")
        assertEquals("NOT_INSTALLED", PendingUpdateStore.getNoteInstallStatus(noteId))
        assertFalse(PendingUpdateStore.isNoteInstalled(noteId))
        assertFalse(BulletinApkUpdatePolicy.shouldAutoUpdateNote(fileName, noteId, 5000L, 1024L))

        PendingUpdateStore.setNoteInstallStatus(noteId, "INSTALLED")
        assertEquals("INSTALLED", PendingUpdateStore.getNoteInstallStatus(noteId))
        assertTrue(PendingUpdateStore.isNoteInstalled(noteId))
        assertFalse(BulletinApkUpdatePolicy.shouldAutoUpdateNote(fileName, noteId, 5000L, 1024L))

        PendingUpdateStore.setLastAttemptedNoteId(noteId)
        assertEquals(noteId, PendingUpdateStore.getLastAttemptedNoteId())
        PendingUpdateStore.setLastAttemptedNoteId("")
        assertEquals("", PendingUpdateStore.getLastAttemptedNoteId())
    }

    @Test
    fun transactionInstallStatusTracksAndSuppressesAutoUpdate() {
        val txId = "tx-install-test-456"
        val fileName = "FileApex-v0.10.10d.apk"
        assertNull(PendingUpdateStore.getTransactionInstallStatus(txId))
        assertFalse(PendingUpdateStore.isTransactionInstalled(txId))

        // New transaction -> auto-update allowed
        assertTrue(BulletinApkUpdatePolicy.shouldAutoUpdateDirectFile(fileName, 1024L, 1000L, transactionId = txId))

        PendingUpdateStore.setTransactionInstallStatus(txId, "INSTALLING")
        assertEquals("INSTALLING", PendingUpdateStore.getTransactionInstallStatus(txId))
        assertFalse(PendingUpdateStore.isTransactionInstalled(txId))

        PendingUpdateStore.setTransactionInstallStatus(txId, "INSTALLED")
        assertEquals("INSTALLED", PendingUpdateStore.getTransactionInstallStatus(txId))
        assertTrue(PendingUpdateStore.isTransactionInstalled(txId))
        // Installed transaction -> suppressed
        assertFalse(BulletinApkUpdatePolicy.shouldAutoUpdateDirectFile(fileName, 1024L, 1000L, transactionId = txId))

        PendingUpdateStore.setLastAttemptedTransactionId(txId)
        assertEquals(txId, PendingUpdateStore.getLastAttemptedTransactionId())
        PendingUpdateStore.setLastAttemptedTransactionId("")
        assertEquals("", PendingUpdateStore.getLastAttemptedTransactionId())
    }

    @Test
    fun testDeleteUpdateApkAndCompleteTransaction() {
        val tempDir = java.io.File(System.getProperty("java.io.tmpdir"), "test_apk_cleanup_${System.currentTimeMillis()}")
        tempDir.mkdirs()
        try {
            val apkFile = java.io.File(tempDir, "FileApex-v0.10.10d.apk")
            apkFile.writeText("dummy apk content")
            val otherFile = java.io.File(tempDir, "OtherFile.txt")
            otherFile.writeText("do not delete")

            val txId = "tx-cleanup-test-1"
            com.fileapex.network.TransferTransactionJournal.recordCompleted(
                transactionId = txId,
                senderDeviceId = "sender-test",
                targetPath = apkFile.absolutePath,
                finalPath = apkFile.absolutePath,
                byteSize = apkFile.length(),
                timestampEpochMs = 12345L
            )
            PendingUpdateStore.setLastAttemptedTransactionId(txId)
            PendingUpdateStore.setTransactionInstallStatus(txId, "INSTALLING")

            assertTrue(apkFile.exists())
            assertTrue(otherFile.exists())

            // Execute deleteUpdateApkAndCompleteTransaction
            val success = PendingUpdateStore.deleteUpdateApkAndCompleteTransaction(txId)
            assertTrue(success)

            // Verify the specific APK file is deleted
            assertFalse(apkFile.exists())
            // Verify other files are untouched
            assertTrue(otherFile.exists())

            // Verify marked INSTALLED and lastAttempted cleared
            assertTrue(PendingUpdateStore.isTransactionInstalled(txId))
            assertTrue(com.fileapex.network.TransferTransactionJournal.isInstalled(txId))
            assertEquals("", PendingUpdateStore.getLastAttemptedTransactionId())
        } finally {
            tempDir.deleteRecursively()
        }
    }

    @Test
    fun tappingAnyOtherPackageHandsItToTheSystemInstaller() {
        assertTrue(BulletinApkUpdatePolicy.installsOnUserTap("app-release.apk"))
        assertTrue(BulletinApkUpdatePolicy.installsOnUserTap("Signal.APK"))
        assertTrue(BulletinApkUpdatePolicy.installsOnUserTap("/storage/emulated/0/Download/some tool (1).apk"))
        assertFalse(BulletinApkUpdatePolicy.installsOnUserTap("notes.txt"))
        assertFalse(BulletinApkUpdatePolicy.installsOnUserTap("archive.apk.zip"))
        assertFalse(BulletinApkUpdatePolicy.installsOnUserTap("app.apk.part"))
        assertFalse(BulletinApkUpdatePolicy.installsOnUserTap(""))
        assertFalse(BulletinApkUpdatePolicy.installsOnUserTap(null))
    }

    @Test
    fun fileApexReleasePackagesKeepTheirOwnUpdatePath() {
        assertFalse(BulletinApkUpdatePolicy.installsOnUserTap("FileApex-v0.21.15.apk"))
    }

    @Test
    fun aPackageFromAPeerNeverShowsTheDownloadSheetWhenPermissionIsGranted() {
        assertFalse(BulletinApkUpdatePolicy.showsSheetOnResume(offerIsLocalFile = true, canInstallPackages = true))
        assertTrue(BulletinApkUpdatePolicy.showsSheetOnResume(offerIsLocalFile = true, canInstallPackages = false))
        assertTrue(BulletinApkUpdatePolicy.showsSheetOnResume(offerIsLocalFile = false, canInstallPackages = true))
        assertTrue(BulletinApkUpdatePolicy.showsSheetOnResume(offerIsLocalFile = false, canInstallPackages = false))
    }

    private val phone64 = listOf("arm64-v8a", "armeabi-v7a", "armeabi")
    private val phone32 = listOf("armeabi-v7a", "armeabi")

    @Test
    fun oldAndNewPhoneNamesAreUpdatesForThatProcessorOnly() {
        for (name in listOf("FileApex-v0.25.0.apk", "FileApex-v0.25.0-arm64-v8a.apk", "FileApex-v0.25.0-arm64-v8a (1).apk")) {
            assertTrue(name, BulletinApkUpdatePolicy.matchesAutoUpdateApk(name, phone64))
            assertFalse(name, BulletinApkUpdatePolicy.matchesAutoUpdateApk(name, phone32))
        }
        val small = "FileApex-v0.25.0-armeabi-v7a.apk"
        assertTrue(BulletinApkUpdatePolicy.matchesAutoUpdateApk(small, phone32))
        assertFalse(BulletinApkUpdatePolicy.matchesAutoUpdateApk(small, phone64))
        assertFalse(BulletinApkUpdatePolicy.installsWhenOpening(small, receivedFromPeer = true, deviceAbis = phone64))
    }

    @Test
    fun watchStoreAndDebugPackagesNeverStartAnUpdate() {
        for (suffix in listOf("watch", "play", "fdroid", "debug", "x86_64")) {
            val name = "FileApex-v0.25.0-$suffix.apk"
            assertFalse(name, BulletinApkUpdatePolicy.matchesAutoUpdateApk(name, phone64))
            assertFalse(name, BulletinApkUpdatePolicy.matchesAutoUpdateApk(name, phone32))
            assertFalse(name, BulletinApkUpdatePolicy.isReleaseApk(name))
        }
    }

    @Test
    fun aReleasePackageForAnotherProcessorStillInstallsOnlyThroughTheUpdateChecks() {
        val small = "FileApex-v0.25.0-armeabi-v7a.apk"
        assertTrue(BulletinApkUpdatePolicy.isReleaseApk(small))
        assertFalse(BulletinApkUpdatePolicy.installsOnUserTap(small))
        assertEquals(
            ApkInstallRoute.FileApexUpdate,
            ApkInstallPolicy.route(small, isLocal = true, isAndroid = true, managedByStore = false)
        )
    }

    @Test
    fun theVersionLeavesOutTheProcessorName() {
        assertEquals("v0.25.0", BulletinApkUpdatePolicy.extractVersionFromApkName("FileApex-v0.25.0-arm64-v8a.apk"))
        assertEquals("v0.19.9a", BulletinApkUpdatePolicy.extractVersionFromApkName("FileApex-v0.19.9a-armeabi-v7a (2).apk"))
    }
}
