package com.rk.terminal.ui.navHosts

import android.content.res.Configuration
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalConfiguration
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import androidx.navigation.NavHostController
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.currentBackStackEntryAsState
import androidx.navigation.NavDestination.Companion.hasRoute
import com.rk.settings.Settings
import com.rk.terminal.ui.activities.terminal.MainActivity
import com.rk.terminal.ui.routes.MainActivityRoutes
import com.rk.terminal.ui.screens.customization.Customization
import com.rk.terminal.ui.screens.downloader.Downloader
import com.rk.terminal.ui.screens.settings.Settings
import com.rk.terminal.ui.screens.terminal.TerminalScreen

@Composable
fun MainActivityNavHost(
    modifier: Modifier = Modifier,
    navController: NavHostController,
    mainActivity: MainActivity,
) {
    val destination = navController.currentBackStackEntryAsState().value?.destination
    val landscape = LocalConfiguration.current.orientation == Configuration.ORIENTATION_LANDSCAPE
    val showStatusBar = destination?.hasRoute<MainActivityRoutes.MainScreen>() != true ||
        mainActivity.pendingOpen != null ||
        (if (landscape) Settings.horizontal_statusBar else Settings.statusBar)
    LaunchedEffect(showStatusBar) {
        val window = mainActivity.window
        WindowCompat.getInsetsController(window, window.decorView).apply {
            if (showStatusBar) {
                systemBarsBehavior = WindowInsetsControllerCompat.BEHAVIOR_DEFAULT
                show(WindowInsetsCompat.Type.statusBars())
            } else {
                systemBarsBehavior = WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
                hide(WindowInsetsCompat.Type.statusBars())
            }
        }
    }

    val binder = mainActivity.sessionBinder
    val request = mainActivity.pendingOpen
    val state = binder?.sessionState?.collectAsState()?.value
    if (binder != null && state != null && request == null && state.sessions.isEmpty()) {
        LaunchedEffect(binder) {
            if (binder.sessionState.value.sessions.isEmpty() && mainActivity.pendingOpen == null) mainActivity.finish()
        }
    }
    NavHost(
        navController = navController,
        startDestination = MainActivityRoutes.MainScreen,
        modifier = modifier.background(MaterialTheme.colorScheme.background),
    ) {
        composable<MainActivityRoutes.MainScreen> {
            Box(Modifier.fillMaxSize()) {
                if (binder != null && request != null) {
                    BackHandler(enabled = request.newSession) { mainActivity.cancelRequest() }
                    Downloader(
                        request = request,
                        onReady = { mainActivity.completeRequest(request, binder) },
                        onCancel = mainActivity::cancelRequest,
                    )
                } else if (binder != null && state != null) {
                    TerminalScreen(mainActivity, navController, binder, state)
                }
            }
        }
        composable<MainActivityRoutes.Settings> { Settings(navController = navController) }
        composable<MainActivityRoutes.Customization> { Customization(appearance = mainActivity.appearance) }
    }
}
