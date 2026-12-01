package com.fileapex.platform

import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Android may back up one small file (whether a Google account is linked, its email and uid) and nothing else: no
 * database, key, token or PIN. Plain HTTP stays allowed at the platform level only because the peer client's OkHttp
 * URLs read `http://` while its socket factory runs TLS; the network security config cannot name LAN address ranges,
 * so this test pins that nothing else uses the platform HTTP stack.
 */
class AndroidBackupAndNetworkPolicyGuardTest {
    private fun repoFile(path: String): File =
        File(path).takeIf { it.isFile || it.isDirectory } ?: File("..").resolve(path)

    private val app = "composeApp/src/androidMain"
    private val allowed = setOf("sharedpref:fileapex_google_backup.xml")

    private fun includes(path: String): List<String> =
        Regex("""<include\s+[^>]*domain="([^"]+)"[^>]*path="([^"]+)"""").findAll(repoFile(path).readText())
            .map { "${it.groupValues[1]}:${it.groupValues[2]}" }.toList()

    @Test fun theLegacyBackupRulesIncludeOnlyTheGoogleLinkFile() {
        assertEquals(allowed.toList(), includes("$app/res/xml/backup_rules.xml"))
        assertFalse(repoFile("$app/res/xml/backup_rules.xml").readText().contains("<exclude"))
    }

    @Test fun theDataExtractionRulesIncludeOnlyTheGoogleLinkFileForCloudBackupAndDeviceTransfer() {
        val text = repoFile("$app/res/xml/data_extraction_rules.xml").readText()
        val cloud = text.substringAfter("<cloud-backup>").substringBefore("</cloud-backup>")
        val transfer = text.substringAfter("<device-transfer>").substringBefore("</device-transfer>")
        listOf(cloud, transfer).forEach { section ->
            val found = Regex("""<include\s+[^>]*domain="([^"]+)"[^>]*path="([^"]+)"""").findAll(section).map { "${it.groupValues[1]}:${it.groupValues[2]}" }.toSet()
            assertEquals(allowed, found)
        }
        assertEquals(2, includes("$app/res/xml/data_extraction_rules.xml").size)
    }

    @Test fun theLinkFileIsWrittenWithOnlyTheLinkFlagEmailAndUid() {
        val source = repoFile("shared/src/androidMain/kotlin/com/fileapex/data/settings/AppSettings.android.kt").readText()
        assertEquals("only one place writes the backup file", 1, Regex("""backup\.edit\(\)""").findAll(source).count())
        val body = source.substringAfter("private fun writeGoogleBackup").substringBefore("\n}\n")
        val keys = Regex("""BaseAppSettings\.(KEY_[A-Z_]+)""").findAll(body).map { it.groupValues[1] }.toSet()
        assertEquals(setOf("KEY_GOOGLE", "KEY_GOOGLE_EMAIL", "KEY_GOOGLE_UID"), keys)
        assertFalse(Regex("TOKEN|SECRET|PRIVATE|PIN|PASSWORD|AUTH_KEY").containsMatchIn(body))
    }

    @Test fun backupStaysOnlyThroughTheIncludeListsAndTheAgentStoresNothingItself() {
        val manifest = repoFile("$app/AndroidManifest.xml").readText()
        assertTrue(manifest.contains("""android:fullBackupOnly="true""""))
        assertTrue(manifest.contains("""android:dataExtractionRules="@xml/data_extraction_rules""""))
        assertTrue(manifest.contains("""android:fullBackupContent="@xml/backup_rules""""))
        val agent = repoFile("shared/src/androidMain/kotlin/com/fileapex/cloud/FileApexBackupAgent.kt").readText()
        assertTrue(agent.contains("data: BackupDataOutput?,\n        newState: ParcelFileDescriptor?\n    ) = Unit"))
    }

    @Test fun noFlavorTurnsCleartextBackOnForTheWholeAppOrBackupOn() {
        listOf("androidMain", "github", "fdroid", "play").forEach { dir ->
            val text = repoFile("composeApp/src/$dir/AndroidManifest.xml").takeIf { it.isFile }?.readText().orEmpty()
            assertFalse("$dir sets usesCleartextTraffic", text.contains("usesCleartextTraffic"))
        }
    }

    @Test fun onlyThePeerClientUsesThePlatformHttpStackWhichIsWhyCleartextIsAllowed() {
        val config = repoFile("$app/res/xml/network_security_config.xml").readText()
        assertTrue(config.contains("""cleartextTrafficPermitted="true""""))
        assertTrue("the config must say why cleartext is allowed", config.contains("<!--") && config.contains("OkHttp"))
        val peer = repoFile("shared/src/jvmCommon/kotlin/com/fileapex/network/PeerOkHttp.jvm.kt").readText()
        assertTrue(peer.contains("\"http://\$host:\$port") && peer.contains(".socketFactory(factory)"))
        val roots = listOf("shared/src/commonMain", "shared/src/jvmCommon", "shared/src/androidMain", "shared/src/androidGoogle", "shared/src/androidFdroid", "composeApp/src/androidMain", "composeApp/src/commonMain")
        val users = roots.map(::repoFile).filter { it.isDirectory }
            .flatMap { root -> root.walkTopDown().filter { it.isFile && it.extension == "kt" }.toList() }
            .filter { Regex("""HttpURLConnection|HttpsURLConnection|WebView\b|\.openConnection\(""").containsMatchIn(it.readText()) }
            .map { it.name }
        assertEquals("these also use the platform HTTP stack and need review against the cleartext setting: $users", emptyList<String>(), users)
    }
}
