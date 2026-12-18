package com.fileapex.cloud.drive

import java.io.File
import java.nio.file.Files
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class DriveRelaySpaceTest {
    private val mib = 1024L * 1024L
    private val gib = 1024L * mib

    @Test
    fun encryptedSizeMatchesTheRealFileForEveryChunkBoundary() {
        val dir = Files.createTempDirectory("relay-space").toFile()
        try {
            val chunk = mib
            listOf(0L, 1L, chunk - 1, chunk, chunk + 1, 2 * chunk, 2 * chunk + 5).forEach { size ->
                val plain = File(dir, "p$size").apply { outputStream().use { out -> repeat(size.toInt()) { out.write(7) } } }
                val sealed = File(dir, "s$size")
                DriveRelayCrypto.encryptFile(plain, sealed, DriveRelayCrypto.newKey())
                assertEquals("size $size", sealed.length(), DriveRelayCrypto.encryptedSize(size))
            }
        } finally {
            dir.deleteRecursively()
        }
    }

    @Test
    fun driveNeedsTheEncryptedSizeWhenEncryptionIsOn() {
        val plain = listOf(2 * gib, 3 * gib)
        assertEquals(plain.sum(), DriveRelaySpace.driveBytesNeeded(plain, encrypt = false))
        assertEquals(plain.sumOf { DriveRelayCrypto.encryptedSize(it) }, DriveRelaySpace.driveBytesNeeded(plain, encrypt = true))
    }

    @Test
    fun theSenderNeedsRoomForOneEncryptedCopyAtATime() {
        val sizes = listOf(2 * gib, 3 * gib)
        assertEquals(0L, DriveRelaySpace.senderTempBytesNeeded(sizes, encrypt = false))
        assertEquals(DriveRelayCrypto.encryptedSize(3 * gib), DriveRelaySpace.senderTempBytesNeeded(sizes, encrypt = true))
    }

    @Test
    fun theReceiverNeedsTheEncryptedDownloadPlusTheDecryptedFile() {
        assertEquals(gib, DriveRelaySpace.receiverBytesNeeded(plainBytes = gib, storedBytes = gib, encrypted = false))
        assertEquals(
            DriveRelayCrypto.encryptedSize(gib) + gib,
            DriveRelaySpace.receiverBytesNeeded(plainBytes = gib, storedBytes = DriveRelayCrypto.encryptedSize(gib), encrypted = true)
        )
    }

    @Test
    fun aSendThatFitsEverywhereIsAllowed() {
        val verdict = DriveRelaySpace.checkSend(listOf(gib), encrypt = true, driveFreeBytes = 10 * gib, senderFreeBytes = 10 * gib)
        assertEquals(DriveRelaySpace.Verdict.Fits, verdict)
    }

    @Test
    fun driveWithTooLittleRoomReportsWhatIsNeededAndWhatIsFree() {
        val verdict = DriveRelaySpace.checkSend(listOf(5 * gib), encrypt = false, driveFreeBytes = 3 * gib, senderFreeBytes = 50 * gib)
        val full = verdict as DriveRelaySpace.Verdict.DriveFull
        assertTrue(full.neededBytes >= 5 * gib)
        assertEquals(3 * gib, full.freeBytes)
    }

    @Test
    fun theEncryptionOverheadCanTipADriveThatFitsThePlainFile() {
        val size = 5 * gib
        val free = size + 1
        assertEquals(
            DriveRelaySpace.Verdict.Fits,
            DriveRelaySpace.checkSend(listOf(size), encrypt = false, driveFreeBytes = free, senderFreeBytes = 50 * gib)
        )
        assertTrue(
            DriveRelaySpace.checkSend(listOf(size), encrypt = true, driveFreeBytes = free, senderFreeBytes = 50 * gib)
                is DriveRelaySpace.Verdict.DriveFull
        )
    }

    @Test
    fun theSenderDiskIsCheckedOnlyWhenAnEncryptedCopyIsMade() {
        val tight = 1 * gib
        assertTrue(
            DriveRelaySpace.checkSend(listOf(2 * gib), encrypt = true, driveFreeBytes = 20 * gib, senderFreeBytes = tight)
                is DriveRelaySpace.Verdict.SenderDiskFull
        )
        assertEquals(
            DriveRelaySpace.Verdict.Fits,
            DriveRelaySpace.checkSend(listOf(2 * gib), encrypt = false, driveFreeBytes = 20 * gib, senderFreeBytes = tight)
        )
    }

    @Test
    fun anUnknownOrUnlimitedDriveQuotaDoesNotBlockTheSend() {
        assertEquals(
            DriveRelaySpace.Verdict.Fits,
            DriveRelaySpace.checkSend(listOf(5 * gib), encrypt = false, driveFreeBytes = null, senderFreeBytes = null)
        )
    }

    @Test
    fun theReceiverIsRefusedWhenItsDiskCannotHoldBothCopies() {
        val stored = DriveRelayCrypto.encryptedSize(2 * gib)
        assertTrue(
            DriveRelaySpace.checkReceive(plainBytes = 2 * gib, storedBytes = stored, encrypted = true, freeBytes = 3 * gib)
                is DriveRelaySpace.Verdict.ReceiverDiskFull
        )
        assertEquals(
            DriveRelaySpace.Verdict.Fits,
            DriveRelaySpace.checkReceive(plainBytes = 2 * gib, storedBytes = stored, encrypted = true, freeBytes = 5 * gib)
        )
    }

    @Test
    fun aPartialDownloadAlreadyOnDiskCountsTowardTheReceiverNeed() {
        val stored = 2 * gib
        assertEquals(
            DriveRelaySpace.Verdict.Fits,
            DriveRelaySpace.checkReceive(plainBytes = stored, storedBytes = stored, encrypted = false, freeBytes = gib, alreadyOnDiskBytes = stored - gib)
        )
    }
}
