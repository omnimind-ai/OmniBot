package com.rk.terminal.ui.components

import android.view.HapticFeedbackConstants
import androidx.annotation.DrawableRes
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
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
import com.rk.components.compose.preferences.base.LocalOmniPaletteExtras
import com.rk.components.compose.preferences.base.PreferenceTemplate
import com.rk.resources.drawables

@Composable
internal fun SettingsLink(
    title: String,
    description: String? = null,
    @DrawableRes iconRes: Int? = null,
    enabled: Boolean = true,
    onClick: () -> Unit,
) {
    PreferenceTemplate(
        modifier = Modifier.clickable(enabled = enabled, onClick = onClick),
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
    var open by remember { mutableStateOf(false) }
    PreferenceTemplate(
        modifier = Modifier.clickable(enabled = enabled) {
            view.performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK)
            open = true
        },
        enabled = enabled,
        title = { Text(title) },
        iconRes = iconRes,
        endWidget = {
            BoxWithConstraints {
                Row(
                    modifier = Modifier.widthIn(max = minOf(156.dp, maxWidth * 0.52f)).heightIn(min = 48.dp)
                        .background(colors.surfaceVariant.copy(alpha = if (extras.isDark) 0.72f else 0.8f), CircleShape)
                        .border(0.65.dp, extras.rowDivider, CircleShape)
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
                DropdownMenu(
                    expanded = open,
                    onDismissRequest = { open = false },
                    shape = RoundedCornerShape(24.dp),
                    containerColor = colors.surface,
                    modifier = Modifier.widthIn(min = 176.dp, max = 264.dp),
                ) {
                    Column(Modifier.padding(horizontal = 8.dp).selectableGroup()) {
                        for (option in options) {
                            val selected = option.value == value
                            Row(
                                modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp)
                                    .clip(RoundedCornerShape(16.dp))
                                    .background(if (selected) colors.surfaceVariant else Color.Transparent)
                                    .selectable(selected = selected, role = Role.RadioButton) {
                                        open = false
                                        if (!selected) {
                                            view.performHapticFeedback(HapticFeedbackConstants.VIRTUAL_KEY)
                                            onSelect(option.value)
                                        }
                                    }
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
                    }
                }
            }
        },
    )
}
