#version 320 es
precision highp float;

#include <flutter/runtime_effect.glsl>

uniform vec2 u_size;
uniform sampler2D u_texture;
uniform float u_bar_height;

out vec4 frag_color;

// Single-tap stepless vertical feather mask composed over Impeller's native
// downsampled Gaussian `ImageFilter.blur`. Outputs premultiplied RGBA whose
// alpha eases smoothly from 1.0 at the top down to exact 0.0 before the
// bottom clip boundary (`u_bar_height`), letting `BackdropFilter` composite
// (`BlendMode.srcOver`) a seamless progressive frost at a fraction of the
// GPU memory bandwidth of multi-pass full-resolution fragment blurs.
void main() {
  vec2 safeSize = max(u_size, vec2(1.0));
  vec2 frag = FlutterFragCoord().xy;
  vec2 uv = frag / safeSize;

  float effectiveHeight = max(min(u_bar_height, safeSize.y), 1.0);
  float progress = clamp(frag.y / effectiveHeight, 0.0, 1.0);

#ifdef IMPELLER_TARGET_OPENGLES
  uv.y = 1.0 - uv.y;
#endif

  float mask = 1.0 - smoothstep(0.18, 0.96, progress);
  mask = mask * mask * (3.0 - 2.0 * mask);

  vec4 blurred = texture(u_texture, clamp(uv, vec2(0.0), vec2(1.0)));
  frag_color = blurred * mask;
}
