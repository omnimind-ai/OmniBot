package com.rk.terminal.runtime

import com.rk.libcommons.ShellArgv
import java.io.File

const val OMNIBOT_SETUP_SESSION_ID = "setup"
const val SETUP_SCRIPT_NAME = "omni-setup.sh"

fun isOmnibotSetupSessionId(sessionId: String?) = sessionId == OMNIBOT_SETUP_SESSION_ID

/** The host can request a regular terminal or the built-in setup script. */
class TerminalCommand(val workingMode: Int, val setup: Boolean = false, val newSession: Boolean = false) {
    val id = when {
        setup -> OMNIBOT_SETUP_SESSION_ID
        TerminalDistribution.isLinuxWorkingMode(workingMode) ->
            "main-${TerminalDistribution.fromWorkingMode(workingMode).id}"
        else -> "main-android"
    }

    fun argv(initHost: File): Array<String> = when {
        setup -> ShellArgv.buildShellScriptArgv(
            initHost.absolutePath, "/bin/sh", initHost.resolveSibling(SETUP_SCRIPT_NAME).absolutePath
        )
        TerminalDistribution.isLinuxWorkingMode(workingMode) -> ShellArgv.buildShellScriptArgv(initHost.absolutePath)
        else -> ShellArgv.buildInteractiveShellArgv()
    }
}
