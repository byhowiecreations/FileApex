package com.fileapex.platform

import java.io.File
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * The shipped AppImage must carry embedded update info, X-AppImage-Version, and a .zsync sidecar
 * with a relative URL so AppImageUpdate and catalog tools can delta-update from GitHub Releases.
 */
class LinuxAppImageUpdateInfoGuardTest {
    private fun repoFile(path: String): File = File(path).takeIf { it.isFile } ?: File("..").resolve(path)

    private val buildText: String
        get() = repoFile("composeApp/build.gradle.kts").readText()

    private val appImageTask: String
        get() {
            val start = buildText.indexOf("tasks.register(\"packageLinuxAppImage\")")
            check(start >= 0) { "packageLinuxAppImage task not found" }
            return buildText.substring(start, buildText.indexOf("verifyLinuxBuildJdk", start))
        }

    private val shipLinuxTask: String
        get() {
            val start = buildText.indexOf("tasks.register(\"shipLinuxPackages\")")
            check(start >= 0) { "shipLinuxPackages task not found" }
            return buildText.substring(start, buildText.indexOf("prepareWindowsCliLauncher", start))
        }

    @Test
    fun appImageDesktopEntryAndEnvironmentIncludeVersion() {
        assertTrue(
            "fileapex.desktop must set X-AppImage-Version=\$fileapexVersionName",
            appImageTask.contains("X-AppImage-Version=\$fileapexVersionName")
        )
        assertTrue(
            "appimagetool must receive VERSION=\$fileapexVersionName",
            appImageTask.contains("\"VERSION\"") && appImageTask.contains("fileapexVersionName")
        )
    }

    @Test
    fun appImageToolEmbedsGitHubReleasesZsyncUpdateInfoAndValidatesSidecar() {
        assertTrue(
            "appimagetool must be invoked with -u",
            appImageTask.contains("\"-u\"")
        )
        assertTrue(
            "update info must point at gh-releases-zsync for byhowiecreations/FileApex",
            appImageTask.contains("gh-releases-zsync|byhowiecreations|FileApex|latest|FileApex-v*-\$arch.AppImage.zsync")
        )
        assertTrue(
            "packageLinuxAppImage must fail if .zsync is missing or empty",
            appImageTask.contains(".zsync") && appImageTask.contains("zsyncmake")
        )
        assertTrue(
            "packageLinuxAppImage must verify the .zsync header uses relative URL: \${out.name}",
            appImageTask.contains("URL: \${out.name}")
        )
    }

    @Test
    fun shipLinuxPackagesMovesZsyncToCurrent() {
        assertTrue(
            "shipLinuxPackages must move the .AppImage.zsync sidecar into current/",
            shipLinuxTask.contains(".AppImage.zsync") && shipLinuxTask.contains("moveToCurrent")
        )
    }
}
