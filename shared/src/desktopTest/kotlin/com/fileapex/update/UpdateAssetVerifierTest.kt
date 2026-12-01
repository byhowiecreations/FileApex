package com.fileapex.update

import java.io.File
import java.security.MessageDigest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class UpdateAssetVerifierTest {
    private val repoAsset = "https://github.com/byhowiecreations/FileApex/releases/download/v0.21.9/FileApex-v0.21.9.exe"

    @Test fun theAssetUrlFromTheReleaseMustBeOnThisRepositorysReleasePage() {
        assertTrue(UpdateAssetVerifier.isReleaseAssetUrl(repoAsset))
    }

    @Test fun anyOtherHostSchemeRepositoryOrSpoofIsRefusedAsTheAssetUrl() {
        listOf(
            "",
            "http://github.com/byhowiecreations/FileApex/releases/download/v1/a.exe",
            "https://github.com/someone-else/FileApex/releases/download/v1/a.exe",
            "https://github.com/byhowiecreations/Other/releases/download/v1/a.exe",
            "https://github.com/byhowiecreations/FileApex/archive/main.zip",
            "https://github.com.evil.example/byhowiecreations/FileApex/releases/download/v1/a.exe",
            "https://evil.example/github.com/byhowiecreations/FileApex/releases/download/v1/a.exe",
            "https://github.com@evil.example/byhowiecreations/FileApex/releases/download/v1/a.exe",
            "https://evil.example@github.com/byhowiecreations/FileApex/releases/download/v1/a.exe",
            "https://github.com:8443/byhowiecreations/FileApex/releases/download/v1/a.exe",
            "https://github.com/byhowiecreations/FileApex/releases/download/../../../../evil/x/releases/download/v1/a.exe",
            "https://github.com\\@evil.example/byhowiecreations/FileApex/releases/download/v1/a.exe",
            "ftp://github.com/byhowiecreations/FileApex/releases/download/v1/a.exe"
        ).forEach { assertFalse("accepted: $it", UpdateAssetVerifier.isReleaseAssetUrl(it)) }
    }

    @Test fun aDownloadMayLandOnGitHubsOwnStorageHostsOnly() {
        listOf(
            "https://github.com/byhowiecreations/FileApex/releases/download/v1/a.exe",
            "https://objects.githubusercontent.com/github-production-release-asset/1/a",
            "https://release-assets.githubusercontent.com/github-production-release-asset/1/a"
        ).forEach { assertTrue("refused: $it", UpdateAssetVerifier.isTrustedDownloadLanding(it)) }
        listOf(
            "http://objects.githubusercontent.com/a",
            "https://githubusercontent.com.evil.example/a",
            "https://evilgithubusercontent.com/a",
            "https://raw.githubusercontent.com/byhowiecreations/FileApex/main/a",
            "https://evil.example/a",
            "https://objects.githubusercontent.com@evil.example/a",
            ""
        ).forEach { assertFalse("accepted: $it", UpdateAssetVerifier.isTrustedDownloadLanding(it)) }
    }

    private val hashA = "68125b7eaba9a055a4b63e998c6a0eae11b7f8e654108411fbe8b210c4dd617e"
    private val hashB = "1d2ad4d64f4ccb747f7d817eced9cab1c7aa6ed328955de775d5b7c1c3bd70a1"
    private val notes = """
        ## Checksums (SHA-256)

        | Platform | File | SHA-256 |
        |---|---|---|
        | Windows | `FileApex-v0.21.9.exe` | `$hashA` |
        | macOS (Apple Silicon) | `FileApex-v0.21.9-Silicon.dmg` | `${hashB.uppercase()}` |
    """.trimIndent()

    @Test fun theHashComesFromTheRowOfTheSameFile() {
        assertEquals(hashA, UpdateAssetVerifier.expectedSha256(notes, "FileApex-v0.21.9.exe"))
        assertEquals(hashB, UpdateAssetVerifier.expectedSha256(notes, "FileApex-v0.21.9-Silicon.dmg"))
    }

    @Test fun aFileWithoutARowHasNoPublishedHash() {
        assertNull(UpdateAssetVerifier.expectedSha256(notes, "FileApex-v0.21.9-Intel.dmg"))
        assertNull(UpdateAssetVerifier.expectedSha256(notes, "FileApex-v0.21.9"))
        assertNull(UpdateAssetVerifier.expectedSha256(null, "FileApex-v0.21.9.exe"))
        assertNull(UpdateAssetVerifier.expectedSha256("", "FileApex-v0.21.9.exe"))
    }

    @Test fun aMalformedOrConflictingHashIsNotTrusted() {
        val short = "| Windows | `a.exe` | `${hashA.dropLast(1)}` |"
        val twice = "| Windows | `a.exe` | `$hashA` |\n| Windows | `a.exe` | `$hashB` |"
        val same = "| Windows | `a.exe` | `$hashA` |\n| Windows | `a.exe` | `$hashA` |"
        assertNull(UpdateAssetVerifier.expectedSha256(short, "a.exe"))
        assertNull(UpdateAssetVerifier.expectedSha256(twice, "a.exe"))
        assertEquals(hashA, UpdateAssetVerifier.expectedSha256(same, "a.exe"))
    }

    private fun file(bytes: ByteArray): File = File.createTempFile("asset", ".bin").also { it.deleteOnExit(); it.writeBytes(bytes) }

    private fun sha(bytes: ByteArray) = MessageDigest.getInstance("SHA-256").digest(bytes).joinToString("") { "%02x".format(it) }

    @Test fun aFileThatMatchesThePublishedHashPasses() {
        val bytes = ByteArray(4096) { (it % 251).toByte() }
        val table = "| Windows | `a.exe` | `${sha(bytes).uppercase()}` |"
        assertEquals(UpdateAssetVerifier.Result.Verified, UpdateAssetVerifier.verify(file(bytes).absolutePath, null, table, "a.exe"))
    }

    @Test fun aChangedFileIsAMismatch() {
        val bytes = ByteArray(4096) { (it % 251).toByte() }
        val table = "| Windows | `a.exe` | `${sha(bytes)}` |"
        val changed = bytes.copyOf().also { it[100] = (it[100] + 1).toByte() }
        assertEquals(UpdateAssetVerifier.Result.Mismatch, UpdateAssetVerifier.verify(file(changed).absolutePath, null, table, "a.exe"))
    }

    @Test fun noPublishedHashMeansTheFileIsNotInstalled() {
        val bytes = ByteArray(4096) { 7 }
        assertEquals(UpdateAssetVerifier.Result.NoPublishedHash, UpdateAssetVerifier.verify(file(bytes).absolutePath, null, "no table here", "a.exe"))
        assertEquals(UpdateAssetVerifier.Result.NoPublishedHash, UpdateAssetVerifier.verify(file(bytes).absolutePath, null, null, "a.exe"))
    }

    @Test fun gitHubsOwnDigestIsEnoughWithoutAnyReleaseNotesRow() {
        val bytes = ByteArray(4096) { (it % 241).toByte() }
        val digest = "sha256:" + sha(bytes).uppercase()
        assertEquals(UpdateAssetVerifier.Result.Verified, UpdateAssetVerifier.verify(file(bytes).absolutePath, digest, null, "a.exe"))
        assertEquals(UpdateAssetVerifier.Result.Verified, UpdateAssetVerifier.verify(file(bytes).absolutePath, digest, "no table here", "a.exe"))
    }

    @Test fun aFileThatDoesNotMatchGitHubsDigestIsAMismatch() {
        val bytes = ByteArray(4096) { (it % 241).toByte() }
        val digest = "sha256:" + sha(bytes)
        val changed = bytes.copyOf().also { it[7] = (it[7] + 1).toByte() }
        assertEquals(UpdateAssetVerifier.Result.Mismatch, UpdateAssetVerifier.verify(file(changed).absolutePath, digest, null, "a.exe"))
    }

    @Test fun theDigestAndTheNotesMayAgree() {
        val bytes = ByteArray(4096) { (it % 241).toByte() }
        val table = "| Windows | `a.exe` | `${sha(bytes)}` |"
        assertEquals(UpdateAssetVerifier.Result.Verified, UpdateAssetVerifier.verify(file(bytes).absolutePath, "sha256:" + sha(bytes), table, "a.exe"))
    }

    @Test fun aDigestAndANotesRowThatDisagreeStopTheInstallEvenIfTheFileMatchesOne() {
        val bytes = ByteArray(4096) { (it % 241).toByte() }
        val table = "| Windows | `a.exe` | `$hashA` |"
        assertEquals(UpdateAssetVerifier.Result.Conflict, UpdateAssetVerifier.verify(file(bytes).absolutePath, "sha256:" + sha(bytes), table, "a.exe"))
        val other = "| Windows | `a.exe` | `${sha(bytes)}` |"
        assertEquals(UpdateAssetVerifier.Result.Conflict, UpdateAssetVerifier.verify(file(bytes).absolutePath, "sha256:$hashA", other, "a.exe"))
    }

    @Test fun aDigestThatIsNotASha256IsIgnoredSoTheNotesRowDecides() {
        val bytes = ByteArray(4096) { (it % 241).toByte() }
        val table = "| Windows | `a.exe` | `${sha(bytes)}` |"
        listOf("", "sha256:", "sha512:" + "a".repeat(128), "sha256:" + hashA.dropLast(1), "md5:abc", hashA).forEach { odd ->
            assertEquals("digest: $odd", UpdateAssetVerifier.Result.Verified, UpdateAssetVerifier.verify(file(bytes).absolutePath, odd, table, "a.exe"))
            assertEquals("digest: $odd", UpdateAssetVerifier.Result.NoPublishedHash, UpdateAssetVerifier.verify(file(bytes).absolutePath, odd, null, "a.exe"))
        }
    }

    @Test fun theReleaseApiFieldIsReadFromTheAssetJson() {
        val json = kotlinx.serialization.json.Json { ignoreUnknownKeys = true }
        val asset = json.decodeFromString(GitHubReleaseAsset.serializer(), """{"name":"a.exe","browser_download_url":"https://x","size":5,"digest":"sha256:$hashA"}""")
        assertEquals("sha256:$hashA", asset.digest)
        val old = json.decodeFromString(GitHubReleaseAsset.serializer(), """{"name":"a.exe","browser_download_url":"https://x","size":5}""")
        assertNull(old.digest)
    }

    @Test fun aMissingFileIsUnreadable() {
        val table = "| Windows | `a.exe` | `$hashA` |"
        assertEquals(UpdateAssetVerifier.Result.Unreadable, UpdateAssetVerifier.verify("/nonexistent/fileapex-asset.bin", null, table, "a.exe"))
    }
}

/** The download path may not install anything before the address, the landing host and the hash have been checked. */
class AppUpdaterVerificationWiringTest {
    private val source = (File("src/commonMain/kotlin/com/fileapex/update/AppUpdater.kt").takeIf { it.isFile }
        ?: File("shared/src/commonMain/kotlin/com/fileapex/update/AppUpdater.kt")).readText()

    @Test fun theAddressIsCheckedBeforeTheDownloadStarts() {
        val body = source.substringAfter("suspend fun downloadAndInstall")
        assertTrue(body.indexOf("isReleaseAssetUrl") in 0 until body.indexOf("downloadToFile(offer.assetDownloadUrl"))
    }

    @Test fun theLandingHostIsCheckedBeforeAnyByteIsWritten() {
        val body = source.substringAfter("private suspend fun downloadToFile")
        assertTrue(body.indexOf("isTrustedDownloadLanding") in 0 until body.indexOf("SystemFileSystem.sink"))
    }

    @Test fun theHashIsCheckedBeforeTheFileIsMovedIntoPlaceOrInstalled() {
        val body = source.substringAfter("suspend fun downloadAndInstall")
        val check = body.indexOf("requirePublishedHash(partPath, offer)")
        assertTrue(check > 0)
        assertTrue(check < body.indexOf("replaceDownloadedFile(partPath, targetPath)"))
        assertTrue(check < body.indexOf("PlatformUpdateInstaller.installAndRelaunch(\n                localFilePath = finalTarget"))
    }

    @Test fun aFailedCheckDeletesThePartFile() {
        val body = source.substringAfter("private fun requirePublishedHash")
        assertTrue(body.indexOf("SystemFileSystem.delete(part)") in 0 until body.indexOf("error(AppI18n.t(failure))"))
    }

    @Test fun theOfferCarriesGitHubsDigestFromTheApiToTheCheck() {
        assertTrue(source.contains("assetDigest = asset.digest"))
        assertTrue(source.contains("UpdateAssetVerifier.verify(part.toString(), offer.assetDigest, offer.releaseNotes, offer.assetName)"))
    }

    @Test fun aPersistedOfferKeepsTheDigest() {
        val store = (File("src/jvmCommon/kotlin/com/fileapex/update/PendingUpdateStore.jvm.kt").takeIf { it.isFile }
            ?: File("shared/src/jvmCommon/kotlin/com/fileapex/update/PendingUpdateStore.jvm.kt")).readText()
        assertTrue(store.contains("KEY_ASSET_DIGEST, offer.assetDigest.orEmpty())"))
        assertTrue(store.contains("assetDigest = store.trimmed(KEY_ASSET_DIGEST)"))
    }

    private fun repoText(path: String): String =
        (File(path).takeIf { it.isFile } ?: File("shared/$path").takeIf { it.isFile } ?: File("../$path")).readText()

    @Test fun anAppSentDirectlyFromAnotherDeviceIsInstalledWithoutAnyGitHubCheck() {
        val android = repoText("src/androidMain/kotlin/com/fileapex/update/BulletinApkUpdateCoordinator.android.kt")
        assertFalse(android.contains("UpdateAssetVerifier"))
        assertFalse(android.contains("AppUpdater"))
        assertTrue(android.contains("PlatformUpdateInstaller.installAndRelaunch("))
    }

    @Test fun anOfferWithALocalFileInstallsBeforeTheGitHubUrlAndHashChecksCanApply() {
        val body = source.substringAfter("suspend fun downloadAndInstall")
        val local = body.indexOf("PlatformUpdateInstaller.installAndRelaunch(\n                    localFilePath = localPath")
        assertTrue(local > 0)
        assertTrue(local < body.indexOf("isReleaseAssetUrl"))
        assertTrue(local < body.indexOf("requirePublishedHash("))
    }
}
