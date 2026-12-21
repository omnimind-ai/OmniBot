package com.rk.terminal.runtime

import android.content.Context
import com.rk.libcommons.ShellArgv
import com.rk.libcommons.ShellAssetWriter
import com.rk.libcommons.localDir
import com.rk.libcommons.terminalHomeDir
import com.rk.terminal.BuildConfig
import com.termux.terminal.TerminalEmulator
import com.termux.terminal.TerminalSession
import com.termux.terminal.TerminalSessionClient

internal object TerminalSessionFactory {
    private val androidEnvironment = listOf(
        "ANDROID_ART_ROOT", "ANDROID_DATA", "ANDROID_I18N_ROOT", "ANDROID_ROOT",
        "ANDROID_RUNTIME_ROOT", "ANDROID_TZDATA_ROOT", "BOOTCLASSPATH",
        "DEX2OATBOOTCLASSPATH", "EXTERNAL_STORAGE",
    )

    fun createSession(
        context: Context,
        sessionClient: TerminalSessionClient,
        sessionId: String,
        workingMode: Int,
        extraEnv: Map<String, String> = emptyMap(),
        launchCommand: TerminalCommand? = null,
    ): TerminalSession {
        val distribution = TerminalDistribution.supported.firstOrNull { it.workingMode == workingMode }
        val workingDir = if (launchCommand == null && distribution != null) terminalHomeDir(workingMode).path else "/"
        val defaults = buildMap {
            put("HOME", "/sdcard")
            context.getExternalFilesDir(null)?.let { put("PUBLIC_HOME", it.absolutePath) }
            put("DEBUG", BuildConfig.DEBUG.toString())
            put("RISH_APPLICATION_ID", context.packageName)
            for (name in androidEnvironment) System.getenv(name)?.let { put(name, it) }
        }
        val env = TerminalProcessEnvironment.build(context, sessionId, distribution, defaults, extraEnv)
        val args = if (distribution == null) {
            ShellArgv.buildInteractiveShellArgv()
        } else {
            val initFile = ShellAssetWriter.writeTerminalShellAssets(context)
            val local = localDir()
            local.resolve("stat").apply { if (!exists()) writeText(stat) }
            local.resolve("vmstat").apply { if (!exists()) writeText(vmstat) }
            (launchCommand ?: TerminalCommand(workingMode)).argv(initFile)
        }
        return TerminalSession(
            ShellArgv.SYSTEM_SH, workingDir, args,
            env.map { (key, value) -> "$key=$value" }.toTypedArray(),
            TerminalEmulator.DEFAULT_TERMINAL_TRANSCRIPT_ROWS, sessionClient,
        )
    }
}
