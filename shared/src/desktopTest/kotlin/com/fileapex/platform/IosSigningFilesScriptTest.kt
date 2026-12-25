package com.fileapex.platform

import java.io.File
import java.nio.file.Files
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Test

/** iosApp/signing-files.sh: the build finds the profiles and the certificate in the signing folder by itself. */
class IosSigningFilesScriptTest {
    private val folder = Files.createTempDirectory("signing").toFile()

    @After fun clean() {
        folder.deleteRecursively()
    }

    private fun put(vararg names: String) = names.forEach { File(folder, it).writeText("x") }

    private fun allFiles() = put(
        "com.fileapex.ios.development.mobileprovision", "com.fileapex.ios.share.development.mobileprovision",
        "com.fileapex.ios.store.mobileprovision", "com.fileapex.ios.share.store.mobileprovision", "fileapex-ios-signing.keychain-db"
    )

    /** `security` is replaced: the login keychain holds the development certificate, the signing folder's keychain the store one. */
    private fun run(kind: String, before: String = "", loginHasStore: Boolean = false): Pair<Int, Map<String, String>> {
        assumeTrue("the iPhone app is built on a Mac", DesktopPlatformPaths.isMacOs())
        val script = """
            unset ${'$'}{!FILEAPEX_IOS_@}
            security() {
                if [ "${'$'}{*: -1}" != codesigning ]; then echo '  1) STOREFOLDER "Apple Distribution: X"'; return; fi
                echo '  1) DEVLOGIN "Apple Development: X"'
                ${if (loginHasStore) "echo '  2) STORELOGIN \"Apple Distribution: X\"'" else ":"}
                echo '     1 valid identities found'
            }
            $before
            . ../iosApp/signing-files.sh
            ios_signing_files '${folder.path}' $kind || exit 1
            for name in ${'$'}{!FILEAPEX_IOS_@}; do echo "${'$'}name=${'$'}{!name}"; done
        """.trimIndent()
        val process = ProcessBuilder("/bin/bash", "-c", script).redirectErrorStream(true).start()
        val lines = process.inputStream.bufferedReader().readLines()
        return process.waitFor() to lines.filter { it.startsWith("FILEAPEX_IOS_") }.associate { it.substringBefore('=') to it.substringAfter('=').removePrefix(folder.path + "/") }
    }

    @Test fun aStoreBuildTakesTheStoreFilesAndTheFoldersOwnKeychain() {
        allFiles()
        assertEquals(
            0 to mapOf(
                "FILEAPEX_IOS_IDENTITY" to "STOREFOLDER", "FILEAPEX_IOS_KEYCHAIN" to "fileapex-ios-signing.keychain-db",
                "FILEAPEX_IOS_PROFILE" to "com.fileapex.ios.store.mobileprovision", "FILEAPEX_IOS_SHARE_PROFILE" to "com.fileapex.ios.share.store.mobileprovision"
            ), run("store")
        )
    }

    @Test fun aDevelopmentBuildTakesTheDevelopmentFilesAndTheLoginKeychain() {
        allFiles()
        assertEquals(
            0 to mapOf(
                "FILEAPEX_IOS_IDENTITY" to "DEVLOGIN",
                "FILEAPEX_IOS_PROFILE" to "com.fileapex.ios.development.mobileprovision", "FILEAPEX_IOS_SHARE_PROFILE" to "com.fileapex.ios.share.development.mobileprovision"
            ), run("development")
        )
    }

    @Test fun aStoreCertificateInTheLoginKeychainWorksToo() {
        allFiles()
        File(folder, "fileapex-ios-signing.keychain-db").delete()
        val (exit, found) = run("store", loginHasStore = true)
        assertEquals(0, exit)
        assertEquals("STORELOGIN", found["FILEAPEX_IOS_IDENTITY"])
        assertTrue("FILEAPEX_IOS_KEYCHAIN" !in found)
    }

    @Test fun whatIsSetByHandWins() {
        allFiles()
        put("mine")
        assertEquals("mine", run("store", before = "export FILEAPEX_IOS_PROFILE='${folder.path}/mine'").second["FILEAPEX_IOS_PROFILE"])
    }

    @Test fun aStoreBuildNeverFallsBackToADevelopmentFileOrCertificate() {
        put("com.fileapex.ios.development.mobileprovision", "com.fileapex.ios.share.development.mobileprovision")
        assertEquals(1, run("store").first)
        allFiles()
        File(folder, "fileapex-ios-signing.keychain-db").delete()
        assertEquals(1, run("store").first)
    }
}
