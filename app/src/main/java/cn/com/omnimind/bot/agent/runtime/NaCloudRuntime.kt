package cn.com.omnimind.bot.agent.runtime

import android.content.Context
import cn.com.omnimind.bot.BuildConfig
import cn.com.omnimind.baselib.account.OmniAccount
import com.google.gson.Gson
import com.google.gson.reflect.TypeToken
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Deferred
import kotlinx.coroutines.Job
import kotlinx.coroutines.async
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withTimeout
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import java.util.UUID
import java.io.ByteArrayOutputStream
import java.io.ByteArrayInputStream
import java.io.File
import java.io.InputStream
import java.io.IOException
import java.net.URLConnection
import java.util.Base64
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicLong

internal const val NA_AGENT_ID = "na-cloud"

/** HTTP transport for the existing Agent session boundary. Na owns execution,
 * model configuration and approvals; the App keeps its existing Conversation
 * bindings, reducer, prompt completion and history UI. No ACP server is used.
 */
internal class NaCloudRuntime(
    context: Context,
    private val scope: CoroutineScope,
    private val bindings: AgentSessionBindingRepository,
    private val profiles: AcpAgentProfileStore,
    private val emit: (Map<String, Any?>) -> Unit,
) {
    private val appContext = context.applicationContext
    private val historyAccess = NaConversationAccess(profiles,
        { bindings.getBindingByConversationId(it)?.threadId },
        { NaConversationAccess.currentOwnerPrefix(appContext) })
    private val preferences = context.getSharedPreferences("na_cloud_connection", Context.MODE_PRIVATE)
    private val admissions = context.getSharedPreferences("na_cloud_admission", Context.MODE_PRIVATE)
    private val client = OkHttpClient.Builder().retryOnConnectionFailure(false)
        .followRedirects(false).followSslRedirects(false)
        .connectTimeout(10, TimeUnit.SECONDS).readTimeout(20, TimeUnit.SECONDS).build()
    // Long-lived subscriptions must not occupy the ordinary request queue:
    // status reads and, especially, cancel POSTs must remain dispatchable.
    private val eventClient = client.newBuilder().dispatcher(okhttp3.Dispatcher().apply {
        maxRequestsPerHost = 50 // Na's maximum number of admitted active runs.
    }).build()
    private val gson = Gson()
    private var token = NaNotificationDelivery.restoreDevelopmentToken(appContext, development, baseUrl)
        // Keystore recovery exists only after the user opts in to background reception.
    private val mutex = Mutex()
    private val prompts = ConcurrentHashMap<String, Deferred<Map<String, Any?>>>()
    private val promptInputs = ConcurrentHashMap<String, Map<String, Any?>>()
    private val promptOwners = ConcurrentHashMap<String, NaCloudConnection>()
    private val activeRuns = ConcurrentHashMap<String, String>()
    private val cancelPending = ConcurrentHashMap.newKeySet<String>()
    private var cachedStatus: Map<String, Any?> = emptyMap()
    private val clientOriginId: String = naInstallationOrigin(appContext.noBackupFilesDir)
    private var historySyncEnabled = false
    private var historySyncJob: Job? = null
    private val configurationRevision = AtomicLong()
    private val notificationSettingsRevision = AtomicLong()
    private class ConnectionRevision(val value: Long) : kotlin.coroutines.AbstractCoroutineContextElement(Key) {
        companion object Key : kotlin.coroutines.CoroutineContext.Key<ConnectionRevision>
    }
    private val development get() = NaCloudEnvironment.developmentAvailable && preferences.getBoolean("development", false)
    private val baseUrl get() = if (development) preferences.getString("baseUrl", "http://127.0.0.1:8787")!! else BuildConfig.CLOUD_URL

    init {
        if (OmniAccount.isConfigured()) scope.launch {
            val account = OmniAccount.repository()
            var previous = account.sessionGeneration.value
            account.sessionGeneration.collect { current ->
                if (current != previous && !development) {
                    promptOwners.entries.filter { it.value.managed && it.value.generation != current }.forEach {
                        prompts.remove(it.key)?.cancel()
                        promptInputs.remove(it.key)
                        promptOwners.remove(it.key)
                    }
                    cachedStatus = emptyMap()
                    restartHistorySync()
                }
                previous = current
            }
        }
    }

    private suspend fun connection() = currentCoroutineContext()[NaCloudConnection]
        ?: error("Na connection attribution is missing")

    private suspend fun <T> withConnection(
        readOnly: Boolean = false,
        prepareWorkspace: Boolean = true,
        operation: suspend () -> T,
    ): T {
        val snapshot = synchronized(this) { Triple(development, baseUrl, token to configurationRevision.get()) }
        val connection = if (snapshot.first) NaCloudConnection(snapshot.second, developmentToken = snapshot.third.first)
            else NaCloudConnection.managed(BuildConfig.CLOUD_URL, NaCloudEnvironment.developmentAvailable, OmniAccount.repository())
        return withContext(connection + ConnectionRevision(snapshot.third.second)) {
            requireCurrentConnection(connection, snapshot.third.second)
            if (prepareWorkspace) connection.prepareWorkspace(client, allowClaim = !readOnly)
            requireCurrentConnection(connection, snapshot.third.second)
            operation()
        }
    }

    fun config(): Map<String, Any?> = mapOf(
        "kind" to "na-cloud", "baseUrl" to baseUrl, "apiKey" to if (development) token else "",
        "connectionMode" to if (development) "development" else "managed",
        "developmentAvailable" to NaCloudEnvironment.developmentAvailable,
        "signedIn" to (OmniAccount.isConfigured() && runCatching { OmniAccount.repository().isSignedIn() }.getOrDefault(false)),
        "cloudModelManaged" to true,
    )

    @Synchronized fun configure(args: Map<String, Any?>): Map<String, Any?> {
        check(prompts.values.none { !it.isCompleted }) { "请等待当前 Na 任务结束后修改连接。" }
        val mode = args["connectionMode"]?.toString() ?: if (development) "development" else "managed"
        require(mode == "managed" || (mode == "development" && NaCloudEnvironment.developmentAvailable)) { "不支持此连接方式。" }
        if (mode == "managed") {
            NaNotificationDelivery.disable(appContext)
            preferences.edit().putBoolean("development", false).apply()
            token = ""
            configurationRevision.incrementAndGet()
            cachedStatus = emptyMap()
            restartHistorySync()
            cn.com.omnimind.bot.webchat.FlutterChatSyncBridge.dispatchNaHistoryOwnerChanged(appContext)
            return config()
        }
        val address = args["baseUrl"]?.toString()?.trim()?.trimEnd('/') ?: baseUrl
        val url = address.toHttpUrl()
        require(url.username.isEmpty() && url.password.isEmpty() && url.query == null && url.fragment == null) {
            "请输入有效的 HTTP / HTTPS 服务地址。"
        }
        NaNotificationDelivery.disable(appContext)
        preferences.edit().putString("baseUrl", address).apply()
        preferences.edit().putBoolean("development", true).apply()
        args["apiKey"]?.let { token = it.toString().trim() }
        configurationRevision.incrementAndGet()
        cachedStatus = emptyMap()
        restartHistorySync()
        cn.com.omnimind.bot.webchat.FlutterChatSyncBridge.dispatchNaHistoryOwnerChanged(appContext)
        return config()
    }

    suspend fun status(readOnly: Boolean = false): Map<String, Any?> {
        val error = runCatching {
            withConnection(readOnly = readOnly) { request("GET", "/api/status") }
        }
            .onSuccess { cachedStatus = it }.exceptionOrNull()
        val connected = error == null && cachedStatus["connected"] == true
        return mapOf(
            "connected" to connected, "ready" to connected, "runtime" to "na",
            "remoteEnabled" to false, "protocol" to "http", "activeAgentId" to NA_AGENT_ID,
            "activeAgentName" to "Na", "version" to cachedStatus["version"],
            "error" to (error?.message ?: cachedStatus["executionBlocked"]),
            "capabilities" to mapOf("cloudModelManaged" to true,
                "steering" to (connected && (cachedStatus["capabilities"] as? List<*>)?.contains("run_steering") == true)),
        )
    }

    suspend fun test(readOnly: Boolean = false): Map<String, Any?> {
        val status = status(readOnly = readOnly)
        val online = status["connected"] == true
        profiles.saveHealth(NA_AGENT_ID, AcpAgentHealth(
            status = if (online) AcpAgentHealth.STATUS_ONLINE else AcpAgentHealth.STATUS_OFFLINE,
            installed = true, error = status["error"]?.toString(), checkedAt = System.currentTimeMillis(),
        ))
        return status + mapOf("ok" to online, "status" to if (online) "online" else "offline")
    }

    suspend fun handle(method: String, args: Map<String, Any?>): Any? = when (method) {
        "agent/config/read" -> config()
        "agent/config/write" -> configure(args)
        "agent/test", "agent/prepare" -> test(readOnly = args["readOnly"] == true)
        "initialize" -> status() + mapOf("agentInfo" to mapOf("name" to "Na", "version" to "0.1.0"))
        "model/list" -> mapOf("models" to emptyList<Any>())
        "collaborationMode/list" -> mapOf("collaborationModes" to emptyList<Any>())
        "config/read" -> config()
        "session/close" -> mapOf("ok" to true)
        "config/na/historySync" -> setHistorySync(args["enabled"] == true)
        "config/na/local-time" -> NaLocalTime.convert(args)
        "config/na/notifications" -> if (args["operation"] == "read" ||
            (args["operation"] == "write" && args["enabled"] == false)) localNotificationSettings(args)
            else withConnection(prepareWorkspace = false) { notificationRequest(args) }
        else -> withConnection { handleConnected(method, args) }
    }

    @Synchronized private fun setHistorySync(enabled: Boolean): Map<String, Any?> {
        if (enabled != historySyncEnabled || (enabled && historySyncJob?.isActive != true)) {
            historySyncEnabled = enabled
            restartHistorySync()
        }
        return mapOf("enabled" to enabled)
    }

    @Synchronized private fun restartHistorySync() {
        historySyncJob?.cancel()
        historySyncJob = null
        if (!historySyncEnabled) return
        if (!development && (!OmniAccount.isConfigured() || !OmniAccount.repository().isSignedIn())) return
        historySyncJob = scope.launch {
            while (true) {
                currentCoroutineContext().ensureActive()
                try {
                    withConnection(readOnly = true) {
                        val owner = connection()
                        val revision = currentCoroutineContext()[ConnectionRevision]!!.value
                        observeNaHistoryChanges(
                            snapshot = { list(withCursorFallback = true) },
                            subscribe = { cursor, receive ->
                                val request = Request.Builder().url(owner.apiBaseUrl + "/api/events?after=$cursor")
                                    .header("Accept", "text/event-stream").build()
                                owner.execute(eventClient, request, retryReads = false) { response ->
                                    check(response.isSuccessful) { "Na history stream HTTP ${response.code}" }
                                    check(response.header("Content-Type").orEmpty().startsWith("text/event-stream"))
                                    readNaEvents(response.body.source(), receive)
                                }
                            },
                            checkOwner = { requireCurrentConnection(owner, revision) },
                            changed = {
                                requireCurrentConnection(owner, revision)
                                cn.com.omnimind.bot.webchat.FlutterChatSyncBridge.dispatchNaCloudHistoryChanged(owner.prefix)
                            },
                        )
                    }
                } catch (error: kotlinx.coroutines.CancellationException) {
                    throw error
                } catch (_: Exception) {
                    currentCoroutineContext().ensureActive()
                    delay(3000)
                }
            }
        }
    }

    private suspend fun handleConnected(method: String, args: Map<String, Any?>): Any? {
        if (method.startsWith("config/remote/fs/")) {
            if (args["sessionId"] != null) resolveSession(args)
            requireNaWorkspaceOwner(connection().prefix, args["workspaceOwner"],
                required = method != "config/remote/fs/list" && args["sessionId"] == null)
        }
        return when (method) {
            "config/na/personal" -> personalRequest(args)
            "config/na/notifications" -> notificationRequest(args)
            "config/remote/fs/list" -> listFiles(args)
            "config/remote/fs/read" -> fileContent(args, write = false)
            "config/remote/fs/write" -> fileContent(args, write = true)
            "config/remote/fs/move" -> request("POST", "/api/files/rename", mapOf("path" to relativePath(args),
                "destination" to relativePath(mapOf("path" to args["destinationPath"]))))
            "config/remote/fs/delete" -> request("DELETE", "/api/files/content?path=" +
                java.net.URLEncoder.encode(relativePath(args), "UTF-8"))
            "session/new" -> mutex.withLock { load(args, create = true) }
            "session/load", "session/resume", "session/read" -> mutex.withLock { load(args, create = false) }
            "session/list" -> list(continuableOnly = args["continuableOnly"] == true)
            "session/prompt" -> prompt(args)
            "_session/steering" -> steer(args)
            "session/cancel" -> cancel(args)
            "session/close" -> mapOf("ok" to true) // Closing a view never deletes server history.
            else -> error("Na 云端不支持此操作：$method")
        }
    }

    private fun requireCurrentConnection(connection: NaCloudConnection, revision: Long) {
        if (configurationRevision.get() != revision) throw NaRuntimeException("na_connection_changed", "connection")
        if (connection.managed) {
            if (development || connection.baseUrl != BuildConfig.CLOUD_URL.trimEnd('/'))
                throw NaRuntimeException("na_connection_changed", "connection")
            connection.account?.requireSessionGeneration(connection.generation)
        } else if (!development || connection.baseUrl != baseUrl)
            throw NaRuntimeException("na_connection_changed", "connection")
    }

    private fun localNotificationSettings(args: Map<String, Any?>): Map<String, Any?> {
        val prefix = NaConversationAccess.currentOwnerPrefix(appContext) ?: "unavailable"
        val generation = if (!development && OmniAccount.isConfigured())
            OmniAccount.repository().sessionGeneration.value else 0L
        val owner = naPersonalOwner(prefix, generation, configurationRevision.get())
        val read = args["operation"] == "read"
        requireNaPersonalOwner(owner, args["owner"], read)
        if (!read) {
            notificationSettingsRevision.incrementAndGet()
            NaNotificationDelivery.disable(appContext)
        }
        return mapOf("owner" to owner, "data" to (NaNotificationDelivery.statePayload(appContext) + ("developmentMode" to development)))
    }

    private suspend fun notificationRequest(args: Map<String, Any?>): Map<String, Any?> {
        val connection = connection()
        val revision = currentCoroutineContext()[ConnectionRevision]?.value
            ?: error("Na connection revision is missing")
        fun current() = requireCurrentConnection(connection, revision)
        current()
        val operation = args["operation"] as? String ?: "read"
        val owner = naPersonalOwner(connection.prefix, connection.generation, revision)
        if (operation == "sync") {
            val store = NaNotificationStore(appContext)
            val expected = store.read()
            check(expected.enabled && expected.owner == connection.prefix &&
                args["lease"] == expected.lease && args["expectedOwner"] == expected.owner) {
                "Na 提醒连接已改变。"
            }
            return NaNotificationDelivery.syncMutex.withLock {
                fun guard() { current(); store.requireCurrent(expected) }
                guard()
                if (!NaNotificationDelivery.canPost(appContext)) {
                    return@withLock mapOf("owner" to owner, "data" to (NaNotificationDelivery.statePayload(appContext) + ("developmentMode" to development)))
                }
                val waitMs = (args["waitMs"] as? Number)?.toInt() ?: 0
                require(waitMs in 0..25000)
                try {
                    val batch = naNotificationFeedRequest(connection,
                        client.newBuilder().readTimeout(40, TimeUnit.SECONDS).build(),
                        store.read().cursor, waitMs, ::guard)
                    NaNotificationDelivery.consume(appContext, expected, batch, ::guard) { notification ->
                        val remoteId = notification.conversationId ?: return@consume null
                        guard()
                        val response = request("GET", "/api/conversations/$remoteId")
                        val conversation = response.map("conversation")
                        check(conversation["id"] == remoteId) { "Na 提醒会话不匹配。" }
                        guard()
                        bind(connection.prefix + remoteId, null, conversation["title"]?.toString())
                    }
                    mapOf("owner" to owner, "data" to (NaNotificationDelivery.statePayload(appContext) +
                        ("hasMore" to batch.hasMore)))
                } catch (cancelled: kotlinx.coroutines.CancellationException) { throw cancelled }
                catch (error: Exception) {
                    runCatching { NaNotificationDelivery.update(appContext, expected) {
                        it.copy(error = "暂时无法连接 Na，将在网络恢复后重连。")
                    } }
                    throw error
                }
            }
        }
        require(operation in setOf("read", "write")) { "Na 通知操作无效。" }
        requireNaPersonalOwner(owner, args["owner"], operation == "read")
        if (operation == "write") {
            val enabled = args["enabled"] as? Boolean ?: error("请选择是否接收 Na 主动消息。")
            if (enabled) {
                val change = notificationSettingsRevision.incrementAndGet()
                fun requireLatestSetting() {
                    current()
                    check(notificationSettingsRevision.get() == change) { "Na 通知设置已改变。" }
                }
                val status = request("GET", "/api/status")
                check((status["capabilities"] as? List<*>)?.contains("notification_feed") == true) {
                    "此 Na 服务尚未提供后台消息接收，请升级服务。"
                }
                current()
                NaNotificationDelivery.enable(appContext, connection, token, naNotificationCursor(status["eventCursor"]), ::requireLatestSetting)
                try { cn.com.omnimind.bot.notifications.NaMessageService.startReception(appContext) }
                catch (_: Exception) {
                    val state = NaNotificationStore(appContext).read()
                    NaNotificationDelivery.update(appContext, state) {
                        it.copy(error = "后台连接尚未启动，请在应用前台重新开启；系统会定期补取提醒。")
                    }
                }
            } else NaNotificationDelivery.disable(appContext)
        }
        current()
        return mapOf("owner" to owner, "data" to (NaNotificationDelivery.statePayload(appContext) + ("developmentMode" to development)))
    }

    private suspend fun personalRequest(args: Map<String, Any?>): Map<String, Any?> {
        val connection = connection()
        val revision = currentCoroutineContext()[ConnectionRevision]?.value ?: error("Na connection revision is missing")
        requireCurrentConnection(connection, revision)
        val operation = args["operation"] as? String ?: error("Na resource operation is required")
        val rawPayload = args["payload"]
        require(rawPayload == null || rawPayload is Map<*, *>) { "Na 请求参数必须是对象。" }
        @Suppress("UNCHECKED_CAST")
        val payload = (rawPayload as? Map<String, Any?>).orEmpty()
        val route = naPersonalRoute(operation, args["id"], payload)
        val owner = naPersonalOwner(connection.prefix, connection.generation, revision)
        requireNaPersonalOwner(owner, args["owner"], operation == "status")
        val response = naPersonalHttpRequest(connection, client, route) { requireCurrentConnection(connection, revision) }
        return mapOf("owner" to owner, "data" to response)
    }

    private suspend fun bind(id: String, conversationId: Long?, title: String?): Long {
        val connection = connection()
        val revision = currentCoroutineContext()[ConnectionRevision]?.value
        if (revision != null) requireCurrentConnection(connection, revision)
        connection.account?.requireSessionGeneration(connection.generation)
        if (conversationId != null) {
            val existingOwner = profiles.naOwnerForConversation(conversationId)
            if (existingOwner != null && existingOwner != connection.prefix)
                throw NaRuntimeException("na_owner_conflict", "session_load")
        }
        val local = bindings.ensureBinding(id, NA_AGENT_ID, conversationId, cwd = "na-cloud", title = title)
        profiles.bindSession(id, NA_AGENT_ID)
        profiles.bindConversation(local, NA_AGENT_ID)
        profiles.bindNaConversationOwner(local, connection.prefix)
        connection.account?.requireSessionGeneration(connection.generation)
        if (revision != null) requireCurrentConnection(connection, revision)
        return local
    }

    private suspend fun resolveSession(args: Map<String, Any?>, requireBinding: Boolean = false): String? {
        val local = (args["conversationId"] as? Number)?.toLong()
        if (local != null) {
            if (!historyAccess.canRead(local, connection().prefix))
                throw NaRuntimeException("na_owner_conflict", "session_load")
        }
        local?.let { profiles.naOwnerForConversation(it) }?.let { owner ->
            if (owner != connection().prefix) throw NaRuntimeException("na_owner_conflict", "session_load")
        }
        val binding = local?.let { bindings.getBindingByConversationId(it) }
        if (requireBinding && binding == null) throw NaRuntimeException("na_owner_conflict", "session_load")
        val explicit = (args["sessionId"] ?: args["threadId"])?.toString()?.takeIf { it.isNotBlank() }
        // The persisted conversation wins over a stale view's session hint.
        val id = binding?.threadId ?: explicit ?: return null
        val prefix = connection().prefix
        if (!id.startsWith(prefix)) throw NaRuntimeException("na_owner_conflict", "session_load")
        return id
    }

    private suspend fun supportsIdempotentAdmission(): Boolean =
        (request("GET", "/api/status")["capabilities"] as? List<*>)?.contains("idempotent_admission") == true

    private suspend fun creationReservation(conversationId: Long?): String {
        if (conversationId == null) return UUID.randomUUID().toString()
        val key = "conversation:${connection().prefix}:$conversationId"
        return withContext(Dispatchers.IO) {
            admissions.getString(key, null) ?: UUID.randomUUID().toString().also {
                // Persist before sending so an App/process restart can recover the same creation.
                if (!admissions.edit().putString(key, it).commit())
                    throw NaRuntimeException("na_admission_unconfirmed", "session_create")
            }
        }
    }

    private suspend fun load(args: Map<String, Any?>, create: Boolean): Map<String, Any?> {
        val prefix = connection().prefix
        val existing = resolveSession(args)
        val historyCursor = args["historyCursor"] as? String
        val response = if (existing == null) {
            require(historyCursor == null) { "Na history requires an existing session" }
            require(create || args["conversationId"] != null) { "Na session is required" }
            val idempotent = supportsIdempotentAdmission()
            val body = if (idempotent) mapOf("clientConversationId" to
                creationReservation((args["conversationId"] as? Number)?.toLong())) else emptyMap()
            request("POST", "/api/conversations", body, idempotent)
        } else if (historyCursor != null) {
            val url = (connection().apiBaseUrl + "/api/conversations/${existing.removePrefix(prefix)}/runs")
                .toHttpUrl().newBuilder().addQueryParameter("before", historyCursor).addQueryParameter("limit", "100").build()
            request("GET", url.encodedPath.removePrefix(connection().apiBaseUrl.toHttpUrl().encodedPath.trimEnd('/')) + "?" + url.encodedQuery)
        } else request("GET", "/api/conversations/${existing.removePrefix(prefix)}")
        val snapshot = response.map("conversation")
        // Run pages contain only runs/cursors. Their request already owns the
        // resolved session; a supplied conversation identity must still match.
        val remoteId = if (historyCursor != null) {
            val suppliedId = snapshot["id"]
            if (suppliedId != null && suppliedId != existing!!.removePrefix(prefix))
                throw NaRuntimeException("na_response_invalid", "session_load")
            existing!!.removePrefix(prefix)
        } else (snapshot["id"] as? String)?.takeIf { it.isNotBlank() }
            ?: throw NaRuntimeException("na_response_invalid", if (existing == null) "session_create" else "session_load")
        if (existing != null && existing != prefix + remoteId)
            throw NaRuntimeException("na_response_invalid", "session_load")
        val sessionId = existing ?: prefix + remoteId
        profiles.bindSession(sessionId, NA_AGENT_ID)
        val requestedConversationId = (args["conversationId"] as? Number)?.toLong()
        val local = if (requestedConversationId != null || bindings.getBindingByThreadId(sessionId) != null) {
            bind(sessionId, requestedConversationId, snapshot["title"]?.toString())
        } else null
        return mapOf("sessionId" to sessionId, "threadId" to sessionId, "conversationId" to local,
            "agentId" to NA_AGENT_ID, "agentRuntime" to "na", "configOptions" to emptyList<Any>(),
            "thread" to naThreadSnapshot(sessionId, response, clientOriginId))
    }

    private suspend fun list(withCursorFallback: Boolean = false, continuableOnly: Boolean = false): Map<String, Any?> = mutex.withLock {
        val prefix = connection().prefix
        // Older servers do not include a list cursor. Read it before listing,
        // never afterward, so mutations during the list can still be replayed.
        var response = request("GET", if (continuableOnly) "/api/conversations?continuable=1" else "/api/conversations")
        val before = if (withCursorFallback && response["eventCursor"] == null) {
            val cursor = request("GET", "/api/status")["eventCursor"]
            response = request("GET", "/api/conversations")
            cursor
        } else null
        val entries = response["conversations"] as? List<*> ?: emptyList<Any>()
        val sessions = entries.mapNotNull { raw ->
            val c = raw as? Map<*, *> ?: return@mapNotNull null
            val continuation = c["continuation"] as? Map<*, *>
            if (continuableOnly && continuation == null) return@mapNotNull null
            val id = prefix + c["id"]
            if (profiles.agentIdForSession(id) != null && bindings.getBindingByThreadId(id) == null) {
                return@mapNotNull null
            }
            val local = bind(id, null, c["title"]?.toString())
            val activity = if (continuableOnly) null else naConversationListMetadata(c)
            if (activity != null && prompts.entries.none { it.key.startsWith("$id/") && !it.value.isCompleted }) {
                val owner = connection()
                val revision = currentCoroutineContext()[ConnectionRevision]?.value
                if (revision != null) requireCurrentConnection(owner, revision)
                cn.com.omnimind.baselib.database.DatabaseHelper.updateCloudListMetadata(
                    local, activity.updatedAt, activity.messageCount, activity.preview)
                if (revision != null) requireCurrentConnection(owner, revision)
            }
            mapOf("id" to id, "sessionId" to id, "threadId" to id, "conversationId" to local,
                "agentId" to NA_AGENT_ID, "agentRuntime" to "na", "title" to c["title"],
                "preview" to c["title"], "cwd" to "na-cloud", "continuation" to continuation)
        }
        mapOf("sessions" to sessions, "threads" to sessions, "data" to sessions,
            "eventCursor" to (response["eventCursor"] ?: before))
    }

    private suspend fun prompt(args: Map<String, Any?>): Map<String, Any?> {
        val input = AcpPromptInputCompatibilityAdapter.normalize(args)
        val attachments = (input["attachments"] as? List<*>)?.map { raw ->
            require(raw is Map<*, *>) { "附件信息无效，请重新选择。" }
            raw.entries.associate { it.key.toString() to it.value }
        }.orEmpty()
        val id = resolveSession(args) ?: error("Na session is required")
        val reservation = args["requestId"]?.toString()?.takeIf { it.isNotBlank() } ?: UUID.randomUUID().toString()
        val cloudReservation = naCloudMessageId(clientOriginId, reservation)
        val connection = connection()
        val revision = currentCoroutineContext()[ConnectionRevision]
        val prefix = connection.prefix
        val key = "$id/$reservation"
        val submittedInput = input + ("userMessageId" to args["userMessageId"])
        val execution = mutex.withLock {
            if (prompts.containsKey(key) && promptInputs[key] != submittedInput)
                throw naHttpFailure(409, "message_admission")
            prompts[key] ?: scope.async(connection + (revision ?: kotlin.coroutines.EmptyCoroutineContext)) {
                val local = bind(id, (args["conversationId"] as? Number)?.toLong(), null)
                val promptContext = currentCoroutineContext()
                val checkActive: () -> Unit = {
                    promptContext.ensureActive()
                    connection.account?.requireSessionGeneration(connection.generation)
                    if (cancelPending.contains(id)) throw NaAttachmentCancelled()
                }
                var admittedRunId: String? = null
                try {
                    if (attachments.isNotEmpty()) {
                        val capabilities = request("GET", "/api/status")["capabilities"] as? List<*>
                        check(capabilities?.contains("attachments") == true) { "云端附件服务尚未更新，请稍后再试。" }
                    }
                    val idempotent = supportsIdempotentAdmission()
                    val accepted = withUploadedAttachments(
                        connection, id, cloudReservation, input["text"]?.toString().orEmpty(), attachments, checkActive
                    ) { text, attachmentIds ->
                        val body = mapOf("text" to text, "clientMessageId" to cloudReservation,
                            "clientOriginId" to clientOriginId, "attachmentIds" to attachmentIds, "allowSteering" to true) +
                            (args["userMessageId"]?.toString()?.takeIf { it.isNotBlank() }?.let { mapOf("clientUserMessageId" to it) } ?: emptyMap()) +
                            (args["expectedWaitRunId"]?.let { mapOf("expectedWaitRunId" to it) } ?: emptyMap())
                        try {
                            request("POST", "/api/conversations/${id.removePrefix(prefix)}/messages", body,
                                idempotent, beforeAdmission = checkActive).also {
                                if ((it["runId"] as? String).isNullOrBlank())
                                    throw NaRuntimeException("na_response_invalid", "message_admission")
                            }
                        } catch (error: Exception) {
                            if (error is kotlinx.coroutines.CancellationException) throw error
                            val cancelled = error is NaAttachmentCancelled || cancelPending.contains(id)
                            val failure = error as? NaRuntimeFailure
                            if (!cancelled && failure?.failureKind !in setOf("na_connection_failed", "na_request_timeout", "na_service_unavailable", "na_response_invalid")) throw error
                            // A lost response may already own a run. Recover that identity by reading;
                            // do not reserve another turn or execute a failed run again.
                            var confirmedAbsent = false
                            val recovered = try {
                                val snapshot = request("GET", "/api/conversations/${id.removePrefix(prefix)}")
                                val snapshotId = snapshot.map("conversation")["id"]
                                if (snapshotId != id.removePrefix(prefix))
                                    throw NaRuntimeException("na_response_invalid", "message_admission")
                                val runs = snapshot["runs"] as? List<*>
                                    ?: throw NaRuntimeException("na_response_invalid", "message_admission")
                                if (runs.any { it !is Map<*, *> }) throw NaRuntimeException("na_response_invalid", "message_admission")
                                val candidates = runs.filterIsInstance<Map<*, *>>().filter { it["clientMessageId"] == cloudReservation }
                                if (candidates.size > 1) throw NaRuntimeException("na_response_invalid", "message_admission")
                                val candidate = candidates.singleOrNull()
                                val candidateAttachments = (candidate?.get("attachments") as? List<*>).orEmpty()
                                    .map { (it as? Map<*, *>)?.get("id") }
                                val matchingInput = if (attachmentIds.isEmpty())
                                    candidate?.get("input") == text.trim() && candidateAttachments.isEmpty()
                                else candidate?.get("userText") == text.trim() && candidateAttachments == attachmentIds
                                if (candidate != null && (!matchingInput ||
                                        (candidate["clientOriginId"] != null && candidate["clientOriginId"] != clientOriginId) ||
                                        (candidate["conversationId"] != null && candidate["conversationId"] != id.removePrefix(prefix)) ||
                                        (body["clientUserMessageId"] != null && candidate["clientUserMessageId"] != body["clientUserMessageId"])))
                                    throw naHttpFailure(409, "message_admission")
                                if (candidate == null) {
                                    // A latest-history window cannot prove that an
                                    // earlier admission never happened.
                                    confirmedAbsent = snapshot["hasMoreRuns"] != true &&
                                        snapshot["runDetailsMayBeTruncated"] != true && snapshot["nextRunCursor"] == null
                                    null
                                }
                                else (candidate["id"] as? String)?.takeIf { it.isNotBlank() }
                                    ?: throw NaRuntimeException("na_response_invalid", "message_admission")
                            } catch (lookupError: Exception) {
                                val lookupFailure = lookupError as? NaRuntimeFailure
                                if (lookupError is kotlinx.coroutines.CancellationException || lookupFailure?.statusCode == 409 ||
                                    lookupFailure?.failureKind in setOf("na_authentication_required", "na_permission_denied", "na_connection_changed", "na_owner_conflict", "na_tls_certificate_failure")) throw lookupError
                                null
                            }
                            if (recovered != null) mapOf("runId" to recovered)
                            else if (cancelled && confirmedAbsent) throw NaAttachmentCancelled()
                            else throw NaRuntimeException("na_admission_unconfirmed", "message_admission", failure?.statusCode, error)
                        }
                    }
                    val runId = (accepted["runId"] as? String)?.takeIf { it.isNotBlank() }
                        ?: throw NaRuntimeException("na_response_invalid", "message_admission")
                    admittedRunId = runId
                    activeRuns[id] = runId
                    val projector = NaItemProjection(reservation)
                    if (cancelPending.remove(id)) request("POST", "/api/runs/$runId/cancel", emptyMap())
                    withTimeout(31 * 60 * 1000L) {
                        val run = awaitNaRun(runId,
                            snapshot = { request("GET", "/api/runs/$runId") },
                            subscribe = { cursor, receive ->
                                val request = Request.Builder().url(connection.apiBaseUrl + "/api/events?after=$cursor")
                                    .header("Accept", "text/event-stream").build()
                                connection.execute(eventClient, request, retryReads = false) { response ->
                                    if (response.code == 409) throw IOException("Na event history compacted")
                                    check(response.isSuccessful) { naCloudPublicError(response.code, null) }
                                    check(response.header("Content-Type").orEmpty().startsWith("text/event-stream")) {
                                        "Na returned an invalid event stream"
                                    }
                                    readNaEvents(response.body.source(), receive)
                                }
                            },
                            checkOwner = {
                                promptContext.ensureActive()
                                connection.account?.requireSessionGeneration(connection.generation)
                            },
                            onItem = { item ->
                                projector.updates(item).forEach { update ->
                                    promptContext.ensureActive()
                                    connection.account?.requireSessionGeneration(connection.generation)
                                    emit(mapOf("method" to "session/update", "conversationId" to local,
                                        "agentId" to NA_AGENT_ID, "sessionId" to id, "turnId" to reservation,
                                        "params" to mapOf("sessionId" to id, "turnId" to reservation, "update" to update)))
                                }
                            })
                        mapOf("sessionId" to id, "threadId" to id,
                            "conversationId" to local, "turnId" to reservation,
                            "stopReason" to when(run["status"]) { "completed" -> "end_turn"; "cancelled" -> "cancelled"; else -> "error" },
                            "error" to run["error"])
                    }
                } catch (_: NaAttachmentCancelled) {
                    mapOf("sessionId" to id, "threadId" to id, "conversationId" to local,
                        "turnId" to reservation, "stopReason" to "cancelled")
                } finally { admittedRunId?.let { activeRuns.remove(id, it) }; cancelPending.remove(id) }
            }.also { promptOwners[key] = connection; promptInputs[key] = submittedInput; prompts[key] = it }
        }
        try { return execution.await() } finally {
            // Retain completed reservations for concurrent duplicate callers, bounded.
            if (prompts.size > 128) prompts.entries.filter { it.value.isCompleted }.take(64)
                .forEach { prompts.remove(it.key, it.value); promptInputs.remove(it.key); promptOwners.remove(it.key) }
        }
    }

    private suspend fun <T> withUploadedAttachments(
        connection: NaCloudConnection, session: String, key: String, text: String,
        attachments: List<Map<String, Any?>>, checkActive: () -> Unit,
        submit: suspend (String, List<String>) -> T,
    ): T {
        val owner = mapOf("conversationId" to session.removePrefix(connection.prefix), "clientMessageId" to key)
        val ids = mutableListOf<String>()
        return naSubmitWithAttachments(
            text, attachments, "$session/$key", appContext.cacheDir, ::openAttachment,
            { path, file, active ->
                val mime = attachments[ids.size]["mimeType"]?.toString()
                    ?.takeIf { it.matches(Regex("[a-zA-Z0-9.+_-]+/[a-zA-Z0-9.+_-]+")) } ?: "application/octet-stream"
                ids += path.removePrefix("attachment-").take(36)
                naUploadAttachment(connection, client, path, file, active, owner + ("mimeType" to mime))
            },
            checkActive, includeReferences = false,
            cleanup = { request("DELETE", "/api/files/uploads", owner) },
        ) { submitted -> submit(submitted, ids) }
    }

    private fun openAttachment(attachment: Map<String, Any?>): InputStream {
        val dataUrl = attachment["dataUrl"]?.toString().orEmpty()
        if (dataUrl.isNotEmpty()) {
            val separator = dataUrl.indexOf(',')
            require(separator in 1..256 && dataUrl.substring(0, separator).endsWith(";base64")) { "附件编码无效。" }
            require(dataUrl.length - separator - 1 <= ((NA_ATTACHMENT_MAX_BYTES + 2) / 3 * 4)) { "附件不能超过 10 MiB，请重新选择。" }
            return ByteArrayInputStream(Base64.getDecoder().decode(dataUrl.substring(separator + 1)))
        }
        val path = attachment["path"]?.toString().orEmpty()
        require(path.isNotBlank()) { "附件不可读，请重新选择。" }
        val uri = android.net.Uri.parse(path)
        return when (uri.scheme?.lowercase()) {
            "content" -> appContext.contentResolver.openInputStream(uri)
                ?: error("附件读取权限已失效，请重新选择。")
            "file", null -> {
                val file = File(if (uri.scheme == null) path else uri.path.orEmpty())
                require(file.isAbsolute && file.isFile) { "附件不可读，请重新选择。" }
                require(file.length() <= NA_ATTACHMENT_MAX_BYTES) { "附件不能超过 10 MiB，请重新选择。" }
                file.inputStream()
            }
            else -> error("请从手机选择文件后上传附件。")
        }
    }

    private suspend fun checkedCloudRun(session: String, runId: String, expectedTurn: String): Map<*, *> {
        val uuid = UUID.fromString(runId).toString()
        require(uuid == runId)
        val run = request("GET", "/api/runs/$uuid")["run"] as? Map<*, *> ?: error("Na 任务不存在。")
        require(run["conversationId"] == session.removePrefix(connection().prefix) &&
            naSnapshotTurnId(run, clientOriginId) == expectedTurn) { "Na 任务已变化，请重新打开会话。" }
        return run
    }

    private suspend fun steer(args: Map<String, Any?>): Map<String, Any?> {
        val session = resolveSession(args, requireBinding = true) ?: error("Na 会话不存在。")
        require(session == args["sessionId"] && args["conversationId"] is Number)
        val meta = args["_meta"] as? Map<*, *> ?: error("缺少补充消息编号。")
        val runId = meta["naRunId"] as? String ?: error("缺少 Na 任务编号。")
        val expected = meta["expectedTurnId"] as? String ?: error("缺少回合编号。")
        val key = meta["requestId"] as? String ?: error("缺少补充消息编号。")
        val block = (args["prompt"] as? List<*>)?.singleOrNull() as? Map<*, *> ?: error("缺少补充内容。")
        require(block["type"] == "text")
        val text = (block["text"] as? String).orEmpty().trim()
        val attachments = (args["attachments"] as? List<*>).orEmpty().map {
            require(it is Map<*, *> && it["isImage"] == true) { "请选择一张截图。" }
            it.entries.associate { entry -> entry.key.toString() to entry.value }
        }
        require(attachments.size <= 1 && (text.isNotEmpty() || attachments.isNotEmpty()))
        val run = checkedCloudRun(session, runId, expected)
        val cloudKey = naCloudMessageId(clientOriginId, key)
        fun receipt(snapshot: Map<*, *>) =
            (snapshot["steers"] as? List<*>)?.filterIsInstance<Map<*, *>>()?.find { it["clientMessageId"] == cloudKey }
        val previous = receipt(run)
        if (previous == null && (run["status"] != "running" || run["steerable"] != true))
            return mapOf("outcome" to "promptRequired")
        val current = connection()
        val context = currentCoroutineContext()
        val revision = context[ConnectionRevision]?.value ?: configurationRevision.get()
        val message = previous ?: try {
            check(attachments.isEmpty() || run["steerImage"] == true) { "此云端版本只支持补充文字。" }
            withUploadedAttachments(current, session, cloudKey, text, attachments, {
                context.ensureActive()
                requireCurrentConnection(current, revision)
            }) { submitted, ids ->
                request("POST", "/api/runs/$runId/steer",
                    mapOf("text" to submitted, "clientMessageId" to cloudKey, "attachmentIds" to ids))["message"]
                    as? Map<*, *> ?: error("缺少补充消息回执。")
            }
        } catch (error: NaRuntimeException) {
            if (error.statusCode != 409) throw error
            val latest = checkedCloudRun(session, runId, expected)
            receipt(latest) ?: if (latest["status"] != "running" || latest["steerable"] != true)
                return mapOf("outcome" to "promptRequired") else throw error
        }
        val receivedFiles = (message["attachments"] as? List<*>).orEmpty()
        val expectedImage = if (attachments.isEmpty()) null
            else UUID.nameUUIDFromBytes("$session/$cloudKey/0".toByteArray(Charsets.UTF_8)).toString()
        require(message["clientMessageId"] == cloudKey && message["runId"] == runId && message["text"] == text &&
                receivedFiles.size == attachments.size && (receivedFiles.firstOrNull() as? Map<*, *>)?.get("id") == expectedImage)
        cn.com.omnimind.bot.webchat.FlutterChatSyncBridge.dispatchNaCloudHistoryChanged(connection().prefix)
        return mapOf("outcome" to "received", "status" to message["steerStatus"])
    }

    private suspend fun cancel(args: Map<String, Any?>): Map<String, Any?> {
        val observed = args["naRunId"] as? String
        val id = resolveSession(args, requireBinding = observed != null) ?: return mapOf("ok" to true)
        if (observed != null) {
            require(args["sessionId"] == id && args["conversationId"] is Number)
            checkedCloudRun(id, observed, args["promptId"] as? String ?: error("缺少回合编号。"))
            request("POST", "/api/runs/$observed/cancel", emptyMap())
            return mapOf("ok" to true, "sessionId" to id)
        }
        val run = activeRuns[id]
        if (run != null) request("POST", "/api/runs/$run/cancel", emptyMap())
        else if (prompts.entries.any { it.key.startsWith("$id/") && !it.value.isCompleted }) cancelPending.add(id)
        return mapOf("ok" to true, "sessionId" to id)
    }

    private fun relativePath(args: Map<String, Any?>): String {
        val path = args["path"]?.toString() ?: "/workspace"
        require(path == "/workspace" || path.startsWith("/workspace/")) { "Path is outside Na workspace" }
        val relative = path.removePrefix("/workspace").trim('/')
        require(relative.split('/').none { it == ".." || it == "." }) { "Invalid Na path" }
        return relative
    }

    private suspend fun listFiles(args: Map<String, Any?>): Map<String, Any?> {
        val relative = relativePath(args)
        val path = "/workspace" + if(relative.isEmpty()) "" else "/$relative"
        val all = request("GET", "/api/files")["files"] as? List<*> ?: emptyList<Any>()
        val entries = linkedMapOf<String, Map<String, Any?>>()
        all.filterIsInstance<Map<*, *>>().forEach { file ->
            val full = file["path"]?.toString() ?: return@forEach
            val head = if(relative.isEmpty()) "" else "$relative/"
            if (!full.startsWith(head)) return@forEach
            val tail = full.removePrefix(head)
            if (tail.isEmpty()) return@forEach
            val name = tail.substringBefore('/')
            entries[name] = mapOf("name" to name, "path" to "$path/$name",
                "type" to if('/' in tail) "directory" else "file", "size" to file["size"], "hidden" to name.startsWith('.'))
        }
        return mapOf("ok" to true, "path" to path, "cwd" to "/workspace", "workspaceOwner" to connection().prefix,
            "parent" to if(relative.isEmpty()) null else path.substringBeforeLast('/'),
            "entries" to entries.values.sortedBy { it["name"].toString() })
    }

    private suspend fun fileContent(args: Map<String, Any?>, write: Boolean): Map<String, Any?> = withContext(Dispatchers.IO) {
        val relative = relativePath(args)
        require(relative.isNotEmpty()) { "File path is required" }
        val connection = connection()
        val url = (connection.apiBaseUrl + "/api/files/content").toHttpUrl().newBuilder().addQueryParameter("path", relative).build()
        val builder = Request.Builder().url(url)
        if (write) {
            val content = args["content"]?.toString().orEmpty().toByteArray(Charsets.UTF_8)
            require(content.size <= 10 * 1024 * 1024) { "Na file exceeds 10 MiB" }
            builder.put(content.toRequestBody("application/octet-stream".toMediaType()))
        }
        connection.execute(client, builder.build()) consume@{ response ->
            check(response.isSuccessful) { "Na file HTTP ${response.code}" }
            if (write) return@consume mapOf("ok" to true, "saved" to true)
            val bytes = ByteArrayOutputStream()
            response.body!!.byteStream().use { stream ->
                val chunk = ByteArray(8192)
                while (true) {
                    val size = stream.read(chunk)
                    if (size < 0) break
                    check(bytes.size() + size <= 20 * 1024 * 1024) { "Na file exceeds 20 MiB" }
                    bytes.write(chunk, 0, size)
                }
            }
            val data = bytes.toByteArray()
            val extension = relative.substringAfterLast('.', "").lowercase()
            val textLike = extension in setOf("md", "txt", "json", "yaml", "yml", "csv", "ts", "js", "py", "html", "css", "sh", "xml", "toml", "log")
            val mime = URLConnection.guessContentTypeFromName(relative) ?: if(textLike) "text/plain" else "application/octet-stream"
            mapOf("ok" to true, "path" to "/workspace/$relative", "name" to relative.substringAfterLast('/'),
                "size" to data.size, "mimeType" to mime,
                "previewKind" to if(textLike) "text" else if(mime.startsWith("image/")) "image" else "file",
                "encoding" to if(textLike) "utf8" else "base64", "content" to if(textLike) data.toString(Charsets.UTF_8) else null,
                "dataBase64" to Base64.getEncoder().encodeToString(data), "truncated" to false)
        }
    }

    private suspend fun request(method: String, path: String, body: Map<String, Any?>? = null,
        idempotentAdmission: Boolean = false, beforeAdmission: (() -> Unit)? = null): Map<String, Any?> =
        withContext(Dispatchers.IO) {
            val connection = connection()
            val revision = currentCoroutineContext()[ConnectionRevision]?.value
            val phase = when {
                path == "/api/status" -> "status"
                path == "/api/conversations" && method == "POST" -> "session_create"
                path.endsWith("/messages") -> "message_admission"
                path.startsWith("/api/runs/") -> "run_read"
                path.startsWith("/api/conversations/") -> "session_load"
                else -> "request"
            }
            val builder = Request.Builder().url(connection.apiBaseUrl + path)
                .header("Accept", "application/json")
                .tag(NaHttpRequestGuard::class.java, NaHttpRequestGuard {
                    if (revision != null) requireCurrentConnection(connection, revision)
                })
            if (idempotentAdmission) builder.tag(NaIdempotentAdmission::class.java, NaIdempotentAdmission)
            if (beforeAdmission != null) builder.tag(NaHttpAdmissionGuard::class.java, NaHttpAdmissionGuard(beforeAdmission))
            builder.method(method, if (method == "GET") null else gson.toJson(body ?: emptyMap<String, Any?>())
                .toRequestBody("application/json".toMediaType()))
            try {
                connection.execute(client, builder.build()) { response ->
                    if (!response.isSuccessful) throw naHttpFailure(response.code, phase)
                    val raw = response.body?.string().orEmpty()
                    runCatching {
                        gson.fromJson<Map<String, Any?>>(raw, object : TypeToken<Map<String, Any?>>() {}.type)
                    }.getOrNull() ?: throw NaRuntimeException("na_response_invalid", phase)
                }
            } catch (error: Exception) { throw naConnectionFailure(error, phase) }
        }
}

@Suppress("UNCHECKED_CAST")
private fun Map<String, Any?>.map(key: String): Map<String, Any?> = this[key] as? Map<String, Any?> ?: emptyMap()

/** Snapshot normalization only. Business state/projection remains in the one
 * shared AgentEventReducer. Item ids and suffix offsets make repeated reads
 * idempotent and preserve whitespace across message/reasoning chunks.
 */
internal class NaItemProjection(private val turnId: String) {
    private val textById = mutableMapOf<String, String>()
    private val toolsById = mutableMapOf<String, Map<String, Any?>>()
    fun updates(item: Map<String, Any?>): List<Map<String, Any?>> {
        val id = item["id"]?.toString() ?: return emptyList()
        val type = item["type"]?.toString()
        if (type == "agent_message" || type == "reasoning") {
            val text = item["text"]?.toString().orEmpty()
            val previous = textById[id].orEmpty()
            if (text == previous) return emptyList()
            check(text.startsWith(previous)) { "Na text snapshot changed after visible output" }
            textById[id] = text
            return listOf(mapOf("sessionUpdate" to if (type == "agent_message") "agent_message_chunk" else "agent_thought_chunk",
                "messageId" to id, "content" to mapOf("type" to "text", "text" to text.substring(previous.length))))
        }
        if (toolsById[id] == item) return emptyList()
        val first = !toolsById.containsKey(id)
        toolsById[id] = item.toMap()
        val status = when (item["status"]) { "completed" -> "completed"; "failed" -> "failed"; else -> "in_progress" }
        val kind = when(type) { "command_execution" -> "execute"; "file_change" -> "edit"; "web_search" -> "search"; else -> "other" }
        val content = item["aggregated_output"] ?: item["result"] ?: item["output"] ?: item["text"]
        val update = mapOf("sessionUpdate" to if(first) "tool_call" else "tool_call_update",
            // ACP tool ids are session-unique; Na runner ids are only run-unique.
            // Unlike messageId, the shared reducer does not add a turn prefix.
            "toolCallId" to "$turnId-$id", "title" to (item["command"] ?: item["tool"] ?: type ?: "Tool"),
            "kind" to kind, "status" to status, "rawInput" to item,
            "content" to if(content == null) emptyList<Any>() else listOf(mapOf("type" to "content", "content" to mapOf("type" to "text", "text" to content.toString()))))
        return if (first && status in setOf("completed", "failed")) listOf(update + ("status" to "in_progress"), update + ("sessionUpdate" to "tool_call_update")) else listOf(update)
    }
}

/** Na ids are scoped exactly like live session/update projection. The App's
 * existing snapshot mapper and coordinator merge these with committed history.
 */
internal fun naThreadSnapshot(sessionId: String, response: Map<String, Any?>, clientOriginId: String? = null): Map<String, Any?> {
    val conversation = response["conversation"] as? Map<*, *> ?: emptyMap<Any, Any>()
    var steeringTarget: Map<String, Any?>? = null
    val turns = (response["runs"] as? List<*>)?.filterIsInstance<Map<*, *>>()?.map { run ->
        val turnId = naSnapshotTurnId(run, clientOriginId)
        if (run["status"] == "running" && run["steerable"] == true && run["id"] is String)
            steeringTarget = mapOf("sessionId" to sessionId, "turnId" to turnId, "runId" to run["id"], "steerImage" to (run["steerImage"] == true))
        val items = mutableListOf<Map<String, Any?>>(mapOf("id" to "$turnId-user", "type" to "userMessage",
            "content" to listOf(mapOf("type" to "text", "text" to (run["userText"] ?: run["input"]))), "createdAt" to run["createdAt"],
            "attachments" to naHistoryAttachments(sessionId, run["attachments"]),
            "hostMessageId" to run["clientUserMessageId"].takeIf {
                naRunIsLocal(run, clientOriginId)
            },
            "legacyHostMessageId" to run["clientUserMessageId"].takeIf { run["clientOriginId"] == null }))
        (run["items"] as? List<*>)?.filterIsInstance<Map<*, *>>()?.forEach { item ->
            val itemId = "$turnId-${item["id"]}"
            val identity = if (item["type"] in setOf("agent_message", "reasoning")) emptyMap()
                else mapOf("sessionId" to sessionId, "turnId" to turnId, "toolCallId" to itemId)
            items += item.entries.associate { it.key.toString() to it.value } + ("id" to itemId) + identity
        }
        val steers = (run["steers"] as? List<*>)?.filterIsInstance<Map<*, *>>().orEmpty()
        for (message in steers.asReversed()) {
            val messageId = message["id"] as? String ?: continue
            val text = message["text"] as? String ?: continue
            val after = message["afterItemId"]?.let { "$turnId-$it" }
            val index = if (after == null) 1 else items.indexOfLast { it["id"] == after }.let { if (it < 0) 1 else it + 1 }
            val key = message["clientMessageId"] as? String
            items.add(index, mapOf("id" to "na-steer-$messageId", "type" to "userMessage",
                "content" to listOf(mapOf("type" to "text", "text" to text)), "createdAt" to message["createdAt"],
                "attachments" to naHistoryAttachments(sessionId, message["attachments"]),
                "hostMessageId" to "na-steer-$messageId", "steerStatus" to message["steerStatus"],
                "steeringRequestId" to key?.takeIf { clientOriginId != null && it.startsWith("$clientOriginId:") }?.substringAfter(':')))
        }
        mapOf("id" to turnId, "status" to run["status"], "startedAt" to run["createdAt"], "items" to items,
            "stopReason" to when (run["status"]) {
                "completed" -> "end_turn"
                "cancelled" -> "cancelled"
                "failed" -> "error"
                else -> null
            })
    } ?: emptyList()
    return mapOf("id" to sessionId, "agentId" to NA_AGENT_ID, "agentName" to "Na", "title" to conversation["title"],
        "updatedAt" to conversation["updatedAt"], "awaitingMaterial" to conversation["awaitingMaterial"],
        "turns" to turns, "eventCursor" to response["eventCursor"], "steeringTarget" to steeringTarget,
        "runDetailsMayBeTruncated" to response["runDetailsMayBeTruncated"],
        "nextRunCursor" to response["nextRunCursor"], "hasMoreRuns" to response["hasMoreRuns"])
}

internal fun requireNaWorkspaceOwner(expected: String, supplied: Any?, required: Boolean) {
    require((supplied == null && !required) || supplied == expected) {
        "云端账号或连接已变化，请重新打开文件窗口。"
    }
}

internal fun naHistoryAttachments(sessionId: String, value: Any?): List<Map<String, Any?>> =
    (value as? List<*>)?.filterIsInstance<Map<*, *>>()?.mapNotNull { row ->
        val path = row["path"] as? String ?: return@mapNotNull null
        if (path.startsWith('/') || path.contains('\\') || path.split('/').any { it.isEmpty() || it.startsWith('.') }) return@mapNotNull null
        val size = (row["size"] as? Number)?.toLong() ?: return@mapNotNull null
        if (size < 0 || size > NA_ATTACHMENT_MAX_BYTES) return@mapNotNull null
        mapOf("id" to row["id"], "name" to row["name"], "size" to size, "mimeType" to row["mimeType"],
            "path" to "/workspace/$path", "source" to "na-cloud", "sessionId" to sessionId,
            "isImage" to false, "deleted" to (row["deleted"] == true), "sendToModel" to false)
    }.orEmpty()
