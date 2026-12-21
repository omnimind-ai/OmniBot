package com.rk.terminal.ui.screens.terminal

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.res.Configuration
import android.media.MediaPlayer
import android.util.Log
import android.view.KeyEvent
import android.view.MotionEvent
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.lifecycle.lifecycleScope
import com.rk.libcommons.dpToPx
import com.rk.terminal.runtime.isOmnibotSetupSessionId
import com.rk.settings.InputMode
import com.rk.settings.Settings
import com.rk.terminal.service.HeadlessTerminalSessionClient
import com.rk.terminal.R
import com.rk.terminal.ui.activities.terminal.MainActivity
import com.termux.terminal.TerminalSession
import com.termux.terminal.TerminalSessionClient
import com.termux.view.TerminalView
import com.termux.view.TerminalViewClient
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import java.io.File
import kotlin.coroutines.resume

internal fun Context.readTerminalClipboard(): String? =
    getSystemService(ClipboardManager::class.java)?.primaryClip
        ?.takeIf { it.itemCount > 0 }
        ?.getItemAt(0)?.text?.toString()?.takeIf { it.isNotBlank() }

internal class TerminalBackEnd(
    private val terminal: TerminalView,
    private val activity: MainActivity,
    confirmClose: (TerminalSession) -> Unit,
) : TerminalViewClient, TerminalSessionClient by HeadlessTerminalSessionClient {
    private val shortcuts = KeyShortcutHandler(activity, confirmClose)
    private var bell: Job? = null
    private var fontSizePx = dpToPx(Settings.terminal_font_size.toFloat(), activity)

    override fun onTextChanged(changedSession: TerminalSession) {
        HeadlessTerminalSessionClient.onTextChanged(changedSession)
        if (terminal.mTermSession === changedSession) terminal.onScreenUpdated()
    }

    override fun onSessionFinished(finishedSession: TerminalSession) {
        val id = activity.sessionBinder?.sessionState?.value?.selectedId
        if (isOmnibotSetupSessionId(id)) closeFinishedSession(finishedSession)
    }

    private fun closeFinishedSession(session: TerminalSession) {
        val binder = activity.sessionBinder ?: return
        val id = binder.sessionState.value.selectedId ?: return
        if (binder.getSession(id) === session) binder.terminateSession(id)
    }

    override fun onCopyTextToClipboard(session: TerminalSession, text: String) {
        activity.getSystemService(ClipboardManager::class.java)?.setPrimaryClip(
            ClipData.newPlainText(activity.getString(R.string.terminal_service_title), text)
        )
    }

    override fun onPasteTextFromClipboard(session: TerminalSession?) {
        val text = activity.readTerminalClipboard() ?: return
        terminal.mEmulator?.paste(text)
    }

    override fun onBell(session: TerminalSession) {
        if (!Settings.bell || bell?.isActive == true) return
        // Coalesce bursts of BEL and release the player on completion, error or teardown.
        bell = activity.lifecycleScope.launch {
            try {
                val file = withContext(Dispatchers.IO) {
                    File(activity.cacheDir, "bell.oga").apply {
                        if (length() == 0L) {
                            activity.assets.open(name).use { input ->
                                outputStream().use { output -> input.copyTo(output) }
                            }
                        }
                    }
                }
                val player = MediaPlayer()
                try {
                    suspendCancellableCoroutine<Unit> { finished ->
                        player.setOnPreparedListener { it.start() }
                        player.setOnCompletionListener { if (finished.isActive) finished.resume(Unit) }
                        player.setOnErrorListener { _, _, _ ->
                            if (finished.isActive) finished.resume(Unit)
                            true
                        }
                        player.setDataSource(file.absolutePath)
                        player.prepareAsync()
                    }
                } finally {
                    player.release()
                }
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (error: Exception) {
                Log.w("Terminal", "Unable to play terminal bell", error)
            }
        }
    }

    override fun onScale(scale: Float): Float {
        val base = Settings.terminal_font_size.coerceIn(10, 20).toFloat()
        val size = (base * scale).coerceIn(10f, 20f)
        val nextPx = dpToPx(size, activity)
        if (nextPx != fontSizePx) {
            fontSizePx = nextPx
            terminal.setTextSize(nextPx)
        }
        return size / base
    }

    override fun onSingleTapUp(e: MotionEvent) {
        val hardwareKeyboard = activity.resources.configuration.keyboard != Configuration.KEYBOARD_NOKEYS
        if (hardwareKeyboard && Settings.hide_soft_keyboard_if_hwd) return
        terminal.requestFocus()
        WindowCompat.getInsetsController(activity.window, terminal).show(WindowInsetsCompat.Type.ime())
    }

    override fun shouldBackButtonBeMappedToEscape() = false
    override fun shouldEnforceCharBasedInput() = Settings.input_mode != InputMode.TYPE_NULL
    override fun getInputMode() = Settings.input_mode
    override fun shouldUseCtrlSpaceWorkaround() = true
    override fun isTerminalViewSelected() = terminal === activity.terminalView
    override fun copyModeChanged(copyMode: Boolean) = Unit

    override fun onKeyDown(keyCode: Int, e: KeyEvent, session: TerminalSession): Boolean {
        if (shortcuts.handle(keyCode, e, session)) return true
        if (keyCode == KeyEvent.KEYCODE_ENTER && !session.isRunning) {
            closeFinishedSession(session)
            return true
        }
        return false
    }

    override fun onKeyUp(keyCode: Int, e: KeyEvent) = false
    override fun onLongPress(event: MotionEvent) = false
    override fun readControlKey() = activity.modifiers.consumeCtrl()
    override fun readAltKey() = activity.modifiers.consumeAlt()
    override fun readShiftKey() = false
    override fun readFnKey() = false
    override fun onCodePoint(codePoint: Int, ctrlDown: Boolean, session: TerminalSession) = false

    override fun onEmulatorSet() {
        activity.appearance.applyPalette(terminal)
        terminal.setTerminalCursorBlinkerState(true, true)
    }
}
