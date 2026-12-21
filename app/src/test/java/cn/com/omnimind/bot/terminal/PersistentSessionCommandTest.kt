package cn.com.omnimind.bot.terminal

import cn.com.omnimind.bot.terminal.EmbeddedTerminalRuntime.PersistentSessionSnapshot
import cn.com.omnimind.bot.terminal.EmbeddedTerminalRuntime.awaitSessionCommandTranscript
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.async
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class PersistentSessionCommandTest {
    @Test
    fun `missing or exited terminal ends the wait without a fabricated completion`() = runBlocking {
        for (snapshot in listOf(null, PersistentSessionSnapshot("partial", false, 7))) {
            val output = mutableListOf<String>()
            val failure = runCatching {
                withTimeout(500) {
                    awaitSessionCommandTranscript("token", 0, MutableStateFlow(0L), { snapshot }, output::add)
                }
            }.exceptionOrNull()
            assertTrue(
                "Expected terminal failure, got $failure",
                failure is IllegalStateException && failure !is CancellationException
            )
            if (snapshot != null) {
                assertTrue(failure!!.message.orEmpty().contains("exit=7"))
                assertEquals(listOf("partial"), output)
            }
        }
    }

    @Test
    fun `formal command marker wins over subsequent shell exit`() = runBlocking {
        repeat(40) {
            val transcript = "done\n__OMNIBOT_SESSION_DONE__:token:0\n"
            val result = awaitSessionCommandTranscript("token", 0, MutableStateFlow(0L), {
                PersistentSessionSnapshot(transcript, false, 0)
            })
            assertEquals(transcript, result)
        }
    }

    @Test
    fun `cancelling a live wait permits the next independent command`() = runBlocking {
        val seen = CompletableDeferred<Unit>()
        val task = launch {
            awaitSessionCommandTranscript("old", 0, MutableStateFlow(0L), {
                seen.complete(Unit)
                PersistentSessionSnapshot("", true)
            })
        }
        seen.await()
        task.cancelAndJoin()
        assertTrue(task.isCancelled)
        val next = "__OMNIBOT_SESSION_DONE__:next:0\n"
        val result = awaitSessionCommandTranscript("next", 0, MutableStateFlow(0L), {
            PersistentSessionSnapshot(next, true)
        })
        assertEquals(next, result)
    }

    @Test
    fun `silent command sleeps until its session changes`() = runBlocking {
        val revision = MutableStateFlow(0L)
        val started = CompletableDeferred<Unit>()
        var reads = 0
        val completed = "done\n__OMNIBOT_SESSION_DONE__:token:0\n"
        val result = async {
            awaitSessionCommandTranscript("token", 0, revision, {
                reads++
                started.complete(Unit)
                val transcript = if (revision.value == 0L) "" else completed
                PersistentSessionSnapshot(transcript, true)
            })
        }
        started.await()
        delay(400)
        assertEquals(1, reads)
        revision.value++
        assertEquals(completed, withTimeout(1000) { result.await() })
        assertEquals(2, reads)
    }

    @Test
    fun `close or replacement while streaming wakes the waiter`() = runBlocking {
        val revision = MutableStateFlow(0L)
        val failure = runCatching {
            withTimeout(1000) {
                awaitSessionCommandTranscript("token", 0, revision, {
                    if (revision.value != 0L) null else PersistentSessionSnapshot("output", true)
                }) { revision.value++ }
            }
        }.exceptionOrNull()
        assertTrue(failure is IllegalStateException && failure !is CancellationException)
    }
}
