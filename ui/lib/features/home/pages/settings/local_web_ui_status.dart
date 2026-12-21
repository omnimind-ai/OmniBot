import 'dart:async';

import 'package:flutter/material.dart';
import 'package:lucide_icons_flutter/lucide_icons.dart';
import 'package:ui/l10n/l10n.dart';
import 'package:ui/services/mcp_server_service.dart';
import 'package:ui/theme/theme_context.dart';
import 'package:ui/widgets/settings_detail_sheet.dart';

/// The service owns the transfer. This view only observes it while the sheet is open.
class LocalWebUiStatus extends StatefulWidget {
  const LocalWebUiStatus({super.key, this.initialProgress});

  final WebChatProgress? initialProgress;

  @override
  State<LocalWebUiStatus> createState() => _LocalWebUiStatusState();
}

class _LocalWebUiStatusState extends State<LocalWebUiStatus> {
  WebChatProgress? _progress;
  Timer? _timer;
  int _request = 0;

  @override
  void initState() {
    super.initState();
    _progress = widget.initialProgress;
    unawaited(_refresh());
  }

  @override
  void dispose() {
    _timer?.cancel();
    super.dispose();
  }

  Future<void> _refresh({bool retry = false}) async {
    _timer?.cancel();
    final request = ++_request;
    final next = await McpServerService.webChatProgress(retry: retry);
    if (!mounted || request != _request) return;
    if (next != null) {
      setState(() => _progress = next);
    }
    final phase = _progress?.phase;
    if (phase == null || phase == WebChatPhase.ready) return;
    // A browser can start or retry a download while the details are open.
    final slow =
        next == null ||
        phase == WebChatPhase.idle ||
        phase == WebChatPhase.failed;
    _timer = Timer(
      slow ? const Duration(seconds: 2) : const Duration(milliseconds: 250),
      _refresh,
    );
  }

  @override
  Widget build(BuildContext context) {
    final palette = context.omniPalette;
    final l10n = context.l10n;
    final progress = _progress;
    final detail = TextStyle(
      fontSize: 13,
      color: palette.textSecondary,
      height: 1.45,
    );
    if (progress == null || progress.phase == WebChatPhase.idle) {
      return Text(l10n.settingsWebUiFirstUse, style: detail);
    }

    final phase = progress.phase;
    final failed = phase == WebChatPhase.failed;
    final ready = phase == WebChatPhase.ready;
    final tint = failed
        ? Theme.of(context).colorScheme.error
        : palette.brandPrimary;
    final (icon, title) = switch (phase) {
      WebChatPhase.downloading => (
        LucideIcons.download,
        l10n.settingsWebUiDownloading,
      ),
      WebChatPhase.verifying => (
        LucideIcons.shieldCheck,
        l10n.settingsWebUiVerifying,
      ),
      WebChatPhase.ready => (LucideIcons.circleCheck, l10n.settingsWebUiReady),
      WebChatPhase.failed => (
        LucideIcons.circleAlert,
        l10n.settingsWebUiFailed,
      ),
      _ => (LucideIcons.package, l10n.settingsWebUiPreparing),
    };
    final hasBytes = progress.totalBytes > 0 && phase != WebChatPhase.preparing;
    final percent = progress.totalBytes > 0
        ? '${progress.downloadedBytes * 100 ~/ progress.totalBytes}%'
        : '0%';
    final reduceMotion = MediaQuery.disableAnimationsOf(context);
    const figures = [FontFeature.tabularFigures()];
    String mib(int bytes) => (bytes / (1024 * 1024)).toStringAsFixed(2);

    return AnimatedSize(
      alignment: AlignmentDirectional.topStart,
      duration: reduceMotion
          ? Duration.zero
          : const Duration(milliseconds: 180),
      curve: Curves.easeOutCubic,
      child: Column(
        crossAxisAlignment: CrossAxisAlignment.start,
        mainAxisSize: MainAxisSize.min,
        children: [
          Row(
            children: [
              Icon(icon, color: tint, size: 18),
              const SizedBox(width: 8),
              Expanded(
                child: Semantics(
                  liveRegion: true,
                  child: Text(
                    title,
                    style: TextStyle(
                      color: palette.textPrimary,
                      fontSize: 14,
                      fontWeight: FontWeight.w600,
                    ),
                  ),
                ),
              ),
              if (failed)
                TextButton(
                  style: settingsDetailSheetActionStyle(context),
                  onPressed: () => _refresh(retry: true),
                  child: Text(l10n.pluginRetry),
                )
              else if (!ready && hasBytes)
                Text(
                  percent,
                  textDirection: TextDirection.ltr,
                  style: TextStyle(
                    color: palette.textPrimary,
                    fontFeatures: figures,
                    fontSize: 14,
                    fontWeight: FontWeight.w600,
                  ),
                ),
            ],
          ),
          if (ready || failed) ...[
            const SizedBox(height: 4),
            Text(
              ready
                  ? l10n.settingsWebUiOffline
                  : progress.available
                  ? l10n.settingsWebUiPrevious
                  : l10n.settingsWebUiRetryHint,
              style: detail,
            ),
          ] else ...[
            const SizedBox(height: 10),
            TweenAnimationBuilder<double>(
              duration: reduceMotion
                  ? Duration.zero
                  : const Duration(milliseconds: 220),
              tween: Tween<double>(end: progress.fraction),
              curve: Curves.easeOut,
              builder: (context, value, _) => LinearProgressIndicator(
                value: hasBytes || reduceMotion ? value : null,
                semanticsLabel: title,
                semanticsValue: hasBytes ? percent : null,
                minHeight: 6,
                color: tint,
                backgroundColor: palette.brandSurface,
                borderRadius: BorderRadius.circular(6),
                trackGap: 0,
                stopIndicatorRadius: 0,
              ),
            ),
            if (hasBytes) ...[
              const SizedBox(height: 6),
              Text(
                '${mib(progress.downloadedBytes)} / ${mib(progress.totalBytes)} MiB',
                textDirection: TextDirection.ltr,
                style: detail.copyWith(fontFeatures: figures, fontSize: 12),
              ),
            ],
          ],
        ],
      ),
    );
  }
}
