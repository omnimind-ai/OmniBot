package cn.com.omnimind.bot.agent.runtime

import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

class AntigravityRuntimeTest {
    @Test
    fun catalogDefinesAntigravityAcpProfile() {
        val agentsJson = File("src/main/assets/acp/agents.json").readText()
        val catalog = AcpAgentCatalog.parse(agentsJson, isEnglishLocale = true) { assetPath ->
            File("src/main/assets/$assetPath").readText()
        }
        val profile = catalog.definition(ANTIGRAVITY_AGENT_ID)
        assertNotNull(profile)
        requireNotNull(profile)
        assertEquals("Antigravity", profile.name)
        assertEquals("agy", profile.command)
        assertEquals(
            listOf("acp", "--gemini-dir", ANTIGRAVITY_GEMINI_HOME, "--app-data-dir", ANTIGRAVITY_APP_DATA_DIR),
            profile.arguments,
        )
        assertTrue(profile.builtIn)
        val runtime = requireNotNull(profile.officialRuntime)
        assertFalse(runtime.usesSharedProvider)
        assertEquals("antigravity", runtime.terminalPackageId)
        assertEquals(ManagedAgentUninstallStrategy.ANTIGRAVITY, runtime.managedUninstallStrategy)
        assertEquals(AcpHarnessAdapters.antigravity, runtime.harnessAdapter)
        assertTrue(runtime.isManagedAdapter)
        assertEquals(true, profile.toPayload()["managedAdapter"])
        assertEquals(true, profile.toPayload()["uninstallable"])
        assertTrue(runtime.managedInstallCommand.orEmpty().contains("antigravity-cli-auto-updater"))
    }

    @Test
    fun harnessAdapterDisablesClientWriteAndTerminal() {
        val adapter = AcpHarnessAdapters.forConfigAdapterId("antigravity")
        assertEquals(AcpHarnessAdapters.antigravity, adapter)
        assertFalse(adapter.supportsClientFileWrite)
        assertFalse(adapter.supportsClientTerminal)
    }

    @Test
    fun launchEnvironmentAdaptsPerAuthMethod() {
        val oauthEnv = antigravityLaunchEnvironment(
            AntigravityConfig(authMethod = AntigravityAuthMethod.OAUTH_PERSONAL),
        )
        assertEquals(ANTIGRAVITY_GEMINI_HOME, oauthEnv["GEMINI_HOME"])
        assertEquals("1", oauthEnv["AGY_ACP_FORCE_FILE_STORAGE"])
        assertEquals("true", oauthEnv["AGY_CLI_DISABLE_AUTO_UPDATE"])
        assertEquals("oauth-personal", oauthEnv[OMNIBOT_ANTIGRAVITY_AUTH_METHOD_ENV])
        assertTrue(oauthEnv["SSH_CONNECTION"]?.isNotBlank() == true)
        assertNull(oauthEnv["GEMINI_API_KEY"])

        val apiKeyEnv = antigravityLaunchEnvironment(
            AntigravityConfig(
                authMethod = AntigravityAuthMethod.GEMINI_API_KEY,
                apiKey = "test-gemini-key",
            ),
        )
        assertEquals("test-gemini-key", apiKeyEnv["GEMINI_API_KEY"])
        assertEquals("gemini-api-key", apiKeyEnv[OMNIBOT_ANTIGRAVITY_AUTH_METHOD_ENV])
        assertNull(apiKeyEnv["SSH_CONNECTION"])

        val agentPlatformEnv = antigravityLaunchEnvironment(
            AntigravityConfig(
                authMethod = AntigravityAuthMethod.AGENT_PLATFORM,
                apiKey = "test-google-key",
            ),
        )
        assertEquals("test-google-key", agentPlatformEnv["GOOGLE_API_KEY"])
    }

    @Test
    fun configAdapterReadsAndWritesSettingsAndCredentials() = runBlocking {
        val files = linkedMapOf<String, String>()
        val access = object : AgentConfigFileAccess {
            override suspend fun read(path: String, executorKey: String): String =
                files[path].orEmpty()

            override suspend fun write(path: String, content: String, executorKey: String) {
                files[path] = content
            }
        }
        val input = AgentProviderMappingInput(
            agentId = ANTIGRAVITY_AGENT_ID,
            provider = null,
            model = null,
            harnessAdapter = AcpHarnessAdapters.antigravity,
        )
        val writes = AntigravityConfigAdapter.directConfigWrites(
            input = input,
            args = mapOf(
                "authMethod" to "gemini-api-key",
                "apiKey" to "AIza-test-key",
            ),
            providerModels = emptyList(),
        )
        writes.forEach { access.write(it.path, it.content, it.executorKey) }
        files[ANTIGRAVITY_OAUTH_TOKEN_PATH] = """{"token":{"access_token":"tok"}}"""

        val read = AntigravityConfigAdapter.readConfig(input, access)
        assertEquals("antigravity", read["kind"])
        assertEquals("gemini-api-key", read["authMethod"])
        assertEquals("AIza-test-key", read["apiKey"])
        assertEquals(true, read["signedIn"])
        assertEquals(ANTIGRAVITY_OAUTH_TOKEN_PATH, read["authPath"])
        assertEquals(false, read["usesSharedProvider"])
        assertFalse(files[ANTIGRAVITY_SETTINGS_JSON_PATH].orEmpty().contains("AIza-test-key"))
    }

    @Test
    fun parsesAndValidatesOAuthUrlAndResponses() {
        val url = "https://accounts.google.com/o/oauth2/auth" +
            "?response_type=code" +
            "&redirect_uri=https%3A%2F%2Fantigravity.google%2Foauth-callback" +
            "&state=state-123"
        val extracted = extractAntigravityAuthorizationUrlFromLine(
            "$ANTIGRAVITY_AUTH_STDOUT_PREFIX$url",
        )
        assertNotNull(extracted)
        requireNotNull(extracted)
        assertEquals(url, extracted.authorizationUrl)
        assertEquals(ANTIGRAVITY_CODE_REDIRECT_URI, extracted.redirectUri)
        assertEquals("state-123", extracted.state)

        // Reject arbitrary non-Google host
        assertNull(
            parseAntigravityAuthorizationUrl(
                "https://evil.example/o/oauth2/auth?response_type=code&redirect_uri=https%3A%2F%2Fantigravity.google%2Foauth-callback&state=abc",
            ),
        )

        // Accepts raw code
        assertEquals(
            "4/0AeanS0-code-value",
            validateAntigravityLoginResponse(extracted, "4/0AeanS0-code-value"),
        )
        // Accepts matching callback URL
        val callback = "$ANTIGRAVITY_CODE_REDIRECT_URI?state=state-123&code=abc123"
        assertEquals(callback, validateAntigravityLoginResponse(extracted, callback))
        // Rejects mismatched state
        assertNull(
            validateAntigravityLoginResponse(
                extracted,
                "$ANTIGRAVITY_CODE_REDIRECT_URI?state=wrong&code=abc123",
            ),
        )
    }

    @Test
    fun normalizesAuthPromptAndSessionContentOnStdio() {
        assertEquals(
            "",
            normalizeAntigravityStdioLine(
                "${ANTIGRAVITY_AUTH_STDOUT_PREFIX}https://accounts.google.com/o/oauth2/auth?response_type=code&state=1&redirect_uri=https%3A%2F%2Fantigravity.google%2Foauth-callback",
            ),
        )

        val line = """{"jsonrpc":"2.0","method":"session/update","params":{"sessionId":"s1","update":{"sessionUpdate":"tool_call_update","toolCallId":"t1","content":[{"type":"session","sessionId":"child-1"},{"type":"content","content":{"type":"text","text":"ok"}}]}}}"""
        val normalized = normalizeAntigravityStdioLine(line)
        assertFalse(normalized.contains("\"type\":\"session\""))
        assertTrue(normalized.contains("\"text\":\"ok\""))
    }
}
