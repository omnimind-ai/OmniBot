import 'dart:async';
import 'dart:ui' as ui;

import 'package:flutter/material.dart';
import 'package:ui/theme/theme_context.dart';

/// Shared stepless progressive frosted blur and smooth surface veil behind
/// floating top bars (`OmniRootToolbar`, `CommonAppBar`, `HomeSearchHeader`).
///
/// On Impeller, composes a single-tap vertical feather mask shader over
/// Impeller's native hardware-downsampled Gaussian `ImageFilter.blur`, so the
/// frost ramps smoothly from full blur at the top down to exact `0.0` before
/// the bottom clip edge with minimal GPU memory bandwidth. While the owning
/// route is transitioning, falls back to the seamless gradient veil alone to
/// avoid redundant offscreen passes during route motion.
class OmniTopBarBackdrop extends StatefulWidget {
  const OmniTopBarBackdrop({super.key});

  /// Extra distance below the toolbar height over which the stepless blur and
  /// veil feather smoothly down to fully transparent.
  static const double fadeOverflow = 16;

  static const String _shaderAsset = 'shaders/top_bar_progressive_blur.frag';
  static const double _blurSigmaDp = 7.0;
  static final ui.ImageFilter _nativeBlur = ui.ImageFilter.blur(
    sigmaX: _blurSigmaDp,
    sigmaY: _blurSigmaDp,
    tileMode: TileMode.clamp,
  );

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
  ui.FragmentShader? _maskShader;
  Animation<double>? _routeAnimation;
  Animation<double>? _routeSecondaryAnimation;
  bool _routeAnimating = false;

  @override
  void initState() {
    super.initState();
    OmniTopBarBackdrop._listeners.add(_handleShaderReady);
    OmniTopBarBackdrop._ensureLoaded();
    _syncShader();
  }

  @override
  void didChangeDependencies() {
    super.didChangeDependencies();
    final route = ModalRoute.of(context);
    final animation = route?.animation;
    final secondary = route?.secondaryAnimation;
    var changed = false;
    if (!identical(animation, _routeAnimation)) {
      _routeAnimation?.removeStatusListener(_handleRouteStatus);
      _routeAnimation = animation;
      _routeAnimation?.addStatusListener(_handleRouteStatus);
      changed = true;
    }
    if (!identical(secondary, _routeSecondaryAnimation)) {
      _routeSecondaryAnimation?.removeStatusListener(_handleRouteStatus);
      _routeSecondaryAnimation = secondary;
      _routeSecondaryAnimation?.addStatusListener(_handleRouteStatus);
      changed = true;
    }
    if (changed) {
      _routeAnimating = _computeRouteAnimating();
    }
  }

  bool _computeRouteAnimating() =>
      (_routeAnimation?.status.isAnimating ?? false) ||
      (_routeSecondaryAnimation?.status.isAnimating ?? false);

  void _handleRouteStatus(AnimationStatus _) {
    final animating = _computeRouteAnimating();
    if (animating == _routeAnimating || !mounted) return;
    setState(() {
      _routeAnimating = animating;
    });
  }

  void _handleShaderReady() {
    if (!mounted) return;
    setState(_syncShader);
  }

  void _syncShader() {
    final program = OmniTopBarBackdrop._program;
    if (program == null || _maskShader != null) return;
    _maskShader = program.fragmentShader();
  }

  @override
  void dispose() {
    _routeAnimation?.removeStatusListener(_handleRouteStatus);
    _routeSecondaryAnimation?.removeStatusListener(_handleRouteStatus);
    OmniTopBarBackdrop._listeners.remove(_handleShaderReady);
    _maskShader?.dispose();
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

    final maskShader = _maskShader;
    if (_routeAnimating ||
        maskShader == null ||
        !ui.ImageFilter.isShaderFilterSupported) {
      return veil;
    }

    final dpr = MediaQuery.devicePixelRatioOf(context);
    return LayoutBuilder(
      builder: (context, constraints) {
        final barHeightPx = constraints.maxHeight.isFinite
            ? constraints.maxHeight * dpr
            : 120.0 * dpr;
        maskShader.setFloat(2, barHeightPx);

        final filter = ui.ImageFilter.compose(
          outer: ui.ImageFilter.shader(
            maskShader,
            filterQuality: FilterQuality.low,
          ),
          inner: OmniTopBarBackdrop._nativeBlur,
        );

        return ClipRect(
          child: BackdropFilter(
            filter: filter,
            blendMode: BlendMode.srcOver,
            child: veil,
          ),
        );
      },
    );
  }
}
