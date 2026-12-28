package cn.com.omnimind.bot.plugin.official

import cn.com.omnimind.bot.util.ExponentialBackoff
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.channels.ReceiveChannel
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull

internal enum class OmniLinkPollOutcome {
    /** New events arrived and the cursor moved past them. */
    EVENTS,
    EMPTY,
    FAILED,

    /** OmniLink is not installed, so only an outside signal can change the result. */
    PROVIDER_MISSING,
}

/** One unreachable device must not slow down the others, so only a pass without
 * a single clean read counts as failed. */
internal fun combineDeviceOutcomes(outcomes: List<OmniLinkPollOutcome>): OmniLinkPollOutcome = when {
    OmniLinkPollOutcome.EVENTS in outcomes -> OmniLinkPollOutcome.EVENTS
    OmniLinkPollOutcome.EMPTY in outcomes -> OmniLinkPollOutcome.EMPTY
    else -> OmniLinkPollOutcome.FAILED
}

/**
 * Decides when the OmniLink gateway is asked for events. It polls promptly while
 * [isInUse], and backs off while the app is hidden and idle or the gateway fails.
 */
internal class OmniLinkEventPollLoop(
    private val scope: CoroutineScope,
    private val poll: suspend () -> OmniLinkPollOutcome,
    private val isInUse: () -> Boolean,
    private val onFailure: (Exception) -> Unit = {},
    private val wait: suspend (timeoutMillis: Long?, wake: ReceiveChannel<Unit>) -> Boolean = ::awaitWake,
) {
    // Conflated: a wake during a poll is kept for the next wait, and a burst counts once.
    private val wakeSignal = Channel<Unit>(Channel.CONFLATED)
    private var job: Job? = null

    fun start() {
        if (job?.isActive == true) return
        job = scope.launch {
            val errorBackoff = ExponentialBackoff(BACKOFF_INITIAL_MILLIS, BACKOFF_MAX_MILLIS)
            val emptyBackoff = ExponentialBackoff(BACKOFF_INITIAL_MILLIS, BACKOFF_MAX_MILLIS)
            while (isActive) {
                val outcome = pollSafely()
                if (outcome != OmniLinkPollOutcome.FAILED) errorBackoff.reset()
                val timeoutMillis = when (outcome) {
                    OmniLinkPollOutcome.PROVIDER_MISSING -> null
                    OmniLinkPollOutcome.FAILED -> errorBackoff.next()
                    OmniLinkPollOutcome.EVENTS -> {
                        emptyBackoff.reset()
                        PROMPT_MILLIS
                    }
                    OmniLinkPollOutcome.EMPTY -> if (isInUse()) {
                        emptyBackoff.reset()
                        PROMPT_MILLIS
                    } else {
                        emptyBackoff.next()
                    }
                }
                if (wait(timeoutMillis, wakeSignal)) {
                    errorBackoff.reset()
                    emptyBackoff.reset()
                }
            }
        }
    }

    fun stop() {
        job?.cancel()
        job = null
    }

    /** Polls again now and restarts the backoff. Safe from any thread. */
    fun wake() {
        wakeSignal.trySend(Unit)
    }

    private suspend fun pollSafely(): OmniLinkPollOutcome = try {
        poll()
    } catch (cancelled: CancellationException) {
        throw cancelled
    } catch (error: Exception) {
        onFailure(error)
        OmniLinkPollOutcome.FAILED
    }

    companion object {
        const val PROMPT_MILLIS = 250L
        const val BACKOFF_INITIAL_MILLIS = 2_000L
        const val BACKOFF_MAX_MILLIS = 120_000L
    }
}

/** Returns true when woken, false on timeout. A null timeout waits for a wake only. */
internal suspend fun awaitWake(timeoutMillis: Long?, wake: ReceiveChannel<Unit>): Boolean {
    if (timeoutMillis == null) {
        wake.receive()
        return true
    }
    return withTimeoutOrNull(timeoutMillis) { wake.receive() } != null
}
