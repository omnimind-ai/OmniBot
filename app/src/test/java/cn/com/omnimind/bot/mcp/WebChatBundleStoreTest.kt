package cn.com.omnimind.bot.mcp

import cn.com.omnimind.bot.update.ApkDownloadSource
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.IOException
import java.io.InputStream
import java.security.MessageDigest
import java.util.concurrent.Semaphore
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class WebChatBundleStoreTest {
    @get:Rule val temp = TemporaryFolder()

    @Test
    fun progressTracksWrittenNetworkBytesAcrossConcurrentVisits() = runBlocking {
        val image = "shared image".toByteArray()
        val shared = """{"assets/assets/agents/na.png":"${image.sha256()}"}"""
        val data = webZip("shared-assets.json" to shared)
        val total = data.size.toLong()
        val entered = Semaphore(0)
        val resume = Semaphore(0)
        fun pause() {
            entered.release()
            check(resume.tryAcquire(10, TimeUnit.SECONDS))
        }
        val store = WebChatBundleStore(
            root = temp.root,
            manifest = { pause(); data.descriptor() },
            downloadSource = { ApkDownloadSource.GITHUB },
            openAsset = { pause(); image.inputStream() },
            download = {
                pause()
                object : ByteArrayInputStream(data) {
                    override fun read(buffer: ByteArray, offset: Int, length: Int): Int {
                        if (pos == 17) pause()
                        return super.read(buffer, offset, if (pos == 0) minOf(17, length) else length)
                    }
                }
            },
        )
        assertEquals(WebChatProgress(), store.progress)
        val job = store.prepare(this)
        val snapshots = listOf(
            WebChatProgress(WebChatPhase.PREPARING),
            WebChatProgress(WebChatPhase.DOWNLOADING, 0, total),
            WebChatProgress(WebChatPhase.DOWNLOADING, 17, total),
            WebChatProgress(WebChatPhase.VERIFYING, total, total),
        )
        try {
            for (snapshot in snapshots) {
                assertTrue("Timed out waiting for $snapshot", entered.tryAcquire(10, TimeUnit.SECONDS))
                assertEquals(snapshot, store.progress)
                assertSame(job, store.prepare(this, retry = true))
                assertEquals(snapshot, store.progress)
                resume.release()
            }
        } finally {
            resume.release(snapshots.size)
        }
        job.join()
        assertEquals(
            mapOf("phase" to "ready", "downloadedBytes" to total, "totalBytes" to total, "available" to true),
            store.progress.toMap(),
        )
    }

    @Test
    fun failedPartialTransferKeepsItsByteCountAndRetryStartsFromZero() = runBlocking {
        val data = webZip()
        val total = data.size.toLong()
        val starts = mutableListOf<WebChatProgress>()
        lateinit var install: WebChatBundleStore
        install = store(data, download = {
            starts += install.progress
            if (starts.size == 1) data.copyOf(25).inputStream() else data.inputStream()
        })
        install.prepare(this).join()
        assertEquals(WebChatProgress(WebChatPhase.FAILED, 25, total), install.progress)
        install.prepare(this, retry = true).join()
        assertEquals(List(2) { WebChatProgress(WebChatPhase.DOWNLOADING, 0, total) }, starts)
        assertEquals(WebChatProgress(WebChatPhase.READY, total, total, true), install.progress)
    }

    @Test
    fun cancelledScopeDoesNotLeaveAStalePreparingAttempt() = runBlocking {
        val store = store(webZip())
        val cancelled = Job().apply { cancel() }
        store.prepare(CoroutineScope(cancelled)).join()
        assertEquals(WebChatProgress(), store.progress)
        store.prepare(this).join()
        assertEquals(WebChatPhase.READY, store.progress.phase)
    }

    @Test
    fun firstDownloadUsesTheSavedApkSourceAndExactTag() = runBlocking {
        val data = webZip()
        for ((source, expected) in listOf(
            ApkDownloadSource.fromValue(null) to "https://omnibot.omnimind.com.cn/downloads/v1.2.3-beta%2B7/webchat.zip",
            ApkDownloadSource.fromValue("github") to TEST_GITHUB_URL,
        )) {
            val requested = mutableListOf<String>()
            val install = store(data, source = { source }, root = temp.newFolder(), download = { url ->
                requested += url
                data.inputStream()
            })
            install.prepare(this).join()
            assertEquals(listOf(expected), requested)
            assertEquals("home", install.current!!.read("index.html"))
        }
    }

    @Test
    fun switchingSourceAfterFailureUsesTheNewChoiceButNeverRedownloadsVerifiedContent() = runBlocking {
        val data = webZip()
        val requested = mutableListOf<String>()
        var selected = ApkDownloadSource.WORKER
        val descriptor = data.descriptor().dropLast(1) + ""","websiteUrl":"https://site.example/ui.zip"}"""
        val install = store(data, descriptor, source = { selected }, download = { url ->
            requested += url
            if (requested.size == 1) throw IOException("offline")
            data.inputStream()
        })
        install.prepare(this).join()
        install.prepare(this).join()
        assertEquals(listOf("https://site.example/ui.zip"), requested)
        selected = ApkDownloadSource.GITHUB
        install.prepare(this).join()
        assertFalse(install.failed)
        assertEquals(listOf("https://site.example/ui.zip", TEST_GITHUB_URL), requested)
        selected = ApkDownloadSource.WORKER
        install.prepare(this, retry = true).join()
        val restarted = store(data, descriptor, source = { error("cache hit needs no source") },
            download = { error("must stay offline") })
        restarted.prepare(this).join()
        assertEquals("home", restarted.current!!.read("index.html"))
        assertEquals(2, requested.size)
    }

    @Test
    fun failedUpdateKeepsOldBundleUntilSelectedSourceDeliversTheVerifiedUpgrade() = runBlocking {
        val first = webZip()
        store(first).prepare(this).join()
        val next = webZip(home = "updated")
        var selected = ApkDownloadSource.GITHUB
        val urls = mutableListOf<String>()
        val upgraded = store(next, source = { selected }, download = {
            urls += it
            if (urls.size == 1) next.reversedArray().inputStream() else next.inputStream()
        })
        upgraded.prepare(this).join()
        assertTrue(upgraded.failed)
        val total = next.size.toLong()
        assertEquals(WebChatProgress(WebChatPhase.FAILED, total, total, true), upgraded.progress)
        assertEquals("home", upgraded.current!!.read("index.html"))
        selected = ApkDownloadSource.WORKER
        upgraded.prepare(this, retry = true).join()
        assertEquals("updated", upgraded.current!!.read("index.html"))
        assertEquals(TEST_GITHUB_URL, urls.first())
        assertEquals("https://omnibot.omnimind.com.cn/downloads/v1.2.3-beta%2B7/webchat.zip", urls.last())
    }

    @Test
    fun simultaneousVisitsDownloadOnceAndRestartStaysOffline() = runBlocking {
        val data = webZip()
        val calls = AtomicInteger()
        val store = store(data, download = {
            calls.incrementAndGet()
            data.inputStream()
        })
        val job = store.prepare(this)
        repeat(20) { assertSame(job, store.prepare(this)) }
        job.join()
        assertSame(job, store.prepare(this, retry = true))
        assertEquals(1, calls.get())
        assertEquals("home", store.current!!.read("index.html"))

        val restarted = store(data, download = { error("offline") })
        restarted.prepare(this).join()
        assertFalse(restarted.failed)
        assertEquals(WebChatProgress(WebChatPhase.READY, 0, data.size.toLong(), true), restarted.progress)
        assertEquals("home", restarted.current!!.read("index.html"))
    }

    @Test
    fun userCanRetryAfterFailureButAnonymousRequestsCannot() = runBlocking {
        val data = webZip()
        var calls = 0
        val store = store(data, download = {
            if (++calls == 1) throw IOException("offline")
            data.inputStream()
        })
        store.prepare(this).join()
        repeat(10) { store.prepare(this).join() }
        assertTrue(store.failed)
        assertNull(store.current)
        assertEquals(1, calls)
        assertFalse(File(temp.root, ".incoming").exists())
        store.prepare(this, retry = true).join()
        assertFalse(store.failed)
        assertEquals(2, calls)
        assertEquals("home", store.current!!.read("index.html"))
    }

    @Test
    fun sharedImageSurvivesChangedApkAndAnUnavailableUpgrade() = runBlocking {
        val path = "assets/assets/agents/na.png"
        val png = "old image".toByteArray()
        val shared = """{"$path":"${png.sha256()}"}"""
        val data = webZip("shared-assets.json" to shared)
        val old = store(data, asset = {
            assertEquals("flutter_assets/assets/agents/na.png", it)
            png.inputStream()
        })
        old.prepare(this).join()
        assertEquals("old image", old.current!!.read(path))
        assertFalse("shared-assets.json" in old.current!!)

        val update = webZip(home = "updated")
        val offline = store(update, asset = { error("must use old image") }, download = {
            throw IOException("offline")
        })
        offline.prepare(this).join()
        assertTrue(offline.failed)
        assertEquals("home", offline.current!!.read("index.html"))
        assertEquals("old image", offline.current!!.read(path))

        val installed = store(update)
        installed.prepare(this).join()
        assertEquals("updated", installed.current!!.read("index.html"))
        assertFalse(path in installed.current!!)
        File(temp.root, "${update.sha256()}/bundle.zip").appendText("corrupt")
        val restart = store(update, download = { throw IOException("offline") })
        restart.prepare(this).join()
        assertEquals("home", restart.current!!.read("index.html"))
        File(temp.root, "${data.sha256()}/${png.sha256()}").writeText("changed")
        val corrupt = store(update, download = { throw IOException("offline") })
        corrupt.prepare(this).join()
        assertNull(corrupt.current)
    }

    @Test
    fun rejectsUntrustedDescriptorsAndCorruptOrOversizedDownloads() = runBlocking {
        val data = webZip()
        val descriptor = data.descriptor()
        var downloads = 0
        for (manifest in listOf(
            "{}", descriptor.replace("https://", "http://"),
            descriptor.replace("github.com", "example.net"),
            descriptor.replace("v1.2.3-beta+7", ".."),
            descriptor.dropLast(1) + ""","websiteUrl":"http://example.com/webchat.zip"}""",
            descriptor.replace(data.sha256(), "bad"),
            descriptor.replace("\"size\":${data.size}", "\"size\":67108865"),
        )) {
            val store = store(data, descriptor = manifest, download = {
                downloads++
                data.inputStream()
            })
            store.prepare(this).join()
            assertTrue(store.failed)
        }
        assertEquals(0, downloads)
        for (bytes in listOf(data + 1.toByte(), data.copyOf(data.size - 1), data.reversedArray())) {
            val store = store(data, download = { bytes.inputStream() })
            store.prepare(this).join()
            assertNull(store.current)
            assertTrue(store.failed)
        }
        assertTrue(temp.root.listFiles().orEmpty().isEmpty())
    }

    @Test
    fun refusesTraversalMissingEntrypointsLargeEntriesAndForgedSharedAssets() = runBlocking {
        val digest = "abc".toByteArray().sha256()
        val images = listOf(
            "assets/assets/../secret.png", "assets/assets/no.js",
            "assets/fonts/file.png", "assets/assets/name.png",
        )
        val cases = listOf(
            webZip("../escape" to "x"), webZip("/absolute" to "x"),
            webZip("dir\\escape" to "x"), webZip("assets/%2e%2e/file" to "x"),
            webZip(home = null), webZip(oversized = true),
        ) + images.map { webZip("shared-assets.json" to """{"$it":"$digest"}""") }
        val opened = mutableListOf<String>()
        for (archive in cases) {
            val store = store(archive, asset = {
                opened += it
                "incorrect".byteInputStream()
            })
            store.prepare(this).join()
            assertTrue(store.failed)
            assertNull(store.current)
        }
        assertEquals(listOf("flutter_assets/assets/name.png"), opened)
        assertTrue(temp.root.listFiles().orEmpty().isEmpty())
    }

    private fun store(
        data: ByteArray,
        descriptor: String = data.descriptor(),
        source: () -> ApkDownloadSource = { ApkDownloadSource.WORKER },
        root: File = temp.root,
        asset: (String) -> InputStream = { error("unexpected asset") },
        download: (String) -> InputStream = { data.inputStream() },
    ) = WebChatBundleStore(root, { descriptor }, source, asset, download)

    private fun WebChatBundle.read(path: String): String =
        ByteArrayOutputStream().also { write(path, it) }.toString("UTF-8")
}

private fun ByteArray.sha256(): String =
    MessageDigest.getInstance("SHA-256").digest(this).joinToString("") { "%02x".format(it) }

private const val TEST_GITHUB_URL = "https://github.com/owner/project/releases/download/v1.2.3-beta%2B7/webchat.zip"

internal fun ByteArray.descriptor(): String =
    """{"tag":"v1.2.3-beta+7","githubUrl":"$TEST_GITHUB_URL","sha256":"${sha256()}","size":$size}"""

internal fun webZip(
    vararg extras: Pair<String, String>,
    home: String? = "home",
    oversized: Boolean = false,
): ByteArray = ByteArrayOutputStream().apply {
    ZipOutputStream(this).use { zip ->
        val files = mutableMapOf(
            "main.dart.js" to "js",
            "flutter_bootstrap.js" to "bootstrap",
            "canvaskit/canvaskit.js" to "renderer",
            "canvaskit/canvaskit.wasm" to "wasm",
        )
        if (home != null) files["index.html"] = home
        files.putAll(extras)
        for ((name, content) in files) {
            zip.putNextEntry(ZipEntry(name))
            zip.write(content.toByteArray())
            zip.closeEntry()
        }
        if (oversized) {
            zip.putNextEntry(ZipEntry("huge"))
            val chunk = ByteArray(1024 * 1024)
            repeat(33) { zip.write(chunk) }
            zip.closeEntry()
        }
    }
}.toByteArray()
