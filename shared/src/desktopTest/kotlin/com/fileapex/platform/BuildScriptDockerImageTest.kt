package com.fileapex.platform

import java.io.File
import java.nio.file.Files
import java.util.Base64
import java.util.concurrent.TimeUnit
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * The daemon image: `-docker` builds and pushes in one go, `-docker-build` and `-docker-push` are its two steps. A push goes
 * to the public, so no other build may start one. Everything runs against a stand-in for docker that only writes down its calls.
 */
class BuildScriptDockerImageTest {
    private val projectRoot = File("..").canonicalFile
    private val scriptFile = File(projectRoot, "scripts/build-fileapex.sh")
    private val image = "fileapex/fileapex-daemon:latest"

    private class Result(val code: Int, val out: String, val calls: List<String>) {
        fun starting(words: String) = calls.filter { it.startsWith(words) }
    }

    private fun run(vararg flags: String, login: String? = "fileapex", built: Boolean = true): Result {
        val home = Files.createTempDirectory("fileapex-image-home").toFile().also { it.deleteOnExit() }
        val bin = File(home, "bin").also { it.mkdirs() }
        val calls = File(home, "calls").also { it.writeText("") }
        File(bin, "docker").also {
            it.writeText("#!/bin/bash\nprintf '%s\\n' \"\$*\" >> \"\$DOCKER_CALLS\"\n[[ \"\$1 \$2\" == \"image inspect\" ]] && exit ${if (built) 0 else 1}\nexit 0\n")
            it.setExecutable(true)
        }
        val config = File(home, "docker").also { it.mkdirs() }
        val auth = login?.let { """{"auths":{"https://index.docker.io/v1/":{"auth":"${Base64.getEncoder().encodeToString("$it:x".toByteArray())}"}}}""" }
        File(config, "config.json").writeText(auth ?: "{}")
        val pb = ProcessBuilder(listOf("bash", scriptFile.absolutePath) + flags).redirectErrorStream(true)
        pb.redirectInput(File("/dev/null"))
        pb.environment().clear()
        pb.environment().putAll(
            mapOf(
                "PATH" to "${bin.absolutePath}:/usr/bin:/bin",
                "HOME" to home.absolutePath,
                "FILEAPEX_DIR" to projectRoot.absolutePath,
                "FILEAPEX_CONFIG" to File(home, "config.env").absolutePath,
                "DOCKER_CONFIG_FILEAPEX" to config.absolutePath,
                "DOCKER_CALLS" to calls.absolutePath,
            )
        )
        val process = pb.start()
        val out = process.inputStream.bufferedReader().readText()
        assertTrue("timed out: ${flags.toList()}", process.waitFor(120, TimeUnit.SECONDS))
        return Result(process.exitValue(), out, calls.readLines())
    }

    @Test fun dockerBuildsAndPushesInOneGoAndSoDoItsTwoStepsInAnyOrder() {
        for (flags in listOf(arrayOf("-docker"), arrayOf("-docker-build", "-docker-push"), arrayOf("-docker-push", "-docker-build"))) {
            val r = run(*flags)
            assertEquals(r.out, 0, r.code)
            assertEquals(listOf("build --platform linux/amd64 -t $image $projectRoot"), r.starting("build "))
            assertEquals(listOf("push $image"), r.starting("push "))
            assertTrue("built before it is pushed", r.calls.indexOfFirst { it.startsWith("build ") } < r.calls.indexOfFirst { it.startsWith("push ") })
        }
    }

    @Test fun dockerBuildOnlyBuildsAndNeedsNoLogin() {
        val r = run("-docker-build", login = null)
        assertEquals(r.out, 0, r.code)
        assertEquals(1, r.starting("build ").size)
        assertTrue(r.out, r.starting("push ").isEmpty() && r.starting("login").isEmpty())
    }

    @Test fun dockerPushOnlyPushesAndSaysSoWhenNothingWasBuilt() {
        val r = run("-docker-push")
        assertEquals(r.out, 0, r.code)
        assertTrue(r.out, r.starting("build ").isEmpty())
        assertEquals(1, r.starting("push ").size)
        val missing = run("-docker-push", built = false)
        assertNotEquals(0, missing.code)
        assertTrue(missing.out, missing.starting("push ").isEmpty() && missing.out.contains("-docker-build"))
    }

    @Test fun aPushWithoutASavedLoginOrWithAnotherAccountStopsBeforeTheBuild() {
        for (login in listOf(null, "someoneelse")) {
            val r = run("-docker", login = login)
            assertNotEquals(0, r.code)
            assertTrue(r.out, r.starting("build ").isEmpty() && r.starting("push ").isEmpty() && r.starting("login").isEmpty())
            assertTrue(r.out, r.out.contains("No saved Docker Hub login") && r.out.contains("Terminal"))
        }
    }

    @Test fun theHelpListsTheThreeAndNoOtherBuildPublishesTheImage() {
        val script = scriptFile.readText()
        val help = script.substringAfter("usage() {").substringAfter("cat <<EOF").substringBefore("\nEOF")
        for (flag in listOf("-docker ", "-docker-build ", "-docker-push ")) assertTrue(flag, help.lines().any { it.trim().startsWith(flag) })
        for (name in listOf("execute_complete_build", "run_complete_all_platforms")) {
            val body = script.substringAfter("\n$name() {").substringBefore("\n}\n")
            assertFalse("$name must not publish the image", body.contains("docker_image"))
        }
        assertTrue("the menu offers it", script.substringAfter("main_menu() {").contains("docker_image"))
    }
}
