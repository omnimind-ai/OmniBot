package cn.com.omnimind.bot.plugin.official

import cn.com.omnimind.bot.plugin.official.OmniLinkPollOutcome.EMPTY
import cn.com.omnimind.bot.plugin.official.OmniLinkPollOutcome.EVENTS
import cn.com.omnimind.bot.plugin.official.OmniLinkPollOutcome.FAILED
import cn.com.omnimind.bot.plugin.official.OmniLinkPollOutcome.PROVIDER_MISSING
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import kotlinx.coroutines.yield
import org.junit.Assert.assertEquals
import org.junit.Test

class OmniLinkEventPollLoopTest {
    /** Plays [outcomes] with an instant clock and returns the wait after each poll. */
    private fun waitsFor(
        outcomes: List<OmniLinkPollOutcome>,
        isInUse: (poll: Int) -> Boolean = { false },
        wokenAfter: Set<Int> = emptySet(),
    ): List<Long?> = runBlocking {
        val waits = mutableListOf<Long?>()
        val finished = CompletableDeferred<Unit>()
        var polls = 0
        val loop = OmniLinkEventPollLoop(
            scope = this,
            poll = { outcomes[polls++] },
            isInUse = { isInUse(polls) },
            wait = { timeout, _ ->
                waits += timeout
                if (polls == outcomes.size) {
                    finished.complete(Unit)
                    awaitCancellation()
                }
                polls in wokenAfter
            },
        )
        loop.start()
        withTimeout(5_000) { finished.await() }
        loop.stop()
        waits
    }

    private val backoffToCap = listOf<Long?>(2_000, 4_000, 8_000, 16_000, 32_000, 64_000, 120_000, 120_000)

    @Test
    fun failuresBackOffToTwoMinutesEvenWhileVisible() {
        assertEquals(backoffToCap, waitsFor(List(8) { FAILED }, isInUse = { true }))
    }

    @Test
    fun thrownErrorsBackOffLikeFailures() = runBlocking {
        val waits = mutableListOf<Long?>()
        val finished = CompletableDeferred<Unit>()
        val errors = mutableListOf<String?>()
        val loop = OmniLinkEventPollLoop(
            scope = this,
            poll = { error("gateway down") },
            isInUse = { true },
            onFailure = { errors += it.message },
            wait = { timeout, _ ->
                waits += timeout
                if (waits.size == 3) {
                    finished.complete(Unit)
                    awaitCancellation()
                }
                false
            },
        )
        loop.start()
        withTimeout(5_000) { finished.await() }
        loop.stop()
        assertEquals(listOf<Long?>(2_000, 4_000, 8_000), waits)
        assertEquals(List(3) { "gateway down" }, errors)
    }

    @Test
    fun emptyResultsStayPromptWhileInUse() {
        assertEquals(List<Long?>(4) { 250 }, waitsFor(List(4) { EMPTY }, isInUse = { true }))
    }

    @Test
    fun emptyResultsBackOffToTwoMinutesWhileHiddenAndIdle() {
        assertEquals(backoffToCap, waitsFor(List(8) { EMPTY }))
    }

    @Test
    fun aReceivedEventResetsTheBackoff() {
        assertEquals(
            listOf<Long?>(2_000, 4_000, 250, 2_000),
            waitsFor(listOf(EMPTY, EMPTY, EVENTS, EMPTY)),
        )
    }

    @Test
    fun aCleanReadResetsTheErrorBackoff() {
        assertEquals(
            listOf<Long?>(2_000, 4_000, 250, 2_000),
            waitsFor(listOf(FAILED, FAILED, EMPTY, FAILED), isInUse = { true }),
        )
    }

    @Test
    fun usingTheAppResetsTheIdleBackoff() {
        assertEquals(
            listOf<Long?>(2_000, 4_000, 250, 2_000),
            waitsFor(List(4) { EMPTY }, isInUse = { poll -> poll == 3 }),
        )
    }

    @Test
    fun aWakeResetsTheBackoff() {
        assertEquals(
            listOf<Long?>(2_000, 4_000, 2_000),
            waitsFor(List(3) { FAILED }, wokenAfter = setOf(2)),
        )
    }

    @Test
    fun aMissingProviderSuspendsUntilWokenAndStopEndsTheLoop() = runBlocking {
        var polls = 0
        val loop = OmniLinkEventPollLoop(
            scope = this,
            poll = { polls++; PROVIDER_MISSING },
            isInUse = { true },
        )
        loop.start()
        repeat(20) { yield() }
        assertEquals(1, polls)

        loop.wake()
        repeat(20) { yield() }
        assertEquals(2, polls)

        loop.stop()
        loop.wake()
        repeat(20) { yield() }
        assertEquals(2, polls)
    }

    @Test
    fun aWakeEndsALongBackoffAtOnceAndIsNotLostDuringAPoll() = runBlocking {
        var polls = 0
        lateinit var loop: OmniLinkEventPollLoop
        loop = OmniLinkEventPollLoop(
            scope = this,
            poll = {
                polls++
                if (polls == 1) loop.wake()
                FAILED
            },
            isInUse = { false },
        )
        loop.start()
        repeat(20) { yield() }
        assertEquals(2, polls)
        loop.wake()
        repeat(20) { yield() }
        assertEquals(3, polls)
        loop.stop()
    }

    @Test
    fun oneBrokenDeviceDoesNotSlowTheOthers() {
        assertEquals(EMPTY, combineDeviceOutcomes(listOf(FAILED, EMPTY)))
        assertEquals(EVENTS, combineDeviceOutcomes(listOf(EMPTY, EVENTS, FAILED)))
        assertEquals(FAILED, combineDeviceOutcomes(listOf(FAILED, FAILED)))
    }
}
