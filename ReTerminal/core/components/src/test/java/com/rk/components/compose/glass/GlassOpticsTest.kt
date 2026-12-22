package com.rk.components.compose.glass

import android.graphics.Bitmap
import android.graphics.BitmapShader
import android.graphics.LinearGradient
import android.graphics.Picture
import android.graphics.RenderEffect
import android.graphics.RuntimeShader
import android.graphics.Shader
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.RoundRect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Canvas
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.Outline
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.graphics.drawscope.CanvasDrawScope
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import kotlin.math.abs

@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [34], manifest = Config.NONE)
class GlassOpticsTest {
    private val size = Size(120f, 120f)
    private val density = 3f
    private val circle = floatArrayOf(60f, 60f, 60f, 60f)

    @Before
    fun speakTheDialectOfThisRuntime() {
        // This native runtime spells a child shader's sample `sample(shader, uv)` and has no
        // createRuntimeShaderEffect. Only those two platform seams are swapped: the programs,
        // the uniforms and the tier logic above them are the production path.
        GlassOptics.spell = { it.replace("scene.eval(", "sample(scene, ") }
        GlassOptics.effectOverride = { RenderEffect.createBlurEffect(0f, 0f, Shader.TileMode.CLAMP) }
    }

    @After
    fun restoreTheDialect() {
        GlassOptics.spell = { it }
        GlassOptics.effectOverride = null
    }

    private fun filter(style: GlassStyle, ultra: Boolean, dark: Boolean = false) =
        GlassOptics.filter(style, ultra, dark, size, 60f, density)

    private fun paint(width: Int = 120, height: Int = 120, setup: android.graphics.Paint.() -> Unit): Bitmap {
        val picture = Picture()
        picture.beginRecording(width, height).drawPaint(android.graphics.Paint().apply(setup))
        picture.endRecording()
        return Bitmap.createBitmap(picture, width, height, Bitmap.Config.ARGB_8888)
    }

    /** The production program, set for [plan] exactly as a pane sets it before drawing. */
    private fun program(plan: GlassPlan, backdrop: Shader, corners: FloatArray, glow: GlassGlow): Shader {
        val shader = RuntimeShader(GlassOptics.spell(Refraction.SHADER))
        Refraction.Program(shader).configure(plan, size, corners, density, Offset.Zero, glow, 0f)
        shader.setInputShader("scene", backdrop)
        return shader
    }

    /** A pane over [backdrop] in [style] on its tier, with [change] applied to its material. */
    private fun pane(
        style: GlassStyle,
        backdrop: Shader,
        ultra: Boolean = true,
        dark: Boolean = false,
        glow: GlassGlow = GlassGlow.None,
        corners: FloatArray = circle,
        change: (GlassMaterialSpec) -> GlassMaterialSpec = { it },
    ): Bitmap {
        val base = GlassOptics.plan(style, dark, ultra)
        return paint { shader = program(GlassPlan(style, change(base.spec), base.rim), backdrop, corners, glow) }
    }

    private fun solid(argb: Int) = BitmapShader(
        Bitmap.createBitmap(intArrayOf(argb), 1, 1, Bitmap.Config.ARGB_8888),
        Shader.TileMode.CLAMP, Shader.TileMode.CLAMP,
    )

    /** [colors] spread from the left edge of the pane to the right one. */
    private fun ramp(vararg colors: Int) =
        LinearGradient(0f, 0f, 120f, 0f, colors, null, Shader.TileMode.CLAMP)

    private fun Bitmap.red(x: Int, y: Int) = android.graphics.Color.red(getPixel(x, y))
    private fun Bitmap.green(x: Int, y: Int) = android.graphics.Color.green(getPixel(x, y))
    private fun Bitmap.blue(x: Int, y: Int) = android.graphics.Color.blue(getPixel(x, y))

    // ---- The program, one effect at a time, over a backdrop it can be checked against ----

    @Test
    fun raisedLensRefractsAColorRamp() {
        // A raised lens reads outward all around its rim: darker at the left, brighter at the
        // right, and unchanged in the middle, where nothing bends.
        val backdrop = ramp(0xFF000000.toInt(), 0xFFFFFFFF.toInt())
        val image = pane(GlassStyle.Lens, backdrop)
        val plain = paint { shader = backdrop }
        assertTrue(image.red(20, 60) < plain.red(20, 60))
        assertTrue(image.red(100, 60) > plain.red(100, 60))
        assertEquals(plain.getPixel(60, 60), image.getPixel(60, 60))
    }

    @Test
    fun lensPartsColorsOnlyOnTheUltraTier() {
        // Red sits at the left of the ramp and blue at the right. Parting them across the rim
        // sends each channel toward its own end, splitting a gray edge into warm and cool; the
        // standard tier must not part them, and the middle never parts on either tier.
        val backdrop = ramp(0xFFFF0000.toInt(), 0xFF0000FF.toInt())
        val ultra = pane(GlassStyle.Lens, backdrop, ultra = true)
        val standard = pane(GlassStyle.Lens, backdrop, ultra = false)
        assertTrue("red: ${ultra.red(60, 8)} vs ${standard.red(60, 8)}", ultra.red(60, 8) > standard.red(60, 8) + 8)
        assertTrue("blue: ${ultra.blue(60, 8)} vs ${standard.blue(60, 8)}", ultra.blue(60, 8) > standard.blue(60, 8) + 8)
        assertEquals(standard.getPixel(60, 60), ultra.getPixel(60, 60))
    }

    @Test
    fun regularGlassBendsAndSaturatesOnBothTiers() {
        val backdrop = ramp(0xFF808080.toInt(), 0xFF00FF00.toInt())
        for (ultra in listOf(true, false)) {
            val glass = pane(GlassStyle.Regular, backdrop, ultra = ultra)

            // Saturation pushes green away from the gray it is mixed with.
            val flat = pane(GlassStyle.Regular, backdrop, ultra = ultra) { it.copy(saturation = 1f) }
            assertTrue("ultra=$ultra: ${glass.green(60, 60)} vs ${flat.green(60, 60)}", glass.green(60, 60) > flat.green(60, 60) + 8)

            // The bevel reads from further in. A 40dp pane takes only a 10dp bevel, as the host's
            // shader fits one to a small pane, so the bend shows nearest the edge: 2px in.
            val unbent = pane(GlassStyle.Regular, backdrop, ultra = ultra) { it.copy(refractionDp = 0f) }
            assertTrue("ultra=$ultra: ${glass.green(2, 60)} vs ${unbent.green(2, 60)}", glass.green(2, 60) > unbent.green(2, 60) + 8)
            // Where the bevel ends, nothing bends.
            assertEquals(unbent.getPixel(60, 60), glass.getPixel(60, 60))
        }
    }

    @Test
    fun lineDarkensOnlyTheOutermostPixels() {
        val white = solid(0xFFFFFFFF.toInt())
        val light = pane(GlassStyle.Regular, white)
        // The line takes most off a channel at the sides, less along the top and bottom.
        assertTrue("${light.red(0, 60)} vs ${light.red(5, 60)}", light.red(0, 60) < light.red(5, 60) - 40)
        assertTrue("${light.red(60, 0)} vs ${light.red(60, 5)}", light.red(60, 0) < light.red(60, 5) - 8)
        assertTrue(light.red(0, 60) < light.red(60, 0))
        // Two pixels in, a hairline's width and more, the glass is already clear of it.
        assertTrue(light.red(5, 60) > 250)
        // The dark theme keeps the line at the sides and has none along the top and bottom:
        // there its outermost pixels show the backdrop as it is.
        val dark = pane(GlassStyle.Regular, white, dark = true)
        assertTrue("${dark.red(0, 60)} vs ${light.red(0, 60)}", abs(dark.red(0, 60) - light.red(0, 60)) <= 1)
        assertTrue(dark.red(60, 0) > 250)
    }

    @Test
    fun pressGlowsFromWhereItIsPressed() {
        val gray = solid(0xFF808080.toInt())
        // The reach of a press on a 120px pane: its height over the square root of two.
        val glow = GlassGlow(Offset(30f, 30f), strength = 0.16f, reachPx = 120f / 1.41421356f)
        val lit = pane(GlassStyle.Regular, gray, glow = glow)
        val unlit = pane(GlassStyle.Regular, gray)
        // Two points inside the pane's rounded rim: under the pointer, and as far from it as
        // the pane reaches.
        assertTrue("${lit.red(30, 30)} vs ${lit.red(80, 100)}", lit.red(30, 30) > lit.red(80, 100) + 20)
        assertTrue(lit.red(80, 100) > unlit.red(80, 100) + 8)
        assertTrue(abs(unlit.red(30, 30) - unlit.red(80, 100)) <= 1)
        assertTrue(abs(lit.red(30, 30) - unlit.red(30, 30) - 41) <= 2)
    }

    @Test
    fun menuAddsItsShineAtTheTopAndBottom() {
        val gray = solid(0xFF808080.toInt())
        val corners = floatArrayOf(24f, 24f, 24f, 24f)
        val full = GlassOptics.plan(GlassStyle.Menu, dark = false, ultra = true)
        val lit = pane(GlassStyle.Menu, gray, corners = corners)
        // The same menu with its rim taken away: what was lost is what the shine added.
        val bare = GlassPlan(GlassStyle.Menu, full.spec, null)
        val unshone = paint { shader = program(bare, gray, corners, GlassGlow.None) }
        assertTrue("${lit.red(60, 1)} vs ${unshone.red(60, 1)}", lit.red(60, 1) > unshone.red(60, 1) + 15)
        // Round the sides the light has faded out.
        assertTrue(abs(lit.red(1, 60) - unshone.red(1, 60)) <= 1)
        assertEquals(0.16f, full.rim?.shine ?: 0f, 0f)
    }

    // ---- What a pane asks the platform for ----

    @Test
    fun standardAndUnsupportedFiltersRetainFrost() {
        assertNotNull(filter(GlassStyle.Alert, ultra = true))
        // The standard tier keeps the bend on a device that can run it, so a lens, which has no
        // frost to fall back on, still takes a filter.
        assertNotNull(filter(GlassStyle.Lens, ultra = false))
        assertNotNull(filter(GlassStyle.Pill, ultra = false))
        assertNotNull(filter(GlassStyle.Control, ultra = false))
        assertNotNull(filter(GlassStyle.Regular, ultra = false))
        // A key cap never samples its backdrop, on any device.
        assertNull(filter(GlassStyle.Key, ultra = true))
    }

    @Test
    fun aDeviceThatCannotRunTheProgramFrostsWithoutBending() {
        // This runtime rejects the shipped spelling, as a device without a working runtime
        // shader would: the pane keeps its frost and loses only its optics.
        GlassOptics.spell = { it }
        assertNotNull(filter(GlassStyle.Alert, ultra = true))
        assertNotNull(filter(GlassStyle.Regular, ultra = true))
        assertNull(filter(GlassStyle.Lens, ultra = true))
        assertNull(filter(GlassStyle.Lens, ultra = false))
    }

    @Test
    @Config(sdk = [32])
    fun preShaderDeviceUsesBlurAndSkipsRefraction() {
        assertNull(filter(GlassStyle.Lens, ultra = true))
        assertNotNull(filter(GlassStyle.Regular, ultra = true))
    }

    // ---- The material ----

    @Test
    fun scaleEasesOpticsInFromBareAir() {
        val full = GlassMaterialSpec(
            tint = Color(0x80FF8000), contrast = -0.4f, blurDp = 3f, haze = 0.5f, hazeBlurDp = 9f,
            refractionDp = -5f, bevelDp = 6f, saturation = 2f, brightness = 1.2f, rim = 0.3f,
            rimWidthDp = 1.1f, rimTail = 0.2f, rimFocus = 1f, rimAdded = 0.4f, endShade = 0.05f,
            dispersionDp = 4f, rimBlurDp = 1.5f, hairline = 0.25f, hairlineSide = 0.75f,
        )
        assertEquals(full, full.scale(1f))
        assertEquals(full, full.scale(2f))
        val bare = full.scale(-1f)
        assertEquals(bare, full.scale(0f))
        val half = full.scale(0.5f)

        // Linear: half of each is half way, at every step.
        for (amount in listOf(0f, 0.25f, 0.5f, 0.75f, 1f)) {
            val scaled = full.scale(amount)
            assertEquals(0.5019608f * amount, scaled.tint.alpha, 1e-6f)
            assertEquals(-0.4f * amount, scaled.contrast, 0f)
            assertEquals(3f * amount, scaled.blurDp, 0f)
            assertEquals(0.5f * amount, scaled.haze, 0f)
            assertEquals(-5f * amount, scaled.refractionDp, 0f)
            assertEquals(0.05f * amount, scaled.endShade, 0f)
            assertEquals(4f * amount, scaled.dispersionDp, 0f)
            assertEquals(1.5f * amount, scaled.rimBlurDp, 0f)
            assertEquals(0.25f * amount, scaled.hairline, 0f)
            assertEquals(0.75f * amount, scaled.sideHairline, 0f)
            assertEquals(0.3f * amount, scaled.rim, 0f)
        }
        assertEquals(full.tint.alpha / 2f, half.tint.alpha, 1e-6f)
        assertEquals(-2.5f, half.refractionDp, 0f)
        // About rest, as a material eases rather than a number scales.
        assertEquals(1.5f, half.saturation, 0f)
        assertEquals(1.1f, half.brightness, 0f)

        // Bare air: nothing left to see and no bend at all.
        assertEquals(0f, bare.tint.alpha, 0f)
        assertEquals(0f, bare.rim, 0f)
        assertEquals(0f, bare.refractionDp, 0f)
        assertEquals(0f, bare.sideHairline, 0f)
        assertEquals(1f, bare.saturation, 0f)
        assertEquals(1f, bare.brightness, 0f)

        // The shape of the glass is its own: none of these change as it materializes.
        for (scaled in listOf(full.scale(0f), full.scale(0.25f), half, bare)) {
            assertEquals(6f, scaled.bevelDp, 0f)
            assertEquals(1.1f, scaled.rimWidthDp, 0f)
            assertEquals(9f, scaled.hazeBlurDp, 0f)
            assertEquals(0.2f, scaled.rimTail, 0f)
            assertEquals(1f, scaled.rimFocus, 0f)
            assertEquals(0.4f, scaled.rimAdded, 0f)
        }
    }

    @Test
    fun standardTierKeepsTheBendAndFrostsAHazeAsOneBlur() {
        val pill = GlassMaterialSpec.pill(dark = false)
        val standard = pill.standard()
        assertEquals(15.6f, standard.blurDp, 0f)
        assertEquals(0f, standard.haze, 0f)
        assertEquals(0f, standard.dispersionDp, 0f)
        assertEquals(pill.refractionDp, standard.refractionDp, 0f)
        assertEquals(pill.saturation, standard.saturation, 0f)
        assertEquals(pill.rim, standard.rim, 0f)
        assertEquals(pill.sideHairline, standard.sideHairline, 0f)

        val lens = GlassMaterialSpec.lens(dark = false)
        assertEquals(0f, lens.standard().dispersionDp, 0f)
        assertEquals(lens.refractionDp, lens.standard().refractionDp, 0f)
        assertEquals(lens.saturation, lens.standard().saturation, 0f)
        assertEquals(lens.hairline, lens.standard().hairline, 0f)

        // Nothing to lay apart or fold in: regular glass is the same glass on either tier.
        val regular = GlassMaterialSpec.regular(dark = false)
        assertSame(regular, regular.standard())
    }

    @Test
    fun stylesMatchTheHostApp() {
        fun material(style: GlassStyle, dark: Boolean = false, ultra: Boolean = true, tint: Color? = null) =
            GlassOptics.spec(style, dark, ultra, tintOverride = tint)

        val regular = material(GlassStyle.Regular)
        assertEquals(0x8AFDFDFD.toInt(), regular.tint.toArgb())
        assertEquals(0.4f, regular.contrast, 0f)
        assertEquals(2.5f, regular.blurDp, 0f)
        assertEquals(60f, regular.refractionDp, 0f)
        assertEquals(20f, regular.bevelDp, 0f)
        assertEquals(2.08f, regular.saturation, 0f)
        assertEquals(1f, regular.brightness, 0f)
        assertEquals(0.28f, regular.rim, 0f)
        assertEquals(1.2f, regular.rimWidthDp, 0f)
        assertEquals(0.17f, regular.rimTail, 0f)
        assertEquals(1f, regular.rimFocus, 0f)
        assertEquals(0.38f, regular.rimAdded, 0f)
        assertEquals(0.25f, regular.hairline, 0f)
        assertEquals(0.75f, regular.sideHairline, 0f)
        assertEquals(0f, regular.dispersionDp, 0f)
        assertEquals(0f, regular.haze, 0f)

        val night = material(GlassStyle.Regular, dark = true)
        assertEquals(0x9E383838.toInt(), night.tint.toArgb())
        assertEquals(-0.4f, night.contrast, 0f)
        assertEquals(2.84f, night.saturation, 0f)
        assertEquals(0f, night.hairline, 0f)
        assertEquals(0.75f, night.sideHairline, 0f)

        for (style in listOf(GlassStyle.Control, GlassStyle.Pill)) {
            val pill = material(style)
            assertEquals(0x93F4F4F4.toInt(), pill.tint.toArgb())
            assertEquals(0.4f, pill.contrast, 0f)
            assertEquals(0f, pill.blurDp, 0f)
            assertEquals(0.72f, pill.haze, 0f)
            assertEquals(15.6f, pill.hazeBlurDp, 0f)
            assertEquals(2.1f, pill.saturation, 0f)
            assertEquals(0.6f, pill.rim, 0f)
            assertEquals(1.3f, pill.rimWidthDp, 0f)
            assertEquals(0.35f, pill.hairline, 0f)
            assertEquals(0.35f, pill.sideHairline, 0f)
            assertEquals(0x7A383838, material(style, dark = true).tint.toArgb())
            assertEquals(1.925f, material(style, dark = true).saturation, 0f)
            assertEquals(0.35f, material(style, dark = true).rim, 0f)
            assertEquals(0f, material(style, dark = true).sideHairline, 0f)
        }

        val menu = material(GlassStyle.Menu)
        assertEquals(0x8CFFFFFF.toInt(), menu.tint.toArgb())
        assertEquals(0f, menu.contrast, 0f)
        assertEquals(12f, menu.blurDp, 0f)
        assertEquals(2f, menu.saturation, 0f)
        assertEquals(1.1f, menu.brightness, 0f)
        assertEquals(0f, menu.rim, 0f)
        assertEquals(0xA1383838.toInt(), material(GlassStyle.Menu, dark = true).tint.toArgb())
        assertEquals(-0.53f, material(GlassStyle.Menu, dark = true).contrast, 0f)
        assertEquals(1.75f, material(GlassStyle.Menu, dark = true).saturation, 0f)
        assertEquals(1.8f, material(GlassStyle.Menu, dark = true).brightness, 0f)
        assertEquals(menu.copy(blurDp = 16f), material(GlassStyle.Alert))
        assertEquals(menu.copy(blurDp = 16f), material(GlassStyle.Alert, ultra = false))

        val tinted = material(GlassStyle.Tinted, tint = Color(0xFF2C7FEB))
        assertEquals(0xD12C7FEB.toInt(), tinted.tint.toArgb())
        assertEquals(0f, tinted.contrast, 0f)
        assertEquals(2.5f, tinted.blurDp, 0f)
        assertEquals(1.2f, tinted.saturation, 0f)
        assertEquals(0.2f, tinted.rim, 0f)
        assertEquals(1.2f, tinted.rimWidthDp, 0f)
        assertEquals(0.17f, tinted.rimTail, 0f)
        assertEquals(1f, tinted.rimFocus, 0f)
        assertEquals(0.38f, tinted.rimAdded, 0f)
        assertEquals(0.34f, tinted.hairline, 0f)
        assertEquals(0.5f, tinted.sideHairline, 0f)
        assertEquals(0.14f, material(GlassStyle.Tinted, dark = true, tint = Color.Blue).rim, 0f)
        assertEquals(0f, material(GlassStyle.Tinted, dark = true, tint = Color.Blue).hairline, 0f)
        assertEquals(0.73f, material(GlassStyle.Tinted, dark = true, tint = Color.Blue).sideHairline, 0f)

        val lens = material(GlassStyle.Lens)
        assertEquals(0, lens.tint.toArgb())
        assertEquals(0f, lens.blurDp, 0f)
        assertEquals(-4.3f, lens.refractionDp, 0f)
        assertEquals(5.5f, lens.bevelDp, 0f)
        assertEquals(1f, lens.saturation, 0f)
        assertEquals(1f, lens.brightness, 0f)
        assertEquals(0.6f, lens.rim, 0f)
        assertEquals(1.1f, lens.rimWidthDp, 0f)
        assertEquals(0.045f, lens.endShade, 0f)
        assertEquals(6.5f, lens.dispersionDp, 0f)
        assertEquals(1.5f, lens.rimBlurDp, 0f)
        assertEquals(0.42f, lens.hairline, 0f)
        assertEquals(0.42f, lens.sideHairline, 0f)
        assertEquals(1.33f, material(GlassStyle.Lens, dark = true).brightness, 0f)
        assertEquals(0.3f, material(GlassStyle.Lens, dark = true).rim, 0f)

        // An override keeps a style's thickness; Tinted has none of its own to keep.
        val red = material(GlassStyle.Regular, tint = Color.Red)
        assertEquals(0xFFFF0000.toInt() and 0x00FFFFFF, red.tint.toArgb() and 0x00FFFFFF)
        assertEquals(regular.tint.alpha, red.tint.alpha, 1e-4f)
        // 82%, as near as a Color keeps it: Compose packs an sRGB color's channels into 8 bits,
        // where the host's 0.82 keeps double precision. The difference is a tenth of a level.
        assertEquals(0.82f, tinted.tint.alpha, 0.001f)
    }

    @Test
    fun rimsMatchTheHostApp() {
        assertEquals(GlassRimSpec(0.35f, 0.22f, 0.12f, 0.16f), GlassOptics.rim(GlassStyle.Alert, dark = false))
        assertEquals(GlassRimSpec(0.75f, 0.1f, 0.03f, 0.22f), GlassOptics.rim(GlassStyle.Alert, dark = true))
        assertEquals(GlassRimSpec(0.25f, 0.15f, 0.09f, 0.16f), GlassOptics.rim(GlassStyle.Menu, dark = false))
        assertEquals(GlassRimSpec(0.27f, 0.1f, 0.02f, 0.22f), GlassOptics.rim(GlassStyle.Menu, dark = true))
        for (style in listOf(GlassStyle.Regular, GlassStyle.Control, GlassStyle.Pill, GlassStyle.Lens, GlassStyle.Key, GlassStyle.Tinted, GlassStyle.Header)) {
            assertNull(style.name, GlassOptics.rim(style, dark = false))
        }
        assertEquals(GlassRimSpec(0.2f, 0.1f, 0.05f, 0.08f), GlassRimSpec(0.4f, 0.2f, 0.1f, 0.16f).scale(0.5f))
        assertEquals(GlassRimSpec(0.4f, 0.2f, 0.1f, 0.16f), GlassRimSpec(0.4f, 0.2f, 0.1f, 0.16f).scale(3f))
    }

    // ---- Shadows, veils and feathers ----

    @Test
    fun onlyAMenuOrAnAlertCastsAShadow() {
        val light = GlassShadow(alpha = 0.118f, blurRadiusDp = 29f, offsetYDp = 8f)
        for (style in GlassStyle.entries) {
            val shadow = GlassOptics.shadow(style, dark = false)
            if (style == GlassStyle.Menu || style == GlassStyle.Alert) assertEquals(style.name, light, shadow)
            else assertNull(style.name, shadow)
        }
        assertEquals(0.177f, GlassOptics.menuShadow(dark = true).alpha, 1e-6f)
        assertEquals(29f, GlassOptics.menuShadow(dark = true).blurRadiusDp, 0f)
        assertEquals(8f, GlassOptics.menuShadow(dark = true).offsetYDp, 0f)
        // BoxShadow.convertRadiusToSigma: 29 * 0.57735 + 0.5.
        assertEquals(17.24315f, light.sigmaDp, 0.001f)
    }

    @Test
    fun topBarVeilMatchesTheHostApp() {
        assertEquals(listOf(0f, .30f, .52f, .70f, .84f, .94f, 1f), GlassOptics.topBarVeilStops)
        assertEquals(listOf(.96f, .88f, .70f, .44f, .20f, .05f, 0f), GlassOptics.topBarVeilAlphas(dark = false))
        assertEquals(listOf(.96f, .88f, .74f, .48f, .22f, .06f, 0f), GlassOptics.topBarVeilAlphas(dark = true))
        assertEquals(16f, GlassOptics.TOP_BAR_FADE_OVERFLOW_DP, 0f)
        assertEquals(7f, GlassOptics.TOP_BAR_BLUR_SIGMA_DP, 0f)
    }

    @Test
    fun topBarFeatherIsFullThenEasesSmoothlyToNothing() {
        val feather = GlassOptics::topBarFeather
        for (progress in listOf(0f, 0.09f, 0.18f)) assertEquals(progress.toString(), 1f, feather(progress), 0f)
        for (progress in listOf(0.96f, 0.99f, 1f, 1.5f)) assertEquals(progress.toString(), 0f, feather(progress), 1e-6f)

        // It only ever falls.
        var previous = 1f
        for (step in 0..2000) {
            val value = feather(step / 2000f)
            assertTrue("step $step", value <= previous)
            previous = value
        }

        // Smoothly: its slope is nothing at either end and never leaps between neighbours.
        val steps = 4000
        val slope = (1..steps).map { (feather(it / steps.toFloat()) - feather((it - 1) / steps.toFloat())) * steps }
        assertEquals(0f, slope[0], 1e-4f)
        assertEquals(0f, slope.last(), 1e-5f)
        val steepestLeap = slope.zipWithNext { a, b -> abs(b - a) }.max()
        assertTrue("slope leaps by $steepestLeap", steepestLeap < 0.02f)

        // A double smoothstep turns about the middle of its run: what it keeps on one side
        // it has let go of on the other.
        assertEquals(0.5f, feather(0.57f), 1e-6f)
        for (offset in listOf(0.05f, 0.15f, 0.3f, 0.39f)) {
            assertEquals(1f, feather(0.57f - offset) + feather(0.57f + offset), 1e-5f)
        }
    }

    @Test
    fun topBarProgramFeathersAsItsCurveDoes() {
        // The program's own mask, read back off a backdrop it cannot change: a flat white.
        val height = 240
        val shader = RuntimeShader(GlassOptics.spell(ProgressiveBlur.SHADER))
        shader.setFloatUniform("height", floatArrayOf(height.toFloat()))
        shader.setInputShader("scene", solid(0xFFFFFFFF.toInt()))
        val image = paint(8, height) { this.shader = shader }
        for (y in 0 until height) {
            val progress = (y + 0.5f) / height
            val alpha = android.graphics.Color.alpha(image.getPixel(4, y)) / 255f
            assertEquals("row $y", GlassOptics.topBarFeather(progress), alpha, 0.012f)
        }
        assertEquals(255, android.graphics.Color.alpha(image.getPixel(4, 0)))
        assertEquals(0, android.graphics.Color.alpha(image.getPixel(4, height - 1)))
    }

    // ---- The drawing a pane falls back to, on a device without its program ----

    /** A blank surface at 3x, as the pane's own canvas, with the pane's drawing run on it. */
    private fun surface(block: DrawScope.() -> Unit): Bitmap {
        val image = ImageBitmap(240, 240)
        CanvasDrawScope().draw(Density(3f), LayoutDirection.Ltr, Canvas(image), Size(240f, 240f), block)
        return image.asAndroidBitmap()
    }

    private fun rounded(radius: Float, left: Float = 20f, top: Float = 20f, right: Float = 220f, bottom: Float = 220f) =
        Outline.Rounded(RoundRect(Rect(left, top, right, bottom), CornerRadius(radius)))

    private fun Bitmap.alpha(x: Int, y: Int) = android.graphics.Color.alpha(getPixel(x, y))

    private fun bounds(outline: Outline.Rounded) = outline.roundRect.let {
        Rect(it.left, it.top, it.right, it.bottom)
    }

    @Test
    fun sweepStopsRunOnceAroundThePaneHoweverItIsShaped() {
        for (width in listOf(40f, 120f, 400f, 2000f)) for (height in listOf(24f, 120f, 900f)) {
            for (radius in listOf(0f, 4f, minOf(width, height) / 4f, minOf(width, height) / 2f, 500f)) {
                val stops = sweepStops(Size(width, height), radius)
                val where = "${width}x$height r=$radius"
                // Top, round once, back to the top: the first turn and the last share the top.
                assertEquals(where, 0f, stops.first().first, 0f)
                assertEquals(where, 1f, stops.last().first, 0f)
                assertTrue(where, stops.zipWithNext().all { (a, b) -> a.first <= b.first })
                assertTrue(where, stops.all { it.first in 0f..1f && it.second in 0f..1f })
                assertEquals(where, 29, stops.size)
            }
        }
        // A pane is lit at its top and bottom, dark round its sides. A sweep starts at three
        // o'clock and turns clockwise: right, bottom, left, top, back to right.
        val stops = sweepStops(Size(400f, 300f), 24f)
        fun share(at: Float) = stops.minBy { abs(it.first - at) }.second
        assertEquals(0f, share(0f), 1e-3f)
        assertEquals(1f, share(0.25f), 1e-3f)
        assertEquals(0f, share(0.5f), 1e-3f)
        assertEquals(1f, share(0.75f), 1e-3f)
        assertEquals(0f, share(1f), 1e-3f)
    }

    @Test
    fun outlinesMoveInwardWithoutLosingTheirCorners() {
        val pane = rounded(60f)
        val inner = pane.insetBy(30f) as Outline.Rounded
        assertEquals(Rect(50f, 50f, 190f, 190f), bounds(inner))
        assertEquals(30f, inner.roundRect.topLeftCornerRadius.x, 0f)
        // Outward, by a negative amount, a corner grows with its sides.
        val outer = pane.insetBy(-10f) as Outline.Rounded
        assertEquals(Rect(10f, 10f, 230f, 230f), bounds(outer))
        assertEquals(70f, outer.roundRect.topLeftCornerRadius.x, 0f)
        // A radius never goes below nothing, and a pane never inverts.
        assertEquals(0f, (pane.insetBy(70f) as Outline.Rounded).roundRect.topLeftCornerRadius.x, 0f)
        assertNull(pane.insetBy(101f))
        assertNull(Outline.Rectangle(Rect(0f, 0f, 10f, 10f)).insetBy(6f))
        // A path outline has no corners to move.
        assertNull(Outline.Generic(Path()).insetBy(1f))
        // Nine bands reach 5dp in; a path, which cannot be inset, shines not at all.
        assertEquals(9, shineRings(pane, 3f)?.size)
        assertNull(shineRings(Outline.Generic(Path()), 3f))
        for (ring in shineRings(pane, 3f)!!) assertTrue(ring.lit > 0f)
    }

    @Test
    fun shadowFallsOutsideThePaneAndNeverInsideIt() {
        // A pane in the middle of its node: whatever the shadow does under the pane must not
        // show through the glass, so nothing at all is drawn there.
        val image = surface { drawGlassShadow(rounded(24f, 60f, 60f, 180f, 180f), alpha = 0.6f, blurRadius = 10.dp, offsetY = 8.dp) }
        assertEquals(0, image.alpha(120, 120))
        assertEquals(0, image.alpha(70, 70))
        // Below the pane, where the shadow is cast.
        assertTrue("${image.alpha(120, 195)}", image.alpha(120, 195) > 40)
        // And to the side, weaker, as a shadow thrown downward would be.
        assertTrue(image.alpha(190, 120) > 0)
        // Far from it, nothing.
        assertEquals(0, image.alpha(4, 4))
        assertEquals(0, image.alpha(236, 236))
    }

    @Test
    fun frostStandsInForOpticsATintThickenedOnlyWhereNothingIsFrosted() {
        val material = GlassMaterialSpec.regular(dark = false)
        fun pane(thickened: Boolean) = surface { drawFrost(material, rounded(40f), thickened, null) }
        assertEquals(138, pane(false).alpha(120, 120))
        assertEquals(189, pane(true).alpha(120, 120))
        // A key cap shows no backdrop by design, so its fill is the whole of its glass.
        // Its caller never asks for the thickening: there is no frost of its own to stand in for.
        val key = surface { drawFrost(GlassMaterialSpec.key(dark = false), rounded(14f), thickened = false, null) }
        assertEquals(115, key.alpha(120, 120))
        // A lens that cannot sample is filled for it, as a white thumb would be.
        val lens = surface { drawFrost(GlassMaterialSpec.lens(dark = false), rounded(80f), true, Color.White.copy(alpha = 0.62f)) }
        assertEquals(158, lens.alpha(120, 120))
    }

    @Test
    fun shineLiftsTheTopAndBottomOfAMenuHoweverItIsRounded() {
        val floor = Color(0xFF808080)
        val menu = GlassOptics.plan(GlassStyle.Menu, dark = false, ultra = true)
        for (radius in listOf(24f, 100f)) {
            val outline = rounded(radius)
            val rings = shineRings(outline, 3f)!!
            val sweep = sweepStops(Size(200f, 200f), radius)
            val plain = surface { drawRect(floor) }
            val lit = surface {
                drawRect(floor)
                drawShine(menu, rings, sweep)
            }
            val top = android.graphics.Color.red(lit.getPixel(120, 22)) - android.graphics.Color.red(plain.getPixel(120, 22))
            assertTrue("r=$radius lifts the top by $top", top > 8)
            // On a rounded rectangle the light has faded out by the sides.
            if (radius < 100f) {
                val side = android.graphics.Color.red(lit.getPixel(22, 120)) - android.graphics.Color.red(plain.getPixel(22, 120))
                assertTrue("r=$radius leaves the side alone by $side", abs(side) <= 1)
            }
        }
    }

    @Test
    fun glowAddsLightAtThePointerAndNothingFarFromIt() {
        val floor = Color(0xFF808080)
        val glow = GlassGlow(Offset(60f, 60f), strength = 0.16f, reachPx = 240f / 1.41421356f)
        val plain = surface { drawRect(floor) }
        val lit = surface {
            drawRect(floor)
            drawGlow(glow)
        }
        val at = android.graphics.Color.red(lit.getPixel(60, 60)) - android.graphics.Color.red(plain.getPixel(60, 60))
        val far = android.graphics.Color.red(lit.getPixel(230, 230)) - android.graphics.Color.red(plain.getPixel(230, 230))
        assertTrue("$at", at in 38..44)
        assertTrue("$far", far >= 0 && far < at / 4)
    }
}
