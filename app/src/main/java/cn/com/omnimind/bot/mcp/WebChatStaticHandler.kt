package cn.com.omnimind.bot.mcp

import android.content.Context
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import cn.com.omnimind.baselib.util.OmniLog
import cn.com.omnimind.bot.mcp.WebChatRoutes.respondJson
import cn.com.omnimind.bot.update.AppUpdateManager
import io.ktor.http.ContentType
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpStatusCode
import io.ktor.http.decodeURLPart
import io.ktor.server.application.ApplicationCall
import io.ktor.server.application.call
import io.ktor.server.request.path
import io.ktor.server.response.header
import io.ktor.server.response.respond
import io.ktor.server.response.respondOutputStream
import io.ktor.server.response.respondRedirect
import io.ktor.server.response.respondText
import io.ktor.server.routing.Route
import io.ktor.server.routing.get
import io.ktor.server.routing.post
import java.io.File
import java.io.IOException
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.withTimeoutOrNull
import okhttp3.OkHttpClient
import okhttp3.Request

object WebChatStaticHandler {
    private val client by lazy {
        OkHttpClient.Builder()
            .followSslRedirects(false)
            .callTimeout(2, TimeUnit.MINUTES)
            .readTimeout(30, TimeUnit.SECONDS)
            .build()
    }
    private var bundles: WebChatBundleStore? = null

    @Synchronized
    private fun store(context: Context): WebChatBundleStore {
        bundles?.let { return it }
        val app = context.applicationContext
        return WebChatBundleStore(
            root = File(app.noBackupFilesDir, "webchat"),
            manifest = { app.assets.open("webchat-bundle.json").bufferedReader().use { it.readText() } },
            downloadSource = { AppUpdateManager.getApkDownloadSource(app) },
            openAsset = { app.assets.open(it) },
            download = { url ->
                val network = app.getSystemService(ConnectivityManager::class.java)
                val capabilities = network?.getNetworkCapabilities(network.activeNetwork)
                if (capabilities?.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET) != true) {
                    throw IOException("No internet connection")
                }
                val response = client.newCall(Request.Builder().url(url).build()).execute()
                if (response.code != 200) {
                    response.close()
                    throw IOException("WebUI HTTP ${response.code}")
                }
                // The store closes this stream, releasing the HTTP response.
                response.body.byteStream()
            },
            onFailure = { OmniLog.w("WebChat", "WebUI unavailable: ${it.javaClass.simpleName}") },
        ).also { bundles = it }
    }

    fun prewarm(context: Context) {
        // prepare publishes the initial state synchronously and performs I/O in the service scope.
        store(context).prepare(McpServerManager.serverScope, retry = true)
    }

    internal fun progress(context: Context): WebChatProgress = store(context).progress

    fun Route.registerWebChatStaticRoutes(context: Context) {
        registerStaticRoutes(McpServerManager.serverScope) { store(context) }
    }

    internal fun Route.registerStaticRoutes(scope: CoroutineScope, store: () -> WebChatBundleStore) {
        get("/webchat") { call.respondRedirect("/webchat/") }
        get("/webchat/progress") {
            // Available before sign-in. Reading a snapshot never starts or retries a download.
            call.response.header(HttpHeaders.CacheControl, "no-store")
            call.respondJson(store().progress.toMap())
        }
        post("/webchat/retry") {
            if (!McpServerManager.requireWebChatAuth(call)) return@post
            store().prepare(scope, retry = true)
            call.respond(HttpStatusCode.Accepted)
        }
        get("/webchat/") {
            serve(call, "index.html", scope, store())
        }
        get("/webchat/{...}") {
            val path = runCatching { call.request.path().removePrefix("/webchat/").decodeURLPart() }
                .getOrDefault("")
            if (!isWebAssetPath(path) || path.substringBefore('/') == "api") {
                call.respond(HttpStatusCode.NotFound)
                return@get
            }
            serve(call, path, scope, store())
        }
    }

    private suspend fun serve(
        call: ApplicationCall,
        path: String,
        scope: CoroutineScope,
        store: WebChatBundleStore,
    ) {
        val isPage = path == "index.html" || !path.contains('.')
        if (isPage && (store.current == null || store.failed)) {
            val attempt = store.prepare(scope)
            // Most cold starts can verify a local bundle before the first
            // response. A slow download keeps running in the service scope.
            if (store.current == null) withTimeoutOrNull(350) { attempt.join() }
        }
        val bundle = store.current
        if (bundle == null && isPage) {
            call.response.header(HttpHeaders.CacheControl, "no-store")
            call.respondText(webChatStatusPage(store.progress), ContentType.Text.Html, HttpStatusCode.ServiceUnavailable)
            return
        }
        val entry = if (isPage && bundle != null && path !in bundle) "index.html" else path
        if (bundle == null || entry !in bundle) {
            call.respond(HttpStatusCode.NotFound)
            return
        }
        // Flutter's asset names may remain unchanged across APK upgrades.
        val tag = "\"${bundle.hash}\""
        call.response.header(HttpHeaders.CacheControl, "private, no-cache")
        call.response.header(HttpHeaders.ETag, tag)
        if (call.request.headers[HttpHeaders.IfNoneMatch] == tag) {
            call.respond(HttpStatusCode.NotModified)
            return
        }
        call.respondOutputStream(contentType = contentTypeForPath(entry)) {
            bundle.write(entry, this)
        }
    }

    private fun contentTypeForPath(path: String): ContentType = when (path.substringAfterLast('.').lowercase()) {
        "html" -> ContentType.Text.Html
        "js", "mjs" -> ContentType.Application.JavaScript
        "css" -> ContentType.Text.CSS
        "json" -> ContentType.Application.Json
        "png" -> ContentType.Image.PNG
        "jpg", "jpeg" -> ContentType.Image.JPEG
        "svg" -> ContentType.parse("image/svg+xml")
        "webp", "gif", "avif" -> ContentType.parse("image/${path.substringAfterLast('.').lowercase()}")
        "wasm" -> ContentType.parse("application/wasm")
        "ico" -> ContentType.parse("image/x-icon")
        "woff2", "woff", "otf", "ttf" -> ContentType.parse("font/${path.substringAfterLast('.').lowercase()}")
        else -> ContentType.Application.OctetStream
    }
}
