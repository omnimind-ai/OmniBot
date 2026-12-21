// SPDX-License-Identifier: GPL-3.0-only
// See docs/third-party/flclash-NOTICE.md.
package com.rk.components.compose.glass

import android.graphics.RenderEffect
import android.graphics.RuntimeShader
import android.graphics.Shader
import android.os.Build
import androidx.annotation.RequiresApi
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.asComposeRenderEffect

/** Geometry in device pixels. Only the backdrop goes through this filter, never the foreground. */
@RequiresApi(31)
internal object GlassOptics {
    fun filter(
        style: GlassStyle,
        ultra: Boolean,
        dark: Boolean,
        size: Size,
        radius: Float,
        density: Float,
    ): androidx.compose.ui.graphics.RenderEffect? {
        val blur = when (style) {
            GlassStyle.Regular -> 2.5f
            GlassStyle.Control -> 10f
            GlassStyle.Header -> 7f
            GlassStyle.Menu -> 12f
            GlassStyle.Alert -> 16f
            GlassStyle.Key, GlassStyle.Lens -> 0f
        } * density
        val frost = if (blur > 0f) RenderEffect.createBlurEffect(blur, blur, Shader.TileMode.CLAMP) else null
        if (!ultra || Build.VERSION.SDK_INT < 33 || style == GlassStyle.Header) {
            return frost?.asComposeRenderEffect()
        }
        val optics = try {
            Refraction.filter(style, dark, size, radius, density)
        } catch (_: IllegalArgumentException) {
            return frost?.asComposeRenderEffect()
        } catch (_: LinkageError) {
            return frost?.asComposeRenderEffect()
        }
        return (if (frost == null) optics else RenderEffect.createChainEffect(optics, frost))
            .asComposeRenderEffect()
    }
}

/** The same circular bevel and raised switch lens as the host shader, sampled from a cropped layer. */
@RequiresApi(33)
internal object Refraction {
    const val SHADER = """
        uniform shader scene;
        uniform float2 extent;
        uniform float4 optics;
        uniform float2 light;

        half4 main(float2 point) {
            float2 p = point - extent;
            float halfMinor = min(extent.x, extent.y);
            float radius = min(optics.x, halfMinor);
            float2 q = abs(p) - extent + radius;
            float2 outer = max(q, float2(0.0));
            float inset = max(radius - length(outer) - min(max(q.x, q.y), 0.0), 0.0);
            float2 n = q.x > 0.0 && q.y > 0.0 ? normalize(outer)
                : (q.x > q.y ? float2(1.0, 0.0) : float2(0.0, 1.0));
            n *= sign(p);
            float bevel = max(min(optics.y, halfMinor * 0.5), 0.001);
            float rise = 1.0 - clamp(inset / bevel, 0.0, 1.0);
            float shift = -min(optics.z, halfMinor) * (1.0 - sqrt(max(1.0 - rise * rise, 0.0)));
            if (optics.z < 0.0) {
                shift = -optics.z * smoothstep(0.0, bevel, inset)
                      * (1.0 - smoothstep(bevel, halfMinor, inset));
            }
            float2 pos = point + n * shift;
            half4 base = scene.eval(pos);
            if (optics.z < 0.0 && rise > 0.0) {
                float2 split = n.yx * light.y * rise;
                base.r = scene.eval(pos + split).r;
                base.b = scene.eval(pos - split).b;
            }
            float luma = dot(base.rgb, float3(0.2126, 0.7152, 0.0722));
            float3 color = mix(float3(luma), base.rgb, optics.w) * light.x;
            return half4(clamp(color, float3(0.0), float3(base.a)), base.a);
        }
    """

    fun filter(style: GlassStyle, dark: Boolean, size: Size, radius: Float, density: Float): RenderEffect {
        val shader = RuntimeShader(SHADER)
        configure(shader, style, dark, size, radius, density)
        return RenderEffect.createRuntimeShaderEffect(shader, "scene")
    }

    fun configure(
        shader: RuntimeShader,
        style: GlassStyle,
        dark: Boolean,
        size: Size,
        radius: Float,
        density: Float,
    ) {
        val lens = style == GlassStyle.Lens
        val menu = style == GlassStyle.Menu || style == GlassStyle.Alert
        val saturation = when {
            lens -> 1f
            menu -> if (dark) 1.75f else 2f
            style == GlassStyle.Control -> if (dark) 1.925f else 2.1f
            else -> if (dark) 2.84f else 2.08f
        }
        shader.setFloatUniform("extent", floatArrayOf(size.width / 2, size.height / 2))
        shader.setFloatUniform(
            "optics", floatArrayOf(
                radius, (if (lens) 5.5f else 20f) * density,
                (if (lens) -4.3f else 60f) * density, saturation,
            ),
        )
        val brightness = when {
            lens && dark -> 1.33f
            menu -> if (dark) 1.8f else 1.1f
            else -> 1f
        }
        shader.setFloatUniform("light", floatArrayOf(brightness, 3.25f * density))
    }
}
