package cn.com.omnimind.bot.agent

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotSame
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test

class LiveAgentBrowserSessionStoreTest {
    private class FakeSession(
        override val workspaceId: String
    ) : AgentBrowserLiveSessionHandle {
        var closeCount: Int = 0
            private set
        var pageTitle: String = "Initial"
        override var isIdle: Boolean = false

        override fun closeSession() {
            closeCount += 1
        }
    }

    @Test
    fun `reuses live session for same workspace`() {
        val store = LiveAgentBrowserSessionStore<FakeSession>()

        val first = store.acquire("conversation_1") {
            FakeSession(workspaceId = "conversation_1")
        }
        val second = store.acquire("conversation_1") {
            FakeSession(workspaceId = "conversation_1")
        }

        assertSame(first, second)
        assertEquals(0, first.closeCount)
    }

    @Test
    fun `keeps independent live sessions when workspace changes`() {
        val store = LiveAgentBrowserSessionStore<FakeSession>()

        val first = store.acquire("conversation_1") {
            FakeSession(workspaceId = "conversation_1")
        }
        val second = store.acquire("conversation_2") {
            FakeSession(workspaceId = "conversation_2")
        }

        assertNotSame(first, second)
        assertEquals(0, first.closeCount)
        assertEquals(0, second.closeCount)
    }

    @Test
    fun `reusing same live session preserves existing tab state`() {
        val store = LiveAgentBrowserSessionStore<FakeSession>()

        val first = store.acquire("conversation_1") {
            FakeSession(workspaceId = "conversation_1")
        }
        first.pageTitle = "Logged In"

        val reused = store.acquire("conversation_1") {
            FakeSession(workspaceId = "conversation_1")
        }

        assertSame(first, reused)
        assertEquals("Logged In", reused.pageTitle)
    }

    @Test
    fun `closing idle sessions keeps the ones in use`() {
        val store = LiveAgentBrowserSessionStore<FakeSession>()
        val open = store.acquire("open") { FakeSession("open") }
        val idle = store.acquire("idle") { FakeSession("idle").apply { isIdle = true } }

        store.closeIdle()

        assertEquals(0, open.closeCount)
        assertEquals(1, idle.closeCount)
        assertNull(store.current())
        assertSame(open, store.acquire("open") { FakeSession("open") })
        assertNotSame(idle, store.acquire("idle") { FakeSession("idle") })
    }

    @Test
    fun `only a tab without a page is blank`() {
        assertTrue(isBlankBrowserPage(null))
        assertTrue(isBlankBrowserPage("about:blank"))
        assertFalse(isBlankBrowserPage("https://example.com/form"))
        assertFalse(isBlankBrowserPage("data:text/html,x"))
    }
}
