import 'package:flutter/material.dart';
import 'package:ui/widgets/flclash/elastic_press.dart';
import 'package:ui/widgets/flclash/liquid_glass.dart';

/// Inline actions use the surrounding card's glass. Standalone actions own a pane.
class TerminalAction extends StatelessWidget {
  const TerminalAction({
    super.key,
    required this.onPressed,
    required this.label,
    this.icon,
    this.primary = false,
    this.inline = false,
  });

  final VoidCallback? onPressed;
  final Widget label;
  final Widget? icon;
  final bool primary;
  final bool inline;

  @override
  Widget build(BuildContext context) {
    final glass = LiquidGlassScope.of(context) && onPressed != null;
    if (inline) {
      final text = TextButton.icon(
        onPressed: onPressed,
        icon: icon,
        label: label,
        style: glass ? FlClashElasticPress.buttonStyle : null,
      );
      return glass ? FlClashElasticPress(child: text) : text;
    }
    final colors = Theme.of(context).colorScheme;
    final style = glass
        ? LiquidGlass.buttonStyle(
                (_) => primary
                    ? LiquidGlassStyle.tinted(colors, colors.primary)
                    : LiquidGlassStyle.regular(colors),
              )
              .merge(FlClashElasticPress.buttonStyle)
              .copyWith(
                shape: const WidgetStatePropertyAll(StadiumBorder()),
                side: const WidgetStatePropertyAll(BorderSide.none),
              )
        : null;
    final button = primary
        ? FilledButton.icon(
            onPressed: onPressed,
            style: style,
            icon: icon,
            label: label,
          )
        : OutlinedButton.icon(
            onPressed: onPressed,
            style: style,
            icon: icon,
            label: label,
          );
    return glass ? FlClashElasticPress(child: button) : button;
  }
}
