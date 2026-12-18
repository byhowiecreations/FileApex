package com.fileapex.cli

import com.fileapex.cli.ipc.CliAppStatus
import com.fileapex.cli.ipc.CliIpcClient
import com.fileapex.cli.ipc.CliIpcDaemon
import com.fileapex.platform.LocalIpc
import java.io.File
import java.nio.file.Files
import java.nio.file.attribute.PosixFilePermissions
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

/** Each user's app listens on a socket in that user's own directory, so the CLI finds its app without any port or credential file. */
class CliIpcSocketTest {
    @get:Rule val temp = TemporaryFolder()

    @After fun stop() { CliIpcDaemon.stop() }

    @Test fun theDaemonListensAndTheCliFindsIt() {
        assertTrue(CliIpcDaemon.start(temp.root))
        assertEquals(CliAppStatus.Running, CliIpcClient.appStatus(temp.root))
    }

    @Test fun aDaemonForAnotherAppDirectoryDoesNotAnswerForThisOne() {
        val other = temp.newFolder("other")
        assertTrue(CliIpcDaemon.start(other))
        assertEquals(CliAppStatus.NotRunning, CliIpcClient.appStatus(temp.root))
        assertEquals(CliAppStatus.Running, CliIpcClient.appStatus(other))
    }

    @Test fun stoppingTheDaemonRemovesTheSocketAndTheCliSeesNoApp() {
        assertTrue(CliIpcDaemon.start(temp.root))
        CliIpcDaemon.stop()
        assertFalse(File(LocalIpc.directoryFor(temp.root), "cli.sock").exists())
        assertEquals(CliAppStatus.NotRunning, CliIpcClient.appStatus(temp.root))
    }

    @Test fun aLeftoverSocketFileWithNothingListeningMeansNoApp() {
        val directory = LocalIpc.directoryFor(temp.root)
        LocalIpc.listen(directory, "cli").close()
        java.nio.channels.ServerSocketChannel.open(java.net.StandardProtocolFamily.UNIX).use { dead ->
            dead.bind(java.net.UnixDomainSocketAddress.of(File(directory, "cli.sock").toPath()))
        }
        assertEquals(CliAppStatus.NotRunning, CliIpcClient.appStatus(temp.root))
        assertTrue(CliIpcDaemon.start(temp.root))
        assertEquals(CliAppStatus.Running, CliIpcClient.appStatus(temp.root))
    }

    @Test fun aSocketDirectoryOthersCanEnterIsNotUsed() {
        assumeTrue(Files.getFileStore(temp.root.toPath()).supportsFileAttributeView("posix"))
        val directory = LocalIpc.directoryFor(temp.root)
        Files.createDirectories(directory.toPath())
        Files.setPosixFilePermissions(directory.toPath(), PosixFilePermissions.fromString("rwxrwxrwx"))
        assertFalse(CliIpcDaemon.start(temp.root))
        assertEquals(CliAppStatus.NotRunning, CliIpcClient.appStatus(temp.root))
    }
}
