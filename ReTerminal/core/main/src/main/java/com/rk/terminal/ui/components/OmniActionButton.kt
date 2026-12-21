package com.rk.terminal.ui.components

import androidx.compose.foundation.background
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
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.rk.components.compose.glass.GlassStyle
import com.rk.components.compose.glass.LocalOmniGlass
import com.rk.components.compose.glass.omniGlass
import com.rk.components.compose.glass.omniGlassPress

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
    Box(
        modifier = modifier.heightIn(min = 48.dp)
            .clickable(
                interactionSource = source, indication = if (glass) null else ripple(),
                role = Role.Button, enabled = enabled, onClick = onClick,
            )
            .omniGlassPress(source, enabled)
            .omniGlass(CircleShape, GlassStyle.Key, fallback = colors.surfaceVariant)
            .background(
                if (primary && enabled) fill.copy(alpha = if (glass) .92f else 1f)
                else Color.Transparent,
            )
            .padding(horizontal = 12.dp, vertical = 10.dp),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            label,
            style = MaterialTheme.typography.labelLarge,
            textAlign = TextAlign.Center,
            color = when {
                !enabled -> colors.onSurface.copy(alpha = .38f)
                primary -> if (destructive) colors.onError else colors.onPrimary
                destructive -> colors.error
                else -> colors.onSurface
            },
        )
    }
}
