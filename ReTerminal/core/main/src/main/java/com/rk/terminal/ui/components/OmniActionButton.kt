package com.rk.terminal.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.ripple
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.rk.components.compose.glass.GlassStyle
import com.rk.components.compose.glass.LocalOmniGlass
import com.rk.components.compose.glass.omniGlass
import com.rk.components.compose.glass.omniGlassPress

/**
 * Pill action button aligned with the main app's `TerminalAction`:
 * - Glass ON: elastic press + `GlassStyle.Tinted` (primary) or `GlassStyle.Regular` (secondary)
 * - Glass OFF: solid filled primary or outlined secondary pill
 */
@Composable
internal fun OmniActionButton(
    label: String,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    primary: Boolean = false,
    destructive: Boolean = false,
    onClick: () -> Unit,
) {
    val source = remember { MutableInteractionSource() }
    val colors = MaterialTheme.colorScheme
    val glass = LocalOmniGlass.current.enabled
    val fill = if (destructive) colors.error else colors.primary
    val surface = when {
        glass && enabled && primary -> Modifier.omniGlass(
            shape = CircleShape,
            style = GlassStyle.Tinted,
            fallback = fill,
            tintOverride = fill,
        )
        glass && enabled -> Modifier.omniGlass(
            shape = CircleShape,
            style = GlassStyle.Regular,
            fallback = colors.surfaceVariant,
        )
        !enabled -> Modifier.clip(CircleShape).background(colors.onSurface.copy(alpha = 0.12f))
        primary -> Modifier.clip(CircleShape).background(fill)
        else -> Modifier
            .clip(CircleShape)
            .background(colors.surface)
            .border(0.75.dp, colors.outlineVariant, CircleShape)
    }
    Box(
        modifier = modifier
            .heightIn(min = 48.dp)
            .clickable(
                interactionSource = source,
                indication = if (glass) null else ripple(),
                role = Role.Button,
                enabled = enabled,
                onClick = onClick,
            )
            .omniGlassPress(source, enabled)
            .then(surface)
            .padding(horizontal = 16.dp, vertical = 10.dp),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            label,
            style = MaterialTheme.typography.labelLarge,
            textAlign = TextAlign.Center,
            color = when {
                !enabled -> colors.onSurface.copy(alpha = 0.38f)
                primary -> if (destructive) colors.onError else colors.onPrimary
                destructive -> colors.error
                else -> colors.onSurface
            },
        )
    }
}
