package com.fileapex.platform

import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * The backup node image builds from base images fixed by digest, and its daemon gives up root before it touches the data
 * volume. The image still starts as root on purpose: existing volumes and Unraid folders are root owned, and a fixed
 * USER would make the daemon unable to read its own identity keys after an update.
 */
class DockerImageHardeningGuardTest {
    private fun repoFile(path: String): File = File(path).takeIf { it.isFile } ?: File("..").resolve(path)

    private val dockerfile get() = repoFile("Dockerfile").readText()
    private val froms get() = dockerfile.lines().filter { it.trim().startsWith("FROM ") }

    @Test fun everyBaseImageIsPinnedByDigest() {
        assertEquals(2, froms.size)
        froms.forEach { assertTrue("not pinned by digest: $it", Regex("""@sha256:[0-9a-f]{64}\b""").containsMatchIn(it)) }
    }

    @Test fun noBaseImageFollowsLatest() {
        froms.forEach { assertFalse("floating tag: $it", Regex("""FROM\s+(--platform=\S+\s+)?\S+:latest""").containsMatchIn(it) || !it.contains(":")) }
    }

    @Test fun theImageHasANamedServiceAccountWhoOwnsTheFreshDataFolder() {
        assertTrue(dockerfile.contains("adduser") && dockerfile.contains("10001"))
        assertTrue(Regex("""chown\s+-R\s+10001:10001\s+/app/data""").containsMatchIn(dockerfile))
    }

    @Test fun theImageStillStartsTheDaemonDirectlyAsItsEntrypoint() {
        assertTrue(dockerfile.contains("""ENTRYPOINT ["/app/fileapex-daemon"]"""))
        assertFalse("a fixed USER would lock existing root owned volumes", Regex("""^USER\s""", RegexOption.MULTILINE).containsMatchIn(dockerfile))
    }

    @Test fun theDaemonDropsRootBeforeItOpensAnyState() {
        val main = repoFile("native/tsnet/daemon/main.go").readText()
        val drop = main.indexOf("dropPrivileges(")
        assertTrue("main never drops privileges", drop > 0)
        assertTrue(drop < main.indexOf("newNode(dataDir)"))
        assertTrue(repoFile("native/tsnet/daemon/privdrop_linux.go").readText().contains("syscall.Setuid"))
    }
}
