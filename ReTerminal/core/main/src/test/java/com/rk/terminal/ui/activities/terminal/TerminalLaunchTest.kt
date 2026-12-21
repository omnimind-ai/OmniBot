package com.rk.terminal.ui.activities.terminal

import com.rk.settings.WorkingMode
import com.rk.terminal.runtime.TerminalCommand
import com.rk.terminal.ui.screens.terminal.wallpaperSampleSize
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Test
import java.io.File

class TerminalLaunchTest {
    @Test
    fun eachShellHasAStableMainIdAndOnlySetupRunsTheInstallScript() {
        val initHost = File("/data/app files/local/bin/init-host")
        val android = TerminalCommand(WorkingMode.ANDROID)
        val alpine = TerminalCommand(WorkingMode.ALPINE)
        val ubuntu = TerminalCommand(WorkingMode.UBUNTU)
        val setup = TerminalCommand(WorkingMode.UBUNTU, setup = true)
        assertEquals("main-android", android.id)
        assertEquals("main-alpine", alpine.id)
        assertEquals("main-ubuntu", ubuntu.id)
        assertEquals("setup", setup.id)
        assertArrayEquals(arrayOf("sh"), android.argv(initHost))
        assertArrayEquals(arrayOf("sh", initHost.path), alpine.argv(initHost))
        assertArrayEquals(arrayOf("sh", initHost.path), ubuntu.argv(initHost))
        assertArrayEquals(
            arrayOf("sh", initHost.path, "/bin/sh", "/data/app files/local/bin/omni-setup.sh"),
            setup.argv(initHost),
        )
    }

    @Test
    fun newSessionReusesTheFirstFreeNumberWithoutReplacingAnotherSession() {
        assertEquals("main1", nextSessionId(emptySet()))
        assertEquals("main2", nextSessionId(setOf("main-alpine", "setup", "main1", "main3", "session_2")))
    }

    @Test
    fun wallpaperSamplingLimitsBothAreaAndLongEdge() {
        assertEquals(1, wallpaperSampleSize(1080, 2400))
        assertEquals(2, wallpaperSampleSize(4000, 3000))
        assertEquals(4, wallpaperSampleSize(6000, 4000))
        assertEquals(4, wallpaperSampleSize(100, 12000))
    }
}
