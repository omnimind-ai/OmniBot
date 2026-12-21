package com.rk.components.compose.icons

import androidx.annotation.DrawableRes
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ripple
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.res.vectorResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.rk.components.compose.glass.*
import com.rk.components.compose.preferences.base.LocalOmniPaletteExtras

@Composable
fun OmniCircleButton(
    @DrawableRes iconRes: Int,
    contentDescription: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    diameter: Dp = 44.dp,
    tint: Color = MaterialTheme.colorScheme.onSurface,
) {
    val extras = LocalOmniPaletteExtras.current
    val glass = LocalOmniGlass.current.enabled
    val source = remember { MutableInteractionSource() }
    Box(
        modifier = modifier.size(48.dp).clickable(
            interactionSource = source,
            indication = if (glass) null else ripple(bounded = false, radius = 20.dp),
            role = Role.Button,
            enabled = enabled,
            onClick = onClick,
        ),
        contentAlignment = Alignment.Center,
    ) {
        val border = if (glass || extras.isDark) Modifier
            else Modifier.border(.75.dp, MaterialTheme.colorScheme.outlineVariant, CircleShape)
        Box(
            modifier = Modifier.size(if (glass) diameter else minOf(diameter, 40.dp))
                .omniGlassPress(source, enabled)
                .omniGlass(CircleShape, GlassStyle.Regular)
                .then(border),
            contentAlignment = Alignment.Center,
        ) {
            Icon(
                imageVector = ImageVector.vectorResource(iconRes),
                contentDescription = contentDescription,
                modifier = Modifier.size(20.dp),
                tint = if (enabled) tint else extras.textTertiary,
            )
        }
    }
}
