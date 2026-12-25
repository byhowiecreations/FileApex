package com.fileapex.domain.presence

import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Test

class AppLifecyclePresenceTest {
    private val events = mutableListOf<String>()
    private var transferContinues = false
    private val presence = AppLifecyclePresence(
        rebuildServer = { events += "rebuild server" },
        readvertise = { events += "advertise" },
        onForeground = { events += "foreground" },
        stopAdvertising = { events += "stop advertising" },
        onBackground = { events += "background" },
        sayGoodbye = { events += "goodbye" },
        transferContinues = { transferContinues }
    )

    @Test
    fun comingToTheFrontAdvertisesBeforeTheRefresh() = runBlocking {
        presence.becameActive()
        assertEquals(listOf("advertise", "foreground"), events)
    }

    @Test
    fun goingToTheBackgroundSaysGoodbyeThenStopsAdvertisingBeforeTheAppIsMarkedBackground() = runBlocking {
        presence.becameActive()
        events.clear()
        presence.enteredBackground()
        assertEquals(listOf("goodbye", "stop advertising", "background"), events)
    }

    @Test
    fun repeatedActiveSignalsAdvertiseOnce() = runBlocking {
        presence.becameActive()
        presence.becameActive()
        assertEquals(listOf("advertise", "foreground"), events)
    }

    @Test
    fun aBackgroundSignalWithoutBeingActiveSaysNothing() = runBlocking {
        presence.enteredBackground()
        assertEquals(emptyList<String>(), events)
    }

    @Test
    fun comingBackAfterTheBackgroundRebuildsTheServerBeforeAdvertisingAgain() = runBlocking {
        presence.becameActive()
        presence.enteredBackground()
        events.clear()
        presence.becameActive()
        assertEquals(listOf("rebuild server", "advertise", "foreground"), events)
    }

    @Test
    fun theFirstActivationLeavesTheFreshServerAlone() = runBlocking {
        presence.becameActive()
        assertEquals(listOf("advertise", "foreground"), events)
    }

    @Test
    fun aSecondActiveSignalWithoutLeavingDoesNotRebuild() = runBlocking {
        presence.becameActive()
        presence.enteredBackground()
        presence.becameActive()
        events.clear()
        presence.becameActive()
        assertEquals(emptyList<String>(), events)
    }

    @Test
    fun whileATransferGoesOnInTheBackgroundTheGoodbyeWaitsForItsEnd() = runBlocking {
        presence.becameActive()
        events.clear()
        transferContinues = true
        presence.enteredBackground()
        assertEquals(emptyList<String>(), events)
        transferContinues = false
        presence.transferEnded()
        assertEquals(listOf("goodbye", "stop advertising", "background"), events)
    }

    @Test
    fun comingBackDuringTheTransferCancelsTheGoodbyeAndKeepsTheServer() = runBlocking {
        presence.becameActive()
        events.clear()
        transferContinues = true
        presence.enteredBackground()
        presence.becameActive()
        presence.transferEnded()
        assertEquals(emptyList<String>(), events)
    }
}
