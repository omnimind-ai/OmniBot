package com.rk.terminal.ui.components

import android.view.HapticFeedbackConstants
import androidx.annotation.DrawableRes
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsFocusedAsState
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.DropdownMenu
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
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.res.vectorResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.rk.components.compose.glass.GlassStyle
import com.rk.components.compose.glass.LocalOmniGlass
import com.rk.components.compose.glass.omniGlass
import com.rk.components.compose.glass.omniGlassPress
import com.rk.components.compose.preferences.base.LocalOmniPaletteExtras
import com.rk.components.compose.preferences.base.PreferenceTemplate
import com.rk.resources.drawables

/** Keep the entire row clickable even when only the trailing control animates. */
@Composable
internal fun Modifier.settingsAction(
    enabled: Boolean,
    control: MutableInteractionSource? = null,
    onClick: () -> Unit,
): Modifier {
    if (!LocalOmniGlass.current.enabled) return clickable(enabled = enabled, onClick = onClick)
    val source = control ?: remember { MutableInteractionSource() }
    val row = clickable(
        interactionSource = source,
        indication = null,
        enabled = enabled,
        onClick = onClick,
    )
    return if (control == null) row.omniGlassPress(source, enabled) else row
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
    val glass = LocalOmniGlass.current.enabled
    val source = remember { MutableInteractionSource() }
    val shape = RoundedCornerShape(24.dp)
    var open by remember { mutableStateOf(false) }
    PreferenceTemplate(
        modifier = Modifier.settingsAction(enabled = enabled, control = source) {
            view.performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK)
            open = true
        },
        enabled = enabled,
        title = { Text(title) },
        iconRes = iconRes,
        endWidget = {
            BoxWithConstraints {
                val chip = if (glass) {
                    Modifier.omniGlassPress(source, enabled).omniGlass(CircleShape, GlassStyle.Control)
                } else {
                    Modifier.background(colors.surfaceVariant.copy(alpha = if (extras.isDark) 0.72f else 0.8f), CircleShape)
                        .border(0.65.dp, extras.rowDivider, CircleShape)
                }
                Row(
                    modifier = Modifier.widthIn(max = minOf(156.dp, maxWidth * 0.52f)).heightIn(min = 48.dp)
                        .then(chip)
                        .padding(horizontal = 10.dp, vertical = 6.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(4.dp),
                ) {
                    Text(
                        text = options.firstOrNull { it.value == value }?.label.orEmpty(),
                        modifier = Modifier.weight(1f, fill = false),
                        fontSize = 12.5.sp,
                        fontWeight = FontWeight.Medium,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    Icon(
                        imageVector = ImageVector.vectorResource(drawables.ic_lucide_chevrons_up_down),
                        contentDescription = null,
                        tint = extras.textTertiary,
                        modifier = Modifier.size(14.dp),
                    )
                }
                val panel = if (glass) Modifier.omniGlass(shape, GlassStyle.Menu) else Modifier
                val fill = if (glass) Color.Transparent else colors.surface
                DropdownMenu(
                    expanded = open,
                    onDismissRequest = { open = false },
                    shape = shape,
                    containerColor = fill,
                    shadowElevation = if (glass) 0.dp else 8.dp,
                    modifier = Modifier.widthIn(min = 176.dp, max = 264.dp).then(panel),
                ) {
                    Column(Modifier.padding(horizontal = 8.dp).selectableGroup()) {
                        for (option in options) {
                            val selected = option.value == value
                            SettingsMenuItem(option, selected) {
                                open = false
                                if (!selected) {
                                    view.performHapticFeedback(HapticFeedbackConstants.VIRTUAL_KEY)
                                    onSelect(option.value)
                                }
                            }
                        }
                    }
                }
            }
        },
    )
}

@Composable
private fun SettingsMenuItem(option: SettingsOption<*>, selected: Boolean, onSelect: () -> Unit) {
    val glass = LocalOmniGlass.current.enabled
    val colors = MaterialTheme.colorScheme
    val source = remember { MutableInteractionSource() }
    val pressed by source.collectIsPressedAsState()
    val focused by source.collectIsFocusedAsState()
    val highlight = when {
        glass && pressed -> colors.onSurface.copy(alpha = 0.18f)
        glass && (focused || selected) -> colors.onSurface.copy(alpha = 0.08f)
        selected -> colors.surfaceVariant
        else -> Color.Transparent
    }
    Row(
        modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp)
            .omniGlassPress(source)
            .clip(RoundedCornerShape(16.dp))
            .background(highlight)
            .selectable(
                selected = selected,
                role = Role.RadioButton,
                interactionSource = source,
                indication = if (glass) null else ripple(),
                onClick = onSelect,
            )
            .padding(horizontal = 12.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Column(Modifier.weight(1f)) {
            Text(text = option.label, style = MaterialTheme.typography.bodyMedium)
            option.description?.let {
                Text(it, color = colors.onSurfaceVariant, style = MaterialTheme.typography.bodySmall)
            }
        }
        if (selected) {
            Icon(
                imageVector = ImageVector.vectorResource(drawables.ic_lucide_check),
                contentDescription = null,
                modifier = Modifier.size(18.dp),
            )
        } else {
            Spacer(Modifier.size(18.dp))
        }
    }
}
