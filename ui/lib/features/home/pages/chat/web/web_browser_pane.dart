import 'package:flutter/foundation.dart';
import 'package:flutter/material.dart';
import 'package:ui/theme/theme_context.dart';
import 'package:ui/widgets/omni_circle_button.dart';

import 'web_chat_api.dart';

class WebBrowserPane extends StatefulWidget {
  const WebBrowserPane({
    super.key,
    required this.api,
    required this.initialSnapshot,
    required this.snapshot,
    required this.active,
  });

  final WebChatApi api;
  final Map<String, dynamic>? initialSnapshot;
  final ValueListenable<Map<String, dynamic>?> snapshot;
  final bool active;

  @override
  State<WebBrowserPane> createState() => _WebBrowserPaneState();
}

class _WebBrowserPaneState extends State<WebBrowserPane> {
  final _address = TextEditingController();
  final _focus = FocusNode();
  Map<String, dynamic>? _snapshot;
  bool _busy = false;
  String? _error;
  int _frame = DateTime.now().microsecondsSinceEpoch;

  @override
  void initState() {
    super.initState();
    widget.snapshot.addListener(_updated);
    _apply(widget.snapshot.value ?? widget.initialSnapshot);
  }

  @override
  void didUpdateWidget(WebBrowserPane oldWidget) {
    super.didUpdateWidget(oldWidget);
    if (widget.snapshot != oldWidget.snapshot) {
      oldWidget.snapshot.removeListener(_updated);
      widget.snapshot.addListener(_updated);
      _apply(widget.snapshot.value ?? widget.initialSnapshot);
    }
  }

  @override
  void dispose() {
    widget.snapshot.removeListener(_updated);
    _address.dispose();
    _focus.dispose();
    super.dispose();
  }

  void _updated() => setState(() => _apply(widget.snapshot.value));

  void _apply(Map<String, dynamic>? snapshot) {
    _snapshot = snapshot;
    _frame++;
    _error = null;
    if (!_focus.hasFocus) {
      _address.text = snapshot?['currentUrl']?.toString() ?? '';
    }
  }

  Future<void> _request([Map<String, dynamic>? action]) async {
    if (_busy) return;
    final previous = _frame;
    setState(() {
      _busy = true;
      _error = null;
    });
    try {
      final result = action == null
          ? await widget.api.request('/browser/snapshot')
          : await widget.api.request(
              '/browser/action',
              method: 'POST',
              body: action,
            );
      // A newer pushed snapshot takes precedence over a delayed response.
      if (!mounted || previous != _frame) return;
      _apply(
        (action == null ? result : result['snapshot']) as Map<String, dynamic>?,
      );
    } catch (error) {
      if (mounted) _error = error.toString();
    } finally {
      if (mounted) setState(() => _busy = false);
    }
  }

  void _navigate() {
    final raw = _address.text.trim();
    if (raw.isEmpty) return;
    final url = Uri.tryParse(raw.contains('://') ? raw : 'https://$raw');
    if (url == null ||
        !{'https', 'http'}.contains(url.scheme) ||
        url.host.isEmpty) {
      final english = Localizations.localeOf(context).languageCode == 'en';
      setState(() => _error = english ? 'Enter a website address' : '请输入网址');
      return;
    }
    _focus.unfocus();
    _request({'action': 'navigate', 'url': url.toString()});
  }

  @override
  Widget build(BuildContext context) {
    final english = Localizations.localeOf(context).languageCode == 'en';
    final palette = context.omniPalette;
    final available = _snapshot?['available'] == true;
    return Padding(
      padding: const EdgeInsets.all(12),
      child: Column(
        children: [
          TextField(
            controller: _address,
            focusNode: _focus,
            keyboardType: TextInputType.url,
            textInputAction: TextInputAction.go,
            onSubmitted: (_) => _navigate(),
            style: context.omniInputTextStyle,
            decoration: InputDecoration(
              filled: true,
              fillColor: palette.surfaceSecondary,
              border: OutlineInputBorder(
                borderSide: BorderSide.none,
                borderRadius: BorderRadius.circular(12),
              ),
              hintText: english ? 'Website address' : '输入网址',
              suffixIcon: IconButton(
                onPressed: _busy ? null : _navigate,
                icon: const Icon(Icons.arrow_forward_rounded, size: 18),
                tooltip: english ? 'Open' : '打开',
              ),
            ),
          ),
          Padding(
            padding: const EdgeInsets.symmetric(vertical: 8),
            child: Row(
              children: [
                Expanded(
                  child: Text(
                    _snapshot?['title']?.toString() ?? '',
                    maxLines: 2,
                    overflow: TextOverflow.ellipsis,
                    style: TextStyle(
                      color: palette.textSecondary,
                      fontSize: 12,
                    ),
                  ),
                ),
                for (final (direction, icon, label) in [
                  (
                    'up',
                    Icons.arrow_upward_rounded,
                    english ? 'Scroll up' : '上滑',
                  ),
                  (
                    'down',
                    Icons.arrow_downward_rounded,
                    english ? 'Scroll down' : '下滑',
                  ),
                ])
                  OmniCircleButton(
                    icon: icon,
                    size: 36,
                    tooltip: label,
                    onPressed: !available || _busy
                        ? null
                        : () => _request({
                            'action': 'scroll',
                            'amount': 420,
                            'direction': direction,
                          }),
                  ),
                OmniCircleButton(
                  icon: Icons.refresh_rounded,
                  size: 36,
                  tooltip: english ? 'Refresh' : '刷新画面',
                  onPressed: _busy ? null : () => _request(),
                ),
              ],
            ),
          ),
          if (_busy) const LinearProgressIndicator(minHeight: 2),
          if (_error != null)
            Text(
              _error!,
              maxLines: 2,
              overflow: TextOverflow.ellipsis,
              style: TextStyle(color: Theme.of(context).colorScheme.error),
            ),
          Expanded(
            child: !widget.active
                ? const SizedBox.shrink()
                : !available
                ? Center(
                    child: Text(
                      english
                          ? 'No browser session to mirror'
                          : '当前没有可镜像的浏览器会话',
                      style: TextStyle(
                        color: palette.textSecondary,
                        fontSize: 13,
                      ),
                    ),
                  )
                : Image.network(
                    widget.api.url('/browser/frame', query: {'t': _frame}),
                    fit: BoxFit.contain,
                    semanticLabel: english ? 'Browser view' : '浏览器实时画面',
                    errorBuilder: (context, _, _) => Center(
                      child: Text(
                        english ? 'Refresh to load the frame' : '画面加载失败，请刷新',
                      ),
                    ),
                  ),
          ),
        ],
      ),
    );
  }
}
