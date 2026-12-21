package cn.com.omnimind.bot.mcp

import android.content.Context
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import cn.com.omnimind.baselib.util.OmniLog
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
import kotlinx.coroutines.launch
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
        McpServerManager.serverScope.launch {
            store(context).prepare(this, retry = true)
        }
    }

    fun Route.registerWebChatStaticRoutes(context: Context) {
        registerStaticRoutes(McpServerManager.serverScope) { store(context) }
    }

    internal fun Route.registerStaticRoutes(scope: CoroutineScope, store: () -> WebChatBundleStore) {
        get("/webchat") { call.respondRedirect("/webchat/") }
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
            call.respondText(statusPage(store.failed), ContentType.Text.Html, HttpStatusCode.ServiceUnavailable)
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

    private fun statusPage(failed: Boolean): String {
        val content = if (failed) {
            """
            <h1>WebUI 下载或校验失败</h1>
            <p>请检查手机网络和存储空间，或在手机「设置 → 关于小万 → 安装包下载源」切换来源后刷新页面。</p>
            <p>也可以输入本机服务 Token 重试下载。</p>
            <form id="retry" method="post">
              <input id="token" aria-label="本机服务 Token" type="password" autocomplete="off" required placeholder="本机服务 Token">
              <button>重试下载</button>
            </form>
            <p role="status" id="info"></p>
            <script>
            document.getElementById('retry').onsubmit = async function(event) {
              event.preventDefault();
              const info = document.getElementById('info');
              const token = document.getElementById('token');
              try {
                const result = await fetch('/webchat/retry', {
                  method: 'POST', headers: {Authorization: 'Bearer ' + token.value.trim()}
                });
                if (result.ok) location.reload();
                else info.textContent = '请检查本机服务 Token。';
              } catch {
                info.textContent = '连接失败，请确认本机服务正在运行。';
              }
            };
            </script>
            """
        } else {
            """
            <h1>正在准备 WebUI</h1>
            <p>首次使用需联网下载，完成后会自动打开。之后可在局域网内离线访问。</p>
            """
        }
        return """
            <!doctype html>
            <html lang="zh-CN"><head><meta charset="utf-8">
            <meta name="viewport" content="width=device-width, initial-scale=1">
            ${if (failed) "" else """<meta http-equiv="refresh" content="2">"""}
            <title>OmniBot WebUI</title>
            <style>
            body{font:16px/1.65 system-ui,sans-serif;max-width:30rem;margin:18vh auto;padding:0 24px;color:#25324a}
            h1{font-size:24px}form{display:flex;gap:8px}input,button{font:inherit;padding:8px 12px;border-radius:10px}
            input{flex:1;min-width:0;border:1px solid #bbc6d4}button{border:0;background:#246ac9;color:white;cursor:pointer}
            </style></head><body>$content</body></html>
        """.trimIndent()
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
