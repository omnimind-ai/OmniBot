package com.rk.libcommons

import android.content.Context
import com.rk.terminal.runtime.TerminalDistribution
import java.io.File

private fun File.directory(name: String): File = File(this, name).also {
    if (!it.exists()) it.mkdirs()
}

fun terminalTempDir(context: Context): File = File(context.applicationInfo.dataDir).directory("tmp")

fun localDir(): File = File(checkNotNull(application).applicationInfo.dataDir).directory("local")

fun terminalRootfsDir(workingMode: Int): File {
    val distribution = TerminalDistribution.fromWorkingMode(workingMode)
    return localDir().directory(distribution.rootfsDirectoryName)
}

fun terminalHomeDir(workingMode: Int): File = terminalRootfsDir(workingMode).directory("root")

fun selectedTerminalHomeDir(): File = terminalHomeDir(TerminalDistribution.selected().workingMode)

fun localBinDir(): File = localDir().directory("bin")

fun localLibDir(): File = localDir().directory("lib")

fun File.child(fileName: String): File = File(this, fileName)
