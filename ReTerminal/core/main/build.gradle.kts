import java.math.BigInteger
import java.net.URI
import java.io.RandomAccessFile
import java.security.MessageDigest

plugins {
    alias(libs.plugins.android.library)
    alias(libs.plugins.kotlin.compose)
    alias(libs.plugins.kotlin.serialization)
}

// The rolling package pool removes previous versions. Keep both verified debs together.
val bundledRuntimeDir = layout.projectDirectory.dir("src/main/embedded-terminal-runtime")
val prootDebFile = bundledRuntimeDir.file("proot_5.1.107.77_aarch64.deb")
val prootDebChecksum = "f2cd07bafbebf625c62931994120d469934a8925a831f6e049bb08f91889a00d"
// https://packages.termux.dev/apt/termux-main/pool/main/libt/libtalloc/
val libtallocVersion = "2.6.0"
val libtallocDebFile = bundledRuntimeDir.file("libtalloc_${libtallocVersion}_aarch64.deb")
val libtallocDebChecksum = "9e1a28ccd53d96cf3f45ee51275f006f642cada4ee551dc38a1a96d4978d753d"
val libtallocMember = "lib/libtalloc.so.$libtallocVersion"
val alpineMiniRootfsUrls = listOf(
    "https://dl-cdn.alpinelinux.org/alpine/v3.21/releases/aarch64/alpine-minirootfs-3.21.0-aarch64.tar.gz",
    "https://mirrors.tuna.tsinghua.edu.cn/alpine/v3.21/releases/aarch64/alpine-minirootfs-3.21.0-aarch64.tar.gz",
)
val alpineMiniRootfsChecksum = "f31202c4070c4ef7de9e157e1bd01cb4da3a2150035d74ea5372c5e86f1efac1"
val terminalRuntimeManifestUrl = providers.gradleProperty("OMNIBOT_TERMINAL_RUNTIME_MANIFEST_URL")
    .orElse(providers.environmentVariable("OMNIBOT_TERMINAL_RUNTIME_MANIFEST_URL"))
    .getOrElse("")
    .trim()

fun buildConfigString(value: String): String = "\"${value.replace("\\", "\\\\").replace("\"", "\\\"")}\""

android {
    namespace = "com.rk.terminal"
    compileSdk = 37

    defaultConfig {
        minSdk = 24
        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"
        consumerProguardFiles("consumer-rules.pro")
        buildConfigField(
            "String",
            "TERMINAL_RUNTIME_MANIFEST_URL",
            buildConfigString(terminalRuntimeManifestUrl)
        )
    }

    sourceSets {
        getByName("main") {
            jniLibs.directories.add(layout.buildDirectory.dir("generated/jniLibs/embeddedTerminalRuntime").get().asFile.path)
            assets.directories.add(layout.buildDirectory.dir("generated/assets/embeddedTerminalRuntime").get().asFile.path)
        }
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }

    buildFeatures {
        buildConfig = true
        compose = true
    }
    testOptions {
        unitTests.isIncludeAndroidResources = true
    }
}

fun sha256(file: File): String {
    val digest = MessageDigest.getInstance("SHA-256")
    file.inputStream().use { input ->
        val buffer = ByteArray(8192)
        while (true) {
            val readBytes = input.read(buffer)
            if (readBytes < 0) break
            digest.update(buffer, 0, readBytes)
        }
    }
    return BigInteger(1, digest.digest()).toString(16).padStart(64, '0')
}

fun downloadRuntimeFile(
    localPath: String,
    remoteUrls: List<String>,
    expectedChecksum: String? = null
) {
    val file = file(localPath)
    if (file.exists()) {
        val checksum = sha256(file)
        if (expectedChecksum == null || checksum == expectedChecksum) return
        file.delete()
    }

    file.parentFile?.mkdirs()
    val errors = mutableListOf<String>()
    for (remoteUrl in remoteUrls) {
        try {
            val digest = MessageDigest.getInstance("SHA-256")
            val connection = URI(remoteUrl).toURL().openConnection().apply {
                connectTimeout = 15_000
                readTimeout = 30_000
            }
            connection.getInputStream().use { input ->
                file.outputStream().use { output ->
                    val buffer = ByteArray(8192)
                    while (true) {
                        val readBytes = input.read(buffer)
                        if (readBytes < 0) break
                        output.write(buffer, 0, readBytes)
                        digest.update(buffer, 0, readBytes)
                    }
                }
            }
            val checksum = BigInteger(1, digest.digest()).toString(16).padStart(64, '0')
            if (expectedChecksum != null && checksum != expectedChecksum) {
                file.delete()
                throw GradleException(
                    "Wrong checksum for $remoteUrl:\nExpected: $expectedChecksum\nActual:   $checksum"
                )
            }
            return
        } catch (error: Exception) {
            file.delete()
            errors.add("$remoteUrl -> ${error.javaClass.simpleName}: ${error.message}")
        }
    }
    throw GradleException(
        "Failed to download runtime file $localPath from all mirrors:\n${errors.joinToString("\n")}"
    )
}

fun copyVerifiedRuntimeFile(source: File, target: File, expectedChecksum: String? = null) {
    check(source.isFile && source.length() > 0) { "Missing bundled runtime file: ${source.absolutePath}" }
    val checksum = sha256(source)
    if (expectedChecksum != null && checksum != expectedChecksum) {
        throw GradleException(
            "Wrong checksum for ${source.absolutePath}:\nExpected: $expectedChecksum\nActual:   $checksum"
        )
    }
    target.parentFile?.mkdirs()
    source.copyTo(target, overwrite = true)
}

fun extractDebMember(debFile: File, memberName: String, target: File) {
    target.parentFile?.mkdirs()
    RandomAccessFile(debFile, "r").use { input ->
        val globalHeader = ByteArray(8)
        input.readFully(globalHeader)
        check(String(globalHeader) == "!<arch>\n") { "Invalid deb archive: ${debFile.absolutePath}" }

        while (input.filePointer < input.length()) {
            val header = ByteArray(60)
            input.readFully(header)
            val name = String(header, 0, 16).trim().removeSuffix("/")
            val size = String(header, 48, 10).trim().toLong()
            if (name == memberName) {
                target.outputStream().use { output ->
                    val buffer = ByteArray(8192)
                    var remaining = size
                    while (remaining > 0) {
                        val readBytes = input.read(buffer, 0, minOf(buffer.size.toLong(), remaining).toInt())
                        check(readBytes >= 0) { "Unexpected EOF while reading $memberName from ${debFile.name}" }
                        output.write(buffer, 0, readBytes)
                        remaining -= readBytes
                    }
                }
                return
            }
            input.seek(input.filePointer + size + (size % 2))
        }
    }
    error("Missing $memberName in ${debFile.absolutePath}")
}

fun unpackDebData(debFile: File, targetDir: File) {
    val dataArchive = File(targetDir.parentFile, "${debFile.name}.data.tar.xz")
    extractDebMember(debFile, "data.tar.xz", dataArchive)
    targetDir.deleteRecursively()
    targetDir.mkdirs()
    // Windows cannot create the package's documentation/library symlinks
    // without elevated privileges. Only these regular files enter the APK.
    val windowsMembers = if (System.getProperty("os.name").startsWith("Windows")) {
        val prefix = "./data/data/com.termux/files/usr/"
        when (debFile.name) {
            "proot.deb" -> listOf("bin/proot", "libexec/proot/loader", "libexec/proot/loader32")
            "libtalloc.deb" -> listOf(libtallocMember)
            else -> error("Unexpected embedded runtime package: ${debFile.name}")
        }.map { prefix + it }
    } else emptyList()
    providers.exec {
        commandLine(listOf("tar", "-xJf", dataArchive.absolutePath, "-C", targetDir.absolutePath) + windowsMembers)
    }.result.get().assertNormalExitValue()
}

fun copyRuntimeFile(source: File, target: File, executable: Boolean) {
    check(source.isFile && source.length() > 0) { "Missing runtime file: ${source.absolutePath}" }
    target.parentFile?.mkdirs()
    source.copyTo(target, overwrite = true)
    target.setReadable(true, false)
    target.setWritable(true, true)
    if (executable) {
        target.setExecutable(true, false)
    }
}

val prepareEmbeddedTerminalRuntime = tasks.register("prepareEmbeddedTerminalRuntime") {
    val outputDir = layout.buildDirectory.dir("generated/assets/embeddedTerminalRuntime/embedded-terminal-runtime")
    val jniOutputDir = layout.buildDirectory.dir("generated/jniLibs/embeddedTerminalRuntime")
    inputs.file(prootDebFile).withPropertyName("prootDebFile")
    inputs.property("prootDebChecksum", prootDebChecksum)
    inputs.file(libtallocDebFile).withPropertyName("libtallocDebFile")
    inputs.property("libtallocDebChecksum", libtallocDebChecksum)
    inputs.property("alpineMiniRootfsUrls", alpineMiniRootfsUrls)
    inputs.property("alpineMiniRootfsChecksum", alpineMiniRootfsChecksum)
    outputs.dir(outputDir)
    outputs.dir(jniOutputDir)
    doLast {
        val root = outputDir.get().asFile
        val jniRoot = jniOutputDir.get().asFile
        val workDir = temporaryDir.apply {
            deleteRecursively()
            mkdirs()
        }

        val prootDeb = workDir.resolve("proot.deb")
        copyVerifiedRuntimeFile(
            source = prootDebFile.asFile,
            target = prootDeb,
            expectedChecksum = prootDebChecksum
        )
        val prootPackageRoot = workDir.resolve("proot")
        unpackDebData(prootDeb, prootPackageRoot)
        val prootPrefix = prootPackageRoot.resolve("data/data/com.termux/files/usr")

        val libtallocDeb = workDir.resolve("libtalloc.deb")
        copyVerifiedRuntimeFile(
            source = libtallocDebFile.asFile,
            target = libtallocDeb,
            expectedChecksum = libtallocDebChecksum
        )
        val libtallocPackageRoot = workDir.resolve("libtalloc")
        unpackDebData(libtallocDeb, libtallocPackageRoot)

        val alpineTarGz = workDir.resolve("alpine.tar.gz")
        downloadRuntimeFile(
            localPath = alpineTarGz.absolutePath,
            remoteUrls = alpineMiniRootfsUrls,
            expectedChecksum = alpineMiniRootfsChecksum
        )

        root.deleteRecursively()
        jniRoot.deleteRecursively()
        root.mkdirs()
        jniRoot.mkdirs()
        copyRuntimeFile(
            source = prootPrefix.resolve("bin/proot"),
            target = root.resolve("proot"),
            executable = true
        )
        copyRuntimeFile(
            source = prootPrefix.resolve("libexec/proot/loader"),
            target = jniRoot.resolve("arm64-v8a/libproot-loader.so"),
            executable = true
        )
        copyRuntimeFile(
            source = prootPrefix.resolve("libexec/proot/loader32"),
            target = jniRoot.resolve("arm64-v8a/libproot-loader32.so"),
            executable = true
        )
        copyRuntimeFile(
            source = libtallocPackageRoot.resolve("data/data/com.termux/files/usr/$libtallocMember"),
            target = root.resolve("libtalloc.so.2"),
            executable = false
        )
        copyRuntimeFile(
            source = alpineTarGz,
            target = root.resolve("alpine.tar.gz"),
            executable = false
        )
    }
}

tasks.named("preBuild") {
    dependsOn(prepareEmbeddedTerminalRuntime)
}

dependencies {
    implementation(project(":core:resources"))
    implementation(project(":core:components"))
    implementation(project(":core:terminal-view"))
    api(project(":core:terminal-emulator"))

    implementation(libs.core.ktx)
    implementation(libs.lifecycle.runtime.ktx)
    implementation(libs.activity.compose)
    implementation(platform(libs.compose.bom))
    implementation(libs.ui)
    implementation(libs.ui.graphics)
    implementation(libs.material3)
    implementation(libs.navigation.compose)
    implementation(libs.kotlinx.serialization.json)
    implementation(libs.okhttp)

    testImplementation(libs.junit)
    testImplementation(libs.androidx.ui.test.junit4)
    testImplementation("org.mockito:mockito-core:5.20.0")
    testImplementation("org.robolectric:robolectric:4.17")
    testImplementation("org.json:json:20250517")
    testImplementation("com.squareup.okhttp3:mockwebserver:${libs.versions.okhttp.get()}")
}
