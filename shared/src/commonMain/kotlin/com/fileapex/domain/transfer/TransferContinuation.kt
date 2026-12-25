package com.fileapex.domain.transfer

import kotlin.concurrent.Volatile
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.conflate
import kotlinx.coroutines.flow.transformLatest
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

/** The system's task that keeps the app running for a transfer and shows its progress outside the app; the iOS host implements it. */
interface ContinuedTransferPresenter {
    /** True once the system runs the task. [onExpired] is called when it is stopped there, by the owner or by the system. May block shortly. */
    fun begin(title: String, detail: String, onExpired: () -> Unit): Boolean

    fun update(title: String, detail: String, fraction: Float)

    /** The app may be suspended right after this. */
    fun finish(completed: Boolean)
}

data class ContinuedTransfer(val title: String, val detail: String, val fraction: Float)

/** The transfer to carry on outside the app; null for one another device started, because the system allows only what the owner asked for here. */
fun continuedTransfer(stats: LiveTransferStats, queueCount: Int, enabled: Boolean): ContinuedTransfer? {
    if (!enabled || !stats.isActive || !stats.startedHere) return null
    val content = transferNotificationContent(stats, queueCount)
    return ContinuedTransfer(
        title = content.title,
        detail = listOf(content.subText, content.text).filter { it.isNotBlank() }.joinToString(" • "),
        fraction = if (content.indeterminate) 0f else stats.progress.coerceIn(0f, 1f)
    )
}

/**
 * Carries transfers on after the owner leaves the app. A task can only begin while the app is in front, so it begins with the
 * transfer, and files that follow one another share it: a second one could not begin in the background.
 */
class TransferContinuation(
    private val transfers: Flow<ContinuedTransfer?>,
    private val presenter: ContinuedTransferPresenter,
    private val inFront: () -> Boolean,
    /** Whether the batch that ended last moved everything it set out to. */
    private val completed: () -> Boolean,
    private val cancelTransfer: () -> Unit,
    /** Runs after the last transfer while the app is still allowed to run. */
    private val beforeLettingGo: suspend () -> Unit,
    private val updateEveryMs: Long = 500L,
    private val nextTransferWithinMs: Long = 2_000L
) {
    private val turn = Mutex()
    private var declined = false

    /** True while the system keeps the app running for a transfer. */
    @Volatile
    var running: Boolean = false
        private set

    @OptIn(ExperimentalCoroutinesApi::class)
    fun start(scope: CoroutineScope) {
        scope.launch {
            transfers
                .transformLatest {
                    if (it == null) delay(nextTransferWithinMs)
                    emit(it)
                }
                .conflate()
                .collect { transfer ->
                    turn.withLock { if (transfer == null) idle() else follow(transfer, scope) }
                    if (transfer != null) delay(updateEveryMs)
                }
        }
    }

    private suspend fun idle() {
        declined = false
        end(completed())
    }

    private fun follow(transfer: ContinuedTransfer, scope: CoroutineScope) {
        if (!running) {
            if (declined || !inFront()) return
            running = presenter.begin(transfer.title, transfer.detail) { scope.launch { stoppedOutside() } }
            declined = !running
            if (declined) return
        }
        presenter.update(transfer.title, transfer.detail, transfer.fraction)
    }

    /** The owner stopped it on the Lock Screen, or the system took the time back; with the app in front the transfer needs neither. */
    private suspend fun stoppedOutside() = turn.withLock {
        if (!running) return@withLock
        declined = true
        if (!inFront()) cancelTransfer()
        end(false)
    }

    private suspend fun end(completed: Boolean) {
        if (!running) return
        running = false
        beforeLettingGo()
        presenter.finish(completed)
    }
}
