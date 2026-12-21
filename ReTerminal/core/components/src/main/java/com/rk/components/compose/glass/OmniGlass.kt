// SPDX-License-Identifier: GPL-3.0-only
// See docs/third-party/flclash-NOTICE.md.
package com.rk.components.compose.glass

import android.os.Build
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.*
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.graphics.layer.GraphicsLayer
import androidx.compose.ui.graphics.layer.drawLayer
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionOnScreen
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.unit.dp
import com.rk.components.compose.preferences.base.LocalOmniPaletteExtras

@Immutable
data class OmniGlassSettings(val enabled: Boolean = true, val ultra: Boolean = true)

val LocalOmniGlass = staticCompositionLocalOf { OmniGlassSettings() }
val LocalOmniGlassPanel = compositionLocalOf { false }

enum class GlassStyle { Regular, Control, Key, Menu, Alert, Lens, Header }

/** Separate the source from its readers so a pane can never sample itself. */
class GlassBackdrop internal constructor(
    internal val layer: GraphicsLayer,
    internal val underlay: GlassBackdrop?,
) {
    internal var origin by mutableStateOf(Offset.Zero)
}

val LocalGlassBackdrop = compositionLocalOf<GlassBackdrop?> { null }
// Menus live in a separate window and can sample the list that opened them.
private val LocalMenuBackdrop = compositionLocalOf<GlassBackdrop?> { null }

@Composable
fun rememberGlassBackdrop(active: Boolean = true): GlassBackdrop? {
    if (!LocalOmniGlass.current.enabled || !active || Build.VERSION.SDK_INT < 31 ||
        !LocalView.current.isHardwareAccelerated
    ) return null
    val layer = rememberGraphicsLayer()
    val underlay = LocalGlassBackdrop.current
    return remember(layer, underlay) { GlassBackdrop(layer, underlay) }
}

fun Modifier.glassSource(source: GlassBackdrop?): Modifier {
    if (source == null) return this
    return onGloballyPositioned { source.origin = it.positionOnScreen() }
        .drawWithContent {
            source.layer.record { this@drawWithContent.drawContent() }
            drawLayer(source.layer)
        }
}

@Composable
fun OmniGlassBackdrop(
    modifier: Modifier = Modifier,
    background: @Composable () -> Unit,
    content: @Composable () -> Unit,
) {
    val source = rememberGlassBackdrop()
    Box(modifier) {
        Box(Modifier.glassSource(source)) {
            CompositionLocalProvider(LocalMenuBackdrop provides source, content = background)
        }
        CompositionLocalProvider(LocalGlassBackdrop provides source, content = content)
    }
}

/** A pane only filters its own rectangle. Key caps share the keyboard's base layer. */
@Composable
fun Modifier.omniGlass(
    shape: Shape,
    style: GlassStyle = GlassStyle.Regular,
    fallback: Color = MaterialTheme.colorScheme.surface,
    source: GlassBackdrop? = LocalGlassBackdrop.current,
): Modifier {
    val glass = LocalOmniGlass.current
    if (!glass.enabled) return clip(shape).background(fallback)
    val dark = LocalOmniPaletteExtras.current.isDark
    val backdrop = when {
        style == GlassStyle.Key || LocalOmniGlassPanel.current -> null
        style == GlassStyle.Menu -> LocalMenuBackdrop.current ?: source
        else -> source
    }
    val header = style == GlassStyle.Header
    val lens = style == GlassStyle.Lens
    val popup = style == GlassStyle.Menu || style == GlassStyle.Alert
    val elevation = when {
        header || style == GlassStyle.Key -> 0.dp
        popup -> 14.dp
        style == GlassStyle.Regular -> 5.dp
        else -> 3.dp
    }
    val shadow = Color.Black.copy(alpha = if (dark) 0.42f else 0.16f)
    val base = MaterialTheme.colorScheme.background
    val tint = when {
        lens -> Color.White.copy(alpha = if (backdrop != null) 0.12f else 0.62f)
        style == GlassStyle.Key -> if (dark) Color.White.copy(alpha = 0.085f) else Color(0x73E5E7ED)
        popup -> if (dark) Color(0xB0242427) else Color(0xAAFDFDFD)
        style == GlassStyle.Control -> if (dark) Color(0x7A39393D) else Color(0x93F4F4F4)
        dark -> Color(0x9E323236)
        else -> Color(0x8AFDFDFD)
    }
    val position = remember { mutableStateOf(Offset.Zero) }
    val locate = if (backdrop == null) Modifier else Modifier.onGloballyPositioned {
        position.value = it.positionOnScreen()
    }
    return shadow(elevation, shape, clip = false, ambientColor = shadow, spotColor = shadow)
        .clip(shape)
        .then(locate)
        .drawWithCache {
            val outline = shape.createOutline(size, layoutDirection, this)
            val radius = (outline as? Outline.Rounded)?.roundRect?.let {
                maxOf(it.topLeftCornerRadius.x, it.topRightCornerRadius.x)
            } ?: 0f
            val pane = if (backdrop != null && Build.VERSION.SDK_INT >= 31 && !size.isEmpty()) {
                obtainGraphicsLayer().apply {
                    renderEffect = GlassOptics.filter(style, glass.ultra, dark, this@drawWithCache.size, radius, density)
                }
            } else null
            val wash = if (header) {
                Brush.verticalGradient(
                    0f to base.copy(alpha = .96f), .30f to base.copy(alpha = .88f),
                    .52f to base.copy(alpha = if (dark) .74f else .70f),
                    .70f to base.copy(alpha = if (dark) .48f else .44f),
                    .84f to base.copy(alpha = if (dark) .22f else .20f),
                    .94f to base.copy(alpha = .05f), 1f to Color.Transparent,
                )
            } else {
                val strength = if (lens) .22f else if (dark) .075f else .25f
                Brush.linearGradient(
                    0f to Color.White.copy(alpha = strength),
                    .45f to Color.Transparent,
                    .82f to Color.Transparent,
                    1f to Color.White.copy(alpha = strength * .55f),
                )
            }
            val edge = Brush.linearGradient(
                0f to Color.White.copy(alpha = if (dark) .45f else .95f),
                .34f to Color.White.copy(alpha = if (dark) .10f else .42f),
                .56f to Color.Black.copy(alpha = if (dark) .20f else .10f),
                .83f to Color.White.copy(alpha = if (dark) .18f else .76f),
                1f to Color.White.copy(alpha = if (dark) .36f else .9f),
            )
            val mask = if (header) Brush.verticalGradient(
                0f to Color.Black, .6f to Color.Black, 1f to Color.Transparent,
            ) else null
            val rim = Stroke((if (lens) 2.2f else if (style == GlassStyle.Key) 1.2f else 1.8f).dp.toPx())
            val line = Stroke(1.25.dp.toPx())
            onDrawWithContent {
                val sampled = pane != null && backdrop != null && !backdrop.layer.isReleased &&
                    drawContext.canvas.nativeCanvas.isHardwareAccelerated
                if (sampled && pane != null && backdrop != null) {
                    val delta = backdrop.origin - position.value
                    pane.record {
                        // Shell glyphs and scrolling lists have a transparent background.
                        // Fill it before filtering so unblurred text cannot bleed through.
                        if (popup || header) {
                            drawRect(base)
                            val underlay = backdrop.underlay
                            if (underlay != null && !underlay.layer.isReleased) {
                                val offset = underlay.origin - position.value
                                translate(offset.x, offset.y) { drawLayer(underlay.layer) }
                            }
                        }
                        translate(delta.x, delta.y) { drawLayer(backdrop.layer) }
                        if (mask != null) drawRect(mask, blendMode = BlendMode.DstIn)
                    }
                    drawLayer(pane)
                }
                if (!header) {
                    if (!sampled && popup) drawRect(base)
                    drawRect(tint)
                }
                drawRect(wash)
                drawContent()
                if (!header) {
                    drawOutline(outline, edge, style = rim)
                    drawOutline(outline, Color.Black.copy(alpha = if (dark) .13f else .09f), style = line)
                }
            }
        }
}
