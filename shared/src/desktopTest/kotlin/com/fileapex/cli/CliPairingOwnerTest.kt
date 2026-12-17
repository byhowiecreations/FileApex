package com.fileapex.cli

import com.fileapex.domain.pairing.PairingConfirmationBoard
import com.fileapex.domain.pairing.JoinerCheck
import com.fileapex.domain.pairing.PairingHint
import com.fileapex.domain.pairing.PendingJoin
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.async
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** Without a window a pairing request waits for `fileapex accept <check code>`; nothing accepts it on its own. */
class CliPairingOwnerTest {
    private val join = PendingJoin(deviceId = "fx-abc123", deviceName = "Phone", checkCode = "862 634")
    private val lines = mutableListOf<String>()
    private fun run(board: PairingConfirmationBoard, vararg args: String) = CliPairingOwner.run(args.toList(), board) { lines += it }

    @Test
    fun noRequestWaitingSaysSoAndAcceptDoesNothing() {
        val board = PairingConfirmationBoard()

        assertEquals(0, run(board, "pending"))
        assertTrue(lines.single().contains("No pairing request"))
        lines.clear()
        assertEquals(1, run(board, "accept", "862634"))
        assertTrue(lines.single().contains("No pairing request"))
    }

    @Test
    fun pendingShowsTheDeviceTheCodeAndAHardwareWarning() = runBlocking {
        val board = PairingConfirmationBoard()
        val answer = async(start = CoroutineStart.UNDISPATCHED) {
            board.askHost(join.copy(hint = PairingHint.SameNameDifferentHardware("Phone")), timeoutMs = 5_000L)
        }

        assertEquals(0, run(board, "pending"))
        val text = lines.joinToString("\n")
        assertTrue(text, text.contains("Phone") && text.contains("fx-abc123") && text.contains("862 634"))
        assertTrue(text, text.contains("same name"))
        board.decideHost(accepted = false)
        assertEquals(false, answer.await())
    }

    @Test
    fun acceptNeedsTheCodeTheJoiningDeviceShowsAndAWrongOneChangesNothing() = runBlocking {
        val board = PairingConfirmationBoard()
        val answer = async(start = CoroutineStart.UNDISPATCHED) { board.askHost(join, timeoutMs = 5_000L) }

        assertEquals(1, run(board, "accept"))
        assertEquals(1, run(board, "accept", "111111"))
        assertNotNull(board.pendingJoin.value)

        assertEquals(0, run(board, "accept", "862634"))
        assertEquals(true, answer.await())
        assertNull(board.pendingJoin.value)
    }

    @Test
    fun theCodeMayBeTypedWithOrWithoutTheSpace() = runBlocking {
        val board = PairingConfirmationBoard()
        val answer = async(start = CoroutineStart.UNDISPATCHED) { board.askHost(join, timeoutMs = 5_000L) }

        assertEquals(0, run(board, "accept", "862", "634"))
        assertEquals(true, answer.await())
    }

    @Test
    fun declineRefusesTheJoiner() = runBlocking {
        val board = PairingConfirmationBoard()
        val answer = async(start = CoroutineStart.UNDISPATCHED) { board.askHost(join, timeoutMs = 5_000L) }

        assertEquals(0, run(board, "decline"))

        assertEquals(false, answer.await())
    }

    @Test
    fun aRequestNobodyAnswersIsDeclinedAndNeverAccepted() = runBlocking {
        val board = PairingConfirmationBoard()

        assertEquals(false, board.askHost(join, timeoutMs = 50L))
        assertFalse(lines.isNotEmpty())
    }

    @Test
    fun theJoiningSideConfirmsTheCodeItShowsWithAccept() = runBlocking {
        val board = PairingConfirmationBoard()
        val answer = async(start = CoroutineStart.UNDISPATCHED) { board.askJoiner(JoinerCheck("Host", "123 456"), 5_000L) }

        assertEquals(1, run(board, "accept", "999999"))
        assertEquals(0, run(board, "accept", "123", "456"))

        assertTrue(answer.await())
    }

    @Test
    fun declineRefusesTheJoiningSideToo() = runBlocking {
        val board = PairingConfirmationBoard()
        val answer = async(start = CoroutineStart.UNDISPATCHED) { board.askJoiner(JoinerCheck("Host", "123 456"), 5_000L) }

        assertEquals(0, run(board, "decline"))

        assertFalse(answer.await())
    }

    @Test
    fun pendingShowsTheCodeTheJoiningSideMustCompare() = runBlocking {
        val board = PairingConfirmationBoard()
        val answer = async(start = CoroutineStart.UNDISPATCHED) { board.askJoiner(JoinerCheck("Host", "123 456"), 5_000L) }

        assertEquals(0, run(board, "pending"))
        assertTrue(lines.joinToString("\n"), lines.any { it.contains("Host") && it.contains("123 456") })
        board.decideJoiner(false)
        assertFalse(answer.await())
    }
}
