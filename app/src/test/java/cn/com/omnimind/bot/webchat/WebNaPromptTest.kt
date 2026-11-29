package cn.com.omnimind.bot.webchat

import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertThrows
import org.junit.Test

class WebNaPromptTest {
    @Test
    fun `a new web conversation loads its cloud binding before prompting and stays live for mobile input`() = runBlocking {
        val firstUpdate = CompletableDeferred<Unit>()
        val terminal = CompletableDeferred<Unit>()
        val finished = CompletableDeferred<String?>()
        val methods = mutableListOf<String>()
        val result = withTimeout(3000) {
            startWebNaPrompt(this@runBlocking, "web-task", mapOf("conversationId" to 12L), firstUpdate,
                call = { method, args ->
                    methods += method
                    if (method == "session/load") {
                        assertEquals(mapOf("agentId" to "na-cloud", "conversationId" to 12L), args)
                        mapOf("sessionId" to "test-cloud-session", "thread" to
                            mapOf("awaitingMaterial" to mapOf("runId" to "waiting-turn")))
                    } else {
                        assertEquals("test-cloud-session", args["sessionId"])
                        assertEquals("web-task", args["requestId"])
                        assertEquals("web-task-user", args["userMessageId"])
                        assertEquals("waiting-turn", args["expectedWaitRunId"])
                        firstUpdate.complete(Unit)
                        terminal.await()
                        mapOf("stopReason" to "end_turn")
                    }
                },
                bind = { assertEquals("test-cloud-session", it) },
                finish = { finished.complete(it) },
            )
        }
        assertEquals(listOf("session/load", "session/prompt"), methods)
        assertEquals("web-task", result["turnId"])
        assertFalse(finished.isCompleted)
        terminal.complete(Unit)
        assertEquals(null, withTimeout(3000) { finished.await() })
    }

    @Test
    fun `a denied session never starts a web prompt`() {
        val methods = mutableListOf<String>()
        assertThrows(IllegalStateException::class.java) {
            runBlocking {
                startWebNaPrompt(this, "web-task", mapOf("conversationId" to 12L), CompletableDeferred(),
                    call = { method, _ -> methods += method; error("session denied") },
                    bind = { error("unexpected binding") },
                    finish = { error("unexpected completion") },
                )
            }
        }
        assertEquals(listOf("session/load"), methods)
    }
}
