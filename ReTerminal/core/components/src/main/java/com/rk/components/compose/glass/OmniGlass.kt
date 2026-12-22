// SPDX-License-Identifier: GPL-3.0-only
// See docs/third-party/flclash-NOTICE.md.
package com.rk.components.compose.glass

import android.graphics.BlurMaskFilter
import android.graphics.RenderEffect
import android.graphics.Shader
import android.os.Build
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.getValue
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.RoundRect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.geometry.isSpecified
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.Outline
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathFillType
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.asComposeRenderEffect
import androidx.compose.ui.graphics.asAndroidPath
import androidx.compose.ui.graphics.drawOutline
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.graphics.rememberGraphicsLayer
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.clipPath
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.graphics.layer.GraphicsLayer
import androidx.compose.ui.graphics.layer.drawLayer
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionOnScreen
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import com.rk.components.compose.preferences.base.LocalOmniPaletteExtras
import kotlin.math.PI
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

@Immutable
data class OmniGlassSettings(val enabled: Boolean = true, val ultra: Boolean = true)

val LocalOmniGlass = staticCompositionLocalOf { OmniGlassSettings() }
val LocalOmniGlassPanel = compositionLocalOf { false }

/**
 * [Regular] is a card or a round button. [Control] and [Pill] are a pill, frosty where a regular
 * pane is clear. [Tinted] is a card in a color of the caller's. [Menu] and [Alert] are thick enough
 * for a popup to read over anything, and alone cast a shadow. [Lens] is a lens raised off what is
 * under it. [Key] is a key cap, which shows no backdrop at all. [Header] is a top bar's frost.
 */
enum class GlassStyle { Regular, Control, Key, Menu, Alert, Lens, Header, Pill, Tinted }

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

/**
 * What an overlay raised over a subtree should frost: the page exactly as its host captured it,
 * what a menu opened there sees too. A sheet composed outside the page, which inherits nothing,
 * takes the page's `overlay` slot instead.
 */
val LocalOverlayBackdrop = compositionLocalOf<GlassBackdrop?> { null }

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
        .drawWithCache {
            onDrawWithContent {
                source.layer.record { this@onDrawWithContent.drawContent() }
                drawLayer(source.layer)
            }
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
        CompositionLocalProvider(
            LocalGlassBackdrop provides source,
            LocalOverlayBackdrop provides source,
            content = content,
        )
    }
}

/**
 * The pane of glass behind whatever follows, sampling [source]. [opticalScale] eases its optics in
 * from bare air, as a thumb turning into a lens. [glow] lights it from elsewhere than a press.
 */
@Composable
fun Modifier.omniGlass(
    shape: Shape,
    style: GlassStyle = GlassStyle.Regular,
    fallback: Color = MaterialTheme.colorScheme.surface,
    source: GlassBackdrop? = LocalGlassBackdrop.current,
    opticalScale: Float = 1f,
    tintOverride: Color? = null,
    glow: GlassGlow = GlassGlow.None,
): Modifier {
    val glass = LocalOmniGlass.current
    if (!glass.enabled) return clip(shape).background(fallback)
    val dark = LocalOmniPaletteExtras.current.isDark
    val base = MaterialTheme.colorScheme.background
    val press = pressState()
    val backdrop = when {
        style == GlassStyle.Key || LocalOmniGlassPanel.current -> null
        style == GlassStyle.Menu -> LocalMenuBackdrop.current ?: source
        else -> source
    }
    val header = style == GlassStyle.Header
    val popup = style == GlassStyle.Menu || style == GlassStyle.Alert
    val shadow = GlassOptics.shadow(style, dark)
    val rim = GlassOptics.rim(style, dark)
    // Tinted has no tint of its own; on any other style an override keeps the style's thickness.
    val tint = if (style == GlassStyle.Tinted) tintOverride ?: fallback else tintOverride
    val scale = rememberUpdatedState(opticalScale)
    val light = rememberUpdatedState(glow)
    val position = remember { mutableStateOf(Offset.Unspecified) }
    val pane = remember { GlassPane() }
    val locate = if (backdrop == null) Modifier
    else Modifier.onGloballyPositioned { position.value = it.positionOnScreen() }
    val edge = if (shadow == null && rim == null) Modifier else Modifier.glassEdge(shape, shadow, rim)
    return this.then(edge).clip(shape).then(locate).drawWithCache {
        val outline = shape.createOutline(size, layoutDirection, this)
        val round = (outline as? Outline.Rounded)?.roundRect
        val corners = round?.let {
            floatArrayOf(
                it.topLeftCornerRadius.x, it.topRightCornerRadius.x,
                it.bottomRightCornerRadius.x, it.bottomLeftCornerRadius.x,
            )
        } ?: floatArrayOf(0f, 0f, 0f, 0f)
        val full = GlassOptics.plan(style, dark, glass.ultra, 1f, tint)
        val pad = (GlassOptics.capturePadDp(full.spec) * density).roundToInt()
        val sampleable = backdrop != null && Build.VERSION.SDK_INT >= 31
        val layer = if (sampleable) obtainGraphicsLayer() else null
        val hazeLayer = if (sampleable && full.hazePass && glass.ultra) obtainGraphicsLayer() else null
        // One program belongs to this pane for as long as it is composed.
        val program = if (sampleable && full.optics && Build.VERSION.SDK_INT >= 33) {
            pane.program ?: GlassOptics.paneProgram()?.also { pane.program = it }
        } else null
        // Made here, under its own API level, for each pass to set as it is drawn.
        val frost = if (Build.VERSION.SDK_INT >= 31) {
            { sigma: Float -> GlassOptics.renderEffect(program, sigma)?.asComposeRenderEffect() }
        } else null
        val rings = if (rim != null) shineRings(outline, density) else null
        val sweep = if (rim != null) sweepStops(size, corners[0]) else null
        // Drawn inside a pass, whose layer holds a margin around the pane: say where the pane is.
        val mask = if (header) {
            Brush.verticalGradient(
                0f to Color.Black, .6f to Color.Black, 1f to Color.Transparent,
                startY = pad.toFloat(), endY = pad + size.height,
            )
        } else null
        onDrawWithContent {
            val plan = GlassOptics.plan(style, dark, glass.ultra, scale.value, tint)
            val lit = light.value.takeIf { it.strength > 0f } ?: press?.glow(size) ?: GlassGlow.None
            val target = backdrop
            val ready = target != null && layer != null && position.value.isSpecified &&
                !target.layer.isReleased && drawContext.canvas.nativeCanvas.isHardwareAccelerated
            // A layer exists only where one can be sampled, API 31 and up.
            val sampled = ready && plan.sampled
            if (sampled) {
                val delta = target.origin - position.value
                val underlay = target.underlay
                val total = IntSize(size.width.toInt() + 2 * pad, size.height.toInt() + 2 * pad)
                val margin = pad.toFloat()
                val sigma = plan.spec.blurDp * density
                val spread = GlassOptics.behindSpreadDp(plan.spec, plan.spec.blurDp) * density
                // A pass draws what lies under the pane into a layer, frosts it and bends it.
                fun pass(through: GraphicsLayer, held: Float, alpha: Float, haze: Boolean) {
                    // The program exists only where the device runs one, API 33 and up.
                    if (Build.VERSION.SDK_INT >= 33) program?.configure(
                        plan, size, corners, density, Offset(margin, margin), lit,
                        if (haze) 0f else spread, held,
                    )
                    through.colorFilter = if (program == null && !header) {
                        ColorFilter.colorMatrix(GlassOptics.colorMatrix(plan.spec))
                    } else null
                    through.record(size = total) {
                        // A list or a shell paints no background of its own: lay the page under it
                        // first, so what the pane reads is what a reader sees.
                        if (popup || header || underlay != null) {
                            if (popup || header) drawRect(base)
                            if (underlay != null && !underlay.layer.isReleased) {
                                val below = underlay.origin - position.value
                                translate(below.x - margin, below.y - margin) { drawLayer(underlay.layer) }
                            }
                        }
                        translate(delta.x - margin, delta.y - margin) { drawLayer(target.layer) }
                        if (mask != null) drawRect(mask, blendMode = BlendMode.DstIn)
                    }
                    through.alpha = alpha
                    through.renderEffect = frost?.invoke(held)
                    translate(-margin, -margin) { drawLayer(through) }
                }
                val haze = hazeLayer != null && plan.hazePass
                if (haze) pass(hazeLayer, plan.spec.hazeBlurDp * density, plan.spec.haze, true)
                pass(layer, sigma, if (haze) 1f - plan.spec.haze else 1f, false)
            }
            if (!header) {
                if (!sampled && popup) drawRect(base)
                if (!sampled || program == null) {
                    // The frost of a device without the program, or of a pane that samples nothing.
                    val lens = if (!sampled && style == GlassStyle.Lens) {
                        fallback.copy(alpha = fallback.alpha * 0.62f * scale.value)
                    } else null
                    drawFrost(plan.spec, outline, thickened = !sampled && style != GlassStyle.Key, lens)
                    if (program == null) {
                        drawGlow(lit)
                        drawShine(plan, rings, sweep)
                    }
                }
            }
            drawContent()
        }
    }
}

/** One program per pane, kept while the pane is composed and through every rebuild of its cache. */
private class GlassPane {
    var program: Refraction.Program? = null
}

/**
 * What a menu or an alert draws around itself: its one shadow before anything, and its graduated
 * line after, both outside the pane's outline, which the clip inside this modifier rounds.
 */
private fun Modifier.glassEdge(shape: Shape, shadow: GlassShadow?, rim: GlassRimSpec?): Modifier =
    drawWithCache {
        val outline = shape.createOutline(size, layoutDirection, this)
        val line = rim?.let {
            val width = GlassOptics.HAIRLINE_DP.dp.toPx()
            val across = min(((outline as? Outline.Rounded)?.roundRect?.topLeftCornerRadius?.x ?: 0f) /
                size.width.coerceAtLeast(1f), 0.4f)
            Triple(
                outline.insetBy(-width / 2f) ?: outline,
                // Stops that meet, at a square corner, are a hard step, which a gradient allows.
                Brush.horizontalGradient(
                    0f to Color.Black.copy(alpha = it.side),
                    across / 4f to Color.Black.copy(alpha = it.corner),
                    across to Color.Black.copy(alpha = it.flat),
                    1f - across to Color.Black.copy(alpha = it.flat),
                    1f - across / 4f to Color.Black.copy(alpha = it.corner),
                    1f to Color.Black.copy(alpha = it.side),
                ),
                Stroke(width),
            )
        }
        onDrawWithContent {
            shadow?.let { drawGlassShadow(outline, it.alpha, it.blurRadiusDp.dp, it.offsetYDp.dp) }
            drawContent()
            line?.let { (path, brush, stroke) -> drawOutline(path, brush, style = stroke) }
        }
    }

/** A pane's one shadow, outside its outline: under translucent glass, one drawn beneath would show through. */
internal fun DrawScope.drawGlassShadow(shape: Outline, alpha: Float, blurRadius: Dp, offsetY: Dp) {
    if (alpha <= 0f || size.isEmpty()) return
    val blur = blurRadius.toPx()
    val reach = offsetY.toPx() + blur * 2f
    val pane = shape.toPath()
    val outside = Path().apply {
        fillType = PathFillType.EvenOdd
        addRect(Rect(-reach, -reach, size.width + reach, size.height + reach))
        addPath(pane)
    }
    val paint = android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG).apply {
        color = android.graphics.Color.argb((alpha * 255f).toInt(), 0, 0, 0)
        // The host's blur radius is not a sigma: BoxShadow.convertRadiusToSigma.
        maskFilter = BlurMaskFilter(blur * 0.57735f + 0.5f, BlurMaskFilter.Blur.NORMAL)
    }
    clipPath(outside) {
        translate(0f, offsetY.toPx()) {
            drawContext.canvas.nativeCanvas.drawPath(pane.asAndroidPath(), paint)
        }
    }
}

internal fun Outline.toPath(): Path = when (this) {
    is Outline.Rectangle -> Path().apply { addRect(rect) }
    is Outline.Rounded -> Path().apply { addRoundRect(roundRect) }
    is Outline.Generic -> path
}

/**
 * The outline moved inward by [d], or outward when [d] is negative. Null for the outline of a
 * path, which has no corners to move, or where nothing would be left.
 */
internal fun Outline.insetBy(d: Float): Outline? = when (this) {
    is Outline.Rectangle -> rect.inflate(-d).takeIf { it.width > 0f && it.height > 0f }
        ?.let { Outline.Rectangle(it) }
    is Outline.Rounded -> Rect(
        roundRect.left + d, roundRect.top + d, roundRect.right - d, roundRect.bottom - d,
    ).takeIf { it.width > 0f && it.height > 0f }?.let { rect ->
        fun corner(radius: CornerRadius) = CornerRadius(max(radius.x - d, 0f), max(radius.y - d, 0f))
        Outline.Rounded(
            RoundRect(
                rect,
                corner(roundRect.topLeftCornerRadius), corner(roundRect.topRightCornerRadius),
                corner(roundRect.bottomRightCornerRadius), corner(roundRect.bottomLeftCornerRadius),
            ),
        )
    }
    is Outline.Generic -> null
}

/** The host's _drawFrost: what stands in for the optics where a pane is not bent and tinted by its program. */
internal fun DrawScope.drawFrost(spec: GlassMaterialSpec, outline: Outline, thickened: Boolean, lens: Color?) {
    val tint = spec.tint
    // The thickening stands in for a frost. A pane filled for itself, a lens that cannot sample,
    // has none to stand in for: under its fill the thickening would only gray it.
    val fill = if (thickened && lens == null) tint.copy(alpha = min(1f, tint.alpha + 0.2f)) else tint
    if (fill.alpha > 0f) drawOutline(outline, SolidColor(fill))
    if (lens != null && lens.alpha > 0f) drawOutline(outline, SolidColor(lens))
    val rimWidth = spec.rimWidthDp.dp.toPx()
    if (spec.rim > 0f && rimWidth > 0f) {
        val specular = Brush.linearGradient(
            0f to Color.White.copy(alpha = spec.rim),
            .5f to Color.White.copy(alpha = spec.rim * 0.15f),
            1f to Color.White.copy(alpha = spec.rim * 0.5f),
        )
        drawOutline(outline.insetBy(rimWidth / 2f) ?: outline, specular, style = Stroke(rimWidth))
    }
    val line = (spec.hairline + spec.sideHairline) / 2f * 0.3f
    val width = GlassOptics.HAIRLINE_DP.dp.toPx()
    if (line > 0f) {
        drawOutline(outline.insetBy(width / 2f) ?: outline, Color.Black.copy(alpha = line), style = Stroke(width))
    }
}

/** The press glow for a pane whose program is not drawing it: light added, never laid over. */
internal fun DrawScope.drawGlow(glow: GlassGlow) {
    if (glow.strength <= 0f || size.isEmpty()) return
    drawRect(
        Brush.radialGradient(
            0f to Color.White.copy(alpha = glow.strength),
            1f to Color.Transparent,
            center = glow.center,
            // The program falls to a third of its strength this far out (exp(-d^2 / reach)).
            radius = max(glow.reachPx, 1f),
        ),
        blendMode = BlendMode.Plus,
    )
    if (glow.wash > 0f) drawRect(Color.White.copy(alpha = glow.strength * glow.wash), blendMode = BlendMode.Plus)
}

internal class ShineRing(val path: Path, val lit: Float)

/** The menu highlight's bands as rings, each from its depth in from the rim to the next band's. */
internal fun shineRings(outline: Outline, density: Float): List<ShineRing>? {
    if (outline is Outline.Generic) return null
    return GlassShine.bands.mapNotNull { (depth, width, lit) ->
        val outer = outline.insetBy(depth * density) ?: return@mapNotNull null
        val path = Path().apply { fillType = PathFillType.EvenOdd; addPath(outer.toPath()) }
        outline.insetBy((depth + width) * density)?.let { path.addPath(it.toPath()) }
        ShineRing(path, lit)
    }
}

/** LiquidGlassRim._sweepStops: where round the pane each turn from the vertical lies, and its share. */
internal fun sweepStops(size: Size, radius: Float): List<Pair<Float, Float>> {
    val turns = GlassShine.turns(size.width, size.height, radius)
    val full = 2.0 * PI
    val raw = buildList {
        turns.asReversed().forEach { (turn, lit) -> add((PI / 2 - turn) / full to lit) }
        turns.drop(1).forEach { (turn, lit) -> add((PI / 2 + turn) / full to lit) }
        turns.asReversed().drop(1).forEach { (turn, lit) -> add((PI * 1.5 - turn) / full to lit) }
        turns.drop(1).forEach { (turn, lit) -> add((PI * 1.5 + turn) / full to lit) }
    }
    // Each run rises from where the last began, and turns that meet share a stop, a hard step.
    // A square corner takes the run a float's rounding of pi past an end, back onto it.
    return raw.map { (stop, lit) -> stop.toFloat().coerceIn(0f, 1f) to lit }
}

/** The menu highlight for a pane whose program is not adding it, as the host's frost paints it. */
internal fun DrawScope.drawShine(plan: GlassPlan, rings: List<ShineRing>?, sweep: List<Pair<Float, Float>>?) {
    val shine = plan.rim?.shine ?: 0f
    if (shine <= 0f || rings == null || sweep == null || size.isEmpty()) return
    val center = Offset(size.width / 2f, size.height / 2f)
    rings.forEachIndexed { index, ring ->
        val alpha = shine * ring.lit
        if (alpha <= 0f) return@forEachIndexed
        drawPath(
            ring.path,
            Brush.sweepGradient(
                *sweep.map { it.first to Color.White.copy(alpha = min(1f, alpha * it.second)) }.toTypedArray(),
                center = center,
            ),
            blendMode = BlendMode.Plus,
        )
    }
}

/** A program for the top bar's feather, kept while the bar is composed. */
private class TopBarPane {
    var program: ProgressiveBlur.Program? = null
}

/**
 * The frost and veil behind a floating top bar, standing in the bar's box and reaching
 * [GlassOptics.TOP_BAR_FADE_OVERFLOW_DP] below it. The blur feathers out to nothing over that
 * reach and the veil with it, so content scrolling under the bar leaves no seam. Without [blur],
 * over a surface that cannot be captured, the veil alone is drawn.
 */
@Composable
fun OmniTopBarBackdrop(modifier: Modifier = Modifier, blur: Boolean = true) {
    val source = LocalGlassBackdrop.current
    val dark = LocalOmniPaletteExtras.current.isDark
    val base = MaterialTheme.colorScheme.background
    val position = remember { mutableStateOf(Offset.Unspecified) }
    val pane = remember { TopBarPane() }
    if (!LocalOmniGlass.current.enabled) return
    val stops = GlassOptics.topBarVeilStops
    val alphas = GlassOptics.topBarVeilAlphas(dark)
    val veil = stops.indices.map { stops[it] to base.copy(alpha = alphas[it]) }.toTypedArray()
    Box(
        modifier.onGloballyPositioned { position.value = it.positionOnScreen() }.drawWithCache {
            val wash = Brush.verticalGradient(*veil)
            val sampleable = blur && source != null && Build.VERSION.SDK_INT >= 31
            val layer = if (sampleable) obtainGraphicsLayer() else null
            val program = if (sampleable && Build.VERSION.SDK_INT >= 33) {
                pane.program ?: GlassOptics.barProgram()?.also { pane.program = it }
            } else null
            // Without the feather's program, on any API, the blur is masked in a second pass.
            val masked = if (sampleable && program == null) obtainGraphicsLayer() else null
            val feather = if (program == null) {
                val steps = 64
                Brush.verticalGradient(
                    *(0..steps).map { step ->
                        val progress = step / steps.toFloat()
                        progress to Color.Black.copy(alpha = GlassOptics.topBarFeather(progress))
                    }.toTypedArray(),
                )
            } else null
            val sigma = GlassOptics.TOP_BAR_BLUR_SIGMA_DP.dp.toPx()
            onDrawWithContent {
                val target = source
                if (layer != null && target != null && Build.VERSION.SDK_INT >= 31 &&
                    position.value.isSpecified && !target.layer.isReleased &&
                    drawContext.canvas.nativeCanvas.isHardwareAccelerated
                ) {
                    val delta = target.origin - position.value
                    layer.record {
                        val underlay = target.underlay
                        if (underlay != null && !underlay.layer.isReleased) {
                            val below = underlay.origin - position.value
                            translate(below.x, below.y) { drawLayer(underlay.layer) }
                        }
                        translate(delta.x, delta.y) { drawLayer(target.layer) }
                    }
                    val frost = RenderEffect.createBlurEffect(sigma, sigma, Shader.TileMode.CLAMP)
                    layer.renderEffect = (if (Build.VERSION.SDK_INT >= 33 && program != null) {
                        program.shader.setFloatUniform("height", size.height)
                        RenderEffect.createChainEffect(program.effect(), frost)
                    } else frost).asComposeRenderEffect()
                    if (masked != null) {
                        masked.record {
                            drawLayer(layer)
                            if (feather != null) drawRect(feather, blendMode = BlendMode.DstIn)
                        }
                        drawLayer(masked)
                    } else drawLayer(layer)
                }
                drawRect(wash)
                drawContent()
            }
        },
    )
}
