package com.fileapex.cli

import com.fileapex.cli.ipc.CliAppStatus
import com.fileapex.cli.ipc.CliIpcClient
import com.fileapex.cli.ipc.CliIpcDaemon
import com.fileapex.cli.ipc.CliIpcPort
import com.fileapex.domain.launch.DesktopLaunchInbox
import com.fileapex.domain.launch.DesktopLaunchRequest
import com.fileapex.platform.DesktopInstanceWire
import com.fileapex.platform.DesktopSingleInstance
import java.io.File
import java.net.InetAddress
import java.net.ServerSocket
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

/** Two users of one machine share its loopback, so each app takes its own port and tells its own CLI in a file only that user can read. */
class CliIpcPortTest {
    @get:Rule val temp = TemporaryFolder()

    private fun withOwner(body: (directory: File, key: ByteArray) -> Unit) {
        val owner = checkNotNull(DesktopSingleInstance.start(temp.root, DesktopLaunchRequest(cwd = temp.root.path), DesktopLaunchInbox()::offer))
        try {
            body(temp.root, DesktopInstanceWire.readDescriptor(temp.root).key())
        } finally { CliIpcDaemon.stop(); owner.close() }
    }

    @Test fun theDaemonPublishesItsPortAndTheCliFindsItThere() = withOwner { dir, key ->
        val port = checkNotNull(CliIpcDaemon.start(credential = key, publishTo = dir))
        assertEquals(port, CliIpcPort.read(dir))
        assertEquals(CliAppStatus.Running, CliIpcClient.appStatus(directory = dir))
        assertTrue(com.fileapex.platform.LocalApiFile.ownerOnly(CliIpcPort.file(dir)))
    }

    @Test fun anotherUsersDaemonHoldingAPortDoesNotStopThisOneFromStarting() = withOwner { dir, key ->
        ServerSocket(0, 1, InetAddress.getLoopbackAddress()).use { other ->
            val port = checkNotNull(CliIpcDaemon.start(credential = key, publishTo = dir))
            assertFalse(port == other.localPort)
            assertEquals(CliAppStatus.Running, CliIpcClient.appStatus(directory = dir))
        }
    }

    @Test fun stoppingTheDaemonRemovesTheFileAndTheCliSeesNoApp() = withOwner { dir, key ->
        checkNotNull(CliIpcDaemon.start(credential = key, publishTo = dir))
        CliIpcDaemon.stop()
        assertNull(CliIpcPort.read(dir))
        assertEquals(CliAppStatus.NotRunning, CliIpcClient.appStatus(directory = dir))
    }

    @Test fun aLeftoverFileWithNothingListeningMeansNoApp() = withOwner { dir, _ ->
        val free = ServerSocket(0, 1, InetAddress.getLoopbackAddress()).use { it.localPort }
        CliIpcPort.publish(dir, free)
        assertEquals(CliAppStatus.NotRunning, CliIpcClient.appStatus(directory = dir))
    }

    @Test fun anUnreadableFileMeansNoApp() = withOwner { dir, _ ->
        CliIpcPort.file(dir).writeText("not a port")
        assertNull(CliIpcPort.read(dir))
        assertEquals(CliAppStatus.NotRunning, CliIpcClient.appStatus(directory = dir))
    }
}
