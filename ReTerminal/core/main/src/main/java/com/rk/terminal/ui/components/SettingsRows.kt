package com.rk.terminal.ui.components

import android.view.HapticFeedbackConstants
import androidx.annotation.DrawableRes
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.ripple
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.res.vectorResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.rk.components.compose.glass.LocalOmniGlass
import com.rk.components.compose.glass.OmniRowIndication
import com.rk.components.compose.preferences.base.LocalOmniPaletteExtras
import com.rk.components.compose.preferences.base.PreferenceTemplate
import com.rk.resources.drawables

/**
 * Row-level tap feedback matching the main app's `OmniSettingsTile`:
 * a light 6% splash + 3% highlight in the primary accent over glass (never elastic scaling),
 * or standard Material ripple when glass is disabled.
 */
@Composable
internal fun Modifier.settingsAction(
    enabled: Boolean,
    control: MutableInteractionSource? = null,
    onClick: () -> Unit,
): Modifier {
    val source = control ?: remember { MutableInteractionSource() }
    val indication = if (LocalOmniGlass.current.enabled) {
        OmniRowIndication(MaterialTheme.colorScheme.primary)
    } else {
        ripple()
    }
    return clickable(
        interactionSource = source,
        indication = indication,
        enabled = enabled,
        onClick = onClick,
    )
}

@Composable
internal fun SettingsLink(
    title: String,
    description: String? = null,
    @DrawableRes iconRes: Int? = null,
    enabled: Boolean = true,
    onClick: () -> Unit,
) {
    PreferenceTemplate(
        modifier = Modifier.settingsAction(enabled = enabled, onClick = onClick),
        title = { Text(title) },
        description = { if (description != null) Text(description) },
        iconRes = iconRes,
        enabled = enabled,
        trailingGap = 10.dp,
        endWidget = { SettingsChevron() },
    )
}

@Composable
internal fun SettingsChevron() {
    Icon(
        imageVector = ImageVector.vectorResource(drawables.ic_lucide_chevron_right),
        contentDescription = null,
        tint = LocalOmniPaletteExtras.current.textTertiary,
        modifier = Modifier.size(18.dp),
    )
}

internal data class SettingsOption<T>(val value: T, val label: String, val description: String? = null)

@Composable
internal fun <T> SettingsDropdown(
    title: String,
    @DrawableRes iconRes: Int,
    value: T,
    options: List<SettingsOption<T>>,
    enabled: Boolean = true,
    onSelect: (T) -> Unit,
) {
    val extras = LocalOmniPaletteExtras.current
    val view = LocalView.current
    val colors = MaterialTheme.colorScheme
    val pillShape = RoundedCornerShape(24.dp)
    var open by remember { mutableStateOf(false) }
    var showTrigger by remember { mutableStateOf(true) }
    PreferenceTemplate(
        modifier = Modifier.settingsAction(enabled = enabled) {
            view.performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK)
            open = true
        },
        enabled = enabled,
        title = { Text(title) },
        iconRes = iconRes,
        endWidget = {
            BoxWithConstraints {
                // Flat pill trigger matching the main app's OmniSettingsDropdown (glass: false).
                Row(
                    modifier = Modifier
                        .widthIn(max = minOf(156.dp, maxWidth * 0.52f))
                        .heightIn(min = 48.dp)
                        .graphicsLayer { alpha = if (showTrigger) 1f else 0f }
                        .alpha(if (enabled) 1f else 0.5f)
                        .clip(pillShape)
                        .background(
                            extras.surfaceSecondary.copy(alpha = if (extras.isDark) 0.72f else 0.80f),
                            pillShape,
                        )
                        .border(0.65.dp, extras.rowDivider, pillShape)
                        .padding(horizontal = 10.dp, vertical = 6.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(4.dp),
                ) {
                    Text(
                        text = options.firstOrNull { it.value == value }?.label.orEmpty(),
                        modifier = Modifier.weight(1f, fill = false),
                        color = colors.onSurface,
                        fontSize = 12.5.sp,
                        fontWeight = FontWeight.Medium,
                        lineHeight = 15.6.sp,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    Icon(
                        imageVector = ImageVector.vectorResource(drawables.ic_lucide_chevrons_up_down),
                        contentDescription = null,
                        tint = extras.textTertiary,
                        modifier = Modifier.size(13.5.dp),
                    )
                }
                OmniPopover(
                    expanded = open,
                    options = options,
                    selectedValue = value,
                    onSelect = onSelect,
                    onDismissRequest = { open = false },
                    onTriggerVisibilityChanged = { showTrigger = it },
                )
            }
        },
    )
}
