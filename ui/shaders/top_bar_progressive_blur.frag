#version 320 es
precision highp float;

#include <flutter/runtime_effect.glsl>

uniform vec2 u_size;
uniform sampler2D u_texture;
uniform float u_max_radius;
uniform vec2 u_direction;
uniform float u_bar_height;

out vec4 frag_color;

// One-dimensional separable Gaussian pass (29 taps: center + 14 symmetric
// pairs). Composing horizontal and vertical passes produces a stepless
// progressive blur whose radius eases smoothly to exact 0.0 before the bottom
// edge of the bar (`u_bar_height`), regardless of whether Impeller binds a
// full-screen backdrop texture or a clipped layer texture.
void main() {
  vec2 safeSize = max(u_size, vec2(1.0));
  vec2 frag = FlutterFragCoord().xy;
  vec2 uv = frag / safeSize;

  // Measure vertical progress against the bar's actual physical height rather
  // than the full backdrop texture height so the blur ramps steplessly from
  // max at the top to exact 0.0 before the ClipRect boundary.
  float effectiveHeight = max(min(u_bar_height, safeSize.y), 1.0);
  float progress = clamp(frag.y / effectiveHeight, 0.0, 1.0);

#ifdef IMPELLER_TARGET_OPENGLES
  uv.y = 1.0 - uv.y;
#endif

  float t = 1.0 - smoothstep(0.15, 0.96, progress);
  float radius = u_max_radius * t * sqrt(max(t, 0.0));

  vec2 baseUv = clamp(uv, vec2(0.0), vec2(1.0));
  if (radius < 0.05) {
    frag_color = texture(u_texture, baseUv);
  } else {
    vec2 stepUv = (u_direction * (radius / 14.0)) / safeSize;
    vec4 acc = texture(u_texture, baseUv);
    float totalWeight = 1.0;

    for (int i = 1; i <= 14; i++) {
      float norm = float(i) / 14.0;
      float weight = exp(-3.25 * norm * norm);
      vec2 delta = stepUv * float(i);
      vec2 uvPos = clamp(uv + delta, vec2(0.001), vec2(0.999));
      vec2 uvNeg = clamp(uv - delta, vec2(0.001), vec2(0.999));
      acc += (texture(u_texture, uvPos) + texture(u_texture, uvNeg)) * weight;
      totalWeight += 2.0 * weight;
    }

    frag_color = acc / totalWeight;
  }
}
