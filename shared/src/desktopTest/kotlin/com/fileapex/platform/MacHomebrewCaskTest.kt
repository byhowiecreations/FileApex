package com.fileapex.platform

import java.io.File
import java.nio.file.Files
import java.util.concurrent.TimeUnit
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Test

/** Verifies the Homebrew Cask formula and its notarized-only updater script. */
class MacHomebrewCaskTest {
    private val cask = File("../macos/homebrew/fileapex.rb")
    private val updater = File("../macos/scripts/update_homebrew_cask.sh")
    private val work = Files.createTempDirectory("fileapex-cask").toFile()

    @After fun clean() {
        work.deleteRecursively()
    }

    private fun runBash(command: String, env: Map<String, String> = emptyMap()): Pair<Int, String> {
        val pb = ProcessBuilder("bash", "-c", command).redirectErrorStream(true)
        pb.environment().putAll(env)
        val p = pb.start()
        val out = p.inputStream.bufferedReader().readText()
        assertTrue("timed out: $command", p.waitFor(30, TimeUnit.SECONDS))
        return p.exitValue() to out
    }

    @Test fun caskFormulaHasRequiredHomebrewFields() {
        assertTrue("macos/homebrew/fileapex.rb missing", cask.isFile)
        val text = cask.readText()
        assertTrue(text.contains("cask \"fileapex\" do"))
        assertTrue(text.contains("arch arm: \"Silicon\", intel: \"Intel\""))
        assertTrue(text.contains("https://github.com/byhowiecreations/FileApex/releases/download/v#{version}/FileApex-v#{version}-#{arch}.dmg"))
        assertTrue(text.contains("app \"FileApex.app\""))
        assertTrue("the app updates itself", text.contains("auto_updates true"))
        assertTrue("the app is closed before it is removed", text.contains("uninstall quit: \"com.fileapex\""))
        assertTrue("the background service goes with the settings", text.contains("zap launchctl: \"com.fileapex.service\""))
    }

    @Test fun zapRemovesTheFoldersOfEveryExtension() {
        val text = cask.readText()
        val project = File("../macos/FileApexExtensions.xcodeproj/project.pbxproj").readText()
        val plists = File("../macos").listFiles().orEmpty().filter { it.name.endsWith("Extension") }.map { File(it, "Info.plist").readText() }
        val extensions = (Regex("PRODUCT_BUNDLE_IDENTIFIER = (com\\.fileapex\\.[A-Za-z]+)").findAll(project) +
            plists.asSequence().flatMap { Regex("<string>(com\\.fileapex\\.[A-Za-z]+)</string>").findAll(it) })
            .map { it.groupValues[1] }.toSet()
        assertTrue("no extensions found", extensions.size >= 5)
        for (id in extensions) {
            assertTrue(id, text.contains("\"~/Library/Application Scripts/$id\""))
            assertTrue(id, text.contains("\"~/Library/Containers/$id\""))
        }
        assertTrue(text.contains("\"~/Library/Application Scripts/75R57SAG7F.group.com.fileapex\""))
        assertTrue(text.contains("\"~/Library/Group Containers/75R57SAG7F.group.com.fileapex\""))
    }

    @Test fun updaterRefusesSelfSignedMode() {
        assumeTrue(DesktopPlatformPaths.isMacOs())
        assertTrue("update_homebrew_cask.sh missing", updater.isFile)
        val (code, out) = runBash(
            "'${updater.absolutePath}' 0.25.0 '${work.path}/a.dmg' '${work.path}/b.dmg'",
            mapOf("FILEAPEX_MAC_SIGN_MODE" to "self-signed")
        )
        assertTrue("expected non-zero exit in self-signed mode, got $code: $out", code != 0)
        assertTrue(out.contains("self-signed", ignoreCase = true))
    }

    @Test fun updaterWritesVersionAndSha256IntoTargetCask() {
        assumeTrue(DesktopPlatformPaths.isMacOs())
        assertTrue("update_homebrew_cask.sh missing", updater.isFile)
        val silicon = File(work, "FileApex-v0.25.0-Silicon.dmg").apply { writeText("silicon-bytes") }
        val intel = File(work, "FileApex-v0.25.0-Intel.dmg").apply { writeText("intel-bytes") }
        val outCask = File(work, "fileapex.rb")

        val (code, out) = runBash(
            "'${updater.absolutePath}' 0.25.0 '${silicon.absolutePath}' '${intel.absolutePath}' '${outCask.absolutePath}'",
            mapOf("FILEAPEX_MAC_SIGN_MODE" to "developer-id", "FILEAPEX_CASK_SKIP_SPCTL" to "1")
        )
        assertEquals(out, 0, code)
        val generated = outCask.readText()
        assertTrue(generated.contains("version \"0.25.0\""))
        val expectedArm = runBash("shasum -a 256 '${silicon.absolutePath}' | awk '{print \$1}'").second.trim()
        val expectedIntel = runBash("shasum -a 256 '${intel.absolutePath}' | awk '{print \$1}'").second.trim()
        assertTrue(generated.contains("arm:   \"$expectedArm\""))
        assertTrue(generated.contains("intel: \"$expectedIntel\""))
        fun withoutRelease(text: String) = text.lines().filterNot { it.contains("version \"") || it.contains("sha256 arm:") || it.contains(" intel: \"") && !it.contains("arch") }
        assertEquals("only the version and the checksums change", withoutRelease(cask.readText()), withoutRelease(generated))
    }
}
