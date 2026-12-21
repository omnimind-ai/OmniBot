import 'package:flutter/material.dart';
import 'package:flutter_test/flutter_test.dart';
import 'package:ui/theme/app_theme.dart';
import 'package:ui/widgets/omni_status_tag.dart';

void main() {
  for (final brightness in Brightness.values) {
    testWidgets('status tags share the provider geometry in $brightness', (
      tester,
    ) async {
      await tester.pumpWidget(
        MaterialApp(
          theme: brightness == Brightness.light
              ? AppTheme.lightTheme
              : AppTheme.darkTheme,
          home: Scaffold(
            body: Column(
              children: [
                for (final tone in OmniStatusTone.values)
                  OmniStatusTag(label: tone.name, tone: tone),
              ],
            ),
          ),
        ),
      );

      final colors = <Color>{};
      for (final tone in OmniStatusTone.values) {
        final tag = find.widgetWithText(OmniStatusTag, tone.name);
        final style = tester.widget<Text>(find.text(tone.name)).style!;
        final container = tester.widget<Container>(
          find.descendant(of: tag, matching: find.byType(Container)),
        );
        final decoration = container.decoration! as BoxDecoration;
        expect(style.fontSize, 10.5);
        expect(style.fontWeight, FontWeight.w600);
        expect(
          container.padding,
          const EdgeInsets.symmetric(horizontal: 6, vertical: 2),
        );
        expect(decoration.borderRadius, BorderRadius.circular(5));
        expect(decoration.color, style.color!.withValues(alpha: 0.12));
        if (tone == OmniStatusTone.warning && brightness == Brightness.light) {
          expect(style.color, const Color(0xFFD97706));
        }
        colors.add(style.color!);
      }
      expect(colors, hasLength(OmniStatusTone.values.length));
    });
  }
}
