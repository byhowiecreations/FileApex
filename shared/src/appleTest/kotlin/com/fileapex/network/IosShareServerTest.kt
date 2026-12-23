package com.fileapex.network

import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import kotlin.test.Test
import kotlin.test.assertEquals

class IosShareServerTest {
    @Test fun theServerStartsOnlyAfterTheBootstrapIsReadyAndOnlyOnce() = runBlocking {
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
        val ready = CompletableDeferred<Unit>()
        val started = CompletableDeferred<Unit>()
        var calls = 0
        val server = IosShareServer(scope, awaitReady = { ready.await() }, ensureRunning = { calls++; started.complete(Unit) })
        server.start()
        server.start()
        assertEquals(0, calls)
        ready.complete(Unit)
        withTimeout(5_000) { started.await() }
        server.start()
        assertEquals(1, calls)
        scope.cancel()
    }
}
