package com.rk.terminal.ui.screens.terminal

import android.view.KeyEvent
import com.rk.settings.Settings
import com.rk.settings.ShortcutAction
import com.rk.settings.ShortcutBinding
import com.rk.terminal.ui.activities.terminal.MainActivity
import com.termux.terminal.TerminalSession

internal class KeyShortcutHandler(
    private val activity: MainActivity,
    private val confirmClose: (TerminalSession) -> Unit,
) {
    // Returning from shortcut settings creates a new terminal view and reads the new bindings.
    private val bindings by lazy(LazyThreadSafetyMode.NONE) {
        if (Settings.shortcuts_enabled) ShortcutAction.entries.associateWith(Settings::getShortcutBinding)
        else emptyMap()
    }

    fun handle(keyCode: Int, event: KeyEvent, session: TerminalSession): Boolean {
        if (ShortcutBinding.isModifierKey(keyCode)) return false
        val action = bindings.entries.firstOrNull { it.value.matches(event) }?.key ?: return false
        if (event.repeatCount > 0) return true
        val binder = activity.sessionBinder ?: return true
        val state = binder.sessionState.value
        val id = state.selectedId ?: return true
        if (state.sessions[id]?.terminal !== session) return true
        when (action) {
            ShortcutAction.PASTE -> activity.readTerminalClipboard()?.takeIf { it.isNotBlank() }?.let {
                activity.terminalView?.mEmulator?.paste(it)
            }
            ShortcutAction.NEW_SESSION -> activity.requestSession(Settings.working_Mode)
            ShortcutAction.CLOSE_SESSION -> confirmClose(session)
            ShortcutAction.SWITCH_SESSION_PREV, ShortcutAction.SWITCH_SESSION_NEXT -> {
                val keys = state.sessions.keys.toList()
                if (keys.size > 1) {
                    val delta = if (action == ShortcutAction.SWITCH_SESSION_NEXT) 1 else -1
                    val index = keys.indexOf(id)
                    binder.selectSession(keys[(index + delta + keys.size) % keys.size])
                }
            }
        }
        return true
    }
}
