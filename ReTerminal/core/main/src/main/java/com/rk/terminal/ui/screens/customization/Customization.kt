package com.rk.terminal.ui.screens.customization

import android.content.Context
import android.graphics.Typeface
import android.net.Uri
import android.provider.OpenableColumns
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.annotation.StringRes
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsDraggedAsState
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.res.vectorResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.rk.components.compose.glass.GlassStyle
import com.rk.components.compose.glass.LocalOmniGlass
import com.rk.components.compose.glass.omniGlass
import com.rk.components.compose.icons.OmniCircleButton
import com.rk.components.compose.preferences.base.LocalOmniPaletteExtras
import com.rk.components.compose.preferences.base.PreferenceGroup
import com.rk.components.compose.preferences.base.PreferenceLayout
import com.rk.components.compose.preferences.base.PreferenceTemplate
import com.rk.components.compose.preferences.switch.PreferenceSwitch
import com.rk.resources.drawables
import com.rk.resources.strings
import com.rk.settings.Settings
import com.rk.settings.ShortcutAction
import com.rk.terminal.ui.components.SettingsChevron
import com.rk.terminal.ui.components.SettingsLink
import com.rk.terminal.ui.components.settingsAction
import com.rk.terminal.ui.screens.terminal.ShortcutCaptureDialog
import com.rk.terminal.ui.screens.terminal.TerminalAppearance
import com.rk.terminal.ui.screens.terminal.labelRes
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import kotlin.math.roundToInt

@Composable
fun Customization(appearance: TerminalAppearance) {
    var toolbar by remember { mutableStateOf(Settings.toolbar) }
    var shortcuts by remember { mutableStateOf(Settings.shortcuts_enabled) }
    var editing by remember { mutableStateOf<ShortcutAction?>(null) }
    var bindings by remember {
        mutableStateOf(ShortcutAction.entries.associateWith(Settings::getShortcutBinding))
    }

    // The activity result launchers must remain registered if the list scrolls off the pickers.
    val font = rememberFileSetting(
        "font.ttf", "font/ttf", strings.custom_font, Settings.custom_font_name,
    ) { file, name ->
        val typeface = if (file != null) {
            withContext(Dispatchers.IO) {
                val loaded = Typeface.createFromFile(file)
                check(file.renameTo(File(file.parentFile, "font.ttf")))
                loaded
            }
        } else Typeface.MONOSPACE
        appearance.font = typeface
        Settings.custom_font_name = name
    }
    val context = LocalContext.current
    val dark = LocalOmniPaletteExtras.current.isDark
    val wallpaper = rememberFileSetting(
        "background", "image/*", strings.custom_background, Settings.custom_background_name,
    ) { file, name ->
        if (file == null) {
            appearance.bitmap = null
            appearance.darkText = !dark
        } else {
            checkNotNull(appearance.loadWallpaper(context, file))
        }
        Settings.custom_background_name = name
    }
    // A transparent wallpaper is not decoded at startup. Load it when the user makes it visible.
    val visible = appearance.wallAlpha > 0f
    LaunchedEffect(visible, wallpaper.selectedName, wallpaper.enabled) {
        if (!wallpaper.enabled) return@LaunchedEffect
        if (!visible || wallpaper.selectedName == null) {
            appearance.bitmap = null
        } else if (appearance.bitmap == null) {
            appearance.loadWallpaper(context)
        }
    }

    PreferenceLayout(label = stringResource(strings.customizations)) {
        item {
            PreferenceGroup {
                SettingSlider(
                    label = stringResource(strings.text_size),
                    initialValue = Settings.terminal_font_size.toFloat(),
                    range = 10f..20f,
                    steps = 9,
                    format = { it.roundToInt().toString() },
                    onCommit = { Settings.terminal_font_size = it.roundToInt() },
                )
                FileRow(font, stringResource(strings.no_font_selected), stringResource(strings.font_hint))
            }
        }
        item {
            PreferenceGroup {
                FileRow(wallpaper, stringResource(strings.no_image_selected))
                SettingSlider(
                    label = stringResource(strings.wallpaper_alpha),
                    initialValue = appearance.wallAlpha,
                    format = { "${(it * 100).roundToInt()}%" },
                    onCommit = {
                        Settings.wallTransparency = it
                        appearance.wallAlpha = it
                    },
                )
            }
        }
        item {
            PreferenceGroup {
                SettingToggle(strings.bell, strings.bell_desc, Settings.bell) { Settings.bell = it }
                SettingToggle(strings.vibrate, strings.vibrate_desc, Settings.vibrate) { Settings.vibrate = it }
            }
        }
        item {
            PreferenceGroup {
                SettingToggle(strings.statusbar, strings.statusbar_desc, Settings.statusBar) { Settings.statusBar = it }
                SettingToggle(
                    strings.horizontal_statusbar, strings.horizontal_statusbar_desc, Settings.horizontal_statusBar,
                ) { Settings.horizontal_statusBar = it }
                SettingToggle(strings.titlebar, strings.titlebar_desc, toolbar) {
                    Settings.toolbar = it
                    toolbar = it
                }
                SettingToggle(
                    strings.horizontal_titlebar, strings.horizontal_titlebar_desc,
                    Settings.toolbar_in_horizontal, enabled = toolbar,
                ) { Settings.toolbar_in_horizontal = it }
                SettingToggle(strings.virtual_keys, strings.virtual_keys_desc, Settings.virtualKeys) {
                    Settings.virtualKeys = it
                }
                SettingToggle(
                    strings.hide_soft_keyboard, strings.hide_soft_keyboard_desc, Settings.hide_soft_keyboard_if_hwd,
                ) { Settings.hide_soft_keyboard_if_hwd = it }
            }
        }
        item {
            PreferenceGroup {
                SettingToggle(strings.keyboard_shortcuts, strings.keyboard_shortcuts_desc, shortcuts) {
                    Settings.shortcuts_enabled = it
                    shortcuts = it
                }
                for (action in ShortcutAction.entries) {
                    val binding = bindings.getValue(action)
                    SettingsLink(
                        title = stringResource(action.labelRes),
                        description = if (binding.isEmpty) stringResource(strings.terminal_shortcut_unset)
                            else binding.toDisplayString(),
                        enabled = shortcuts,
                    ) { editing = action }
                }
            }
        }
    }
    editing?.let { action ->
        ShortcutCaptureDialog(
            action = action,
            onDismiss = { editing = null },
            onConfirm = { binding ->
                Settings.setShortcutBinding(action, binding)
                bindings = bindings + (action to binding)
                editing = null
            },
        )
    }
}

@Composable
private fun SettingToggle(
    @StringRes label: Int,
    @StringRes description: Int,
    initialValue: Boolean,
    enabled: Boolean = true,
    onChange: (Boolean) -> Unit,
) {
    var checked by remember(initialValue) { mutableStateOf(initialValue) }
    PreferenceSwitch(
        checked = checked,
        label = stringResource(label),
        description = stringResource(description),
        enabled = enabled,
    ) {
        checked = it
        onChange(it)
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun SettingSlider(
    label: String,
    initialValue: Float,
    range: ClosedFloatingPointRange<Float> = 0f..1f,
    steps: Int = 0,
    format: (Float) -> String,
    onCommit: (Float) -> Unit,
) {
    var value by remember(initialValue) { mutableFloatStateOf(initialValue.coerceIn(range)) }
    val glass = LocalOmniGlass.current.enabled
    val source = remember { MutableInteractionSource() }
    val pressed by source.collectIsPressedAsState()
    val dragging by source.collectIsDraggedAsState()
    val activation by animateFloatAsState(
        targetValue = if (glass && (pressed || dragging)) 1f else 0f,
        animationSpec = tween(100),
        label = "Slider press",
    )
    val display = format(value)
    Column(Modifier.fillMaxWidth().padding(start = 18.dp, top = 16.dp, end = 18.dp, bottom = 6.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(label, modifier = Modifier.weight(1f), fontSize = 15.sp)
            val readout = if (glass) {
                Modifier.graphicsLayer {
                    scaleX = 1f + 0.08f * activation
                    scaleY = scaleX
                }.omniGlass(CircleShape, GlassStyle.Control)
                    .widthIn(min = 64.dp).padding(horizontal = 12.dp, vertical = 6.dp)
            } else Modifier
            Text(
                text = display,
                modifier = readout,
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                textAlign = TextAlign.Center,
            )
        }
        Slider(
            modifier = Modifier.semantics {
                contentDescription = label
                stateDescription = display
            },
            value = value,
            valueRange = range,
            steps = steps,
            interactionSource = source,
            onValueChange = { value = it },
            onValueChangeFinished = { onCommit(value) },
            thumb = {
                if (glass) {
                    // Keep the travel fixed as the bar narrows during a press.
                    Box(Modifier.size(4.dp, 44.dp), contentAlignment = Alignment.Center) {
                        Box(
                            Modifier.size((4f - 2f * activation).dp, 44.dp)
                                .background(MaterialTheme.colorScheme.primary, CircleShape),
                        )
                    }
                } else {
                    SliderDefaults.Thumb(interactionSource = source)
                }
            },
            track = { state ->
                if (glass) {
                    SliderDefaults.Track(
                        sliderState = state,
                        modifier = Modifier.height(16.dp),
                        thumbTrackGapSize = 6.dp,
                        trackInsideCornerSize = 2.dp,
                        drawStopIndicator = null,
                    )
                } else {
                    SliderDefaults.Track(sliderState = state)
                }
            },
        )
    }
}

private data class FileSetting(
    val label: String,
    val selectedName: String?,
    val enabled: Boolean,
    val pick: () -> Unit,
    val clear: () -> Unit,
)

@Composable
private fun rememberFileSetting(
    filename: String,
    mimeType: String,
    @StringRes title: Int,
    displayName: String,
    applyFile: suspend (File?, String) -> Unit,
): FileSetting {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val target = remember { File(context.filesDir, filename) }
    val label = stringResource(title)
    var busy by remember { mutableStateOf(false) }
    var name by remember { mutableStateOf(displayName.takeIf { target.canRead() }) }

    fun update(uri: Uri?) {
        if (busy) return
        busy = true
        scope.launch {
            var temporary: File? = null
            try {
                val selected = withContext(Dispatchers.IO) {
                    if (uri == null) {
                        check(!target.exists() || target.delete())
                        null
                    } else {
                        val candidate = File.createTempFile("terminal-", ".tmp", context.filesDir)
                        temporary = candidate
                        checkNotNull(context.contentResolver.openInputStream(uri)).use { input ->
                            candidate.outputStream().use { output -> check(input.copyTo(output) > 0) }
                        }
                        context.displayName(uri) ?: label
                    }
                }
                // The decoder validates and replaces the old file only after a successful read.
                applyFile(temporary, selected.orEmpty())
                name = selected
            } catch (error: CancellationException) {
                throw error
            } catch (_: Exception) {
                Toast.makeText(context, context.getString(strings.terminal_file_error, label), Toast.LENGTH_SHORT).show()
            } finally {
                temporary?.delete()
                busy = false
            }
        }
    }

    val launcher = rememberLauncherForActivityResult(ActivityResultContracts.GetContent()) { uri ->
        if (uri != null) update(uri)
    }
    return FileSetting(
        label = label,
        selectedName = name,
        enabled = !busy,
        pick = { launcher.launch(mimeType) },
        clear = { update(null) },
    )
}

private fun Context.displayName(uri: Uri): String? = runCatching {
    contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use {
        if (it.moveToFirst()) it.getString(0) else null
    }
}.getOrNull()?.takeIf { it.isNotBlank() }

@Composable
private fun FileRow(file: FileSetting, empty: String, hint: String? = null) {
    PreferenceTemplate(
        modifier = Modifier.settingsAction(enabled = file.enabled, onClick = file.pick),
        enabled = file.enabled,
        title = { Text(file.label) },
        description = {
            Text(file.selectedName ?: empty, maxLines = 1, overflow = TextOverflow.Ellipsis)
            if (hint != null) Text(hint)
        },
        endWidget = {
            if (file.selectedName == null) {
                SettingsChevron()
            } else if (LocalOmniGlass.current.enabled) {
                OmniCircleButton(
                    iconRes = drawables.ic_lucide_trash_2,
                    contentDescription = stringResource(strings.terminal_remove_file, file.label),
                    tint = MaterialTheme.colorScheme.error,
                    enabled = file.enabled,
                    onClick = file.clear,
                )
            } else {
                IconButton(enabled = file.enabled, onClick = file.clear) {
                    Icon(
                        imageVector = ImageVector.vectorResource(drawables.ic_lucide_trash_2),
                        contentDescription = stringResource(strings.terminal_remove_file, file.label),
                        tint = MaterialTheme.colorScheme.error,
                        modifier = Modifier.size(20.dp),
                    )
                }
            }
        },
    )
}
