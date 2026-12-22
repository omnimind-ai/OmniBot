package com.rk.terminal.ui.screens.terminal

import android.view.HapticFeedbackConstants
import android.view.KeyEvent
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsFocusedAsState
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.*
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.rk.components.compose.glass.GlassStyle
import com.rk.components.compose.glass.LocalOmniGlass
import com.rk.components.compose.glass.omniGlass
import com.rk.components.compose.glass.omniGlassPress
import com.rk.components.compose.icons.OmniCircleButton
import com.rk.components.compose.preferences.base.LocalOmniPaletteExtras
import com.rk.resources.drawables
import com.rk.resources.strings
import com.rk.settings.Settings
import com.rk.terminal.ui.activities.terminal.MainActivity
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

internal enum class ModifierMode { OFF, ONCE, LOCKED }

internal class TerminalModifiers {
    var ctrl by mutableStateOf(ModifierMode.OFF)
        private set
    var alt by mutableStateOf(ModifierMode.OFF)
        private set

    fun toggleCtrl(hold: Boolean) { ctrl = toggle(ctrl, hold) }
    fun toggleAlt(hold: Boolean) { alt = toggle(alt, hold) }

    private fun toggle(mode: ModifierMode, hold: Boolean) = when {
        mode != ModifierMode.OFF -> ModifierMode.OFF
        hold -> ModifierMode.LOCKED
        else -> ModifierMode.ONCE
    }

    fun consumeCtrl() = (ctrl != ModifierMode.OFF).also { if (ctrl == ModifierMode.ONCE) ctrl = ModifierMode.OFF }
    fun consumeAlt() = (alt != ModifierMode.OFF).also { if (alt == ModifierMode.ONCE) alt = ModifierMode.OFF }

    fun reset() {
        ctrl = ModifierMode.OFF
        alt = ModifierMode.OFF
    }
}

private data class Key(
    val label: String,
    val code: Int = 0,
    val repeat: Boolean = false,
    val alternate: String? = null,
)

private val keys = listOf(
    listOf(
        Key("Esc", KeyEvent.KEYCODE_ESCAPE), Key("/", alternate = "\\"), Key("-", alternate = "|"),
        Key("Home", KeyEvent.KEYCODE_MOVE_HOME), Key("↑", KeyEvent.KEYCODE_DPAD_UP, true),
        Key("End", KeyEvent.KEYCODE_MOVE_END), Key("PgUp", KeyEvent.KEYCODE_PAGE_UP),
    ),
    listOf(
        Key("Tab", KeyEvent.KEYCODE_TAB), Key("Ctrl"), Key("Alt"),
        Key("←", KeyEvent.KEYCODE_DPAD_LEFT, true), Key("↓", KeyEvent.KEYCODE_DPAD_DOWN, true),
        Key("→", KeyEvent.KEYCODE_DPAD_RIGHT, true), Key("PgDn", KeyEvent.KEYCODE_PAGE_DOWN),
    ),
)

private fun MainActivity.sendKey(code: Int) {
    val view = terminalView ?: return
    view.dispatchKeyEvent(KeyEvent(KeyEvent.ACTION_DOWN, code))
    view.dispatchKeyEvent(KeyEvent(KeyEvent.ACTION_UP, code))
}

@Composable
internal fun TerminalKeyboard(activity: MainActivity, sessionId: String) {
    val pager = rememberPagerState(pageCount = { 2 })
    LaunchedEffect(pager.settledPage) {
        if (pager.settledPage == 0) activity.terminalView?.requestFocus()
        else activity.modifiers.reset()
    }
    val tray = if (LocalOmniGlass.current.enabled) {
        Modifier.padding(start = 8.dp, end = 8.dp, bottom = 6.dp)
            .omniGlass(RoundedCornerShape(22.dp), GlassStyle.Pill)
            .padding(4.dp)
    } else Modifier.padding(horizontal = 4.dp)
    HorizontalPager(
        state = pager,
        // Both pages share one backdrop. Swiping never moves the glass beneath the keys.
        modifier = Modifier.fillMaxWidth().then(tray).height(88.dp),
    ) { page ->
        if (page == 0) {
            // Keyboard arrows keep their physical direction in right-to-left locales.
            CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Ltr) {
                Column(Modifier.padding(horizontal = 2.dp)) {
                    keys.forEach { row ->
                        Row(Modifier.fillMaxWidth().weight(1f)) {
                            row.forEach { key ->
                                TerminalKey(activity, sessionId, key, Modifier.weight(1f).fillMaxHeight())
                            }
                        }
                    }
                }
            }
        } else {
            CommandEditor(activity, sessionId)
        }
    }
}

@Composable
private fun TerminalKey(activity: MainActivity, sessionId: String, key: Key, modifier: Modifier) {
    val modifiers = activity.modifiers
    val mode = when (key.label) {
        "Ctrl" -> modifiers.ctrl
        "Alt" -> modifiers.alt
        else -> ModifierMode.OFF
    }
    val isModifier = key.code == 0 && key.alternate == null
    var pressed by remember { mutableStateOf(false) }
    var alternate by remember { mutableStateOf(false) }
    fun send(held: Boolean = false, useAlternate: Boolean = false) {
        val view = activity.terminalView ?: return
        when (key.label) {
            "Ctrl" -> modifiers.toggleCtrl(held)
            "Alt" -> modifiers.toggleAlt(held)
            else -> if (key.code != 0) activity.sendKey(key.code)
            else view.currentSession?.write(if (useAlternate) key.alternate ?: key.label else key.label)
        }
        if (!held && Settings.vibrate) view.performHapticFeedback(HapticFeedbackConstants.KEYBOARD_TAP)
    }
    val colors = MaterialTheme.colorScheme
    val active = mode != ModifierMode.OFF
    val glass = LocalOmniGlass.current.enabled
    Box(
        modifier = modifier
            .semantics(mergeDescendants = true) {
                role = Role.Button
                if (isModifier) selected = active
                onClick { send(); true }
                if (isModifier || key.alternate != null) {
                    onLongClick { send(held = true, useAlternate = true); true }
                }
            }
            .pointerInput(sessionId, key) {
                coroutineScope {
                    awaitEachGesture {
                        val down = awaitFirstDown()
                        pressed = true
                        var held = false
                        val repeat = if (key.repeat || isModifier) launch {
                            delay(viewConfiguration.longPressTimeoutMillis)
                            held = true
                            send(held = true)
                            while (key.repeat) {
                                delay(80)
                                send(held = true)
                            }
                        } else null
                        try {
                            while (true) {
                                val change = awaitPointerEvent().changes.firstOrNull { it.id == down.id } ?: break
                                // The horizontal pager consumes movement once its drag wins.
                                if (change.isConsumed) break
                                alternate = key.alternate != null && change.position.y < 0
                                if (!change.pressed) {
                                    if (!held) send(useAlternate = alternate)
                                    change.consume()
                                    break
                                }
                            }
                        } finally {
                            repeat?.cancel()
                            pressed = false
                            alternate = false
                        }
                    }
                }
            }
            .padding(2.dp)
            .omniGlassPress(pressed, enabled = glass)
            .omniGlass(
                shape = RoundedCornerShape(if (glass) 14.dp else 10.dp),
                style = GlassStyle.Key,
                fallback = if (pressed) colors.primaryContainer else colors.surfaceVariant,
            )
            .background(
                when {
                    active -> colors.primary.copy(alpha = if (glass) 0.9f else 1f)
                    pressed && glass -> colors.onSurface.copy(alpha = 0.10f)
                    else -> Color.Transparent
                },
            ),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            text = if (alternate) key.alternate ?: key.label else key.label,
            color = if (active) colors.onPrimary else colors.onSurface,
            fontWeight = FontWeight.Medium,
            fontSize = if (key.repeat) 18.sp else 12.sp,
            maxLines = 1,
        )
        if (mode == ModifierMode.LOCKED) {
            Spacer(Modifier.align(Alignment.BottomCenter).padding(bottom = 4.dp)
                .size(14.dp, 2.dp).background(colors.onPrimary))
        }
    }
}

@Composable
private fun CommandEditor(activity: MainActivity, sessionId: String) {
    var text by rememberSaveable(sessionId) { mutableStateOf("") }
    fun submit() {
        if (text.isEmpty()) activity.sendKey(KeyEvent.KEYCODE_ENTER)
        else {
            val session = activity.terminalView?.currentSession ?: return
            session.write(text)
            text = ""
        }
    }
    val colors = MaterialTheme.colorScheme
    val interactions = remember { MutableInteractionSource() }
    val focused by interactions.collectIsFocusedAsState()
    val extras = LocalOmniPaletteExtras.current
    val borderColor by animateColorAsState(
        targetValue = if (focused) colors.primary.copy(alpha = 0.65f) else extras.rowDivider,
        animationSpec = tween(180),
        label = "Command editor border",
    )
    Row(
        modifier = Modifier.padding(horizontal = 8.dp).fillMaxWidth()
            .omniGlass(CircleShape, GlassStyle.Regular, fallback = colors.surface)
            .border(if (focused) 1.dp else 0.75.dp, borderColor, CircleShape)
            .padding(4.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        BasicTextField(
            value = text,
            onValueChange = { text = it },
            interactionSource = interactions,
            textStyle = MaterialTheme.typography.bodyLarge.copy(
                color = colors.onSurface, fontSize = 16.sp, lineHeight = 20.sp,
            ),
            cursorBrush = SolidColor(colors.primary),
            singleLine = true,
            keyboardOptions = KeyboardOptions(imeAction = ImeAction.Done),
            keyboardActions = KeyboardActions(onDone = { submit() }),
            modifier = Modifier.weight(1f).padding(horizontal = 12.dp, vertical = 10.dp),
            decorationBox = { inner ->
                Box {
                    if (text.isEmpty()) {
                        Text(
                            stringResource(strings.terminal_input),
                            color = extras.textTertiary,
                            fontSize = 16.sp,
                            lineHeight = 20.sp,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                    inner()
                }
            },
        )
        OmniCircleButton(
            iconRes = drawables.ic_lucide_corner_down_left,
            contentDescription = stringResource(if (text.isEmpty()) strings.terminal_enter else strings.terminal_insert),
            onClick = { submit() },
        )
    }
}
