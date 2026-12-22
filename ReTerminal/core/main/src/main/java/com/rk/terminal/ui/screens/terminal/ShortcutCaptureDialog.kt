package com.rk.terminal.ui.screens.terminal

import android.view.KeyEvent
import androidx.annotation.StringRes
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.tween
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.border
import androidx.compose.foundation.focusable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.rk.components.compose.glass.GlassStyle
import com.rk.components.compose.glass.LocalOmniGlass
import com.rk.components.compose.glass.omniGlass
import com.rk.components.compose.glass.omniGlassPress
import com.rk.resources.strings
import com.rk.settings.Settings
import com.rk.settings.ShortcutAction
import com.rk.settings.ShortcutBinding
import com.rk.terminal.ui.components.OmniActionButton
import com.rk.terminal.ui.components.OmniModalSheet

@get:StringRes
internal val ShortcutAction.labelRes: Int
    get() = when (this) {
        ShortcutAction.PASTE -> strings.shortcut_paste
        ShortcutAction.NEW_SESSION -> strings.shortcut_new_session
        ShortcutAction.CLOSE_SESSION -> strings.shortcut_close_session
        ShortcutAction.SWITCH_SESSION_PREV -> strings.shortcut_switch_prev
        ShortcutAction.SWITCH_SESSION_NEXT -> strings.shortcut_switch_next
    }

@Composable
fun ShortcutCaptureDialog(
    action: ShortcutAction,
    onDismiss: () -> Unit,
    onConfirm: (ShortcutBinding) -> Unit,
) {
    val focusRequester = remember { FocusRequester() }
    var captured by remember(action) { mutableStateOf<ShortcutBinding?>(null) }
    var modifierHint by remember(action) { mutableStateOf("") }
    var reserved by remember(action) { mutableStateOf(false) }
    var keyPressed by remember(action) { mutableStateOf(false) }
    val conflict = remember(action, captured) {
        ShortcutAction.entries.firstOrNull { it != action && Settings.getShortcutBinding(it) == captured }
    }

    OmniModalSheet(onDismissRequest = onDismiss, title = stringResource(action.labelRes)) {
        val colors = MaterialTheme.colorScheme
        val error = when {
            reserved -> stringResource(strings.terminal_shortcut_reserved)
            conflict != null -> stringResource(strings.terminal_shortcut_conflict, stringResource(conflict.labelRes))
            else -> null
        }
        Column(
            modifier = Modifier.fillMaxWidth().padding(start = 22.dp, end = 22.dp, bottom = 18.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Text(
                text = stringResource(strings.shortcut_capture_title),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            val shape = RoundedCornerShape(16.dp)
            val borderColor by animateColorAsState(
                targetValue = when {
                    error != null -> colors.error
                    keyPressed -> colors.primary.copy(alpha = 0.65f)
                    else -> Color.Transparent
                },
                animationSpec = tween(180),
                label = "Shortcut capture border",
            )
            Box(
                contentAlignment = Alignment.Center,
                modifier = Modifier.fillMaxWidth().heightIn(min = 56.dp)
                    .omniGlassPress(keyPressed, enabled = LocalOmniGlass.current.enabled)
                    .omniGlass(shape, GlassStyle.Regular, fallback = colors.surfaceVariant)
                    .border(1.dp, borderColor, shape)
                    .focusRequester(focusRequester)
                    .onPreviewKeyEvent { event ->
                        val native = event.nativeKeyEvent
                        val key = native.keyCode
                        if (key == KeyEvent.KEYCODE_BACK) return@onPreviewKeyEvent false
                        if (native.repeatCount > 0) return@onPreviewKeyEvent true
                        keyPressed = event.type == KeyEventType.KeyDown
                        if (ShortcutBinding.isModifierKey(key)) {
                            if (event.type == KeyEventType.KeyDown) {
                                captured = null
                                reserved = false
                            }
                            val parts = buildList {
                                if (native.isCtrlPressed) add("Ctrl")
                                if (native.isShiftPressed) add("Shift")
                                if (native.isAltPressed) add("Alt")
                            }
                            modifierHint = if (parts.isEmpty()) "" else parts.joinToString(" + ", postfix = " + …")
                        } else if (event.type == KeyEventType.KeyDown) {
                            reserved = ShortcutBinding.isReservedKey(key) || native.isMetaPressed ||
                                key == KeyEvent.KEYCODE_UNKNOWN
                            captured = if (reserved) null else ShortcutBinding.fromKeyEvent(native)
                            modifierHint = ""
                        }
                        true
                    }
                    .focusable(),
            ) {
                Text(
                    text = captured?.toDisplayString()
                        ?: modifierHint.ifEmpty { stringResource(strings.shortcut_capture_hint) },
                    modifier = Modifier.padding(16.dp),
                    textAlign = TextAlign.Center,
                    style = MaterialTheme.typography.titleMedium,
                    color = if (captured == null) MaterialTheme.colorScheme.onSurfaceVariant
                        else MaterialTheme.colorScheme.onSurface,
                )
            }
            AnimatedVisibility(
                visible = error != null,
                enter = fadeIn(tween(150)) + expandVertically(tween(180)),
                exit = fadeOut(tween(120)) + shrinkVertically(tween(150)),
            ) {
                Text(
                    text = error.orEmpty(),
                    color = MaterialTheme.colorScheme.error,
                    style = MaterialTheme.typography.bodySmall,
                )
            }
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                OmniActionButton(
                    label = stringResource(strings.shortcut_clear),
                    destructive = true,
                    modifier = Modifier.weight(1f),
                ) { onConfirm(ShortcutBinding()) }
                OmniActionButton(
                    label = stringResource(strings.cancel),
                    modifier = Modifier.weight(1f),
                    onClick = onDismiss,
                )
                OmniActionButton(
                    label = stringResource(strings.apply),
                    enabled = captured != null && error == null,
                    primary = true,
                    modifier = Modifier.weight(1f),
                ) { captured?.let(onConfirm) }
            }
        }
        // Wait for the sheet window before asking for hardware key events.
        val focused = LocalWindowInfo.current.isWindowFocused
        LaunchedEffect(focused) {
            if (focused) focusRequester.requestFocus() else keyPressed = false
        }
    }
}
