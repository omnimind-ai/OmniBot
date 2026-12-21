import 'dart:async';

import 'package:flutter/material.dart';
import 'package:flutter_test/flutter_test.dart';
import 'package:ui/features/home/pages/chat/web/web_chat_api.dart';
import 'package:ui/features/home/pages/chat/web/web_context_pane.dart';
import 'package:ui/features/home/pages/omnibot_workspace/widgets/omnibot_workspace_browser.dart';
import 'package:ui/features/home/pages/omnibot_workspace/widgets/workspace_widgets.dart';

class _Api extends WebChatApi {
  _Api() : super(origin: Uri.parse('http://localhost/webchat/'));

  final requests = <(String, String, Map<String, dynamic>?)>[];
  Completer<Map<String, dynamic>>? pendingDirectory;
  Completer<Map<String, dynamic>>? pendingBrowser;
  bool truncated = false;
  bool failWrite = false;
  bool mountedFolder = false;

  @override
  Future<dynamic> request(
    String path, {
    String method = 'GET',
    Map<String, dynamic>? body,
    Map<String, dynamic>? query,
  }) async {
    requests.add((method, path, body ?? query));
    if (path == '/workspaces') {
      final pending = pendingDirectory;
      if (pending != null) {
        pendingDirectory = null;
        return pending.future;
      }
      return {
        'androidPath': '/data/workspace',
        'items': [
          if (query!['path'] == '/workspace')
            {
              'path': '/workspace/docs',
              'name': 'docs',
              'isDirectory': true,
              'androidPath': mountedFolder
                  ? '/storage/docs'
                  : '/data/workspace/docs',
            }
          else
            {
              'path': '/workspace/docs/note.txt',
              'name': 'note.txt',
              'previewKind': 'text',
              'mimeType': 'text/plain',
            },
        ],
      };
    }
    if (path == '/workspaces/file') {
      if (method == 'PUT' && failWrite) {
        throw const WebChatFailure(409, 'conflict');
      }
      return {'content': 'old text', 'truncated': truncated};
    }
    if (path == '/workspaces/move') return {};
    if (path == '/browser/snapshot') {
      return pendingBrowser?.future ?? {'title': 'Loaded'};
    }
    if (path == '/browser/action') {
      return {
        'snapshot': {'title': 'Updated'},
      };
    }
    throw StateError('Unhandled path $path');
  }
}

Future<void> _tap(WidgetTester tester, Finder target) async {
  await tester.tap(target);
  await tester.pumpAndSettle();
}

void main() {
  late _Api api;
  late ValueNotifier<int> revision;
  late ValueNotifier<Map<String, dynamic>?> browser;

  setUp(() {
    api = _Api();
    revision = ValueNotifier(0);
    browser = ValueNotifier(null);
  });
  tearDown(() {
    api.close();
    revision.dispose();
    browser.dispose();
  });

  Future<void> mount(WidgetTester tester, {bool dark = false}) async {
    await tester.pumpWidget(
      MaterialApp(
        theme: dark ? ThemeData.dark() : ThemeData.light(),
        home: Scaffold(
          body: SizedBox(
            width: 240,
            child: WebContextPane(
              api: api,
              bootstrap: const {
                'workspace': {
                  'root': {'path': '/workspace'},
                },
                'browser': {'available': false, 'title': 'Initial'},
              },
              workspaceRevision: revision,
              browserSnapshot: browser,
            ),
          ),
        ),
      ),
    );
    await tester.pumpAndSettle();
  }

  testWidgets(
    'tablet file editor keeps drafts across mirror, refresh, and failed saves',
    (tester) async {
      await mount(tester, dark: true);
      expect(find.byType(WorkspaceEntryTile), findsOneWidget);
      await _tap(tester, find.text('docs'));
      await _tap(tester, find.text('note.txt'));
      expect(find.byType(WorkspaceInlineFilePreview), findsOneWidget);
      await _tap(
        tester,
        find.byKey(const ValueKey('workspace-inline-preview-edit')),
      );
      await tester.enterText(find.byType(TextField), 'draft 文本');
      await tester.pump();
      await _tap(tester, find.byKey(const ValueKey('web-context-true')));
      expect(find.text('Initial'), findsOneWidget);
      revision.value++;
      await tester.pumpAndSettle();
      await _tap(tester, find.byKey(const ValueKey('web-context-false')));
      expect(find.text('draft 文本'), findsOneWidget);
      api.failWrite = true;
      await _tap(
        tester,
        find.byKey(const ValueKey('workspace-inline-preview-save')),
      );
      expect(find.text('draft 文本'), findsOneWidget);
      expect(find.textContaining('conflict'), findsOneWidget);
      api.failWrite = false;
      await _tap(
        tester,
        find.byKey(const ValueKey('workspace-inline-preview-save')),
      );
      expect(api.requests.last.$1, 'PUT');
      expect(api.requests.last.$2, '/workspaces/file');
      expect(api.requests.last.$3, {
        'path': '/workspace/docs/note.txt',
        'content': 'draft 文本',
        'append': false,
      });
      expect(find.byType(TextField), findsNothing);
      await _tap(tester, find.text('/workspace'));
      expect(find.byType(WorkspaceEntryTile), findsOneWidget);
    },
  );

  testWidgets(
    'a delayed refresh never replaces a newer folder or edits a truncated file',
    (tester) async {
      await mount(tester);
      final delayed = Completer<Map<String, dynamic>>();
      api.pendingDirectory = delayed;
      revision.value++;
      await tester.pump();
      await _tap(tester, find.text('docs'));
      delayed.complete({'items': []});
      await tester.pumpAndSettle();
      api.truncated = true;
      await _tap(tester, find.text('note.txt'));
      expect(
        find.byKey(const ValueKey('workspace-inline-preview-edit')),
        findsNothing,
      );
      expect(find.textContaining('Download this file'), findsOneWidget);
      expect(find.byTooltip('Download'), findsOneWidget);
    },
  );

  testWidgets(
    'mirror navigation and late refresh preserve the latest snapshot',
    (tester) async {
      await mount(tester);
      await _tap(tester, find.byKey(const ValueKey('web-context-true')));
      await tester.enterText(find.byType(TextField), 'example.org/path');
      await _tap(tester, find.byTooltip('Open'));
      expect(api.requests.last.$1, 'POST');
      expect(api.requests.last.$2, '/browser/action');
      expect(api.requests.last.$3, {
        'action': 'navigate',
        'url': 'https://example.org/path',
      });
      expect(find.text('Updated'), findsOneWidget);
      final delayed = Completer<Map<String, dynamic>>();
      api.pendingBrowser = delayed;
      await tester.tap(find.byTooltip('Refresh'));
      await tester.pump();
      browser.value = {'title': 'Newest'};
      await tester.pump();
      delayed.complete({'title': 'Stale'});
      await tester.pumpAndSettle();
      expect(find.text('Newest'), findsOneWidget);
      expect(find.text('Stale'), findsNothing);
    },
  );

  testWidgets('moving a folder cannot overwrite or target a descendant', (
    tester,
  ) async {
    await mount(tester);
    Future<void> move(String path) async {
      await _tap(tester, find.byTooltip('More'));
      await _tap(tester, find.text('Move or rename'));
      await tester.enterText(find.byType(TextField), path);
      await _tap(tester, find.text('Move'));
    }

    await move('/workspace/docs/nested');
    expect(api.requests.where((r) => r.$1 == 'POST'), isEmpty);
    await move('renamed');
    expect(api.requests.singleWhere((r) => r.$1 == 'POST').$3, {
      'sourcePath': '/workspace/docs',
      'targetPath': '/workspace/renamed',
      'overwrite': false,
    });
  });

  testWidgets('a mounted folder can be browsed without mutating its target', (
    tester,
  ) async {
    api.mountedFolder = true;
    await mount(tester);
    expect(find.byTooltip('More'), findsNothing);
    await tester.longPress(find.text('docs'));
    await tester.pumpAndSettle();
    expect(find.text('Delete'), findsNothing);
    await _tap(tester, find.text('docs'));
    expect(find.text('note.txt'), findsOneWidget);
  });

  testWidgets(
    'folder deletion requires explicit confirmation and uses the directory flag',
    (tester) async {
      await mount(tester);
      await _tap(tester, find.byTooltip('More'));
      await _tap(tester, find.text('Delete'));
      expect(api.requests.where((r) => r.$1 == 'DELETE'), isEmpty);
      await _tap(tester, find.text('Delete'));
      expect(api.requests.singleWhere((r) => r.$1 == 'DELETE').$3, {
        'path': '/workspace/docs',
        'recursive': true,
      });
    },
  );
}
