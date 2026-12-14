package com.fileapex.platform

import com.fileapex.domain.launch.DesktopLaunchInbox
import com.fileapex.domain.launch.DesktopLaunchRequest
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class DesktopLaunchArgumentsTest {
    @get:Rule val temp = TemporaryFolder()
    private val launcher = "C:\\Program Files\\FileApex\\FileApex.exe"

    @Test fun aNameOutsideTheCodePageKeepsItsRealCharactersInAPackagedWindowsLaunch() {
        val resolved = DesktopLaunchArguments.resolve(arrayOf("C:\\Users\\a\\photo ??.jpg"), launcher) {
            listOf(launcher, "C:\\Users\\a\\photo \uD83D\uDE00.jpg")
        }
        assertArrayEquals(arrayOf("C:\\Users\\a\\photo \uD83D\uDE00.jpg"), resolved)
    }

    @Test fun aLookAlikeLetterFromTheCodePageIsReplacedByTheRealOne() {
        val resolved = DesktopLaunchArguments.resolve(arrayOf("D:\\Maori.txt", "--autostart"), launcher) {
            listOf(launcher, "D:\\M\u0101ori.txt", "--autostart")
        }
        assertArrayEquals(arrayOf("D:\\M\u0101ori.txt", "--autostart"), resolved)
    }

    @Test fun aRunWithoutThePackagedLauncherKeepsTheJvmArgumentsAndNeverReadsTheCommandLine() {
        var read = false
        val resolved = DesktopLaunchArguments.resolve(arrayOf("a.txt"), null) { read = true; listOf("java", "-cp", "x", "MainKt", "a.txt") }
        assertArrayEquals(arrayOf("a.txt"), resolved)
        assertFalse(read)
    }

    @Test fun aCommandLineThatDoesNotLineUpWithTheJvmArgumentsIsNotUsed() {
        val resolved = DesktopLaunchArguments.resolve(arrayOf("one", "two"), launcher) { listOf(launcher, "one") }
        assertArrayEquals(arrayOf("one", "two"), resolved)
    }

    @Test fun anUnreadableCommandLineKeepsTheJvmArguments() {
        assertArrayEquals(arrayOf("x"), DesktopLaunchArguments.resolve(arrayOf("x"), launcher) { null })
    }

    @Test fun theRealNameReachesTheLaunchInboxAsAFile() {
        val file = temp.newFile("photo \uD83D\uDE00.jpg")
        val args = DesktopLaunchArguments.resolve(arrayOf(file.path.replace("\uD83D\uDE00", "??")), launcher) { listOf(launcher, file.path) }
        val inbox = DesktopLaunchInbox()
        inbox.offer(DesktopLaunchRequest(args = args.toList(), cwd = temp.root.path))
        assertEquals(listOf(file.name), inbox.pending.value.single().share?.files?.map { it.fileName })
    }
}
