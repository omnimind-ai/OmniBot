package cn.com.omnimind.bot.mcp

import cn.com.omnimind.bot.update.ApkDownloadSource
import cn.com.omnimind.bot.update.AppUpdateManager
import java.io.File
import java.io.InputStream
import java.io.OutputStream
import java.net.URI
import java.nio.file.Files
import java.nio.file.StandardCopyOption
import java.security.MessageDigest
import java.util.zip.CRC32
import java.util.zip.ZipFile
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.long

private const val MAX_ZIP = 64L * 1024 * 1024
private const val MAX_FILE = 32L * 1024 * 1024
private const val MAX_EXPANDED = 128L * 1024 * 1024
private const val MAX_FILES = 2048
private const val SHARED_MANIFEST = "shared-assets.json"
private const val ZIP_NAME = "bundle.zip"
private val DIGEST = Regex("[a-f0-9]{64}")
private val SHARED_IMAGE = Regex("assets/assets/.+\\.(png|jpe?g|svg|webp|gif|avif)", RegexOption.IGNORE_CASE)
private val REQUIRED = setOf(
    "index.html", "flutter_bootstrap.js", "main.dart.js",
    "canvaskit/canvaskit.js", "canvaskit/canvaskit.wasm",
)

internal fun isWebAssetPath(path: String): Boolean =
    path.length in 1..512 &&
        path.none { it.isISOControl() || it in "\\:%?#" } &&
        path.split('/').none { it.isBlank() || it == "." || it == ".." }

internal enum class WebChatPhase { IDLE, PREPARING, DOWNLOADING, VERIFYING, READY, FAILED }

internal data class WebChatProgress(
    val phase: WebChatPhase = WebChatPhase.IDLE,
    val downloadedBytes: Long = 0,
    val totalBytes: Long = 0,
    val available: Boolean = false,
) {
    fun toMap(): Map<String, Any> = mapOf(
        "phase" to phase.name.lowercase(),
        "downloadedBytes" to downloadedBytes,
        "totalBytes" to totalBytes,
        "available" to available,
    )
}

private data class BundleDescriptor(
    val tag: String,
    val githubUrl: String,
    val websiteUrl: String?,
    val hash: String,
    val size: Long,
) {
    init {
        require(tag.isNotBlank() && tag != "." && tag != ".." && tag.none(Char::isISOControl))
        require(httpsUri(githubUrl).host == "github.com")
        websiteUrl?.let { httpsUri(it) }
        require(hash.matches(DIGEST) && size in 1..MAX_ZIP)
    }

    fun urlFor(source: ApkDownloadSource): String = when (source) {
        ApkDownloadSource.GITHUB -> githubUrl
        ApkDownloadSource.WORKER -> websiteUrl ?: httpsUri(
            requireNotNull(AppUpdateManager.websiteReleaseAssetUrl(tag, "webchat.zip"))
        ).toString()
    }

    companion object {
        private fun httpsUri(url: String) = URI(url).also {
            require(it.scheme == "https" && !it.host.isNullOrBlank() && it.userInfo == null && it.fragment == null)
        }

        fun parse(text: String): BundleDescriptor {
            val fields = Json.parseToJsonElement(text).jsonObject
            return BundleDescriptor(
                fields.getValue("tag").jsonPrimitive.content,
                fields.getValue("githubUrl").jsonPrimitive.content,
                fields["websiteUrl"]?.jsonPrimitive?.content,
                fields.getValue("sha256").jsonPrimitive.content.lowercase(),
                fields.getValue("size").jsonPrimitive.long,
            )
        }
    }
}

/** ZIP entries are never extracted to caller-controlled paths. Shared images
 * are snapshotted by digest so an older UI also works after an APK upgrade. */
internal class WebChatBundle(
    private val directory: File,
    private val entries: Set<String>,
    private val shared: Map<String, String>,
) {
    val hash: String get() = directory.name

    operator fun contains(path: String): Boolean = path in entries || path in shared

    fun write(path: String, output: OutputStream) {
        require(path in this)
        val image = shared[path]
        if (image != null) {
            File(directory, image).inputStream().use { it.copyTo(output) }
        } else {
            ZipFile(File(directory, ZIP_NAME)).use { zip ->
                zip.getInputStream(zip.getEntry(path)).use { it.copyTo(output) }
            }
        }
    }
}

/** Startup and browser visits share one attempt. A failed download can be
 * retried explicitly or by selecting another source on the phone. */
internal class WebChatBundleStore(
    private val root: File,
    private val manifest: () -> String,
    private val downloadSource: () -> ApkDownloadSource,
    private val openAsset: (String) -> InputStream,
    private val download: (String) -> InputStream,
    private val onFailure: (Exception) -> Unit = {},
) {
    @Volatile var current: WebChatBundle? = null
        private set
    @Volatile var progress = WebChatProgress()
        private set
    val failed: Boolean get() = progress.phase == WebChatPhase.FAILED
    private var attempt: Job? = null
    @Volatile private var attemptedSource: ApkDownloadSource? = null

    @Synchronized
    fun prepare(scope: CoroutineScope, retry: Boolean = false): Job {
        attempt?.let {
            if (!it.isCompleted || !failed) return it
            if (!retry && (attemptedSource == null || attemptedSource == downloadSource())) return it
        }
        progress = WebChatProgress(WebChatPhase.PREPARING, available = current != null)
        attemptedSource = null
        val job = scope.launch(Dispatchers.IO) {
            try {
                prepareOnDisk()
                progress = progress.copy(phase = WebChatPhase.READY, available = true)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                progress = progress.copy(phase = WebChatPhase.FAILED, available = current != null)
                onFailure(e)
            }
        }
        attempt = job
        // A cancelled service scope may never start the IO block. Allow the
        // next service instance to prepare again instead of reporting a stale transfer.
        job.invokeOnCompletion { cause ->
            if (cause is CancellationException) synchronized(this) {
                if (attempt === job && progress.phase != WebChatPhase.READY && !failed) {
                    progress = WebChatProgress(available = current != null)
                    attempt = null
                }
            }
        }
        return job
    }

    private fun prepareOnDisk() {
        val descriptor = runCatching { BundleDescriptor.parse(manifest()) }
        val target = descriptor.getOrNull()
        val versions = root.listFiles().orEmpty()
            .filter { it.name.matches(DIGEST) && it.isDirectory }
            .sortedByDescending { it.lastModified() }
        // A process restart (including an APK upgrade) rechecks all bytes
        // before exposing any content. A cache hit performs no network I/O.
        if (target != null) {
            progress = progress.copy(totalBytes = target.size)
            val cached = versions.firstOrNull { it.name == target.hash }
            if (cached != null) {
                val verified = runCatching { verify(cached, target.hash, target.size) }.getOrNull()
                if (verified != null) {
                    current = verified
                    return
                }
            }
        }
        if (current == null) {
            current = versions.asSequence().filter { it.name != target?.hash }.mapNotNull {
                runCatching { verify(it, it.name) }.getOrNull()
            }.firstOrNull()
            if (current != null) progress = progress.copy(available = true)
        }
        val requested = descriptor.getOrThrow()
        val staging = File(root, ".incoming")
        staging.deleteRecursively()
        check(staging.mkdirs())
        val destination = File(root, requested.hash)
        try {
            val selected = downloadSource()
            attemptedSource = selected
            progress = progress.copy(phase = WebChatPhase.DOWNLOADING)
            download(requested.urlFor(selected)).use { source ->
                File(staging, ZIP_NAME).outputStream().use { output ->
                    val written = source.consumeBounded(requested.size, output) { bytes ->
                        progress = progress.copy(downloadedBytes = bytes)
                    }
                    require(written == requested.size)
                    progress = progress.copy(phase = WebChatPhase.VERIFYING)
                    output.fd.sync()
                }
            }
            val bundle = verify(staging, requested.hash, requested.size, destination)
            if (destination.exists()) check(destination.deleteRecursively())
            Files.move(staging.toPath(), destination.toPath(), StandardCopyOption.ATOMIC_MOVE)
            val previous = current
            current = bundle
            versions.filter { it != destination && it.name != previous?.hash }
                .forEach { it.deleteRecursively() }
        } finally {
            staging.deleteRecursively()
        }
    }

    private fun verify(
        directory: File,
        hash: String,
        size: Long? = null,
        destination: File = directory,
    ): WebChatBundle {
        val archive = File(directory, ZIP_NAME)
        require(archive.length() in 1..MAX_ZIP && (size == null || archive.length() == size))
        archive.checkDigest(hash, MAX_ZIP)
        val paths = mutableSetOf<String>()
        val images = mutableMapOf<String, String>()
        var total = 0L
        ZipFile(archive).use { zip ->
            require(zip.size() in 1..MAX_FILES)
            for (entry in zip.entries()) {
                require(isWebAssetPath(entry.name.removeSuffix("/")))
                if (entry.isDirectory) continue
                require(paths.add(entry.name))
                require(entry.size in 0..MAX_FILE && (entry.name !in REQUIRED || entry.size > 0))
                total += entry.size
                require(total <= MAX_EXPANDED)
                val crc = CRC32()
                zip.getInputStream(entry).use { input ->
                    require(input.consumeBounded(entry.size, crc = crc) == entry.size)
                }
                require(entry.crc == crc.value)
            }
            require(paths.containsAll(REQUIRED))
            zip.getEntry(SHARED_MANIFEST)?.let { entry ->
                require(entry.size <= 256 * 1024)
                paths.remove(SHARED_MANIFEST)
                val text = zip.getInputStream(entry).bufferedReader().use { it.readText() }
                val shared = Json.parseToJsonElement(text).jsonObject
                require(shared.size + zip.size() <= MAX_FILES)
                for ((path, value) in shared) {
                    require(isWebAssetPath(path) && path.startsWith("assets/assets/") &&
                        path.matches(SHARED_IMAGE) && path !in paths)
                    val digest = value.jsonPrimitive.content
                    require(digest.matches(DIGEST))
                    val image = File(directory, digest)
                    if (!image.exists() && directory != destination) {
                        val asset = "flutter_assets/" + path.removePrefix("assets/")
                        openAsset(asset).use { source ->
                            image.outputStream().use { source.consumeBounded(MAX_FILE, it) }
                        }
                    }
                    image.checkDigest(digest, MAX_FILE)
                    total += image.length()
                    require(total <= MAX_EXPANDED)
                    images[path] = digest
                }
            }
        }
        return WebChatBundle(destination, paths, images)
    }
}

private fun File.checkDigest(expected: String, limit: Long) {
    val hash = MessageDigest.getInstance("SHA-256")
    inputStream().use { it.consumeBounded(limit, digest = hash) }
    require(hash.digest().joinToString("") { "%02x".format(it) } == expected)
}

private fun InputStream.consumeBounded(
    limit: Long,
    output: OutputStream? = null,
    digest: MessageDigest? = null,
    crc: CRC32? = null,
    onWritten: ((Long) -> Unit)? = null,
): Long {
    val buffer = ByteArray(DEFAULT_BUFFER_SIZE)
    var total = 0L
    while (true) {
        val read = read(buffer)
        if (read == -1) return total
        total += read
        require(total <= limit)
        if (output != null) {
            output.write(buffer, 0, read)
            onWritten?.invoke(total)
        }
        digest?.update(buffer, 0, read)
        crc?.update(buffer, 0, read)
    }
}
