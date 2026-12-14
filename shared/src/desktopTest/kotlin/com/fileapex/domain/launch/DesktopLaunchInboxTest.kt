package com.fileapex.domain.launch

import java.io.File
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class DesktopLaunchInboxTest {
    @get:Rule val temp = TemporaryFolder()

    @Test fun filesKeepUnicodeMissingPathsFoldersAndEmptyFilesForSendValidation() {
        val empty = temp.newFile("报告 empty.txt")
        val folder = temp.newFolder("folder")
        val inbox = DesktopLaunchInbox()
        val request = DesktopLaunchRequest(args = listOf(empty.name, "missing.txt", folder.toURI().toString()), cwd = temp.root.path)
        assertTrue(inbox.offer(request))
        val files = inbox.pending.value.single().share!!.files
        assertEquals(listOf(empty.path, File(temp.root, "missing.txt").path, folder.path), files.map { it.absolutePath })
        assertTrue(files.all { it.sizeBytes == 0L })
    }

    @Test fun invitesAndOAuthUrisStaySeparateFromFilesAndRetryIsIdempotent() {
        val inbox = DesktopLaunchInbox()
        val request = DesktopLaunchRequest(args = listOf("fileapex://friend?v=1", "apex://oauth-callback?code=test&state=test"), cwd = temp.root.path)
        assertTrue(inbox.offer(request))
        assertTrue(inbox.offer(request))
        val input = inbox.pending.value.single()
        assertNull(input.share)
        assertEquals(request.args, input.uris)
        inbox.consume(input.id)
        assertTrue(inbox.offer(request))
        assertTrue(inbox.pending.value.isEmpty())
    }

    @Test fun aFullInboxRefusesWithoutOverwritingAnEarlierRequest() {
        val inbox = DesktopLaunchInbox()
        repeat(32) { assertTrue(inbox.offer(DesktopLaunchRequest(cwd = temp.root.path))) }
        val overflow = DesktopLaunchRequest(cwd = temp.root.path)
        assertFalse(inbox.offer(overflow))
        inbox.consume(inbox.pending.value.first().id)
        assertTrue(inbox.offer(overflow))
        assertEquals(32, inbox.pending.value.size)
    }

    @Test fun anUnusableArgumentIsSkippedAndTheRestOfTheLaunchStillStarts() {
        val inbox = DesktopLaunchInbox()
        val good = temp.newFile("good.txt")
        val request = DesktopLaunchRequest(args = listOf("bad\u0000name", "fileapex://bad host", good.path, "x".repeat(20_000)), cwd = temp.root.path)
        assertTrue(inbox.offer(request))
        val input = inbox.pending.value.single()
        assertEquals(listOf(good.path), input.share!!.files.map { it.absolutePath })
        assertTrue(input.uris.isEmpty())
        assertTrue(input.activate)
    }

    @Test fun aWorkingDirectoryThatIsNotAbsoluteOnlyDropsTheRelativeArguments() {
        val inbox = DesktopLaunchInbox()
        val good = temp.newFile("kept.txt")
        assertTrue(inbox.offer(DesktopLaunchRequest(cwd = "")))
        assertTrue(inbox.offer(DesktopLaunchRequest(args = listOf("relative.txt", good.path, "fileapex://friend?v=1"), cwd = "C:")))
        val second = inbox.pending.value.last()
        assertEquals(listOf(good.path), second.share!!.files.map { it.absolutePath })
        assertEquals(listOf("fileapex://friend?v=1"), second.uris)
    }

    @Test fun aStructurallyOversizedRequestIsStillRefused() {
        val inbox = DesktopLaunchInbox()
        assertFalse(inbox.offer(DesktopLaunchRequest(id = "", cwd = temp.root.path)))
        assertFalse(inbox.offer(DesktopLaunchRequest(id = "x".repeat(65), cwd = temp.root.path)))
        assertFalse(inbox.offer(DesktopLaunchRequest(args = List(1025) { "a" }, cwd = temp.root.path)))
        assertTrue(inbox.pending.value.isEmpty())
    }
}
