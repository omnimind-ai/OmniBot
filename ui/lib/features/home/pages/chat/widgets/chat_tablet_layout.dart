import 'dart:async';
import 'dart:math' as math;

import 'package:flutter/material.dart';
import 'package:ui/l10n/legacy_text_localizer.dart';
import 'package:ui/services/storage_service.dart';
import 'package:ui/theme/theme_context.dart';
import 'package:ui/widgets/app_background_widgets.dart';

import '../chat_page_models.dart';
import 'chat_pane_resize_handle.dart';

const double chatTabletHorizontalPadding = 4;

/// The same persistent panes, focus isolation and divider gestures on Android
/// and the LAN client. Each host supplies its own conversation and file access.
mixin ChatTabletLayout<T extends StatefulWidget> on State<T> {
  void dismissPaneFocus();
  static const String _hdPadLeftPaneWidthStorageKey =
      'chat_hd_pad_left_pane_width';
  static const String _hdPadRightPaneWidthStorageKey =
      'chat_hd_pad_right_pane_width';
  final HdPadPaneLayoutResolver _hdPadPaneLayoutResolver =
      const HdPadPaneLayoutResolver();
  double? _hdPadLeftPaneWidth;
  double? _hdPadRightPaneWidth;
  bool _hdPadLeftPaneCollapsed = false;
  bool _hdPadRightPaneCollapsed = false;
  bool isHdPadPaneDragging = false;
  double? _hdPadLastLayoutWidth;
  double? _hdPadPaneDragStartWidth;
  double _hdPadPaneDragDelta = 0;
  static const double _kHdPadPaneCollapseWidthRatio = 0.12;
  static const double _kHdPadPaneCollapseMinWidthFactor = 0.72;
  void loadHdPadPanePreferences() {
    _hdPadLeftPaneWidth = StorageService.getDouble(
      _hdPadLeftPaneWidthStorageKey,
    );
    _hdPadRightPaneWidth = StorageService.getDouble(
      _hdPadRightPaneWidthStorageKey,
    );
  }

  void persistHdPadPanePreferences() {
    final leftWidth = _hdPadLeftPaneWidth;
    final rightWidth = _hdPadRightPaneWidth;
    if (leftWidth != null) {
      unawaited(
        StorageService.setDouble(_hdPadLeftPaneWidthStorageKey, leftWidth),
      );
    }
    if (rightWidth != null) {
      unawaited(
        StorageService.setDouble(_hdPadRightPaneWidthStorageKey, rightWidth),
      );
    }
  }

  void resetHdPadPaneDragState() {
    isHdPadPaneDragging = false;
    _hdPadPaneDragStartWidth = null;
    _hdPadPaneDragDelta = 0;
  }

  HdPadPaneLayout currentPadLayout({double? availableWidth}) {
    return _hdPadPaneLayoutResolver.resolve(
      availableWidth ??
          _hdPadLastLayoutWidth ??
          MediaQuery.sizeOf(context).width -
              MediaQuery.viewPaddingOf(context).horizontal -
              chatTabletHorizontalPadding * 2,
      preferredLeftWidth: _hdPadLeftPaneWidth,
      preferredRightWidth: _hdPadRightPaneWidth,
      collapseLeftPane: _hdPadLeftPaneCollapsed,
      collapseRightPane: _hdPadRightPaneCollapsed,
    );
  }

  void toggleHdPadLeftPaneCollapsed() {
    dismissPaneFocus();
    final layout = currentPadLayout();
    setState(() {
      resetHdPadPaneDragState();
      _hdPadLeftPaneCollapsed = layout.leftWidth > 0;
      if ((_hdPadLastLayoutWidth ?? 0) <
          HdPadPaneLayoutResolver.threePaneMinWidth) {
        _hdPadRightPaneCollapsed = true;
      }
    });
  }

  void toggleHdPadRightPaneCollapsed() {
    dismissPaneFocus();
    final layout = currentPadLayout();
    setState(() {
      resetHdPadPaneDragState();
      _hdPadRightPaneCollapsed = layout.rightWidth > 0;
      if ((_hdPadLastLayoutWidth ?? 0) <
          HdPadPaneLayoutResolver.threePaneMinWidth) {
        _hdPadLeftPaneCollapsed = true;
      }
    });
  }

  double _resolveHdPadPaneCollapseThreshold({
    required double availableWidth,
    required double minPaneWidth,
  }) {
    final ratioThreshold = availableWidth * _kHdPadPaneCollapseWidthRatio;
    final minWidthThreshold = minPaneWidth * _kHdPadPaneCollapseMinWidthFactor;
    return math
        .min(minPaneWidth - 1, math.max(ratioThreshold, minWidthThreshold))
        .toDouble();
  }

  Widget buildTabletWorkspace({
    required Widget Function(bool hidden) conversations,
    required Widget Function(
      BuildContext context,
      BoxConstraints constraints,
      bool leftHidden,
      bool rightHidden,
    )
    chat,
    required Widget Function() workspace,
    bool backgroundActive = false,
  }) {
    const shellPadding = EdgeInsets.symmetric(
      horizontal: chatTabletHorizontalPadding,
    );
    return LayoutBuilder(
      builder: (context, constraints) {
        final availableWidth = math
            .max(0, constraints.maxWidth - shellPadding.horizontal)
            .toDouble();
        final expandedLeft = _hdPadPaneLayoutResolver.resolve(
          availableWidth,
          preferredLeftWidth: _hdPadLeftPaneWidth,
          collapseRightPane: true,
        );
        final expandedRight = _hdPadPaneLayoutResolver.resolve(
          availableWidth,
          preferredRightWidth: _hdPadRightPaneWidth,
          collapseLeftPane: true,
        );
        final layout = _hdPadPaneLayoutResolver.resolve(
          availableWidth,
          preferredLeftWidth: _hdPadLeftPaneWidth,
          preferredRightWidth: _hdPadRightPaneWidth,
          collapseLeftPane: _hdPadLeftPaneCollapsed,
          collapseRightPane: _hdPadRightPaneCollapsed,
        );
        final leftHidden = layout.leftWidth == 0;
        final rightHidden = layout.rightWidth == 0;
        final leftContentWidth = leftHidden
            ? expandedLeft.leftWidth
            : layout.leftWidth;
        final rightContentWidth = rightHidden
            ? expandedRight.rightWidth
            : layout.rightWidth;
        final resized = _hdPadLastLayoutWidth != availableWidth;
        _hdPadLastLayoutWidth = availableWidth;
        if (resized && isHdPadPaneDragging) {
          // A rotation or split-window resize may remove the drag recognizer
          // before it receives a pointer-up. The pane owner closes that UI
          // transaction here and saves the last accepted widths.
          resetHdPadPaneDragState();
          WidgetsBinding.instance.addPostFrameCallback((_) {
            if (mounted) persistHdPadPanePreferences();
          });
        }
        final leftCollapseThreshold = _resolveHdPadPaneCollapseThreshold(
          availableWidth: availableWidth,
          minPaneWidth: HdPadPaneLayoutResolver.minLeftWidth,
        );
        final rightCollapseThreshold = _resolveHdPadPaneCollapseThreshold(
          availableWidth: availableWidth,
          minPaneWidth: HdPadPaneLayoutResolver.minRightWidth,
        );
        final paneDuration =
            isHdPadPaneDragging ||
                resized ||
                MediaQuery.disableAnimationsOf(context)
            ? Duration.zero
            : const Duration(milliseconds: 280);
        const paneCurve = Curves.easeInOutCubic;
        return ColoredBox(
          // The panes share one canvas, including a single tint over wallpaper.
          // Their content stays clipped while resizing, without separate cards.
          color: backgroundActive
              ? backgroundSurfaceColor(
                  translucent: true,
                  baseColor: context.omniPalette.surfacePrimary,
                  opacity: 0.72,
                )
              : context.omniPalette.pageBackground,
          child: Padding(
            padding: shellPadding,
            child: Row(
              children: [
                AnimatedContainer(
                  duration: paneDuration,
                  curve: paneCurve,
                  width: layout.leftWidth,
                  child: ClipRect(
                    child: OverflowBox(
                      alignment: Alignment.centerLeft,
                      minWidth: leftContentWidth,
                      maxWidth: leftContentWidth,
                      child: SizedBox(
                        width: leftContentWidth,
                        child: _ChatPaneVisibility(
                          hidden: leftHidden,
                          child: AnimatedSlide(
                            duration: paneDuration,
                            curve: Curves.easeInOutCubic,
                            offset: leftHidden
                                ? const Offset(-0.08, 0)
                                : Offset.zero,
                            child: ClipRect(child: conversations(leftHidden)),
                          ),
                        ),
                      ),
                    ),
                  ),
                ),
                AnimatedContainer(
                  duration: paneDuration,
                  curve: paneCurve,
                  width: leftHidden
                      ? 0
                      : HdPadPaneLayoutResolver.dividerHitWidth,
                  child: leftHidden
                      ? const SizedBox.shrink()
                      : ChatPaneResizeHandle(
                          key: const ValueKey(
                            'chat-conversation-resize-handle',
                          ),
                          label: LegacyTextLocalizer.isEnglish
                              ? 'Conversation sidebar width'
                              : '会话侧栏宽度',
                          hint: LegacyTextLocalizer.isEnglish
                              ? 'Drag or use arrow keys to resize. Double-tap or press Enter to collapse.'
                              : '拖动或按左右方向键调整，双击或按回车收起',
                          width: HdPadPaneLayoutResolver.dividerHitWidth,
                          paneWidth: layout.leftWidth,
                          viewportWidth: availableWidth,
                          onCollapse: toggleHdPadLeftPaneCollapsed,
                          onDragStart: () {
                            setState(() {
                              isHdPadPaneDragging = true;
                              _hdPadPaneDragStartWidth = layout.leftWidth;
                              _hdPadPaneDragDelta = 0;
                            });
                          },
                          onDragUpdate: (delta) {
                            _hdPadPaneDragDelta += delta;
                            final nextWidth =
                                (_hdPadPaneDragStartWidth ?? layout.leftWidth) +
                                _hdPadPaneDragDelta;
                            final shouldCollapse =
                                nextWidth <= leftCollapseThreshold;
                            setState(() {
                              if (shouldCollapse) {
                                _hdPadLeftPaneCollapsed = true;
                                resetHdPadPaneDragState();
                              } else {
                                _hdPadLeftPaneCollapsed = false;
                                _hdPadLeftPaneWidth = nextWidth;
                              }
                            });
                            if (shouldCollapse) {
                              persistHdPadPanePreferences();
                            }
                          },
                          onDragEnd: () {
                            setState(resetHdPadPaneDragState);
                            persistHdPadPanePreferences();
                          },
                        ),
                ),
                AnimatedContainer(
                  duration: paneDuration,
                  curve: paneCurve,
                  width: layout.centerWidth,
                  child: ClipRect(
                    child: LayoutBuilder(
                      builder: (context, paneConstraints) {
                        return chat(
                          context,
                          paneConstraints,
                          leftHidden,
                          rightHidden,
                        );
                      },
                    ),
                  ),
                ),
                AnimatedContainer(
                  duration: paneDuration,
                  curve: paneCurve,
                  width: rightHidden
                      ? 0
                      : HdPadPaneLayoutResolver.dividerHitWidth,
                  child: rightHidden
                      ? const SizedBox.shrink()
                      : ChatPaneResizeHandle(
                          key: const ValueKey('chat-workspace-resize-handle'),
                          label: LegacyTextLocalizer.isEnglish
                              ? 'Workspace width'
                              : '工作区宽度',
                          hint: LegacyTextLocalizer.isEnglish
                              ? 'Drag or use arrow keys to resize. Double-tap or press Enter to collapse.'
                              : '拖动或按左右方向键调整，双击或按回车收起',
                          width: HdPadPaneLayoutResolver.dividerHitWidth,
                          paneWidth: layout.rightWidth,
                          viewportWidth: availableWidth,
                          leadingPane: false,
                          onCollapse: toggleHdPadRightPaneCollapsed,
                          onDragStart: () {
                            setState(() {
                              isHdPadPaneDragging = true;
                              _hdPadPaneDragStartWidth = layout.rightWidth;
                              _hdPadPaneDragDelta = 0;
                            });
                          },
                          onDragUpdate: (delta) {
                            _hdPadPaneDragDelta += delta;
                            final nextWidth =
                                (_hdPadPaneDragStartWidth ??
                                    layout.rightWidth) -
                                _hdPadPaneDragDelta;
                            final shouldCollapse =
                                nextWidth <= rightCollapseThreshold;
                            setState(() {
                              if (shouldCollapse) {
                                _hdPadRightPaneCollapsed = true;
                                resetHdPadPaneDragState();
                              } else {
                                _hdPadRightPaneCollapsed = false;
                                _hdPadRightPaneWidth = nextWidth;
                              }
                            });
                            if (shouldCollapse) {
                              persistHdPadPanePreferences();
                            }
                          },
                          onDragEnd: () {
                            setState(resetHdPadPaneDragState);
                            persistHdPadPanePreferences();
                          },
                        ),
                ),
                AnimatedContainer(
                  duration: paneDuration,
                  curve: paneCurve,
                  width: layout.rightWidth,
                  child: ClipRect(
                    child: OverflowBox(
                      alignment: Alignment.centerRight,
                      minWidth: rightContentWidth,
                      maxWidth: rightContentWidth,
                      child: SizedBox(
                        width: rightContentWidth,
                        child: _ChatPaneVisibility(
                          hidden: rightHidden,
                          child: AnimatedSlide(
                            duration: paneDuration,
                            curve: Curves.easeInOutCubic,
                            offset: rightHidden
                                ? const Offset(0.08, 0)
                                : Offset.zero,
                            child: ClipRect(child: workspace()),
                          ),
                        ),
                      ),
                    ),
                  ),
                ),
              ],
            ),
          ),
        );
      },
    );
  }
}

/// Hidden side panes keep their scroll/file state without accepting input.
class _ChatPaneVisibility extends StatelessWidget {
  const _ChatPaneVisibility({required this.hidden, required this.child});
  final bool hidden;
  final Widget child;

  @override
  Widget build(BuildContext context) => ExcludeFocus(
    excluding: hidden,
    child: ExcludeSemantics(
      excluding: hidden,
      child: IgnorePointer(
        ignoring: hidden,
        child: TickerMode(enabled: !hidden, child: child),
      ),
    ),
  );
}
