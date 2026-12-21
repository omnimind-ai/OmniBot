package com.rk.terminal.ui.activities.terminal

import android.Manifest
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.ServiceConnection
import android.content.pm.PackageManager
import android.os.Build
import android.os.Bundle
import android.os.IBinder
import android.view.View
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.Surface
import androidx.compose.runtime.*
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.core.view.ViewCompat
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.lifecycle.lifecycleScope
import androidx.navigation.NavDestination.Companion.hasRoute
import androidx.navigation.compose.currentBackStackEntryAsState
import androidx.navigation.compose.rememberNavController
import com.rk.components.compose.glass.LocalOmniGlass
import com.rk.components.compose.glass.OmniGlassSettings
import com.rk.settings.Settings
import com.rk.terminal.TerminalGlass
import com.rk.terminal.TerminalHost
import com.rk.terminal.runtime.OMNIBOT_SETUP_SESSION_ID
import com.rk.terminal.runtime.TerminalCommand
import com.rk.terminal.service.SessionService
import com.rk.terminal.ui.navHosts.MainActivityNavHost
import com.rk.terminal.ui.routes.MainActivityRoutes
import com.rk.terminal.ui.screens.terminal.TerminalAppearance
import com.rk.terminal.ui.screens.terminal.TerminalModifiers
import com.rk.terminal.ui.screens.terminal.releaseTerminalView
import com.rk.terminal.ui.theme.KarbonTheme
import com.termux.view.TerminalView
import kotlinx.coroutines.launch

class MainActivity : ComponentActivity() {
    companion object {
        private const val KEYBOARD_OPEN = "terminal_keyboard_open"
        private const val MODE = "terminal_mode"
        private const val SETUP = "terminal_setup"
        private const val SETUP_HANDLE = "terminal_setup_handle"
        private const val OPENED = "terminal_opened"

        fun launchIntent(context: Context, workingMode: Int, setup: Boolean): Intent =
            Intent(context, MainActivity::class.java)
                .putExtra(MODE, workingMode)
                .putExtra(SETUP, setup)
    }

    internal var sessionBinder by mutableStateOf<SessionService.SessionBinder?>(null)
        private set
    private var binding = false
    private var opened = false
    private var setupHandle: String? = null
    // A stop/start can return the same binder before Compose has disposed the old view.
    internal var terminalView by mutableStateOf<TerminalView?>(null)
    internal val appearance by lazy { TerminalAppearance() }
    internal val modifiers = TerminalModifiers()
    internal var pendingOpen by mutableStateOf<TerminalCommand?>(null)
        private set
    private var glass by mutableStateOf(OmniGlassSettings())
    private var darkOverride by mutableStateOf<Boolean?>(null)

    private val serviceConnection = object : ServiceConnection {
        override fun onServiceConnected(name: ComponentName, service: IBinder) {
            if (!binding || isFinishing) return
            val binder = service as SessionService.SessionBinder
            if (pendingOpen == null && binder.sessionState.value.sessions.isEmpty()) {
                if (opened) {
                    finish()
                    return
                }
                pendingOpen = TerminalCommand(Settings.working_Mode)
            }
            if (pendingOpen == null) opened = true
            sessionBinder = binder
        }

        override fun onServiceDisconnected(name: ComponentName) {
            sessionBinder = null
        }
    }

    private val notificationPermission =
        registerForActivityResult(ActivityResultContracts.RequestPermission()) { }

    override fun attachBaseContext(newBase: Context) {
        val host = newBase.applicationContext as? TerminalHost
        super.attachBaseContext(host?.terminalContext(newBase) ?: newBase)
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        wasKeyboardOpen = savedInstanceState?.getBoolean(KEYBOARD_OPEN) == true
        setupHandle = savedInstanceState?.getString(SETUP_HANDLE)
        // A restored screen reconnects to the running PTY. Never replay package installation.
        if (savedInstanceState?.getBoolean(OPENED) != true && intent.hasExtra(MODE)) {
            pendingOpen = TerminalCommand(
                intent.getIntExtra(MODE, Settings.working_Mode),
                setup = intent.getBooleanExtra(SETUP, false),
            )
        }
        enableEdgeToEdge()
        ViewCompat.setOnApplyWindowInsetsListener(findViewById(android.R.id.content)) { _, insets ->
            keyboardVisible = insets.isVisible(WindowInsetsCompat.Type.ime())
            insets
        }
        if (savedInstanceState == null && Build.VERSION.SDK_INT >= 33 &&
            checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED
        ) {
            notificationPermission.launch(Manifest.permission.POST_NOTIFICATIONS)
        }
        refreshAppearancePreferences()
        lifecycleScope.launch { appearance.load(this@MainActivity) }

        setContent {
            KarbonTheme(darkTheme = darkOverride ?: isSystemInDarkTheme()) {
                Surface {
                    val navController = rememberNavController()
                    CompositionLocalProvider(LocalOmniGlass provides glass) {
                        MainActivityNavHost(navController = navController, mainActivity = this@MainActivity)
                    }
                    val entry by navController.currentBackStackEntryAsState()
                    val destination = entry?.destination
                    val focus = LocalFocusManager.current
                    val keyboard = LocalSoftwareKeyboardController.current
                    LaunchedEffect(destination) {
                        if (destination != null && !destination.hasRoute<MainActivityRoutes.MainScreen>()) {
                            wasKeyboardOpen = false
                            focus.clearFocus(force = true)
                            terminalView?.clearFocus()
                            keyboard?.hide()
                        }
                    }
                }
            }
        }
    }

    internal fun requestSession(mode: Int) {
        if (pendingOpen == null) pendingOpen = TerminalCommand(mode, newSession = true)
    }

    internal fun completeRequest(request: TerminalCommand, binder: SessionService.SessionBinder) {
        if (pendingOpen !== request || sessionBinder !== binder || isFinishing) return
        val id = if (request.newSession) nextSessionId(binder.sessionState.value.sessions.keys) else request.id
        val session = binder.createSession(id, this, request.workingMode, request.takeUnless { it.newSession })
        if (request.setup) setupHandle = session.mHandle
        opened = true
        pendingOpen = null
    }

    internal fun cancelRequest() {
        if (opened) pendingOpen = null else finish()
    }

    private fun refreshAppearancePreferences() {
        val host = application as? TerminalHost ?: return
        darkOverride = host.terminalDarkTheme()
        val mode = host.terminalGlass()
        glass = OmniGlassSettings(enabled = mode != TerminalGlass.OFF, ultra = mode == TerminalGlass.ULTRA)
    }

    override fun onStart() {
        super.onStart()
        refreshAppearancePreferences()
        binding = bindService(Intent(this, SessionService::class.java), serviceConnection, BIND_AUTO_CREATE)
        if (!binding) finish()
    }

    override fun onStop() {
        terminalView?.let { releaseTerminalView(this, it) }
        val binder = sessionBinder
        if (isFinishing && !isChangingConfigurations && setupHandle != null &&
            binder?.getSession(OMNIBOT_SETUP_SESSION_ID)?.mHandle == setupHandle
        ) {
            binder?.terminateSession(OMNIBOT_SETUP_SESSION_ID)
        }
        if (binding) {
            binding = false
            unbindService(serviceConnection)
        }
        sessionBinder = null
        super.onStop()
    }

    internal var wasKeyboardOpen = false

    private var keyboardVisible = false

    private fun hasFocusedTerminal() = terminalView?.let {
        it.rootView === window.decorView && it.hasFocus()
    } == true

    override fun onPause() {
        wasKeyboardOpen = keyboardVisible && hasFocusedTerminal()
        super.onPause()
    }

    override fun onSaveInstanceState(outState: Bundle) {
        outState.putBoolean(KEYBOARD_OPEN, wasKeyboardOpen || (keyboardVisible && hasFocusedTerminal()))
        outState.putBoolean(OPENED, opened)
        outState.putString(SETUP_HANDLE, setupHandle)
        super.onSaveInstanceState(outState)
    }

    override fun onResume() {
        super.onResume()
        terminalView?.let(::restoreTerminalKeyboard)
    }

    internal fun restoreTerminalKeyboard(view: View) {
        if (!wasKeyboardOpen || view !== terminalView ||
            view.rootView !== window.decorView || !view.hasFocus()
        ) return
        wasKeyboardOpen = false
        if (!keyboardVisible) WindowCompat.getInsetsController(window, view).show(WindowInsetsCompat.Type.ime())
    }
}

internal fun nextSessionId(existing: Set<String>): String {
    var index = 1
    while ("main$index" in existing) index++
    return "main$index"
}
