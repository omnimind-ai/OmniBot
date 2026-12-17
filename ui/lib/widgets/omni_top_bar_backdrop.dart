import 'dart:async';
import 'dart:ui' as ui;

import 'package:flutter/material.dart';
import 'package:ui/theme/theme_context.dart';

/// Shared stepless progressive frosted blur and smooth surface veil behind
/// floating top bars (`OmniRootToolbar`, `CommonAppBar`, `HomeSearchHeader`).
///
/// On Impeller, composes horizontal and vertical separable variable-radius
/// Gaussian passes (29 x 29 = 841 effective taps) parameterized by the bar's
/// physical pixel height so the blur ramps smoothly from max at the top down
/// to exact `0.0` before the bottom clip edge — zero horizontal seam and zero
/// sparse-tap ghosting. On backends without `ImageFilter.shader` support (or
/// before the shader finishes loading), falls back to the seamless gradient
/// veil alone.
class OmniTopBarBackdrop extends StatefulWidget {
  const OmniTopBarBackdrop({super.key});

  /// Extra distance below the toolbar height over which the stepless blur and
  /// veil feather smoothly down to fully transparent.
  static const double fadeOverflow = 16;

  static const String _shaderAsset = 'shaders/top_bar_progressive_blur.frag';
  static const double _maxBlurRadiusDp = 8.0;

  static ui.FragmentProgram? _program;
  static Future<void>? _loading;
  static final _listeners = <VoidCallback>{};

  static void _ensureLoaded() {
    if (!ui.ImageFilter.isShaderFilterSupported) return;
    if (_program != null || _loading != null) return;
    _loading = ui.FragmentProgram.fromAsset(_shaderAsset)
        .then((program) {
          _program = program;
          for (final listener in List<VoidCallback>.of(_listeners)) {
            listener();
          }
        })
        .catchError((Object _) {
          // Keep the seamless gradient-only fallback if shader loading fails.
        });
  }

  @override
  State<OmniTopBarBackdrop> createState() => _OmniTopBarBackdropState();
}

class _OmniTopBarBackdropState extends State<OmniTopBarBackdrop> {
  ui.FragmentShader? _horizontalShader;
  ui.FragmentShader? _verticalShader;

  @override
  void initState() {
    super.initState();
    OmniTopBarBackdrop._listeners.add(_handleShaderReady);
    OmniTopBarBackdrop._ensureLoaded();
    _syncShaders();
  }

  void _handleShaderReady() {
    if (!mounted) return;
    setState(_syncShaders);
  }

  void _syncShaders() {
    final program = OmniTopBarBackdrop._program;
    if (program == null || _horizontalShader != null) return;
    _horizontalShader = program.fragmentShader();
    _verticalShader = program.fragmentShader();
  }

  @override
  void dispose() {
    OmniTopBarBackdrop._listeners.remove(_handleShaderReady);
    _horizontalShader?.dispose();
    _verticalShader?.dispose();
    super.dispose();
  }

  @override
  Widget build(BuildContext context) {
    final palette = context.omniPalette;
    final isDark = context.isDarkTheme;
    final base = palette.pageBackground;
    final veil = DecoratedBox(
      decoration: BoxDecoration(
        gradient: LinearGradient(
          begin: Alignment.topCenter,
          end: Alignment.bottomCenter,
          stops: const [0.0, 0.30, 0.52, 0.70, 0.84, 0.94, 1.0],
          colors: [
            base.withValues(alpha: 0.96),
            base.withValues(alpha: 0.88),
            base.withValues(alpha: isDark ? 0.74 : 0.70),
            base.withValues(alpha: isDark ? 0.48 : 0.44),
            base.withValues(alpha: isDark ? 0.22 : 0.20),
            base.withValues(alpha: isDark ? 0.06 : 0.05),
            base.withValues(alpha: 0.0),
          ],
        ),
      ),
    );

    final horizontal = _horizontalShader;
    final vertical = _verticalShader;
    if (horizontal == null ||
        vertical == null ||
        !ui.ImageFilter.isShaderFilterSupported) {
      return veil;
    }

    final dpr = MediaQuery.devicePixelRatioOf(context);
    final maxRadiusPx = OmniTopBarBackdrop._maxBlurRadiusDp * dpr;
    return LayoutBuilder(
      builder: (context, constraints) {
        final barHeightPx = constraints.maxHeight.isFinite
            ? constraints.maxHeight * dpr
            : 120.0 * dpr;
        horizontal
          ..setFloat(2, maxRadiusPx)
          ..setFloat(3, 1.0)
          ..setFloat(4, 0.0)
          ..setFloat(5, barHeightPx);
        vertical
          ..setFloat(2, maxRadiusPx)
          ..setFloat(3, 0.0)
          ..setFloat(4, 1.0)
          ..setFloat(5, barHeightPx);

        final filter = ui.ImageFilter.compose(
          outer: ui.ImageFilter.shader(
            vertical,
            filterQuality: FilterQuality.medium,
          ),
          inner: ui.ImageFilter.shader(
            horizontal,
            filterQuality: FilterQuality.medium,
          ),
        );

        return ClipRect(
          child: BackdropFilter(filter: filter, child: veil),
        );
      },
    );
  }
}
