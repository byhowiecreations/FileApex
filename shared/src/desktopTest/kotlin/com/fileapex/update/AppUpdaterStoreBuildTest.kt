package com.fileapex.update

import com.fileapex.di.FileApexServices
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test

/** Play and F-Droid builds are updated by their store: the GitHub download, checksum and install path must never run there. */
class AppUpdaterStoreBuildTest {
    private val offer = PendingUpdateOffer(
        remoteVersion = "v9.9.9",
        releaseTitle = null,
        releaseNotes = null,
        assetName = "FileApex-v9.9.9.apk",
        assetDownloadUrl = "https://github.com/byhowiecreations/FileApex/releases/download/v9.9.9/FileApex-v9.9.9.apk",
        assetSizeBytes = 10L
    )

    @After fun reset() {
        FileApexServices.isPlayStoreBuild = false
        FileApexServices.isFdroidBuild = false
    }

    private fun refused(block: suspend () -> Unit) {
        try {
            runBlocking { block() }
            fail("the in-app updater ran in a store build")
        } catch (expected: IllegalStateException) {
            assertTrue(expected.message.orEmpty(), expected.message.orEmpty().contains("store"))
        }
    }

    @Test fun thePlayBuildNeverChecksOrInstallsFromGitHub() {
        FileApexServices.isPlayStoreBuild = true
        refused { AppUpdater.probeForUpdates() }
        refused { AppUpdater.downloadAndInstall(offer) }
    }

    @Test fun theFdroidBuildNeverChecksOrInstallsFromGitHub() {
        FileApexServices.isFdroidBuild = true
        refused { AppUpdater.probeForUpdates() }
        refused { AppUpdater.downloadAndInstall(offer) }
    }
}
