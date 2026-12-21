package cn.com.omnimind.bot.mcp

import cn.com.omnimind.bot.update.ApkDownloadSource
import io.ktor.http.HttpStatusCode
import io.ktor.serialization.gson.gson
import io.ktor.server.application.call
import io.ktor.server.application.install
import io.ktor.server.cio.CIO
import io.ktor.server.engine.embeddedServer
import io.ktor.server.plugins.contentnegotiation.ContentNegotiation
import io.ktor.server.response.respond
import io.ktor.server.routing.get
import io.ktor.server.routing.routing
import java.io.ByteArrayInputStream
import java.io.File
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URI
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class WebChatStaticHandlerTest {
    @get:Rule val temp = TemporaryFolder()

    /** Set WEBCHAT_ARTIFACT_ROOT to the checkout containing the generated ZIP
     * and merged debug assets to exercise the actual release payload. */
    @Test
    fun generatedBundleMatchesEveryWebFileAfterOfflineRestart() = runBlocking {
        val checkout = System.getenv("WEBCHAT_ARTIFACT_ROOT")
        assumeTrue("Requires local web and Android outputs", !checkout.isNullOrBlank())
        val web = File(checkout, "webchat")
        val merged = File(checkout, "app/build/intermediates/assets/developStandardDebug/mergeDevelopStandardDebugAssets")
        val descriptor = File(web, "bundle/webchat-bundle.json").readText()
        assertEquals(descriptor, File(merged, "webchat-bundle.json").readText())
        val archive = File(web, "bundle/webchat.zip")
        val files = File(web, "dist")
        val scope = this
        var downloads = 0
        var apkImages = 0
        val install = WebChatBundleStore(temp.root, { descriptor }, { ApkDownloadSource.WORKER }, {
            check(it.startsWith("flutter_assets/assets/"))
            apkImages++
            File(merged, it).inputStream()
        }, {
            downloads++
            archive.inputStream()
        }, { throw it })
        install.prepare(scope).join()
        assertEquals(1, downloads)
        assertTrue(apkImages > 0)
        val restart = WebChatBundleStore(temp.root, { descriptor },
            { ApkDownloadSource.GITHUB },
            { error("Unexpected APK access after restart") },
            { error("Unexpected download after restart") },
            { throw it },
        )
        val server = embeddedServer(CIO, host = "127.0.0.1", port = 0) {
            routing {
                with(WebChatStaticHandler) { registerStaticRoutes(scope) { restart } }
            }
        }.start(wait = false)
        try {
            val port = server.engine.resolvedConnectors().single().port
            val host = "http://127.0.0.1:$port/webchat/"
            assertTrue(get(host).code in listOf(200, 503))
            restart.prepare(scope).join()
            assertEquals(install.current!!.hash, restart.current!!.hash)
            assertTrue(File(files, "index.html").isFile)
            var count = 0
            var bytes = 0L
            for (file in files.walkTopDown().filter { it.isFile }) {
                val path = file.relativeTo(files).invariantSeparatorsPath
                val route = if (path == "index.html") "/webchat/" else "/webchat/$path"
                val url = URI("http", null, "127.0.0.1", port, route, null, null).toURL()
                val call = url.openConnection() as HttpURLConnection
                try {
                    call.readTimeout = 10_000
                    assertEquals(path, 200, call.responseCode)
                    val result = call.inputStream.use { it.readBytes() }
                    assertArrayEquals(path, file.readBytes(), result)
                    count++
                    bytes += result.size
                } finally {
                    call.disconnect()
                }
            }
            println("WebUI ${restart.current!!.hash}: $count files / $bytes bytes, $apkImages APK images")
        } finally {
            server.stop(0, 1_000)
        }
    }

    @Test
    fun servesVerifiedZipWithCorrectTypesWithoutInterceptingApiCalls() = runBlocking {
        val scope = this
        val zip = webZip("assets/a b.png" to "png")
        val partialSize = zip.size / 2
        var downloads = 0
        val paused = CountDownLatch(1)
        val release = CountDownLatch(1)
        val store = WebChatBundleStore(temp.root, { zip.descriptor() }, { ApkDownloadSource.WORKER }, { error("asset") }, {
            downloads++
            object : ByteArrayInputStream(zip) {
                override fun read(bytes: ByteArray, offset: Int, length: Int): Int {
                    if (pos == partialSize) {
                        paused.countDown()
                        check(release.await(10, TimeUnit.SECONDS))
                    }
                    return super.read(bytes, offset, if (pos == 0) minOf(partialSize, length) else length)
                }
            }
        })
        val server = embeddedServer(CIO, host = "127.0.0.1", port = 0) {
            routing {
                get("/webchat/api/bootstrap") { call.respond(HttpStatusCode.Unauthorized) }
                with(WebChatStaticHandler) { registerStaticRoutes(scope) { store } }
            }
        }.start(wait = false)
        try {
            val host = "http://127.0.0.1:${server.engine.resolvedConnectors().single().port}/webchat/"
            assertEquals(404, get(host + "api/unknown").code)
            assertEquals(404, get(host + "missing.js").code)
            fun progress() = get(host + "progress").let {
                assertEquals(200, it.code)
                assertTrue(it.type.startsWith("application/json"))
                assertEquals("no-store", it.cacheControl)
                Json.parseToJsonElement(it.body).jsonObject
            }
            assertEquals("idle", progress().getValue("phase").jsonPrimitive.content)
            assertEquals(0, downloads)
            store.prepare(scope)
            assertTrue(paused.await(5, TimeUnit.SECONDS))
            val download = get(host)
            assertEquals(503, download.code)
            assertTrue(download.body.contains("正在下载 WebUI"))
            assertTrue(download.body.contains("aria-valuenow=\"${partialSize * 100 / zip.size}\""))
            assertTrue(download.body.contains("/webchat/progress"))
            assertFalse(download.body.contains("http-equiv=\"refresh\""))
            val snapshot = progress()
            assertEquals(setOf("phase", "downloadedBytes", "totalBytes", "available"), snapshot.keys)
            assertEquals("downloading", snapshot.getValue("phase").jsonPrimitive.content)
            assertEquals(partialSize.toString(), snapshot["downloadedBytes"].toString())
            assertEquals(zip.size.toString(), snapshot["totalBytes"].toString())
            assertEquals("false", snapshot["available"].toString())
            assertEquals(401, get(host + "api/bootstrap").code)
            release.countDown()
            store.prepare(scope).join()
            assertEquals("ready", progress().getValue("phase").jsonPrimitive.content)
            val index = get(host)
            assertEquals("home", index.body)
            assertEquals("home", get(host + "history/1").body)
            assertEquals(304, get(host, tag = requireNotNull(index.tag)).code)
            assertEquals("application/wasm", get(host + "canvaskit/canvaskit.wasm").type)
            assertEquals("png", get(host + "assets/a%20b.png").body)
            assertTrue(get(host + "main.dart.js").type.contains("javascript"))
            assertEquals(404, get(host + "missing.js").code)
            assertEquals(404, get(host + "shared-assets.json").code)
            assertEquals(404, get(host + "assets/%2e%2e/main.dart.js").code)
            assertEquals(1, downloads)
        } finally {
            release.countDown()
            server.stop(0, 1_000)
        }
    }

    @Test
    fun failedDownloadStopsRefreshAndAnonymousRetryIsDenied() = runBlocking {
        val scope = this
        var downloads = 0
        val store = WebChatBundleStore(temp.root, { webZip().descriptor() }, { ApkDownloadSource.GITHUB }, { error("asset") }, {
            downloads++
            throw IOException("offline")
        })
        store.prepare(this).join()
        val server = embeddedServer(CIO, host = "127.0.0.1", port = 0) {
            install(ContentNegotiation) { gson() }
            routing {
                with(WebChatStaticHandler) { registerStaticRoutes(scope) { store } }
            }
        }.start(wait = false)
        try {
            val host = "http://127.0.0.1:${server.engine.resolvedConnectors().single().port}/webchat/"
            val error = get(host)
            assertEquals(503, error.code)
            assertTrue(error.body.contains("重试下载"))
            assertTrue(error.body.contains("安装包下载源"))
            assertFalse(error.body.contains("http-equiv=\"refresh\""))
            assertTrue(get(host + "progress").body.contains("\"failed\""))
            assertEquals(401, get(host + "retry", method = "POST").code)
            assertEquals(1, downloads)
        } finally {
            server.stop(0, 1_000)
        }
    }

    private data class Result(
        val code: Int, val body: String, val type: String, val tag: String?, val cacheControl: String?,
    )

    private fun get(url: String, tag: String? = null, method: String = "GET"): Result {
        val call = URI(url).toURL().openConnection() as HttpURLConnection
        try {
            call.requestMethod = method
            call.readTimeout = 3_000
            if (tag != null) call.setRequestProperty("If-None-Match", tag)
            val code = call.responseCode
            val response = if (code >= 400) call.errorStream else call.inputStream
            val text = response?.bufferedReader()?.use { it.readText() }.orEmpty()
            return Result(
                code, text, call.contentType.orEmpty(),
                call.getHeaderField("ETag"), call.getHeaderField("Cache-Control"),
            )
        } finally {
            call.disconnect()
        }
    }
}
