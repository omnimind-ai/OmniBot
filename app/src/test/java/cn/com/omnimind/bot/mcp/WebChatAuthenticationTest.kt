package cn.com.omnimind.bot.mcp

import android.content.Context
import cn.com.omnimind.bot.webchat.AgentRunService
import cn.com.omnimind.bot.webchat.BrowserMirrorService
import cn.com.omnimind.bot.webchat.ConversationDomainService
import cn.com.omnimind.bot.webchat.WebChatAvatarService
import cn.com.omnimind.bot.webchat.WorkspaceFileService
import com.tencent.mmkv.MMKV
import io.ktor.http.HttpStatusCode
import io.ktor.http.RequestConnectionPoint
import io.ktor.serialization.gson.gson
import io.ktor.serialization.kotlinx.json.json
import io.ktor.server.application.ApplicationCall
import io.ktor.server.application.call
import io.ktor.server.application.install
import io.ktor.server.cio.CIO
import io.ktor.server.cio.CIOApplicationEngine
import io.ktor.server.engine.EmbeddedServer
import io.ktor.server.engine.embeddedServer
import io.ktor.server.plugins.contentnegotiation.ContentNegotiation
import io.ktor.server.request.ApplicationRequest
import io.ktor.server.response.respond
import io.ktor.server.routing.get
import io.ktor.server.routing.post
import io.ktor.server.routing.routing
import io.modelcontextprotocol.kotlin.sdk.types.McpJson
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.boolean
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.int
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import okhttp3.Response
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.mockito.Mockito.anyString
import org.mockito.Mockito.eq
import org.mockito.Mockito.mock
import org.mockito.Mockito.mockStatic
import org.mockito.Mockito.reset
import org.mockito.Mockito.`when`
import javax.crypto.spec.SecretKeySpec

class WebChatAuthenticationTest {
    private lateinit var server: EmbeddedServer<CIOApplicationEngine, CIOApplicationEngine.Configuration>
    private lateinit var baseUrl: String
    private val client = OkHttpClient()
    private val conversations = mock(ConversationDomainService::class.java)
    private val runs = mock(AgentRunService::class.java)
    private var previousToken: Any? = null
    /** Replaces the socket peer seen by the auth checks; tests can only connect from loopback. */
    @Volatile
    private var peerAddress: String? = null
    private val tokenField = McpServerManager::class.java.getDeclaredField("cachedToken").apply {
        isAccessible = true
    }

    @Before
    fun setUp() {
        previousToken = tokenField.get(McpServerManager)
        tokenField.set(McpServerManager, TOKEN)
        // Initialize the manager's lazy preferences on this thread; no Android/JNI storage is used.
        mockStatic(MMKV::class.java).use { mmkv ->
            mmkv.`when`<MMKV> { MMKV.defaultMMKV() }.thenReturn(preferences)
            McpServerManager.currentState()
        }
        server = embeddedServer(CIO, host = "127.0.0.1", port = 0) {
            install(ContentNegotiation) {
                json(McpJson)
                gson()
            }
            routing {
                post("/webchat/api/session/bootstrap") {
                    McpServerManager.handleWebChatSessionBootstrap(call.withPeer(peerAddress))
                }
                get("/guarded") {
                    if (McpServerManager.requireWebChatAuth(call.withPeer(peerAddress))) {
                        call.respond(HttpStatusCode.NoContent)
                    }
                }
                with(WebChatRoutes) {
                    registerWebChatRoutes(
                        conversations,
                        mock(WorkspaceFileService::class.java),
                        mock(BrowserMirrorService::class.java),
                        runs,
                        mock(WebChatAvatarService::class.java),
                    )
                }
                get("/mcp-json") {
                    call.respond(buildJsonObject {
                        put("jsonrpc", "2.0")
                        put("id", 7)
                        put("result", JsonNull)
                    })
                }
            }
        }.start(wait = false)
        val port = runBlocking { server.engine.resolvedConnectors().single().port }
        baseUrl = "http://127.0.0.1:$port"
    }

    @After
    fun tearDown() {
        if (::server.isInitialized) server.stop(0, 1_000)
        tokenField.set(McpServerManager, previousToken)
        sessions().clear()
        client.connectionPool.evictAll()
        client.dispatcher.executorService.shutdown()
    }

    @Test
    fun webSnapshotIncludesTheHostReservationOnlyForAuthenticatedOptInReads() {
        val path = "/webchat/api/conversations/17/messages?mode=agent"
        org.mockito.Mockito.`when`(runs.hasActiveConversationRun(17L, "agent")).thenReturn(true)
        org.mockito.Mockito.`when`(runs.activeRun(17L)).thenReturn(
            mapOf("taskId" to "task", "sessionId" to "session", "turnId" to "turn")
        )
        runBlocking {
            org.mockito.Mockito.`when`(conversations.listConversationMessages(17L, "agent", false))
                .thenReturn(listOf(mapOf("id" to "query", "user" to 1)))
        }
        request("$path&withRun=true").use { assertEquals(401, it.code) }
        request(path, bearer = TOKEN).use {
            assertEquals(200, it.code)
            assertTrue(Json.parseToJsonElement(it.body.string()) is kotlinx.serialization.json.JsonArray)
        }
        request("$path&withRun=true", bearer = TOKEN).use {
            assertEquals(200, it.code)
            val payload = Json.parseToJsonElement(it.body.string()).jsonObject
            val run = payload.getValue("activeRun").jsonObject
            assertEquals("task", run.getValue("taskId").jsonPrimitive.content)
            assertEquals("session", run.getValue("sessionId").jsonPrimitive.content)
            assertEquals("turn", run.getValue("turnId").jsonPrimitive.content)
            assertTrue(payload.getValue("messages").toString().contains("query"))
        }
    }

    @Test
    fun `settings token creates a cookie session and authorizes subsequent requests`() {
        val cookie = bootstrap("""{"token":"$TOKEN"}""").use { response ->
            assertEquals(200, response.code)
            val body = Json.parseToJsonElement(response.body.string()).jsonObject
            assertTrue(body.getValue("success").jsonPrimitive.boolean)
            val state = body.getValue("server").jsonObject
            assertEquals(TOKEN, state.getValue("token").jsonPrimitive.content)
            assertEquals(8899, state.getValue("port").jsonPrimitive.int)
            assertFalse(state.getValue("running").jsonPrimitive.boolean)
            val setCookie = response.header("Set-Cookie")!!
            assertTrue(setCookie.contains("HttpOnly", ignoreCase = true))
            setCookie.substringBefore(';')
        }
        request("/webchat/api/bootstrap", cookie = cookie).use {
            assertEquals(200, it.code)
            val body = Json.parseToJsonElement(it.body.string()).jsonObject
            assertTrue(body.getValue("capabilities").jsonObject.getValue("conversations").jsonPrimitive.boolean)
        }
        request("/webchat/api/conversations", cookie = cookie).use {
            assertEquals(200, it.code)
        }
        request("/webchat/api/conversations").use {
            assertEquals(401, it.code)
        }
        // Exercise the other Map<String, Any?> request bodies after login, too.
        request("/webchat/api/tasks/test/clarify", body = """{"reply":""}""", cookie = cookie).use {
            assertEquals(400, it.code)
            assertTrue(it.body.string().contains("EMPTY_REPLY"))
        }
    }

    @Test
    fun `invalid or unchanged custom token preserves the current login`() {
        val context = mock(Context::class.java)
        val cookie = bootstrap("{}", bearer = TOKEN).use { it.header("Set-Cookie")!!.substringBefore(';') }
        for (invalid in listOf("", "   ", "Bearer abc", "abc\r\ndef", "中文", "a=b", "==")) {
            assertThrows(IllegalArgumentException::class.java) {
                McpServerManager.setToken(context, invalid)
            }
        }
        assertEquals(TOKEN, McpServerManager.setToken(context, TOKEN).token)
        request("/webchat/api/conversations", cookie = cookie).use { assertEquals(200, it.code) }
    }

    @Test
    fun `custom token persists encrypted and replaces both bearer and cookie logins only after a successful write`() {
        val context = mock(Context::class.java)
        val custom = "my.Token_2026-~+/=="
        val cookie = bootstrap("{}", bearer = TOKEN).use { it.header("Set-Cookie")!!.substringBefore(';') }
        // Use the real vault with a test key instead of an Android signing certificate.
        val key = Class.forName("cn.com.omnimind.bot.mcp.TokenVault")
            .getDeclaredField("cachedKey").apply { isAccessible = true }
        val previousKey = key.get(null)
        try {
            key.set(null, SecretKeySpec(ByteArray(32), "AES"))
            assertThrows(IllegalStateException::class.java) {
                McpServerManager.setToken(context, custom)
            }
            assertEquals(TOKEN, McpServerManager.currentState().token)
            request("/webchat/api/conversations", cookie = cookie).use { assertEquals(200, it.code) }

            var stored: String? = null
            val vault = "mcp_server_token_v2"
            `when`(preferences.encode(eq(vault), anyString())).thenAnswer {
                stored = it.getArgument(1)
                true
            }
            `when`(preferences.decodeString(vault)).thenAnswer { stored }
            val updated = McpServerManager.setToken(context, "  $custom  ")
            assertEquals(custom, updated.token)
            assertFalse(updated.running)
            assertNotNull(stored)
            assertFalse(stored!!.contains(custom))
            tokenField.set(McpServerManager, null)
            assertEquals(custom, McpServerManager.currentState().token)
            request("/webchat/api/conversations", bearer = TOKEN).use { assertEquals(401, it.code) }
            request("/webchat/api/conversations", cookie = cookie).use { assertEquals(401, it.code) }
            request("/webchat/api/conversations", bearer = custom).use { assertEquals(200, it.code) }
            bootstrap("""{"token":"$custom"}""").use { assertEquals(200, it.code) }

            val generated = McpServerManager.refreshToken(context).token
            assertTrue(generated.isNotBlank() && generated != custom)
            request("/webchat/api/conversations", bearer = custom).use { assertEquals(401, it.code) }
            request("/webchat/api/conversations", bearer = generated).use { assertEquals(200, it.code) }
        } finally {
            key.set(null, previousKey)
            reset(preferences)
        }
    }

    @Test
    fun `wrong and missing tokens never create a session`() {
        for (body in listOf("""{"token":"wrong"}""", "{}", """{"token":""}""", "{", "null", "[]")) {
            bootstrap(body).use {
                assertEquals(HttpStatusCode.Forbidden.value, it.code)
                assertEquals(null, it.header("Set-Cookie"))
                assertTrue(it.body.string().contains("Authentication failed"))
            }
        }
        assertTrue(sessions().isEmpty())
    }

    @Test
    fun `authenticated requests still reject malformed JSON and non JSON content types`() {
        for (body in listOf("{", "null", "[]", "true")) {
            request("/webchat/api/tasks/test/clarify", body = body, bearer = TOKEN).use {
                assertEquals(400, it.code)
            }
        }
        request(
            "/webchat/api/tasks/test/clarify",
            body = """{"reply":"hello"}""",
            bearer = TOKEN,
            contentType = "text/plain",
        ).use {
            assertEquals(415, it.code)
        }
    }

    @Test
    fun `bearer authentication remains supported`() {
        bootstrap("{}", bearer = TOKEN).use {
            assertEquals(200, it.code)
            assertNotNull(it.header("Set-Cookie"))
        }
        request("/webchat/api/conversations", bearer = TOKEN).use {
            assertEquals(200, it.code)
        }
        request("/webchat/api/conversations", bearer = "wrong").use {
            assertEquals(401, it.code)
        }
    }

    @Test
    fun `public peer cannot pass as LAN through client supplied headers`() {
        val accepted = mutableListOf<String>()
        for (peer in listOf("203.0.113.7", "2001:db8:0:0:0:0:0:7", "unknown")) {
            peerAddress = peer
            for (spoofed in listOf(
                emptyMap(), // The LAN Host header alone must not grant access either.
                mapOf("X-Forwarded-For" to "192.168.1.20"),
                mapOf("X-Forwarded-For" to "127.0.0.1, 203.0.113.7"),
                mapOf("X-Real-IP" to "10.0.0.2"),
                mapOf("Forwarded" to "for=192.168.1.20"),
            )) {
                request("/guarded", bearer = TOKEN, headers = spoofed).use {
                    if (it.code != 403) accepted += "guarded $peer $spoofed"
                }
                bootstrap("""{"token":"$TOKEN"}""", headers = spoofed).use {
                    if (it.code != 403) accepted += "bootstrap $peer $spoofed"
                }
            }
        }
        assertEquals(emptyList<String>(), accepted)
        assertTrue(sessions().isEmpty())
    }

    @Test
    fun `LAN VPN and loopback peers keep access`() {
        for (peer in listOf("192.168.1.23", "10.0.0.5", "172.16.4.2", "100.100.1.2", "127.0.0.1", "0:0:0:0:0:0:0:1")) {
            peerAddress = peer
            bootstrap("""{"token":"$TOKEN"}""").use { assertEquals(peer, 200, it.code) }
            request("/guarded", bearer = TOKEN).use { assertEquals(peer, 204, it.code) }
            request("/guarded").use { assertEquals(peer, 401, it.code) }
        }
    }

    @Test
    fun `LAN peer with a public Host header is still rejected`() {
        peerAddress = "192.168.1.23"
        request("/guarded", bearer = TOKEN, headers = mapOf("Host" to "rebind.example")).use {
            assertEquals(403, it.code)
        }
    }

    @Test
    fun `expired cookie is rejected`() {
        sessions()["expired"] = System.currentTimeMillis() - 1
        request("/webchat/api/conversations", cookie = "omnibot_webchat_session=expired").use {
            assertEquals(401, it.code)
        }
    }

    @Test
    fun `MCP retains its kotlinx JSON representation`() {
        request("/mcp-json").use {
            assertEquals(200, it.code)
            assertEquals(
                Json.parseToJsonElement("""{"jsonrpc":"2.0","id":7,"result":null}"""),
                Json.parseToJsonElement(it.body.string()),
            )
        }
    }

    private fun ApplicationCall.withPeer(address: String?): ApplicationCall {
        if (address == null) return this
        val original = this
        return object : ApplicationCall by original {
            override val request = object : ApplicationRequest by original.request {
                override val local = object : RequestConnectionPoint by original.request.local {
                    override val remoteAddress: String = address
                }
            }
        }
    }

    private fun bootstrap(
        body: String,
        bearer: String? = null,
        headers: Map<String, String> = emptyMap(),
    ): Response =
        request("/webchat/api/session/bootstrap", body = body, bearer = bearer, headers = headers)

    private fun request(
        path: String,
        body: String? = null,
        cookie: String? = null,
        bearer: String? = null,
        contentType: String = "application/json",
        headers: Map<String, String> = emptyMap(),
    ): Response = client.newCall(Request.Builder().url(baseUrl + path).apply {
        header("Accept", "application/json")
        if (body != null) post(body.toRequestBody(contentType.toMediaType()))
        if (cookie != null) header("Cookie", cookie)
        if (bearer != null) header("Authorization", "Bearer $bearer")
        headers.forEach { (name, value) -> header(name, value) }
    }.build()).execute()

    @Suppress("UNCHECKED_CAST")
    private fun sessions(): MutableMap<String, Long> =
        McpServerManager::class.java.getDeclaredField("webChatSessions").let {
            it.isAccessible = true
            it.get(McpServerManager) as MutableMap<String, Long>
        }

    private companion object {
        val preferences: MMKV = mock(MMKV::class.java)
        const val TOKEN = "test-local-service-token_0123456789="
    }
}
