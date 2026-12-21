package com.rk.components.compose.glass

import android.graphics.Bitmap
import android.graphics.Color
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Picture
import android.graphics.RuntimeShader
import android.graphics.Shader
import androidx.compose.ui.geometry.Size
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [34], manifest = Config.NONE)
class GlassOpticsTest {
    private fun filter(style: GlassStyle, ultra: Boolean) =
        GlassOptics.filter(style, ultra, dark = false, Size(120f, 120f), radius = 60f, density = 3f)

    @Test
    fun raisedLensRefractsAColorRamp() {
        // This native test runtime uses Skia's older child sampler spelling and lacks
        // createRuntimeShaderEffect. Exercise the shader directly with a recorded gradient.
        val program = Refraction.SHADER.replace("scene.eval(", "sample(scene, ")
        val shader = RuntimeShader(program)
        Refraction.configure(shader, GlassStyle.Lens, false, Size(120f, 120f), 60f, 3f)
        val ramp = LinearGradient(0f, 0f, 120f, 0f, Color.BLACK, Color.WHITE, Shader.TileMode.CLAMP)
        shader.setInputShader("scene", ramp)
        fun render(effect: Shader): Bitmap {
            val picture = Picture()
            picture.beginRecording(120, 120).drawPaint(Paint().apply { this.shader = effect })
            picture.endRecording()
            return Bitmap.createBitmap(picture, 120, 120, Bitmap.Config.ARGB_8888)
        }
        val image = render(shader)
        val plain = render(ramp)
        assertTrue(Color.red(image.getPixel(20, 60)) < Color.red(plain.getPixel(20, 60)))
        assertTrue(Color.red(image.getPixel(100, 60)) > Color.red(plain.getPixel(100, 60)))
        assertEquals(plain.getPixel(60, 60), image.getPixel(60, 60))
    }

    @Test
    fun standardAndUnsupportedFiltersRetainFrost() {
        assertNotNull(filter(GlassStyle.Alert, ultra = true))
        assertNull(filter(GlassStyle.Lens, ultra = false))
        assertNotNull(filter(GlassStyle.Control, ultra = false))
    }

    @Test
    @Config(sdk = [32])
    fun preShaderDeviceUsesBlurAndSkipsRefraction() {
        assertNull(filter(GlassStyle.Lens, ultra = true))
        assertNotNull(filter(GlassStyle.Regular, ultra = true))
    }
}
