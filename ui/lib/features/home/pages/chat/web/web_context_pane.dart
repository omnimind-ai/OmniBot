import 'package:flutter/foundation.dart';
import 'package:flutter/material.dart';
import 'package:ui/widgets/omni_segmented_slider.dart';

import 'web_browser_pane.dart';
import 'web_chat_api.dart';
import 'web_workspace_pane.dart';

class WebContextPane extends StatefulWidget {
  const WebContextPane({
    super.key,
    required this.api,
    required this.bootstrap,
    required this.workspaceRevision,
    required this.browserSnapshot,
  });

  final WebChatApi api;
  final Map<String, dynamic> bootstrap;
  final ValueListenable<int> workspaceRevision;
  final ValueListenable<Map<String, dynamic>?> browserSnapshot;

  @override
  State<WebContextPane> createState() => _WebContextPaneState();
}

class _WebContextPaneState extends State<WebContextPane> {
  bool _browser = false;

  @override
  Widget build(BuildContext context) {
    final english = Localizations.localeOf(context).languageCode == 'en';
    final workspace = widget.bootstrap['workspace'] as Map?;
    final root =
        (workspace?['root'] as Map?)?['path'] ??
        (workspace?['workspace'] as Map?)?['rootPath'];
    return Column(
      children: [
        Padding(
          padding: const EdgeInsets.fromLTRB(14, 10, 14, 0),
          child: OmniSegmentedSlider<bool>(
            keyPrefix: 'web-context',
            value: _browser,
            options: [
              OmniSegmentedOption(
                value: false,
                label: english ? 'Workspace' : '工作区',
              ),
              OmniSegmentedOption(
                value: true,
                label: english ? 'Browser' : '浏览器',
              ),
            ],
            onChanged: (value) {
              FocusScope.of(context).unfocus();
              setState(() => _browser = value);
            },
          ),
        ),
        Expanded(
          // Keep the editor and its selection alive while showing the mirror.
          child: IndexedStack(
            index: _browser ? 1 : 0,
            children: [
              if (root is String && root.isNotEmpty)
                WebWorkspacePane(
                  key: ValueKey(root),
                  api: widget.api,
                  root: root,
                  revision: widget.workspaceRevision,
                )
              else
                Center(
                  child: Text(english ? 'Workspace unavailable' : '工作区不可用'),
                ),
              WebBrowserPane(
                api: widget.api,
                initialSnapshot:
                    widget.bootstrap['browser'] as Map<String, dynamic>?,
                snapshot: widget.browserSnapshot,
                active: _browser,
              ),
            ],
          ),
        ),
      ],
    );
  }
}
