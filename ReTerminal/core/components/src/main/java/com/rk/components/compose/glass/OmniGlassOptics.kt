// SPDX-License-Identifier: GPL-3.0-only
// See docs/third-party/flclash-NOTICE.md.
package com.rk.components.compose.glass

import android.graphics.RenderEffect
import android.graphics.RuntimeShader
import android.graphics.Shader
import android.os.Build
import androidx.annotation.RequiresApi
import androidx.compose.runtime.Immutable
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ColorMatrix
import androidx.compose.ui.graphics.lerp
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.max
import kotlin.math.min

/** Lengths are dp, as in the host app's LiquidGlassStyle. */
@Immutable
data class GlassMaterialSpec(
    val tint: Color = Color.Transparent,
    /** How far the tint thickens over content much darker, or if negative much lighter, than it. */
    val contrast: Float = 0f,
    val blurDp: Float = 2.5f,
    /** The share of the backdrop seen through [hazeBlurDp] rather than [blurDp]. */
    val haze: Float = 0f,
    val hazeBlurDp: Float = 0f,
    /** Negative for a raised lens, which reads outward all around its rim. */
    val refractionDp: Float = 60f,
    val bevelDp: Float = 20f,
    val saturation: Float = 1.5f,
    val brightness: Float = 1f,
    val rim: Float = 0.6f,
    val rimWidthDp: Float = 1.3f,
    val rimTail: Float = 0f,
    /** 0 dims [rim] round the ends, 1 as on iOS's controls. */
    val rimFocus: Float = 0f,
    /** The share of [rim] added as light rather than screened toward white. */
    val rimAdded: Float = 0f,
    val endShade: Float = 0f,
    val dispersionDp: Float = 0f,
    val rimBlurDp: Float = 0f,
    val hairline: Float = 0f,
    val hairlineSide: Float? = null,
) {
    /** [hairlineSide], or [hairline] all around when the style has no value for the sides. */
    val sideHairline: Float get() = hairlineSide ?: hairline

    /** Eases in from bare air, as glass materializes by bending, not fading. */
    fun scale(t: Float): GlassMaterialSpec {
        val amount = t.coerceIn(0f, 1f)
        return GlassMaterialSpec(
            tint = tint.copy(alpha = tint.alpha * amount),
            contrast = contrast * amount,
            blurDp = blurDp * amount,
            haze = haze * amount,
            hazeBlurDp = hazeBlurDp,
            refractionDp = refractionDp * amount,
            bevelDp = bevelDp,
            saturation = 1f + (saturation - 1f) * amount,
            brightness = 1f + (brightness - 1f) * amount,
            rim = rim * amount,
            rimWidthDp = rimWidthDp,
            rimTail = rimTail,
            rimFocus = rimFocus,
            rimAdded = rimAdded,
            endShade = endShade * amount,
            dispersionDp = dispersionDp * amount,
            rimBlurDp = rimBlurDp * amount,
            hairline = hairline * amount,
            hairlineSide = hairlineSide?.times(amount),
        )
    }

    /** The standard tier's: no colors parted, and a haze for the whole frost. */
    internal fun standard(): GlassMaterialSpec {
        if (haze == 0f && dispersionDp == 0f) return this
        return copy(
            blurDp = if (haze > 0f) hazeBlurDp else blurDp,
            haze = 0f,
            dispersionDp = 0f,
        )
    }

    companion object {
        private val DarkGlass = Color(0xFF383838)

        fun regular(dark: Boolean): GlassMaterialSpec = if (dark) {
            GlassMaterialSpec(
                tint = DarkGlass.copy(alpha = 0.62f), contrast = -0.4f, saturation = 2.84f,
                rim = 0.28f, rimWidthDp = 1.2f, rimTail = 0.17f, rimFocus = 1f, rimAdded = 0.38f,
                hairlineSide = 0.75f,
            )
        } else {
            GlassMaterialSpec(
                tint = Color(0x8AFDFDFD), contrast = 0.4f, saturation = 2.08f,
                rim = 0.28f, rimWidthDp = 1.2f, rimTail = 0.17f, rimFocus = 1f, rimAdded = 0.38f,
                hairline = 0.25f, hairlineSide = 0.75f,
            )
        }

        fun pill(dark: Boolean): GlassMaterialSpec = if (dark) {
            GlassMaterialSpec(
                tint = DarkGlass.copy(alpha = 0.48f), contrast = -0.4f, blurDp = 0f,
                haze = 0.72f, hazeBlurDp = 15.6f, saturation = 1.925f, rim = 0.35f,
            )
        } else {
            GlassMaterialSpec(
                tint = Color(0x93F4F4F4), contrast = 0.4f, blurDp = 0f,
                haze = 0.72f, hazeBlurDp = 15.6f, saturation = 2.1f, hairline = 0.35f,
            )
        }

        /** Thicker than [regular], for rows that read over anything. Its rim is a [GlassRimSpec]. */
        fun menu(dark: Boolean): GlassMaterialSpec = if (dark) {
            GlassMaterialSpec(
                tint = DarkGlass.copy(alpha = 0.63f), contrast = -0.53f, blurDp = 12f,
                saturation = 1.75f, brightness = 1.8f, rim = 0f,
            )
        } else {
            GlassMaterialSpec(
                tint = Color(0x8CFFFFFF), blurDp = 12f, saturation = 2f, brightness = 1.1f, rim = 0f,
            )
        }

        fun alert(dark: Boolean): GlassMaterialSpec = menu(dark).copy(blurDp = 16f)

        fun tinted(dark: Boolean, color: Color): GlassMaterialSpec = GlassMaterialSpec(
            tint = color.copy(alpha = 0.82f),
            saturation = 1.2f,
            rim = if (dark) 0.14f else 0.2f,
            rimWidthDp = 1.2f,
            rimTail = 0.17f,
            rimFocus = 1f,
            rimAdded = 0.38f,
            hairline = if (dark) 0f else 0.34f,
            hairlineSide = if (dark) 0.73f else 0.5f,
        )

        fun lens(dark: Boolean): GlassMaterialSpec = GlassMaterialSpec(
            tint = Color.Transparent,
            blurDp = 0f,
            refractionDp = -4.3f,
            bevelDp = 5.5f,
            saturation = 1f,
            brightness = if (dark) 1.33f else 1f,
            rim = if (dark) 0.3f else 0.6f,
            rimWidthDp = 1.1f,
            endShade = 0.045f,
            dispersionDp = 6.5f,
            rimBlurDp = 1.5f,
            hairline = 0.42f,
        )

        /**
         * A key cap, which never shows a backdrop through it: a light fill, a faint hairline and a
         * faint top and bottom specular, so a tray of keys reads as one sheet of glass.
         */
        fun key(dark: Boolean): GlassMaterialSpec = if (dark) {
            GlassMaterialSpec(
                tint = Color.White.copy(alpha = 0.085f), blurDp = 0f, saturation = 1f,
                rim = 0.07f, rimWidthDp = 1.1f, hairlineSide = 0.16f,
            )
        } else {
            GlassMaterialSpec(
                tint = Color(0x73E5E7ED), blurDp = 0f, saturation = 1f,
                rim = 0.16f, rimWidthDp = 1.1f, hairline = 0.14f, hairlineSide = 0.34f,
            )
        }

        /** A top bar's veil: the regular frost, bent by nothing and tinted by nothing. */
        internal fun header(dark: Boolean): GlassMaterialSpec = regular(dark).copy(
            tint = Color.Transparent, contrast = 0f, blurDp = 7f, rim = 0f,
            hairline = 0f, hairlineSide = 0f,
        )

        fun lerp(a: GlassMaterialSpec, b: GlassMaterialSpec, t: Float): GlassMaterialSpec {
            fun between(x: Float, y: Float) = x + (y - x) * t
            return GlassMaterialSpec(
                tint = lerp(a.tint, b.tint, t),
                contrast = between(a.contrast, b.contrast),
                blurDp = between(a.blurDp, b.blurDp),
                haze = between(a.haze, b.haze),
                hazeBlurDp = between(a.hazeBlurDp, b.hazeBlurDp),
                refractionDp = between(a.refractionDp, b.refractionDp),
                bevelDp = between(a.bevelDp, b.bevelDp),
                saturation = between(a.saturation, b.saturation),
                brightness = between(a.brightness, b.brightness),
                rim = between(a.rim, b.rim),
                rimWidthDp = between(a.rimWidthDp, b.rimWidthDp),
                rimTail = between(a.rimTail, b.rimTail),
                rimFocus = between(a.rimFocus, b.rimFocus),
                rimAdded = between(a.rimAdded, b.rimAdded),
                endShade = between(a.endShade, b.endShade),
                dispersionDp = between(a.dispersionDp, b.dispersionDp),
                rimBlurDp = between(a.rimBlurDp, b.rimBlurDp),
                hairline = between(a.hairline, b.hairline),
                hairlineSide = between(a.sideHairline, b.sideHairline),
            )
        }
    }
}

/** iOS 27's rim around a menu's or an alert's glass. */
@Immutable
data class GlassRimSpec(
    val side: Float,
    val corner: Float,
    val flat: Float,
    /** Added light, not white laid over: iOS lifts dark and light panes alike. */
    val shine: Float,
) {
    fun scale(t: Float): GlassRimSpec {
        val amount = t.coerceIn(0f, 1f)
        return GlassRimSpec(side * amount, corner * amount, flat * amount, shine * amount)
    }

    companion object {
        fun alert(dark: Boolean) = if (dark) GlassRimSpec(0.75f, 0.1f, 0.03f, 0.22f)
        else GlassRimSpec(0.35f, 0.22f, 0.12f, 0.16f)

        fun menu(dark: Boolean) = if (dark) GlassRimSpec(0.27f, 0.1f, 0.02f, 0.22f)
        else GlassRimSpec(0.25f, 0.15f, 0.09f, 0.16f)
    }
}

/**
 * Light a press casts on a pane, in its coordinates: [strength] at [center], falling off over
 * [reachPx] to [wash] of it across the rest of the pane.
 */
@Immutable
data class GlassGlow(
    val center: Offset = Offset.Zero,
    val strength: Float = 0f,
    val reachPx: Float = 1f,
    val wash: Float = 0f,
) {
    companion object {
        val None = GlassGlow()
    }
}

/** A menu's or an alert's one shadow, measured over white below, above and beside it. */
@Immutable
data class GlassShadow(val alpha: Float, val blurRadiusDp: Float, val offsetYDp: Float) {
    /** The host's blur radius is not a sigma: BoxShadow.convertRadiusToSigma. */
    val sigmaDp: Float get() = blurRadiusDp * 0.57735f + 0.5f
}

/** What a pane needs to look like its [GlassMaterialSpec]. Pure arithmetic, no platform calls. */
internal class GlassPlan(val style: GlassStyle, val spec: GlassMaterialSpec, val rim: GlassRimSpec?) {
    /** The pane bends and tints its backdrop through Refraction's program. */
    val optics = style != GlassStyle.Header && style != GlassStyle.Key

    /** The ultra tier frosts a control's haze and its clear part in two passes. */
    val hazePass = spec.haze > 0f

    /** Nothing is captured for a pane that neither frosts nor bends. */
    val sampled get() = spec.blurDp > 0f || optics
}

internal object GlassOptics {
    /** The dark line around a pane, in dp (kLine in the host's liquid_glass.frag). */
    const val HAIRLINE_DP = 0.67f
    const val TOP_BAR_FADE_OVERFLOW_DP = 16f
    const val TOP_BAR_BLUR_SIGMA_DP = 7f
    const val GLOW_STRENGTH = 0.16f
    const val GLOW_SPREAD = 3f
    const val GLOW_IN_MS = 120
    const val GLOW_OUT_MS = 360

    // Platform seams. Robolectric's native runtime has neither AGSL's `eval` spelling nor
    // createRuntimeShaderEffect, so the unit tests swap both; production never touches either.
    // A dialect takes a device as it finds it, so changing one forgets an earlier failure.
    internal var spell: (String) -> String = { it }
        set(value) {
            field = value
            paneFailed = false
            barFailed = false
        }
    internal var effectOverride: ((RuntimeShader) -> RenderEffect)? = null
    private var paneFailed = false
    private var barFailed = false

    /** Binds a program to the content of the layer it is set on, unless a test has its own. */
    @RequiresApi(33)
    fun shaderEffect(shader: RuntimeShader): RenderEffect =
        effectOverride?.invoke(shader) ?: RenderEffect.createRuntimeShaderEffect(shader, "scene")

    fun menuShadow(dark: Boolean) = GlassShadow(
        alpha = 0.118f * (if (dark) 1.5f else 1f), blurRadiusDp = 29f, offsetYDp = 8f,
    )

    /** Only a menu or an alert casts a shadow; every other pane is shadowless. */
    fun shadow(style: GlassStyle, dark: Boolean): GlassShadow? =
        if (style == GlassStyle.Menu || style == GlassStyle.Alert) menuShadow(dark) else null

    /** Menu and alert glass takes a separate optical rim and outer hairline. */
    fun rim(style: GlassStyle, dark: Boolean): GlassRimSpec? = when (style) {
        GlassStyle.Menu -> GlassRimSpec.menu(dark)
        GlassStyle.Alert -> GlassRimSpec.alert(dark)
        else -> null
    }

    /**
     * The material of [style] on its tier. The standard tier keeps the bend, the saturation, the
     * rim and the hairline: it only lays no colors apart and frosts a haze as one blur.
     */
    fun spec(
        style: GlassStyle,
        dark: Boolean,
        ultra: Boolean,
        scale: Float = 1f,
        /** Replaces the style's tint, keeping its thickness; Tinted has none of its own. */
        tintOverride: Color? = null,
    ): GlassMaterialSpec {
        val full = when (style) {
            GlassStyle.Regular -> GlassMaterialSpec.regular(dark)
            GlassStyle.Control, GlassStyle.Pill -> GlassMaterialSpec.pill(dark)
            GlassStyle.Menu -> GlassMaterialSpec.menu(dark)
            GlassStyle.Alert -> GlassMaterialSpec.alert(dark)
            GlassStyle.Tinted -> GlassMaterialSpec.tinted(dark, tintOverride ?: Color.Transparent)
            GlassStyle.Lens -> GlassMaterialSpec.lens(dark)
            GlassStyle.Key -> GlassMaterialSpec.key(dark)
            GlassStyle.Header -> GlassMaterialSpec.header(dark)
        }.let { material ->
            if (tintOverride != null && style != GlassStyle.Tinted) {
                material.copy(tint = tintOverride.copy(alpha = material.tint.alpha))
            } else material
        }
        val tiered = if (ultra) full else full.standard()
        return if (scale == 1f) tiered else tiered.scale(scale)
    }

    fun plan(
        style: GlassStyle,
        dark: Boolean,
        ultra: Boolean,
        scale: Float = 1f,
        tintOverride: Color? = null,
    ): GlassPlan = GlassPlan(
        style,
        spec(style, dark, ultra, scale, tintOverride),
        rim(style, dark)?.scale(scale),
    )

    /** How far around a pane to capture, so a bend or a frost near its rim never reads a stretched edge. */
    fun capturePadDp(spec: GlassMaterialSpec): Float = min(
        maxOf(spec.bevelDp, abs(spec.refractionDp)) +
            maxOf(spec.blurDp, spec.hazeBlurDp) * 2.07846096908f + spec.dispersionDp,
        48f,
    ).coerceAtLeast(4f)

    /**
     * How far apart sit the taps that read the tint's contrast where the frost is too narrow to
     * read the backdrop once. A wide frost is blurred enough on its own.
     */
    fun behindSpreadDp(spec: GlassMaterialSpec, heldDp: Float): Float =
        if (heldDp >= 8f) 0f else maxOf(spec.blurDp, if (spec.haze > 0f) 4f else 0f)

    /** The top bar's blur at [progress] down its backdrop, from full to none (top_bar_progressive_blur.frag). */
    fun topBarFeather(progress: Float): Float {
        val t = ((progress - 0.18f) / (0.96f - 0.18f)).coerceIn(0f, 1f)
        val smooth = t * t * (3f - 2f * t)
        val mask = 1f - smooth
        return mask * mask * (3f - 2f * mask)
    }

    val topBarVeilStops: List<Float> = listOf(0f, .30f, .52f, .70f, .84f, .94f, 1f)
    private val veilLight = listOf(.96f, .88f, .70f, .44f, .20f, .05f, 0f)
    private val veilDark = listOf(.96f, .88f, .74f, .48f, .22f, .06f, 0f)
    fun topBarVeilAlphas(dark: Boolean): List<Float> = if (dark) veilDark else veilLight

    @RequiresApi(31)
    private fun blur(sigmaPx: Float) =
        RenderEffect.createBlurEffect(sigmaPx, sigmaPx, Shader.TileMode.CLAMP)

    /**
     * What a sampled pass is drawn through on API 31 and up: the platform's blur by [sigmaPx],
     * then, where the device runs it, the pane's program over what the blur left.
     */
    @RequiresApi(31)
    fun renderEffect(program: Refraction.Program?, sigmaPx: Float): RenderEffect? {
        if (Build.VERSION.SDK_INT < 33 || program == null) return blurOrNothing(sigmaPx)
        val optics = program.effect()
        val frost = blurOrNothing(sigmaPx) ?: return optics
        return RenderEffect.createChainEffect(optics, frost)
    }

    @RequiresApi(31)
    private fun blurOrNothing(sigmaPx: Float): RenderEffect? =
        if (sigmaPx > 0f) blur(sigmaPx) else null

    /** The optics a device without the program still gives a frosted pane: its saturation and brightness. */
    fun colorMatrix(spec: GlassMaterialSpec): ColorMatrix {
        val red = 0.2126f * spec.brightness
        val green = 0.7152f * spec.brightness
        val blue = 0.0722f * spec.brightness
        val rest = 1f - spec.saturation
        val kept = spec.saturation * spec.brightness
        return ColorMatrix(
            floatArrayOf(
                red * rest + kept, green * rest, blue * rest, 0f, 0f,
                red * rest, green * rest + kept, blue * rest, 0f, 0f,
                red * rest, green * rest, blue * rest + kept, 0f, 0f,
                0f, 0f, 0f, 1f, 0f,
            ),
        )
    }

    /** A program for one pane on API 33 and up, or null where this device will not run it. */
    @RequiresApi(33)
    fun paneProgram(): Refraction.Program? {
        if (paneFailed) return null
        return try {
            Refraction.Program(RuntimeShader(spell(Refraction.SHADER)))
        } catch (_: RuntimeException) {
            paneFailed = true
            null
        } catch (_: LinkageError) {
            paneFailed = true
            null
        }
    }

    /** The top bar's feather on API 33 and up, or null where this device will not run it. */
    @RequiresApi(33)
    fun barProgram(): ProgressiveBlur.Program? {
        if (barFailed) return null
        return try {
            ProgressiveBlur.Program(RuntimeShader(spell(ProgressiveBlur.SHADER)))
        } catch (_: RuntimeException) {
            barFailed = true
            null
        } catch (_: LinkageError) {
            barFailed = true
            null
        }
    }

    /**
     * The filter of a pane's main pass on API 31 and up, or null when the pane takes nothing from
     * its backdrop: a key cap anywhere, or a lens on a device that cannot run its program.
     */
    @RequiresApi(31)
    fun filter(
        style: GlassStyle,
        ultra: Boolean,
        dark: Boolean,
        size: Size,
        radius: Float,
        density: Float,
        scale: Float = 1f,
        tintOverride: Color? = null,
    ): RenderEffect? {
        val material = plan(style, dark, ultra, scale, tintOverride)
        val sigma = material.spec.blurDp * density
        if (!material.optics || Build.VERSION.SDK_INT < 33) return blurOrNothing(sigma)
        val program = (if (Build.VERSION.SDK_INT >= 33) paneProgram() else null)
            ?: return blurOrNothing(sigma)
        program.configure(material, size, floatArrayOf(radius, radius, radius, radius), density, Offset.Zero, GlassGlow.None, 0f)
        return renderEffect(program, sigma)
    }
}
/**
 * The host's liquid_glass.frag for a rounded pane whose backdrop is recorded into a layer. The
 * platform blurs first where it can, so `scene` already holds the style's frost, or its haze; the
 * program bends, tints, lights and lines what it is given. One program belongs to one pane: its
 * uniforms are read when the frame is drawn, not when it is recorded.
 */
@RequiresApi(33)
internal object Refraction {
    const val SHADER = """
        uniform shader scene;
        // The pane's top left where its layer starts, which may hold a margin around it.
        uniform float2 origin;
        uniform float2 extent;
        // Corner radii: top left, top right, bottom right, bottom left.
        uniform float4 uCorners;
        // The line's width, the bevel, the frost sigma scene already holds.
        uniform float4 uA;
        // Refraction depth, saturation, brightness, how much a lens's rounded ends darken.
        uniform float4 uB;
        // Straight alpha.
        uniform float4 uTint;
        // Highlight along the top and bottom of the rim, how far it fades, and two shares.
        uniform float4 uC;
        // The highlight's share added as light rather than screened, the line at the ends, how far
        // the color channels part along the rim, and the frost sigma the rim adds.
        uniform float4 uD;
        // The line at the sides, the contrast, how far in a lens's ends darken, the tail's reach.
        uniform float4 uE;
        // How far in the channels part and where they close, the glow's wash, a behind sample's spread.
        uniform float4 uF;
        // Glow center, glow strength, how far it reaches.
        uniform float4 uGlow;
        // A menu's highlight (GlassRimSpec): light added at eight turns from the vertical through
        // the center, rising from 0 to a right angle, and across bands inward from the rim.
        uniform float4 uShineTurns[2];
        uniform float4 uShineLit[2];
        uniform float4 uShineEnds[3];
        uniform float4 uShineShares[3];

        const float3 kLuma = float3(0.2126, 0.7152, 0.0722);
        // The most the line takes off a channel of the backdrop.
        const float kLineCap = 0.298;
        // 1.2 times the engine's kernel reach, which on a Vogel disc fits its blur best.
        const float kFrostReach = 2.07846096908;
        const float kGoldenAngle = 2.39996322973;

        // The engine's Gaussian of a frost sigma past what scene holds, read on a Vogel disc.
        // Only a rim's narrow blur gets here, so one count of taps serves.
        half4 frost16(float2 center, float reach, float falloff) {
            float decay = exp(-falloff / 16.0);
            float weight = sqrt(decay);
            float2 turn = float2(cos(kGoldenAngle), sin(kGoldenAngle));
            float2 ray = float2(1.0, 0.0);
            half4 sum = half4(0.0);
            float total = 0.0;
            for (int i = 0; i < 16; i++) {
                float spread = sqrt((float(i) + 0.5) / 16.0);
                sum += scene.eval(center + ray * reach * spread) * half(weight);
                total += weight;
                weight *= decay;
                ray = float2(ray.x * turn.x - ray.y * turn.y, ray.x * turn.y + ray.y * turn.x);
            }
            return sum / half(total);
        }

        half4 frosted(float2 at, float sigma) {
            float rest = sqrt(max(sigma * sigma - uA.z * uA.z, 0.0));
            float reach = (rest - 0.5) * kFrostReach;
            if (reach <= 0.0) {
                return scene.eval(at);
            }
            float ratio = reach / rest;
            return frost16(at, reach, 0.5 * ratio * ratio);
        }

        // Its taps sit a frost apart, so that a glyph passing under one point does not
        // flicker the tint. A wide frost is blurred enough to read once.
        half4 behind(float2 at) {
            if (uF.w > 0.0) {
                float2 s = float2(uF.w, -uF.w);
                return 0.25 * (scene.eval(at + s.xx) + scene.eval(at + s.yy)
                    + scene.eval(at + s.xy) + scene.eval(at + s.yx));
            }
            return scene.eval(at);
        }

        // The highlight's bands over depths a to b in from the rim, on average.
        float shineAcross(float a, float b) {
            float sum = 0.0;
            float start = 0.0;
            for (int i = 0; i < 3; i++) {
                float4 ends = uShineEnds[i];
                float4 starts = float4(start, ends.xyz);
                sum += dot(uShineShares[i],
                    max(min(float4(b), ends) - max(float4(a), starts), 0.0));
                start = ends.w;
            }
            return sum / max(b - a, 1e-4);
        }

        // The highlight's brightness a turn from the vertical.
        float shineAround(float turn) {
            float4 startTurns = uShineTurns[0];
            float4 lastTurns = uShineTurns[1];
            float4 startLit = uShineLit[0];
            float4 lastLit = uShineLit[1];
            float4 firstEnds = float4(startTurns.yzw, lastTurns.x);
            float3 lastEnds = lastTurns.yzw;
            float4 firstRise = float4(startLit.yzw, lastLit.x) - startLit;
            float3 lastRise = lastLit.yzw - lastLit.xyz;
            return startLit.x
                + dot(firstRise, clamp(
                    (turn - startTurns) / max(firstEnds - startTurns, 1e-5), 0.0, 1.0))
                + dot(lastRise, clamp(
                    (turn - lastTurns.xyz) / max(lastEnds - lastTurns.xyz, 1e-5), 0.0, 1.0));
        }

        float3 straight(half4 color) {
            return float3(color.rgb) / max(float(color.a), 1e-4);
        }

        half4 main(float2 point) {
            float2 local = point - origin;
            float2 centered = local - extent;
            float halfMinor = min(extent.x, extent.y);
            // Each quadrant keeps to its own corner's circle, where a clip may round it less.
            float2 side = step(0.0, centered);
            float radius = min(
                mix(mix(uCorners.x, uCorners.y, side.x), mix(uCorners.w, uCorners.z, side.x), side.y),
                halfMinor);
            float2 q = abs(centered) - extent + radius;
            float2 outer = max(q, float2(0.0));
            float inset = max(radius - length(outer) - min(max(q.x, q.y), 0.0), 0.0);
            float2 normal = q.x > 0.0 && q.y > 0.0 ? normalize(outer)
                : (q.x > q.y ? float2(1.0, 0.0) : float2(0.0, 1.0));
            normal *= sign(centered);
            float edge = inset;

            bool lens = uB.x < 0.0;
            float bevel = max(min(uA.y, halfMinor * 0.5), 1e-3);
            float rise = 1.0 - clamp(inset / bevel, 0.0, 1.0);
            float2 shift;
            if (lens) {
                // A raised lens reads outward along its normal all around, by nothing at the rim
                // and its full depth a bevel in, easing off toward the middle.
                shift = normal * -uB.x * smoothstep(0.0, bevel, inset)
                    * (1.0 - smoothstep(bevel, halfMinor, inset));
            } else {
                // A bevel of circular profile, fitted to small panes.
                float depth = min(uB.x, halfMinor) * (1.0 - sqrt(max(1.0 - rise * rise, 0.0)));
                shift = -normal * depth;
            }

            float frost = uA.z + uD.w * rise * rise;
            half4 base = frosted(point + shift, frost);
            if (uD.z > 0.0 && inset < uF.x) {
                // Red parts from blue along the normal's mirror image, narrowing from the rim.
                float2 part = normal.yx * 0.5 * uD.z
                    * (0.6 + 0.4 * abs(normal.y) * max(1.0 - inset / uF.y, 0.0))
                    * (1.0 - smoothstep(uF.y, uF.x, inset));
                half4 red = frosted(point + shift + part, frost);
                half4 blue = frosted(point + shift - part, frost);
                base = half4(red.r, base.g, blue.b, max(base.a, max(red.a, blue.a)));
            }
            float alpha = float(base.a);
            float3 color = straight(base);
            color = mix(float3(dot(color, kLuma)), color, uB.y) * uB.z;
            color *= 1.0 - uB.w * abs(normal.x) * exp(-inset / uE.z);

            // The tint thickens over content that would clash with what sits on the glass.
            float clash = 0.0;
            if (uE.y != 0.0) {
                half4 around = behind(origin + extent)
                    + behind(origin + extent * float2(0.4, 0.6))
                    + behind(origin + extent * float2(1.6, 0.6))
                    + behind(origin + extent * float2(0.4, 1.4))
                    + behind(origin + extent * float2(1.6, 1.4));
                float behindLuma = dot(straight(around * 0.2), kLuma);
                clash = clamp(
                    (sign(uE.y) * (dot(uTint.rgb, kLuma) - behindLuma) - 0.3) / 0.5, 0.0, 1.0);
            }
            float cover = uTint.a + (1.0 - uTint.a) * clash * abs(uE.y);
            float coverage = alpha * (1.0 - cover) + cover;
            float3 glass = color * alpha * (1.0 - cover) + uTint.rgb * cover;

            // iOS lights the top and bottom of its glass just inside the line: on its tab bar the
            // light fades round the rounded ends, on its controls far faster. A tail reaches
            // further than the band. All screened toward white but for the share added as light.
            float within = max(edge - uA.x, 0.0);
            float facing;
            if (lens) {
                facing = smoothstep(0.65, 0.95, abs(normal.y));
            } else {
                float rise2 = normal.y * normal.y;
                float rise4 = rise2 * rise2;
                float rise16 = rise4 * rise4 * rise4 * rise4;
                facing = mix(rise2, 0.5 * rise2 * abs(normal.y) * (1.0 + rise16), uC.w);
            }
            float band = clamp(1.0 - within / max(uC.y, 1e-3), 0.0, 1.0);
            float tail = clamp(1.0 - max(inset - uA.x, 0.0) / uE.w, 0.0, 1.0);
            float shine = min(uC.x * facing * mix(band, tail, uC.z), 1.0);
            glass += (float3(coverage) - (1.0 - uD.x) * glass) * shine;

            // iOS 27 outlines its glass with a dark line over the backdrop at its outermost
            // pixels, darkest at the sides.
            float line = clamp(uA.x - edge + 0.5, 0.0, 1.0);
            float across = abs(normal.x);
            float darken = mix(uD.y, uE.x, across * across * across);
            if ((uD.y > 0.0 || uE.x > 0.0) && line > 0.0) {
                half4 raw = scene.eval(point);
                float3 under = straight(raw);
                float3 dark = max(under - kLineCap, 0.22 * under);
                glass = mix(glass, mix(under, dark, darken), line);
                coverage = mix(coverage, float(raw.a), line);
            }

            float2 toGlow = local - uGlow.xy;
            float reach = max(uGlow.w * uGlow.w, 1.0);
            glass += uGlow.z * coverage * mix(exp(-dot(toGlow, toGlow) / reach), 1.0, uF.z);

            // A pixel the rim crosses takes the bands it covers.
            if (uShineLit[0].x > 0.0 && edge < uShineEnds[2].w + 1.0) {
                float turn = atan(abs(centered.x), abs(centered.y));
                glass += coverage * shineAround(turn) * shineAcross(max(edge - 0.5, 0.0), edge + 0.5);
            }

            return half4(min(glass, float3(coverage)), coverage);
        }
    """

    class Program internal constructor(val shader: RuntimeShader) {
        /**
         * Wraps the shader as set. Its uniforms are not known to follow a change made after it is
         * created, so this is called again for every frame whose uniforms differ from the last.
         */
        fun effect(): RenderEffect = GlassOptics.shaderEffect(shader)

        /**
         * Sets the pane's material for the frame about to be drawn. [originPx] is the pane's top
         * left where its layer starts, which sits inside the layer when a margin is captured.
         */
        fun configure(
            plan: GlassPlan,
            size: Size,
            corners: FloatArray,
            density: Float,
            originPx: Offset,
            glow: GlassGlow,
            behindSpreadPx: Float,
            heldSigmaPx: Float = plan.spec.blurDp * density,
        ) {
            val spec = plan.spec
            val tint = spec.tint
            shader.setFloatUniform("origin", floatArrayOf(originPx.x, originPx.y))
            shader.setFloatUniform("extent", floatArrayOf(size.width / 2f, size.height / 2f))
            shader.setFloatUniform("uCorners", corners)
            shader.setFloatUniform(
                "uA", floatArrayOf(GlassOptics.HAIRLINE_DP * density, spec.bevelDp * density, heldSigmaPx, 0f),
            )
            shader.setFloatUniform(
                "uB",
                floatArrayOf(spec.refractionDp * density, spec.saturation, spec.brightness, spec.endShade),
            )
            shader.setFloatUniform("uTint", floatArrayOf(tint.red, tint.green, tint.blue, tint.alpha))
            shader.setFloatUniform(
                "uC",
                floatArrayOf(spec.rim, max(spec.rimWidthDp * density, 0.5f), spec.rimTail, spec.rimFocus),
            )
            shader.setFloatUniform(
                "uD",
                floatArrayOf(
                    spec.rimAdded, spec.hairline, spec.dispersionDp * density, spec.rimBlurDp * density,
                ),
            )
            shader.setFloatUniform(
                "uE", floatArrayOf(spec.sideHairline, spec.contrast, 3f * density, 4.5f * density),
            )
            shader.setFloatUniform("uF", floatArrayOf(10f * density, 7f * density, glow.wash, behindSpreadPx))
            shader.setFloatUniform(
                "uGlow", floatArrayOf(glow.center.x, glow.center.y, glow.strength, max(glow.reachPx, 1f)),
            )
            val shine = GlassShine.uniforms(plan.rim, size, max(corners[0], corners[1]), density)
            shader.setFloatUniform("uShineTurns", shine.turns)
            shader.setFloatUniform("uShineLit", shine.lit)
            shader.setFloatUniform("uShineEnds", shine.ends)
            shader.setFloatUniform("uShineShares", shine.shares)
        }
    }

}

/**
 * LiquidGlassRim's highlight: where it lights around the rim, and across what bands inward.
 * Pure arithmetic, unlike the program it configures: a pane without one paints it as rings.
 */
internal object GlassShine {
    // In corner radii from the corner of the bounds, toward the side and down from the top.
    private val around = listOf(
        Triple(1.53f, 0f, 0.68f), Triple(1f, 0f, 0.48f), Triple(0.3f, 0.3f, 0.38f),
        Triple(0f, 1f, 0.17f), Triple(0f, 1.5f, 0.07f), Triple(0f, 2f, 0.03f),
    )

    /** Depth, width and share of each band inward from the rim. */
    val bands = listOf(
        Triple(0f, 1f / 3, 1f), Triple(1f / 3, 1f / 3, 0.7f), Triple(2f / 3, 1f / 3, 0.47f),
        Triple(1f, 2f / 3, 0.18f), Triple(5f / 3, 2f / 3, 0.12f), Triple(7f / 3, 2f / 3, 0.085f),
        Triple(3f, 2f / 3, 0.065f), Triple(11f / 3, 2f / 3, 0.045f), Triple(13f / 3, 2f / 3, 0.035f),
    )
    const val SLOTS = 12
    private const val TURNS = 8

    class Uniforms(val turns: FloatArray, val lit: FloatArray, val ends: FloatArray, val shares: FloatArray)

    val none = Uniforms(FloatArray(TURNS), FloatArray(TURNS), FloatArray(SLOTS), FloatArray(SLOTS))

    /**
     * The turns, in radians from the vertical through the center, at which the light steps,
     * and its share at each. A corner that meets a long side lights further around the ends.
     */
    fun turns(width: Float, height: Float, radius: Float): List<Pair<Float, Float>> {
        val round = min(max(0f, radius), min(width, height) / 2f)
        val halfWidth = width / 2f
        val halfHeight = height / 2f
        val turns = mutableListOf(0f to 1f)
        for ((along, down, lit) in around) {
            val turn = atan2(
                halfWidth - min(along * round, halfWidth),
                halfHeight - min(down * round, halfHeight),
            )
            turns.add(max(turns.last().first, turn) to lit)
        }
        turns.add((PI / 2).toFloat() to 0f)
        return turns
    }

    fun uniforms(rim: GlassRimSpec?, size: Size, radius: Float, density: Float): Uniforms {
        if (rim == null || rim.shine <= 0f) return none
        val turns = turns(size.width, size.height, radius)
        val ends = bands.map { (depth, width, _) -> (depth + width) * density }
        return Uniforms(
            turns.map { it.first }.toFloatArray(),
            turns.map { rim.shine * it.second }.toFloatArray(),
            List(SLOTS) { ends[min(it, ends.lastIndex)] }.toFloatArray(),
            List(SLOTS) { if (it < bands.size) bands[it].third else 0f }.toFloatArray(),
        )
    }
}

/** The stepless feather under a floating top bar (top_bar_progressive_blur.frag). */
@RequiresApi(33)
internal object ProgressiveBlur {
    const val SHADER = """
        uniform shader scene;
        uniform float height;

        // A vertical feather over a blurred backdrop: opaque at the top, exactly transparent
        // before the bottom edge, so the frost ramps down to nothing with no visible seam.
        half4 main(float2 point) {
            float progress = clamp(point.y / max(height, 1.0), 0.0, 1.0);
            float mask = 1.0 - smoothstep(0.18, 0.96, progress);
            mask = mask * mask * (3.0 - 2.0 * mask);
            return scene.eval(point) * half(mask);
        }
    """

    class Program internal constructor(val shader: RuntimeShader) {
        /** As Refraction.Program.effect: made again whenever its uniforms change. */
        fun effect(): RenderEffect = GlassOptics.shaderEffect(shader)
    }
}
