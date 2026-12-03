package com.fileapex.platform

import java.io.File
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** v0.21.16 shipped AppRun as 0764: only the build user could run it, so firejail and other uids got "Permission denied". */
class LinuxAppImageModesGuardTest {
    private fun repoFile(path: String): File = File(path).takeIf { it.isFile } ?: File("..").resolve(path)

    private val appImageTask: String
        get() {
            val build = repoFile("composeApp/build.gradle.kts").readText()
            val start = build.indexOf("tasks.register(\"packageLinuxAppImage\")")
            check(start >= 0) { "packageLinuxAppImage task not found" }
            return build.substring(start, build.indexOf("verifyLinuxBuildJdk", start))
        }

    @Test
    fun appRunIsSetToWorldExecutableMode() {
        assertTrue(
            "AppRun must be written with an explicit 0755 mode, not the owner-only bit of setExecutable(true)",
            appImageTask.contains("PosixFilePermissions.fromString(\"rwxr-xr-x\")")
        )
        assertFalse(appImageTask.contains("run.setExecutable(true)"))
    }

    @Test
    fun theBuiltAppDirIsCheckedForWorldExecutableEntryPoints() {
        assertTrue(
            "The task must fail the build when AppRun or the launcher lacks the other-execute bit",
            appImageTask.contains("OTHERS_EXECUTE")
        )
    }
}
