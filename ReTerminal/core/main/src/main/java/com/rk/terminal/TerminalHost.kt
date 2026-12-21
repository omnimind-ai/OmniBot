package com.rk.terminal

import android.content.Context

enum class TerminalGlass { OFF, STANDARD, ULTRA }

/** Host-owned preferences also apply when the session notification opens the terminal. */
interface TerminalHost {
    fun terminalContext(base: Context): Context
    fun terminalDarkTheme(): Boolean?
    fun terminalGlass(): TerminalGlass = TerminalGlass.ULTRA
}
