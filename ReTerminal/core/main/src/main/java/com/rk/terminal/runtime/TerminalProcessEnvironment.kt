package com.rk.terminal.runtime

import android.content.Context
import com.rk.libcommons.OmnibotTerminalEnvironment
import com.rk.libcommons.localBinDir
import com.rk.libcommons.localLibDir
import com.rk.libcommons.terminalTempDir
import java.io.File

/** Shared by PTYs and direct processes. A null distribution selects the Android shell. */
object TerminalProcessEnvironment {
    fun build(
        context: Context,
        sessionId: String,
        distribution: TerminalDistribution.Spec?,
        defaults: Map<String, String> = emptyMap(),
        overrides: Map<String, String> = emptyMap(),
    ): Map<String, String> {
        val app = context.applicationInfo
        val bin = localBinDir()
        val temp = terminalTempDir(context)
        val workspace = File(app.dataDir, "workspace").apply { mkdirs() }
        val env = linkedMapOf(
            "PATH" to "${System.getenv("PATH").orEmpty()}:/sbin:$bin",
            // A distribution maps /root onto its own home directory. The Android shell has no
            // such directory and starts in shared storage instead.
            "HOME" to if (distribution != null) "/root" else "/sdcard",
            "COLORTERM" to "truecolor",
            "TERM" to "xterm-256color",
            "LANG" to "C.UTF-8",
            "BIN" to bin.absolutePath,
            "PREFIX" to (context.filesDir.parentFile ?: context.filesDir).absolutePath,
            "LD_LIBRARY_PATH" to localLibDir().absolutePath,
            "LINKER" to if (File("/system/bin/linker64").exists()) "/system/bin/linker64" else "/system/bin/linker",
            "PKG" to context.packageName,
            "PKG_PATH" to app.sourceDir.orEmpty(),
            "TMPDIR" to temp.absolutePath,
            "OMNIBOT_HOST_WORKSPACE" to workspace.absolutePath,
        )
        val nativeDir = app.nativeLibraryDir?.takeIf { it.isNotBlank() }
        if (nativeDir != null) env["NATIVE_LIB_DIR"] = nativeDir
        if (distribution != null) {
            env["OMNIBOT_TERMINAL_DISTRIBUTION"] = distribution.id
            env["OMNIBOT_ALPINE_APK_REPOSITORY_BASE"] = AlpineRepositoryManager.selectedBaseUrl()
            env["OMNIBOT_UBUNTU_APT_REPOSITORY_BASE"] = UbuntuRepositoryManager.selectedBaseUrl()
            env["PROOT_TMP_DIR"] = temp.resolve(sessionId).apply { mkdirs() }.absolutePath
            if (nativeDir != null) {
                val loader32 = File(nativeDir, "libproot-loader32.so")
                val loader = File(nativeDir, "libproot-loader.so")
                if (loader32.isFile) {
                    env["PROOT_LOADER32"] = loader32.path
                    env["PROOT_LOADER_32"] = loader32.path
                }
                if (loader.isFile) env["PROOT_LOADER"] = loader.path
            }
        }
        env.putAll(defaults)
        env.putAll(OmnibotTerminalEnvironment.buildTerminalEnvironment(context))
        for ((key, value) in overrides) {
            if (key.isNotBlank()) env[key.trim()] = value
        }
        if (distribution != null) {
            ProotSeccompCompatibility.applyEnvironment(
                env, ProotSeccompCompatibility.isSeccompCompatEnabled(context, distribution)
            )
        }
        return env
    }
}
