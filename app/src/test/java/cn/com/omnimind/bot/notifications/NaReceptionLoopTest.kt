package cn.com.omnimind.bot.notifications

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.yield
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.IOException

class NaReceptionLoopTest {
    private val wifi = Any()
    private val cellular = Any()

    /** Plays one round per entry (true = success) with an instant clock and returns every wait. */
    private fun waitsFor(
        rounds: List<Boolean>,
        network: Any? = wifi,
        healthyDelay: (round: Int) -> Long = { 500 },
    ): List<Long> = runBlocking {
        val waits = mutableListOf<Long>()
        var syncs = 0
        NaReceptionLoop(
            mayReceive = { syncs < rounds.size },
            synchronize = { if (!rounds[syncs++]) throw IOException("server down") },
            healthyDelay = { healthyDelay(syncs) },
            network = MutableStateFlow(network),
            wait = { millis -> waits.addBounded(millis) },
        ).run()
        waits
    }

    /** An Error passes the loop's own handling, so a loop that never stops fails instead of hanging. */
    private fun MutableList<Long>.addBounded(millis: Long) {
        add(millis)
        if (size > 20) throw AssertionError("the loop did not stop: $this")
    }

    /** Runs the loop with syncs that always fail. Only [instantWaits] waits time out;
     * later ones last until the network ends them. */
    private class FailingLoop(
        val network: MutableStateFlow<Any?>,
        private val instantWaits: Int = 0,
        private val duringSync: (sync: Int) -> Unit = {},
    ) {
        var syncs = 0
        val waits = mutableListOf<Long>()
        private val loop = NaReceptionLoop(
            mayReceive = { true },
            synchronize = {
                syncs++
                duringSync(syncs)
                throw IOException("unreachable")
            },
            healthyDelay = { 500 },
            network = network,
            wait = { millis ->
                waits += millis
                if (waits.size > instantWaits) awaitCancellation()
            },
        )

        fun play(check: suspend FailingLoop.() -> Unit) = runBlocking {
            val job = launch { loop.run() }
            settle()
            check()
            job.cancel()
        }

        suspend fun settle() = repeat(50) { yield() }
    }

    @Test
    fun errorsBackOffToTenMinutes() {
        assertEquals(
            listOf<Long>(15_000, 30_000, 60_000, 120_000, 240_000, 480_000, 600_000, 600_000),
            waitsFor(List(8) { false }),
        )
    }

    @Test
    fun aSuccessResetsTheBackoff() {
        assertEquals(
            listOf<Long>(15_000, 30_000, 500, 15_000),
            waitsFor(listOf(false, false, true, false)),
        )
    }

    @Test
    fun theHealthyDelayIsReadAgainEachRound() {
        assertEquals(
            listOf<Long>(500, 30_000, 500),
            waitsFor(List(3) { true }, healthyDelay = { round -> if (round == 2) 30_000 else 500 }),
        )
    }

    @Test
    fun aLocalServerKeepsWorkingWithoutANetwork() {
        assertEquals(listOf<Long>(500, 500, 500), waitsFor(List(3) { true }, network = null))
    }

    @Test
    fun anOfflineErrorWaitsForANetworkInsteadOfTheClock() =
        FailingLoop(MutableStateFlow(null), instantWaits = 5).play {
            assertEquals(1, syncs)
            network.value = wifi
            settle()
            assertTrue("no retry after the network returned", syncs > 1)
        }

    @Test
    fun losingTheNetworkDuringABackoffSuspendsUntilItReturns() =
        FailingLoop(MutableStateFlow(wifi)).play {
            network.value = null
            settle()
            assertEquals(1, syncs)
            network.value = wifi
            settle()
            assertEquals(2, syncs)
            assertEquals(listOf<Long>(15_000, 15_000), waits)
        }

    @Test
    fun aNetworkChangeEndsTheWaitAndResetsTheBackoff() =
        FailingLoop(MutableStateFlow(wifi), instantWaits = 1).play {
            assertEquals(listOf<Long>(15_000, 30_000), waits)
            network.value = cellular
            settle()
            assertEquals(3, syncs)
            assertEquals(listOf<Long>(15_000, 30_000, 15_000), waits)
        }

    @Test
    fun aNetworkChangeDuringAFailedSyncIsNotLost() {
        val network = MutableStateFlow<Any?>(wifi)
        FailingLoop(network, duringSync = { sync -> if (sync == 1) network.value = cellular }).play {
            assertEquals(2, syncs)
        }
    }

    @Test
    fun disabledReceptionNeverSynchronizes() = runBlocking {
        var syncs = 0
        val waits = mutableListOf<Long>()
        NaReceptionLoop(
            mayReceive = { false },
            synchronize = { syncs++ },
            healthyDelay = { 500 },
            network = MutableStateFlow(wifi),
            wait = { millis -> waits.addBounded(millis) },
        ).run()
        assertEquals(0, syncs)
        assertEquals(emptyList<Long>(), waits)
    }

    @Test
    fun anOwnerMismatchStopsARunningLoop() = runBlocking {
        var owner = "first"
        var syncs = 0
        val waits = mutableListOf<Long>()
        NaReceptionLoop(
            mayReceive = { owner == "first" },
            synchronize = {
                syncs++
                owner = "second"
            },
            healthyDelay = { 500 },
            network = MutableStateFlow(wifi),
            wait = { millis -> waits.addBounded(millis) },
        ).run()
        assertEquals(1, syncs)
        assertEquals(listOf<Long>(500), waits)
    }

    @Test
    fun aFailedStateCheckBacksOffInsteadOfEndingTheLoop() = runBlocking {
        var checks = 0
        val waits = mutableListOf<Long>()
        NaReceptionLoop(
            mayReceive = {
                checks++
                if (checks == 1) throw IllegalStateException("store unreadable")
                false
            },
            synchronize = {},
            healthyDelay = { 500 },
            network = MutableStateFlow(wifi),
            wait = { millis -> waits.addBounded(millis) },
        ).run()
        assertEquals(2, checks)
        assertEquals(listOf<Long>(15_000), waits)
    }

    @Test
    fun cancellationIsRethrownAndNeverRetried() = runBlocking {
        val cancelled = CancellationException("stopped")
        val waits = mutableListOf<Long>()
        val thrown = runCatching {
            NaReceptionLoop(
                mayReceive = { true },
                synchronize = { throw cancelled },
                healthyDelay = { 500 },
                network = MutableStateFlow(wifi),
                wait = { millis -> waits.addBounded(millis) },
            ).run()
        }.exceptionOrNull()
        assertTrue("got $thrown", thrown is CancellationException && thrown.message == "stopped")
        assertEquals(emptyList<Long>(), waits)
    }

    @Test
    fun cancellingTheJobEndsABackoff() = runBlocking {
        val network = MutableStateFlow<Any?>(wifi)
        var syncs = 0
        val job = launch {
            NaReceptionLoop(
                mayReceive = { true },
                synchronize = {
                    syncs++
                    throw IOException("unreachable")
                },
                healthyDelay = { 500 },
                network = network,
            ).run()
        }
        repeat(50) { yield() }
        job.cancel()
        job.join()
        network.value = cellular
        repeat(50) { yield() }
        assertEquals(1, syncs)
    }
}
