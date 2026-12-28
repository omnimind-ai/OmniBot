package cn.com.omnimind.bot.notifications

import cn.com.omnimind.bot.util.ExponentialBackoff
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.filter
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.merge

/**
 * Decides when Na messages are requested. [network] holds the default network, or null
 * while offline. It matters only after an error, so a server on this device stays
 * reachable without a network.
 */
internal class NaReceptionLoop(
    private val mayReceive: () -> Boolean,
    private val synchronize: suspend () -> Unit,
    private val healthyDelay: () -> Long,
    private val network: StateFlow<Any?>,
    private val wait: suspend (millis: Long) -> Unit = { delay(it) },
) {
    /** Returns once [mayReceive] is false. */
    suspend fun run() {
        val backoff = ExponentialBackoff(BACKOFF_INITIAL_MILLIS, BACKOFF_MAX_MILLIS)
        while (true) {
            // Read before the attempt, so a change that breaks the attempt still counts.
            val attemptedOn = network.value
            try {
                if (!mayReceive()) return
                synchronize()
                backoff.reset()
                wait(healthyDelay())
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (_: Exception) {
                if (awaitNetworkChange(attemptedOn, backoff.next())) backoff.reset()
            }
        }
    }

    /** Returns true once a network other than [attemptedOn] is up, or false after
     * [timeoutMillis]. The timeout does not apply while offline. */
    private suspend fun awaitNetworkChange(attemptedOn: Any?, timeoutMillis: Long): Boolean {
        val changed = merge(
            network.filter { it == null || it != attemptedOn }.map { true },
            flow {
                wait(timeoutMillis)
                emit(false)
            },
        ).first()
        if (changed) network.first { it != null }
        return changed
    }

    companion object {
        const val BACKOFF_INITIAL_MILLIS = 15_000L
        const val BACKOFF_MAX_MILLIS = 600_000L
    }
}
