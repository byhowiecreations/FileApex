package com.fileapex.domain.transfer

import com.fileapex.data.db.PendingTransferEntity
import com.fileapex.data.db.PendingTransferStatus
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Test

/** Which receivers of a removed queue row are told to drop what arrived. */
class AbandonedQueueRowTest {
    private val asked = mutableListOf<List<String>>()
    private val told = mutableListOf<Pair<List<String>, String>>()
    private val sources = listOf(MultiCopySource.Local(fileName = "a.bin", sizeBytes = 5, absolutePath = "/x/a.bin"))
    private val online = setOf("tablet")

    private val row = AbandonedQueueRow(
        reachable = { ids -> asked += ids; ids.filter { it in online }.map(::option) },
        discard = { _, devices, key -> told += devices.map { it.deviceId } to key }
    )

    private fun option(id: String) = MultiCopyDeviceOption(deviceId = id, deviceName = id, isLocal = false, host = "127.0.0.1", port = 1, destinationRoot = "/r")

    private fun entity(attempts: Int, status: PendingTransferStatus = PendingTransferStatus.Paused) = PendingTransferEntity(
        id = "row-1", createdAtEpochMs = 1, sourceKind = "Sources", sourceJson = "[]", pendingDeviceIdsJson = "[]",
        displayLabel = "a.bin", status = status.name, lastError = null, lastAttemptEpochMs = 0, attemptCount = attempts
    )

    @Test
    fun onlyDevicesThatCanBeReachedAreTold() = runBlocking {
        row.tellReceivers(entity(attempts = 1), sources, listOf("tablet", "laptop"))
        assertEquals(listOf(listOf("tablet") to "row-1"), told)
    }

    @Test
    fun aRowThatNeverStartedTellsNobody() = runBlocking {
        row.tellReceivers(entity(attempts = 0), sources, listOf("tablet"))
        assertEquals(emptyList<List<String>>(), asked)
    }

    @Test
    fun aFirstAttemptStillInFlightCounts() = runBlocking {
        row.tellReceivers(entity(attempts = 0, status = PendingTransferStatus.Sending), sources, listOf("tablet"))
        assertEquals(1, told.size)
    }

    @Test
    fun nothingIsAskedWhenEveryDeviceHasTheFiles() = runBlocking {
        row.tellReceivers(entity(attempts = 2), sources, emptyList())
        assertEquals(emptyList<List<String>>(), asked)
    }
}
