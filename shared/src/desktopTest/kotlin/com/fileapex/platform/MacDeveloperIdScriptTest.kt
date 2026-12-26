package com.fileapex.platform

import com.fileapex.update.GitHubReleaseAsset
import com.fileapex.update.MacReleaseIdentity
import com.fileapex.update.macAssetFor
import com.fileapex.update.macDeveloperIdRequirement
import java.io.File
import java.nio.file.Files
import java.util.concurrent.TimeUnit
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Test

/** macos/scripts/sign_developer_id.sh: the Apple-signed copy of a Mac DMG, for people who do not have FileApex yet. */
class MacDeveloperIdScriptTest {
    private val script = File("../macos/scripts/sign_developer_id.sh").absolutePath
    private val work = Files.createTempDirectory("fileapex-devid").toFile()

    @After fun clean() {
        work.deleteRecursively()
    }

    private fun sh(command: String, env: Map<String, String> = emptyMap(), expectSuccess: Boolean = true): String {
        val builder = ProcessBuilder("bash", "-c", command).redirectErrorStream(true)
        builder.environment().putAll(env)
        val process = builder.start()
        val out = process.inputStream.bufferedReader().readText()
        assertTrue("timed out: $command", process.waitFor(180, TimeUnit.SECONDS))
        assertEquals(out, expectSuccess, process.exitValue() == 0)
        return out
    }

    private fun officialName(dmg: String) = sh(". '$script'; official_dmg_name '$dmg'").trim()

    @Test fun anInstalledAppNeverPicksTheAppleSignedFile() {
        assumeTrue(DesktopPlatformPaths.isMacOs())
        val updateFiles = listOf("FileApex-v0.24.4-Silicon.dmg", "FileApex-v0.24.4-Intel.dmg")
        val official = updateFiles.map(::officialName)
        assertEquals(4, (official + updateFiles).toSet().size)
        val assets = (official + updateFiles).map { GitHubReleaseAsset(it, "https://example.invalid/$it", 1L) }
        for (order in listOf(assets, assets.reversed())) {
            assertEquals(updateFiles[0], macAssetFor(order, wantsSilicon = true)?.name)
            assertEquals(updateFiles[1], macAssetFor(order, wantsSilicon = false)?.name)
        }
    }

    /** A Java class starts with the same four bytes as a program for two chips, whatever its file is called. */
    @Test fun aJavaClassUnderAnotherNameIsNotTakenForAProgram() {
        assumeTrue(DesktopPlatformPaths.isMacOs())
        val jar = File(work, "mixed.jar")
        sh("cd '$work' && printf '\\xca\\xfe\\xba\\xbe\\x00\\x00\\x00\\x34rest' > Probes.bin && cp /usr/bin/true lib.jnilib && zip -q mixed.jar Probes.bin lib.jnilib")
        assertEquals("lib.jnilib", sh(". '$script'; mach_o '${jar.path}'").trim())
    }

    @Test fun theBuildChecksTheSameRuleAsTheUpdater() {
        val rule = macDeveloperIdRequirement("com.fileapex", MacReleaseIdentity.APPLE_TEAM)
        assertTrue(File(script).readText().contains(rule))
    }

    @Test fun everyProgramInTheCopyIsSignedForNotarizationAndTheUpdateFileIsLeftAlone() {
        assumeTrue(DesktopPlatformPaths.isMacOs())
        val signing = File(work, "signing").also { it.mkdirs() }
        sh(
            "FILEAPEX_SOURCE_ONLY=1 source ../scripts/build-fileapex.sh; setup_signing",
            mapOf(
                "FILEAPEX_SIGNING_DIR" to signing.path, "FILEAPEX_PIN_FILE" to "${signing.path}/pin", "FILEAPEX_ENV_FILE" to "${signing.path}/env",
                "FILEAPEX_DIR" to signing.path
            )
        )
        val app = File(work, "image/FileApex.app")
        fun put(path: String, text: String) = File(app, path).also { it.parentFile.mkdirs(); it.writeText(text) }
        fun program(path: String) = File(app, path).also { it.parentFile.mkdirs(); sh("cp /usr/bin/true '${it.path}'") }
        fun plist(id: String, executable: String, type: String) = """<?xml version="1.0" encoding="UTF-8"?>
<plist version="1.0"><dict><key>CFBundleIdentifier</key><string>$id</string><key>CFBundleExecutable</key><string>$executable</string>
<key>CFBundlePackageType</key><string>$type</string></dict></plist>"""
        put("Contents/Info.plist", plist("com.fileapex", "FileApex", "APPL"))
        program("Contents/MacOS/FileApex")
        program("Contents/Helpers/FileApexTsnet")
        program("Contents/runtime/Contents/MacOS/libjli.dylib")
        program("Contents/runtime/Contents/Home/lib/jspawnhelper")
        put("Contents/runtime/Contents/Info.plist", plist("com.fileapex.runtime", "libjli.dylib", "BNDL"))
        for ((name, source) in listOf("Share" to "ShareExtension", "BulletinShare" to "BulletinShareExtension")) {
            val appex = "Contents/PlugIns/FileApex${name}Extension.appex/Contents"
            put("$appex/Info.plist", plist("com.fileapex.$name", "FileApex${name}Extension", "XPC!"))
            program("$appex/MacOS/FileApex${name}Extension")
            put("Contents/Resources/ExtensionEntitlements/$source.entitlements", File("../macos/$source/$source.entitlements").readText())
        }
        val jar = File(app, "Contents/app/native.jar").also { it.parentFile.mkdirs() }
        sh("mkdir -p '$work/jar/mac' && cd '$work/jar' && cp /usr/bin/true mac/libnative.jnilib && echo keep > note.txt && zip -qr '${jar.path}' .")
        sh("codesign --force --deep -s - '${app.path}'")
        val dmg = File(work, "FileApex-v9.9.9-Silicon.dmg")
        sh("hdiutil create -quiet -volname FileApexDevIdTest -srcfolder '$work/image' -format UDZO '${dmg.path}'")
        val before = sh("shasum -a 256 '${dmg.path}'")

        val out = File(work, "current/notarize")
        val copy = File(work, "copy/FileApex.app")
        sh(
            "'$script' '${dmg.path}' '${out.path}' '${copy.path}'",
            mapOf(
                "FILEAPEX_DEVID_IDENTITY" to "FileApex Local Signing", "FILEAPEX_DEVID_KEYCHAIN" to "${signing.path}/fileapex-signing.keychain-db",
                "FILEAPEX_DEVID_TIMESTAMP" to "none"
            )
        )

        assertEquals(before, sh("shasum -a 256 '${dmg.path}'"))
        assertEquals(listOf(officialName(dmg.name)), out.list().orEmpty().toList())
        sh("codesign --verify --strict '${out.path}/${officialName(dmg.name)}'")
        val mount = File(work, "mnt").also { it.mkdirs() }
        sh("hdiutil attach '${out.path}/${officialName(dmg.name)}' -readonly -nobrowse -noautoopen -mountpoint '${mount.path}' -quiet")
        try {
            val shipped = File(mount, "FileApex.app").path
            fun info(path: String) = sh("codesign -dvv '$path' 2>&1")
            fun entitlements(path: String) = sh("codesign -d --entitlements - '$path' 2>&1")
            sh("codesign --verify --deep --strict '$shipped'")
            sh("cd '$work' && mkdir unpacked && cd unpacked && unzip -q '$shipped/Contents/app/native.jar'")
            assertEquals("keep", File(work, "unpacked/note.txt").readText().trim())
            val programs = listOf(
                shipped, "$shipped/Contents/Helpers/FileApexTsnet", "$shipped/Contents/runtime", "$shipped/Contents/runtime/Contents/Home/lib/jspawnhelper",
                "$shipped/Contents/PlugIns/FileApexShareExtension.appex", "$shipped/Contents/PlugIns/FileApexBulletinShareExtension.appex",
                "$work/unpacked/mac/libnative.jnilib"
            )
            for (path in programs) {
                assertTrue(path + info(path), info(path).contains("(runtime)") && info(path).contains("Authority=FileApex Local Signing"))
                assertTrue(path, !entitlements(path).contains("get-task-allow"))
            }
            assertTrue(entitlements(shipped).contains("com.apple.security.cs.allow-jit"))
            assertTrue(!entitlements(shipped).contains("app-sandbox"))
            for (path in programs.filter { it.endsWith(".appex") }) assertTrue(entitlements(path).contains("com.apple.security.app-sandbox"))
        } finally {
            sh("hdiutil detach '${mount.path}' -quiet")
        }
        sh("codesign --verify --deep --strict '${copy.path}'")
    }

    @Test fun bothDmgTasksMakeTheAppleSignedCopyFromTheShippedFile() {
        val build = File("../composeApp/build.gradle.kts").readText()
        for ((task, name) in listOf("packageSiliconDmg" to "Silicon", "packageIntelDmg" to "Intel")) {
            val body = build.substringAfter("tasks.register(\"$task\")").substringBefore("\ntasks.register(")
            val shipped = body.indexOf("destName = \"FileApex-v\$fileapexVersionName-$name.dmg\"")
            assertTrue(task, shipped >= 0 && body.indexOf("makeDeveloperIdDmg(") > shipped)
        }
        val maker = build.substringAfter("fun Project.makeDeveloperIdDmg(").substringBefore("\n}")
        assertTrue("the Apple-signed DMG goes beside the app for Apple", maker.contains("resolve(\"notarize\")"))
    }
}
