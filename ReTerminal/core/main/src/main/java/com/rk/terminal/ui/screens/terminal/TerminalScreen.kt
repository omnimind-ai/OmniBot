package com.rk.terminal.ui.screens.terminal

import android.content.res.Configuration
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.zIndex
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.res.vectorResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.navigation.NavHostController
import com.rk.components.compose.appbars.TopBar
import com.rk.components.compose.glass.*
import com.rk.components.compose.icons.OmniCircleButton
import com.rk.components.compose.preferences.base.LocalOmniPaletteExtras
import com.rk.components.compose.preferences.base.PreferenceGroup
import com.rk.libcommons.dpToPx
import com.rk.resources.drawables
import com.rk.resources.strings
import com.rk.settings.Settings
import com.rk.settings.WorkingMode
import com.rk.terminal.runtime.TerminalDistribution
import com.rk.terminal.runtime.isOmnibotSetupSessionId
import com.rk.terminal.service.HeadlessTerminalSessionClient
import com.rk.terminal.service.SessionService
import com.rk.terminal.ui.activities.terminal.MainActivity
import com.rk.terminal.ui.components.OmniActionButton
import com.rk.terminal.ui.components.OmniModalSheet
import com.rk.terminal.ui.components.SettingsLink
import com.rk.terminal.ui.routes.MainActivityRoutes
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
    val interactive = state.interactiveSessions
    val currentId = state.selectedId?.takeIf { it in interactive } ?: interactive.keys.firstOrNull() ?: return
    val current = interactive[currentId] ?: return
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

    val glass = LocalOmniGlass.current.enabled
    val drawerVisible = drawer.isOpen || drawer.targetValue != DrawerValue.Closed
    // The shell display list is only needed behind a visible overlay.
    val shell = rememberGlassBackdrop(active = drawerVisible || showNew || closing != null)
    BackHandler(enabled = drawer.isOpen) { scope.launch { drawer.close() } }
    ModalNavigationDrawer(
        drawerState = drawer,
        gesturesEnabled = drawer.isOpen,
        scrimColor = if (glass) Color.Black.copy(alpha = 0.32f) else palette.overlayScrim,
        drawerContent = {
            val shape = RoundedCornerShape(topEnd = 24.dp, bottomEnd = 24.dp)
            val surface = if (glass && drawerVisible) {
                Modifier.omniGlass(shape, GlassStyle.Alert, source = shell ?: LocalGlassBackdrop.current)
            } else Modifier
            ModalDrawerSheet(
                modifier = Modifier.width((config.screenWidthDp * 0.8f).dp.coerceAtMost(400.dp)).then(surface),
                drawerShape = shape,
                drawerContainerColor = if (glass) Color.Transparent else MaterialTheme.colorScheme.background,
                drawerContentColor = MaterialTheme.colorScheme.onSurface,
                drawerTonalElevation = 0.dp,
            ) {
                if (!drawerVisible) return@ModalDrawerSheet
                CompositionLocalProvider(LocalOmniGlassPanel provides true) {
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
                    LazyColumn(
                        contentPadding = PaddingValues(horizontal = 12.dp, vertical = 4.dp),
                        verticalArrangement = Arrangement.spacedBy(2.dp),
                    ) {
                        items(interactive.keys.toList(), key = { it }) { id ->
                            val item = interactive[id] ?: return@items
                            SessionRow(
                                name = sessionName(id, item.terminal),
                                mode = modeName(item.workingMode),
                                selected = currentId == id,
                                onSelect = {
                                    binder.selectSession(id)
                                    scope.launch { drawer.close() }
                                },
                                onClose = { closing = item.terminal },
                            )
                        }
                    }
                }
            }
        },
    ) {
        Column(
            Modifier.fillMaxSize().glassSource(shell)
                .windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Horizontal))
                .imePadding().navigationBarsPadding()
        ) {
            if (toolbar) {
                TopBar(
                    label = title,
                    modifier = Modifier.zIndex(1f),
                    subtitle = "${modeName(current.workingMode)} · ${sessionName(currentId, session)}",
                    blur = false,
                ) {
                    OmniCircleButton(drawables.ic_lucide_menu, sessionLabel, openDrawer)
                    Spacer(Modifier.width(8.dp))
                    OmniCircleButton(drawables.ic_lucide_plus, newLabel, add)
                }
            } else {
                Spacer(Modifier.statusBarsPadding())
            }
            Box(Modifier.weight(1f).fillMaxWidth()) {
                val appearance = activity.appearance
                if (!glass) appearance.bitmap?.let {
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

    val overlayBackdrop = shell ?: LocalGlassBackdrop.current
    CompositionLocalProvider(
        LocalGlassBackdrop provides overlayBackdrop,
        LocalOverlayBackdrop provides overlayBackdrop,
    ) {
        if (showNew) {
            OmniModalSheet(onDismissRequest = { showNew = false }, title = newLabel) {
                PreferenceGroup(
                    modifier = Modifier.padding(start = 18.dp, end = 18.dp, bottom = 24.dp),
                    dividerStartIndent = 18.dp,
                ) {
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
            val id = interactive.entries.firstOrNull { it.value.terminal === target }?.key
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
                    OmniActionButton(stringResource(strings.cancel), Modifier.weight(1f)) { closing = null }
                    OmniActionButton(
                        stringResource(strings.terminal_end_session), Modifier.weight(1f),
                        primary = true, destructive = true,
                    ) {
                        closing = null
                        if (binder.getSession(id) === target) binder.terminateSession(id)
                        if (currentId == id) scope.launch { drawer.close() }
                    }
                }
            }
        }
    }
}

@Composable
private fun SessionRow(
    name: String,
    mode: String,
    selected: Boolean,
    onSelect: () -> Unit,
    onClose: () -> Unit,
) {
    val glass = LocalOmniGlass.current.enabled
    val colors = MaterialTheme.colorScheme
    val interactions = remember { MutableInteractionSource() }
    val shape = RoundedCornerShape(12.dp)
    val indication = if (glass) OmniRowIndication(colors.primary) else ripple()
    Row(
        modifier = Modifier.fillMaxWidth()
            .clip(shape)
            .background(if (selected) colors.primary.copy(alpha = 0.08f) else Color.Transparent)
            .selectable(
                selected = selected,
                interactionSource = interactions,
                indication = indication,
                onClick = onSelect,
            )
            .padding(start = 14.dp, end = 6.dp, top = 8.dp, bottom = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f)) {
            Text(
                name, maxLines = 1,
                overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.bodyLarge,
                color = if (selected) colors.primary else colors.onSurface,
                fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal,
            )
            Text(
                mode, style = MaterialTheme.typography.bodySmall,
                color = colors.onSurfaceVariant,
            )
        }
        if (selected) {
            Icon(
                imageVector = ImageVector.vectorResource(drawables.ic_lucide_check),
                contentDescription = null,
                tint = colors.primary,
                modifier = Modifier.padding(end = 4.dp).size(18.dp),
            )
        }
        OmniCircleButton(
            drawables.ic_lucide_trash_2, stringResource(strings.terminal_end_session),
            onClick = onClose, diameter = 34.dp,
            tint = colors.onSurfaceVariant,
        )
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
    // Reading attachGeneration forces AndroidView.update to run after any stop/start reconnect,
    // even when Compose paused framing while stopped and the same binder returns immediately.
    val generation = activity.attachGeneration
    val lifecycleOwner = LocalLifecycleOwner.current
    var viewRef by remember { mutableStateOf<TerminalView?>(null) }

    fun attachIfNeeded(view: TerminalView) {
        if (activity.sessionBinder == null) return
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
    }

    DisposableEffect(lifecycleOwner, activity, session) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_START) {
                viewRef?.let(::attachIfNeeded)
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }

    AndroidView(
        modifier = Modifier.fillMaxSize().padding(horizontal = 10.dp, vertical = 4.dp),
        factory = { context ->
            TerminalView(context, null).apply {
                setTerminalViewClient(TerminalBackEnd(this, activity, confirmClose))
                setTextSize(dpToPx(Settings.terminal_font_size.toFloat(), context))
                keepScreenOn = true
                isFocusableInTouchMode = true
                viewRef = this
            }
        },
        onRelease = {
            if (viewRef === it) viewRef = null
            releaseTerminalView(activity, it)
        },
        update = { view ->
            @Suppress("UNUSED_EXPRESSION")
            generation
            viewRef = view
            attachIfNeeded(view)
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
