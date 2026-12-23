package com.fileapex.network

import com.fileapex.di.FileApexServices
import com.fileapex.util.cancellableCatching
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.IO
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch

/** Keeps the share server up while the iOS app runs, so paired devices can browse and send to this phone. */
internal class IosShareServer(
    private val scope: CoroutineScope,
    private val awaitReady: suspend () -> Unit,
    private val ensureRunning: () -> Unit
) {
    private var job: Job? = null

    fun start() {
        if (job != null) return
        job = scope.launch {
            awaitReady()
            cancellableCatching("starting the share server") { ensureRunning() }
                .onFailure { println("IosShareServer: start failed - ${it::class.simpleName}") }
        }
    }

    companion object {
        val shared = IosShareServer(
            scope = CoroutineScope(SupervisorJob() + Dispatchers.IO),
            awaitReady = { FileApexServices.awaitBootstrap() },
            ensureRunning = { ServerLifecycleManager.ensureRunning() }
        )
    }
}
