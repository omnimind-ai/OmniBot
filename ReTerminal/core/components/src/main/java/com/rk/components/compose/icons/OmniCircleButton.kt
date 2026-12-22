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
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.RoundRect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Outline
import androidx.compose.ui.res.vectorResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.rk.components.compose.glass.GlassStyle
import com.rk.components.compose.glass.LocalOmniGlass
import com.rk.components.compose.glass.drawGlassShadow
import com.rk.components.compose.glass.omniGlass
import com.rk.components.compose.glass.omniGlassPress
import com.rk.components.compose.preferences.base.LocalOmniPaletteExtras

/**
 * The shared round control: a 48dp target around a [diameter] circle, 44dp unless a bar asks for
 * less. Over glass the circle is a regular pane and swells elastically under a finger; without
 * glass it is a plain surface with the main app's soft shadow and, on a light theme, a hairline.
 */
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
    val colors = MaterialTheme.colorScheme
    val glass = LocalOmniGlass.current.enabled
    val source = remember { MutableInteractionSource() }
    val shadow = if (glass) Modifier else Modifier.drawBehind {
        val radius = diameter.toPx() / 2f
        val circle = Offset(center.x - radius, center.y - radius)
        drawGlassShadow(
            Outline.Rounded(RoundRect(Rect(circle, Size(radius * 2f, radius * 2f)), CornerRadius(radius))),
            alpha = if (extras.isDark) 0.149f else 0.051f,
            blurRadius = 18.dp,
            offsetY = 5.dp,
        )
    }
    Box(
        modifier = modifier.size(48.dp).then(shadow).clickable(
            interactionSource = source,
            indication = if (glass) null else ripple(bounded = false, radius = 20.dp),
            role = Role.Button,
            enabled = enabled,
            onClick = onClick,
        ),
        contentAlignment = Alignment.Center,
    ) {
        Box(
            modifier = Modifier.size(diameter)
                .omniGlassPress(source, enabled)
                .omniGlass(CircleShape, GlassStyle.Regular, fallback = colors.surface)
                .then(if (glass || extras.isDark) Modifier else Modifier.border(.75.dp, colors.outlineVariant, CircleShape)),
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
