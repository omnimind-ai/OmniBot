package com.rk.terminal.ui.screens.terminal

import android.content.res.Configuration
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.navigation.NavHostController
import com.rk.components.compose.appbars.TopBar
import com.rk.components.compose.icons.OmniCircleButton
import com.rk.components.compose.preferences.base.LocalOmniPaletteExtras
import com.rk.components.compose.preferences.base.PreferenceGroup
import com.rk.libcommons.dpToPx
import com.rk.terminal.runtime.isOmnibotSetupSessionId
import com.rk.resources.drawables
import com.rk.resources.strings
import com.rk.settings.Settings
import com.rk.terminal.service.HeadlessTerminalSessionClient
import com.rk.settings.WorkingMode
import com.rk.terminal.runtime.TerminalDistribution
import com.rk.terminal.service.SessionService
import com.rk.terminal.ui.activities.terminal.MainActivity
import com.rk.terminal.ui.components.OmniModalSheet
import com.rk.terminal.ui.routes.MainActivityRoutes
import com.rk.terminal.ui.components.SettingsLink
import com.termux.terminal.TerminalSession
import com.termux.view.TerminalView
import kotlinx.coroutines.launch

@Composable
internal fun TerminalScreen(
    activity: MainActivity,
    navController: NavHostController,
    binder: SessionService.SessionBinder,
    state: SessionService.SessionState,
) {
    val currentId = state.selectedId ?: return
    val current = state.sessions[currentId] ?: return
    val session = current.terminal
    val scope = rememberCoroutineScope()
    val keyboard = LocalSoftwareKeyboardController.current
    val drawer = rememberDrawerState(DrawerValue.Closed)
    val config = LocalConfiguration.current
    val toolbar = Settings.toolbar &&
        (config.orientation != Configuration.ORIENTATION_LANDSCAPE || Settings.toolbar_in_horizontal)
    val palette = LocalOmniPaletteExtras.current
    var showNew by remember { mutableStateOf(false) }
    var closing by remember { mutableStateOf<TerminalSession?>(null) }
    val title = stringResource(strings.terminal_title)
    val newLabel = stringResource(strings.shortcut_new_session)
    val sessionLabel = stringResource(strings.session)
    val openDrawer: () -> Unit = {
        keyboard?.hide()
        scope.launch { drawer.open() }
    }
    val add: () -> Unit = {
        keyboard?.hide()
        showNew = true
    }

    BackHandler(enabled = drawer.isOpen) { scope.launch { drawer.close() } }
    ModalNavigationDrawer(
        drawerState = drawer,
        gesturesEnabled = drawer.isOpen,
        scrimColor = palette.overlayScrim,
        drawerContent = {
            ModalDrawerSheet(
                modifier = Modifier.width((config.screenWidthDp * 0.8f).dp.coerceAtMost(400.dp)),
                drawerContainerColor = MaterialTheme.colorScheme.background,
                drawerTonalElevation = 0.dp,
            ) {
                if (drawer.isClosed && drawer.targetValue == DrawerValue.Closed) return@ModalDrawerSheet
                Row(
                    modifier = Modifier.fillMaxWidth().padding(horizontal = 18.dp, vertical = 12.dp),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(sessionLabel, Modifier.weight(1f), style = MaterialTheme.typography.titleLarge)
                    OmniCircleButton(drawables.ic_lucide_settings, stringResource(strings.settings), {
                        scope.launch {
                            drawer.close()
                            navController.navigate(MainActivityRoutes.Settings) { launchSingleTop = true }
                        }
                    })
                    OmniCircleButton(drawables.ic_lucide_plus, newLabel, add)
                }
                val sessions = state.sessions
                LazyColumn(contentPadding = PaddingValues(horizontal = 12.dp, vertical = 4.dp)) {
                    items(sessions.keys.toList(), key = { it }) { id ->
                        val selected = currentId == id
                        val item = sessions[id] ?: return@items
                        Row(
                            modifier = Modifier.fillMaxWidth()
                                .background(
                                    if (selected) MaterialTheme.colorScheme.surfaceVariant else Color.Transparent,
                                    RoundedCornerShape(16.dp),
                                )
                                .selectable(selected = selected, onClick = {
                                    binder.selectSession(id)
                                    scope.launch { drawer.close() }
                                })
                                .padding(start = 14.dp, end = 6.dp, top = 8.dp, bottom = 8.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Column(Modifier.weight(1f)) {
                                Text(
                                    sessionName(id, item.terminal), maxLines = 1,
                                    overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.bodyLarge,
                                    fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal,
                                )
                                Text(
                                    modeName(item.workingMode), style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                            }
                            IconButton(onClick = { closing = item.terminal }) {
                                Icon(
                                    androidx.compose.ui.res.painterResource(drawables.ic_lucide_trash_2),
                                    stringResource(strings.terminal_end_session),
                                    tint = palette.textTertiary, modifier = Modifier.size(18.dp)
                                )
                            }
                        }
                    }
                }
            }
        },
    ) {
        Column(
            Modifier.fillMaxSize().windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Horizontal))
                .imePadding().navigationBarsPadding()
        ) {
            if (toolbar) {
                TopBar(title, subtitle = "${modeName(current.workingMode)} · ${sessionName(currentId, session)}") {
                    OmniCircleButton(drawables.ic_lucide_menu, sessionLabel, openDrawer)
                    Spacer(Modifier.width(8.dp))
                    OmniCircleButton(drawables.ic_lucide_plus, newLabel, add)
                }
            } else {
                Spacer(Modifier.statusBarsPadding())
            }
            Box(Modifier.weight(1f).fillMaxWidth()) {
                val appearance = activity.appearance
                appearance.bitmap?.let {
                    Image(it, null, Modifier.fillMaxSize(), contentScale = ContentScale.Crop, alpha = appearance.wallAlpha)
                }
                TerminalSurface(activity, session) {
                    keyboard?.hide()
                    closing = it
                }
                if (!toolbar) {
                    OmniCircleButton(
                        drawables.ic_lucide_menu, sessionLabel, openDrawer,
                        Modifier.align(Alignment.TopEnd).padding(6.dp),
                    )
                }
            }
            if (Settings.virtualKeys) TerminalKeyboard(activity, currentId)
        }
    }

    if (showNew) {
        OmniModalSheet(onDismissRequest = { showNew = false }, title = newLabel) {
            PreferenceGroup(Modifier.padding(start = 18.dp, end = 18.dp, bottom = 24.dp)) {
                listOf(
                    WorkingMode.ALPINE to strings.alpine_desc,
                    WorkingMode.UBUNTU to strings.ubuntu_desc,
                    WorkingMode.ANDROID to strings.android_desc,
                ).forEach { (mode, description) ->
                    SettingsLink(
                        title = modeName(mode),
                        description = stringResource(description),
                    ) {
                        showNew = false
                        activity.requestSession(mode)
                    }
                }
            }
        }
    }
    closing?.let { target ->
        val id = state.sessions.entries.firstOrNull { it.value.terminal === target }?.key
        if (id == null) {
            LaunchedEffect(target) { closing = null }
            return@let
        }
        val name = sessionName(id, target)
        OmniModalSheet(onDismissRequest = { closing = null }, title = stringResource(strings.terminal_confirm_close, name)) {
            Text(
                stringResource(strings.terminal_close_warning), Modifier.padding(horizontal = 22.dp),
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Row(Modifier.fillMaxWidth().padding(18.dp), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                OutlinedButton(onClick = { closing = null }, modifier = Modifier.weight(1f)) {
                    Text(stringResource(strings.cancel))
                }
                Button(
                    onClick = {
                        closing = null
                        if (binder.getSession(id) === target) binder.terminateSession(id)
                        if (currentId == id) scope.launch { drawer.close() }
                    },
                    modifier = Modifier.weight(1f),
                    colors = ButtonDefaults.buttonColors(containerColor = MaterialTheme.colorScheme.error),
                ) { Text(stringResource(strings.terminal_end_session)) }
            }
        }
    }
}

private fun modeName(mode: Int) = if (mode == WorkingMode.ANDROID) "Android"
    else TerminalDistribution.fromWorkingMode(mode).displayName

@Composable
private fun sessionName(id: String, session: TerminalSession?): String {
    val context = LocalContext.current
    return when {
        isOmnibotSetupSessionId(id) -> context.getString(strings.terminal_setup_session)
        id == "main" || id.startsWith("main-") -> context.getString(strings.terminal_main_session)
        id.startsWith("main") && id.drop(4).toIntOrNull() != null ->
            context.getString(strings.terminal_numbered_session, id.drop(4))
        else -> session?.mSessionName?.takeIf { it.isNotBlank() } ?: id
    }
}

@Composable
private fun TerminalSurface(
    activity: MainActivity,
    session: TerminalSession,
    confirmClose: (TerminalSession) -> Unit,
) {
    val appearance = activity.appearance
    val dark = LocalOmniPaletteExtras.current.isDark
    val face = appearance.font
    AndroidView(
        modifier = Modifier.fillMaxSize().padding(horizontal = 10.dp, vertical = 4.dp),
        factory = { context ->
            TerminalView(context, null).apply {
                setTerminalViewClient(TerminalBackEnd(this, activity, confirmClose))
                setTextSize(dpToPx(Settings.terminal_font_size.toFloat(), context))
                keepScreenOn = true
                isFocusableInTouchMode = true
            }
        },
        onRelease = { releaseTerminalView(activity, it) },
        update = { view ->
            if (activity.sessionBinder == null) return@AndroidView
            view.setTypeface(face)
            if (activity.terminalView !== view || view.mTermSession !== session) {
                releaseTerminalView(activity, view)
                activity.terminalView = view
                session.updateTerminalSessionClient(view.mClient as TerminalBackEnd)
                if (!view.attachSession(session)) view.setTerminalCursorBlinkerState(true, true)
                view.post {
                    if (activity.terminalView === view && view.mTermSession === session && view.isAttachedToWindow) {
                        view.requestFocus()
                        activity.restoreTerminalKeyboard(view)
                        view.onScreenUpdated()
                    }
                }
            }
            appearance.setPalette(view, dark)
        },
    )
}

internal fun releaseTerminalView(activity: MainActivity, view: TerminalView) {
    val client = view.mClient as? TerminalBackEnd ?: return
    view.setTerminalCursorBlinkerState(false, false)
    val session = view.mTermSession
    if (session != null && session.replaceClientIfCurrent(client, HeadlessTerminalSessionClient) &&
        !session.isRunning
    ) {
        activity.sessionBinder?.onDetachedSessionFinished(session)
    }
    if (activity.terminalView === view) {
        activity.modifiers.reset()
        activity.terminalView = null
    }
}
