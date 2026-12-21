import 'package:flutter/widgets.dart';
import 'package:ui/theme/theme_context.dart';

/// Use neutral for inactive states, info for ongoing work, and warning for
/// pending checks or missing configuration. Reserve error for failures.
enum OmniStatusTone { neutral, info, success, warning, error }

/// A compact, non-interactive status label. Use a [Wrap] beside the title
/// so the tag can move below it when space is limited.
class OmniStatusTag extends StatelessWidget {
  const OmniStatusTag({super.key, required this.label, required this.tone});

  final String label;
  final OmniStatusTone tone;

  @override
  Widget build(BuildContext context) {
    final dark = context.isDarkTheme;
    final color = switch (tone) {
      OmniStatusTone.neutral => context.omniPalette.textSecondary,
      OmniStatusTone.info =>
        dark ? const Color(0xFF8ABEFF) : const Color(0xFF2168BD),
      OmniStatusTone.success =>
        dark ? const Color(0xFF70D9A0) : const Color(0xFF16834A),
      OmniStatusTone.warning =>
        dark ? const Color(0xFFFFBD59) : const Color(0xFFD97706),
      OmniStatusTone.error =>
        dark ? const Color(0xFFFF9292) : const Color(0xFFC03939),
    };
    return Container(
      padding: const EdgeInsets.symmetric(horizontal: 6, vertical: 2),
      decoration: BoxDecoration(
        color: color.withValues(alpha: 0.12),
        borderRadius: BorderRadius.circular(5),
      ),
      child: Text(
        label,
        style: TextStyle(
          fontSize: 10.5,
          fontWeight: FontWeight.w600,
          color: color,
        ),
      ),
    );
  }
}
