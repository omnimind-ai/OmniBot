package cn.com.omnimind.bot.agent.runtime

import cn.com.omnimind.baselib.llm.ProviderModelOption
import com.google.gson.GsonBuilder
import com.google.gson.JsonObject
import com.google.gson.JsonParser
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject as KxJsonObject
import kotlinx.serialization.json.JsonPrimitive
import java.net.URI
import java.net.URLDecoder
import java.nio.charset.StandardCharsets

internal const val ANTIGRAVITY_AGENT_ID = "antigravity-acp"
internal const val ANTIGRAVITY_GEMINI_HOME = "/root/.omnibot/antigravity"
internal const val ANTIGRAVITY_APP_DATA_DIR = "antigravity-acp"
internal const val ANTIGRAVITY_ACP_DIR = "$ANTIGRAVITY_GEMINI_HOME/$ANTIGRAVITY_APP_DATA_DIR"
internal const val ANTIGRAVITY_SETTINGS_JSON_PATH = "$ANTIGRAVITY_ACP_DIR/settings.json"
internal const val ANTIGRAVITY_OAUTH_TOKEN_PATH = "$ANTIGRAVITY_ACP_DIR/antigravity-oauth-token"
internal const val ANTIGRAVITY_LEGACY_TOKEN_JSON_PATH = "$ANTIGRAVITY_ACP_DIR/acp_token.json"
internal val ANTIGRAVITY_TOKEN_PATHS = listOf(
    ANTIGRAVITY_OAUTH_TOKEN_PATH,
    ANTIGRAVITY_LEGACY_TOKEN_JSON_PATH,
)
internal const val ANTIGRAVITY_CREDENTIALS_JSON_PATH = "$ANTIGRAVITY_ACP_DIR/omnibot_credentials.json"
internal const val ANTIGRAVITY_AUTH_STDOUT_PREFIX =
    "Open the following link to authenticate the ACP server: "
internal const val ANTIGRAVITY_CODE_REDIRECT_URI = "https://antigravity.google/oauth-callback"
internal const val ANTIGRAVITY_SIGN_IN_REQUIRED_MESSAGE =
    "Sign in to Antigravity in Agent Settings before continuing."
internal const val OMNIBOT_ANTIGRAVITY_AUTH_METHOD_ENV = "OMNIBOT_ANTIGRAVITY_AUTH_METHOD"
internal const val ANTIGRAVITY_RUNTIME_HEALTH_COMMAND =
    "export PATH=/root/.local/bin:/root/.npm-global/bin:\$PATH; " +
        "command -v agy >/dev/null 2>&1 && AGY_CLI_DISABLE_AUTO_UPDATE=true agy --version >/dev/null 2>&1"

private val ANTIGRAVITY_JSON = GsonBuilder().setPrettyPrinting().disableHtmlEscaping().create()
private const val MAX_AUTH_URL_LENGTH = 16_384
private val AUTH_CODE_PATTERN = Regex("^[\\w./~-]{1,2048}$")
private val LOOPBACK_REDIRECT_PATTERN = Regex("^http://127\\.0\\.0\\.1:[1-9][0-9]{0,4}/$")

internal enum class AntigravityAuthMethod(val id: String) {
    OAUTH_PERSONAL("oauth-personal"),
    GEMINI_API_KEY("gemini-api-key"),
    OAUTH_BUSINESS("oauth-business"),
    AGENT_PLATFORM("agent-platform");

    val usesBrowser: Boolean
        get() = this == OAUTH_PERSONAL || this == OAUTH_BUSINESS

    companion object {
        fun fromId(raw: String?): AntigravityAuthMethod =
            entries.firstOrNull { it.id == raw?.trim()?.lowercase() } ?: OAUTH_PERSONAL
    }
}

internal data class AntigravityConfig(
    val authMethod: AntigravityAuthMethod = AntigravityAuthMethod.OAUTH_PERSONAL,
    val apiKey: String = "",
    val gcpProject: String = "",
    val gcpLocation: String = "",
    val signedIn: Boolean = false,
)

internal data class AntigravityAuthorizationUrl(
    val authorizationUrl: String,
    val redirectUri: String,
    val state: String,
)

internal fun parseAntigravityConfig(
    settingsJson: String,
    credentialsJson: String = "",
    tokenJson: String = "",
): AntigravityConfig {
    val settings = runCatching {
        JsonParser.parseString(settingsJson).takeIf { it.isJsonObject }?.asJsonObject
    }.getOrNull()
    val authObj = settings?.getAsJsonObject("auth")
    val gcpObj = settings?.getAsJsonObject("gcp")
    val authMethod = AntigravityAuthMethod.fromId(
        authObj?.get("type")?.takeIf { it.isJsonPrimitive }?.asString,
    )
    val gcpProject = gcpObj?.get("project")?.takeIf { it.isJsonPrimitive }?.asString?.trim().orEmpty()
    val gcpLocation = gcpObj?.get("location")?.takeIf { it.isJsonPrimitive }?.asString?.trim().orEmpty()

    val credentials = runCatching {
        JsonParser.parseString(credentialsJson).takeIf { it.isJsonObject }?.asJsonObject
    }.getOrNull()
    val apiKey = credentials?.get("apiKey")?.takeIf { it.isJsonPrimitive }?.asString?.trim().orEmpty()
    val signedIn = tokenJson.trim().isNotEmpty()
    return AntigravityConfig(
        authMethod = authMethod,
        apiKey = apiKey,
        gcpProject = gcpProject,
        gcpLocation = gcpLocation,
        signedIn = signedIn,
    )
}

internal fun buildAntigravitySettingsJson(config: AntigravityConfig): String {
    val root = JsonObject()
    root.add("auth", JsonObject().apply {
        addProperty("type", config.authMethod.id)
    })
    if (config.gcpProject.isNotBlank() || config.gcpLocation.isNotBlank()) {
        root.add("gcp", JsonObject().apply {
            if (config.gcpProject.isNotBlank()) addProperty("project", config.gcpProject.trim())
            if (config.gcpLocation.isNotBlank()) addProperty("location", config.gcpLocation.trim())
        })
    }
    return ANTIGRAVITY_JSON.toJson(root) + "\n"
}

internal fun buildAntigravityCredentialsJson(apiKey: String): String {
    val root = JsonObject()
    if (apiKey.isNotBlank()) {
        root.addProperty("apiKey", apiKey.trim())
    }
    return ANTIGRAVITY_JSON.toJson(root) + "\n"
}

internal fun antigravityConfigIssue(config: AntigravityConfig): String? = when (config.authMethod) {
    AntigravityAuthMethod.OAUTH_PERSONAL -> null
    AntigravityAuthMethod.OAUTH_BUSINESS ->
        if (config.gcpProject.isNotBlank() && config.gcpLocation.isNotBlank()) null
        else "Gemini Enterprise requires both a GCP project and location."
    AntigravityAuthMethod.GEMINI_API_KEY ->
        if (config.apiKey.isNotBlank()) null
        else "Enter a Gemini API key in Antigravity settings."
    AntigravityAuthMethod.AGENT_PLATFORM ->
        if (config.apiKey.isNotBlank() || (config.gcpProject.isNotBlank() && config.gcpLocation.isNotBlank())) null
        else "Agent Platform requires an API key or a GCP project and location."
}

internal fun antigravityLaunchEnvironment(
    config: AntigravityConfig = AntigravityConfig(),
    caBundlePath: String? = null,
): Map<String, String> = linkedMapOf<String, String>().apply {
    put("GEMINI_HOME", ANTIGRAVITY_GEMINI_HOME)
    put("AGY_ACP_FORCE_FILE_STORAGE", "1")
    put("AGY_CLI_DISABLE_AUTO_UPDATE", "true")
    put("PYTHONUNBUFFERED", "1")
    put(OMNIBOT_ANTIGRAVITY_AUTH_METHOD_ENV, config.authMethod.id)
    // Force file-backed token storage + `--login` code flow on Android containers without an OS keyring.
    if (config.authMethod == AntigravityAuthMethod.OAUTH_PERSONAL ||
        config.authMethod == AntigravityAuthMethod.OAUTH_BUSINESS
    ) {
        put("SSH_CONNECTION", "127.0.0.1 0 127.0.0.1 0")
    }
    if (!caBundlePath.isNullOrBlank()) {
        put("SSL_CERT_FILE", caBundlePath)
    }
    when (config.authMethod) {
        AntigravityAuthMethod.GEMINI_API_KEY -> {
            if (config.apiKey.isNotBlank()) put("GEMINI_API_KEY", config.apiKey.trim())
        }
        AntigravityAuthMethod.AGENT_PLATFORM -> {
            if (config.apiKey.isNotBlank()) put("GOOGLE_API_KEY", config.apiKey.trim())
        }
        else -> Unit
    }
}

internal fun parseAntigravityAuthorizationUrl(
    rawUrl: String,
    allowLoopback: Boolean = true,
): AntigravityAuthorizationUrl? {
    val trimmed = rawUrl.trim()
    if (trimmed.isEmpty() || trimmed.length > MAX_AUTH_URL_LENGTH || trimmed.any(Char::isWhitespace)) {
        return null
    }
    val uri = runCatching { URI(trimmed) }.getOrNull() ?: return null
    if (uri.scheme != "https" || uri.host != "accounts.google.com") return null
    if (uri.rawUserInfo != null || uri.rawFragment != null) return null
    val path = uri.rawPath ?: return null
    val params = parseQueryParams(uri.rawQuery ?: return null)
    val responseTypes = params["response_type"].orEmpty()
    val states = params["state"].orEmpty()
    val redirectUris = params["redirect_uri"].orEmpty()
    if (responseTypes.size != 1 || responseTypes.first() != "code") return null
    if (states.size != 1 || states.first().isEmpty() || states.first().length > 512 || states.first().any(Char::isWhitespace)) {
        return null
    }
    if (redirectUris.size != 1) return null
    val redirectUri = redirectUris.first()
    val validCodeFlow = path == "/o/oauth2/auth" && redirectUri == ANTIGRAVITY_CODE_REDIRECT_URI
    val validLoopbackFlow = allowLoopback && path == "/o/oauth2/v2/auth" &&
        LOOPBACK_REDIRECT_PATTERN.matches(redirectUri) &&
        (runCatching { URI(redirectUri).port }.getOrNull() ?: 0) >= 1024
    if (!validCodeFlow && !validLoopbackFlow) return null
    return AntigravityAuthorizationUrl(
        authorizationUrl = trimmed,
        redirectUri = redirectUri,
        state = states.first(),
    )
}

internal fun extractAntigravityAuthorizationUrlFromLine(line: String): AntigravityAuthorizationUrl? {
    val cleaned = line.trimEnd('\r', '\n').trim()
    val candidate = when {
        cleaned.startsWith(ANTIGRAVITY_AUTH_STDOUT_PREFIX) ->
            cleaned.removePrefix(ANTIGRAVITY_AUTH_STDOUT_PREFIX).trim()
        cleaned.contains("https://accounts.google.com/o/oauth2/") -> {
            val start = cleaned.indexOf("https://accounts.google.com/o/oauth2/")
            cleaned.substring(start).takeWhile { !it.isWhitespace() }
        }
        else -> return null
    }
    return parseAntigravityAuthorizationUrl(candidate)
}

internal fun validateAntigravityLoginResponse(
    pending: AntigravityAuthorizationUrl,
    rawResponse: String,
): String? {
    val value = rawResponse.trim()
    if (value.isEmpty() || value.length > MAX_AUTH_URL_LENGTH || value.any(Char::isWhitespace)) {
        return null
    }
    if (AUTH_CODE_PATTERN.matches(value)) return value
    val uri = runCatching { URI(value) }.getOrNull() ?: return null
    if (uri.rawUserInfo != null) return null
    val originPath = buildString {
        append(uri.scheme)
        append("://")
        append(uri.host)
        if (uri.port != -1) {
            append(':')
            append(uri.port)
        }
        append(uri.rawPath.orEmpty())
    }
    if (originPath != pending.redirectUri) return null
    val params = parseQueryParams(uri.rawQuery ?: return null)
    val states = params["state"].orEmpty()
    val codes = params["code"].orEmpty()
    if (states.size != 1 || states.first() != pending.state) return null
    if (codes.size != 1 || codes.first().isEmpty()) return null
    return value
}

/**
 * Normalize wire-level quirks from `agy acp` before the ACP Kotlin SDK decodes them:
 * 1. Drop non-JSON-RPC OAuth prompt lines written to stdout so the stream never desynchronizes.
 * 2. Filter out ACP v1 subagent `session` content entries that have no compat representation in
 *    the current `acp-kotlin` SDK schema.
 */
internal fun normalizeAntigravityStdioLine(line: String): String {
    if (line.startsWith(ANTIGRAVITY_AUTH_STDOUT_PREFIX)) {
        return ""
    }
    if (!line.contains("\"session/update\"") || !line.contains("\"session\"")) {
        return line
    }
    val root = runCatching { Json.parseToJsonElement(line) as? KxJsonObject }.getOrNull()
        ?: return line
    if ((root["method"] as? JsonPrimitive)?.content != "session/update") return line
    val params = root["params"] as? KxJsonObject ?: return line
    val update = params["update"] as? KxJsonObject ?: return line
    val kind = (update["sessionUpdate"] as? JsonPrimitive)?.content
    if (kind != "tool_call" && kind != "tool_call_update") return line
    val content = update["content"] as? JsonArray ?: return line
    val filtered = content.filterNot { item ->
        val obj = item as? KxJsonObject
        (obj?.get("type") as? JsonPrimitive)?.content == "session"
    }
    if (filtered.size == content.size) return line
    val normalizedUpdate = KxJsonObject(update + ("content" to JsonArray(filtered)))
    return KxJsonObject(
        root + ("params" to KxJsonObject(params + ("update" to normalizedUpdate))),
    ).toString()
}

private fun parseQueryParams(rawQuery: String): Map<String, List<String>> {
    val result = linkedMapOf<String, MutableList<String>>()
    rawQuery.split('&').forEach { pair ->
        if (pair.isEmpty()) return@forEach
        val idx = pair.indexOf('=')
        val key = URLDecoder.decode(
            if (idx >= 0) pair.substring(0, idx) else pair,
            StandardCharsets.UTF_8.name(),
        )
        val value = URLDecoder.decode(
            if (idx >= 0) pair.substring(idx + 1) else "",
            StandardCharsets.UTF_8.name(),
        )
        result.getOrPut(key) { mutableListOf() }.add(value)
    }
    return result
}

internal object AntigravityConfigAdapter : AgentConfigAdapter {
    override suspend fun readConfig(
        input: AgentProviderMappingInput,
        access: AgentConfigFileAccess,
    ): Map<String, Any?> {
        val settingsJson = access.read(ANTIGRAVITY_SETTINGS_JSON_PATH, "antigravity-config-read")
        val credentialsJson = access.read(ANTIGRAVITY_CREDENTIALS_JSON_PATH, "antigravity-credentials-read")
        val tokenJson = ANTIGRAVITY_TOKEN_PATHS.firstNotNullOfOrNull { path ->
            access.read(path, "antigravity-token-read").takeIf { it.isNotBlank() }
        }.orEmpty()
        val config = parseAntigravityConfig(
            settingsJson = settingsJson,
            credentialsJson = credentialsJson,
            tokenJson = tokenJson,
        )
        return linkedMapOf(
            "agentId" to input.agentId,
            "kind" to "antigravity",
            "authMethod" to config.authMethod.id,
            "apiKey" to config.apiKey,
            "gcpProject" to config.gcpProject,
            "gcpLocation" to config.gcpLocation,
            "signedIn" to config.signedIn,
            "configPath" to ANTIGRAVITY_SETTINGS_JSON_PATH,
            "authPath" to ANTIGRAVITY_OAUTH_TOKEN_PATH,
            "usesSharedProvider" to false,
        )
    }

    override fun directConfigWrites(
        input: AgentProviderMappingInput,
        args: Map<String, Any?>,
        providerModels: List<ProviderModelOption>,
    ): List<AgentConfigWrite> {
        val authMethod = AntigravityAuthMethod.fromId(
            args["authMethod"]?.toString()?.trim()?.takeIf(String::isNotEmpty),
        )
        val apiKey = args["apiKey"]?.toString()?.trim().orEmpty()
        val gcpProject = args["gcpProject"]?.toString()?.trim().orEmpty()
        val gcpLocation = args["gcpLocation"]?.toString()?.trim().orEmpty()
        val config = AntigravityConfig(
            authMethod = authMethod,
            apiKey = apiKey,
            gcpProject = gcpProject,
            gcpLocation = gcpLocation,
        )
        antigravityConfigIssue(config)?.let { throw IllegalArgumentException(it) }
        return listOf(
            AgentConfigWrite(
                path = ANTIGRAVITY_SETTINGS_JSON_PATH,
                content = buildAntigravitySettingsJson(config),
                executorKey = "antigravity-config-write",
            ),
            AgentConfigWrite(
                path = ANTIGRAVITY_CREDENTIALS_JSON_PATH,
                content = buildAntigravityCredentialsJson(config.apiKey),
                executorKey = "antigravity-credentials-write",
            ),
        )
    }

    override fun map(input: AgentProviderMappingInput): AgentProviderMapping =
        AgentProviderMapping(
            environment = antigravityLaunchEnvironment(),
            launchConfigPath = ANTIGRAVITY_SETTINGS_JSON_PATH,
            launchConfigExecutorKey = "antigravity-launch-config-read",
        )
}
