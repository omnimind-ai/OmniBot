import 'package:flutter/foundation.dart';
import 'package:flutter/material.dart';
import 'package:ui/features/home/pages/omnibot_workspace/widgets/omnibot_workspace_browser.dart';
import 'package:ui/features/home/pages/omnibot_workspace/widgets/workspace_widgets.dart';
import 'package:ui/services/omnibot_resource_service.dart';
import 'package:ui/services/web_workspace_download_stub.dart'
    if (dart.library.js_interop) 'package:ui/services/web_workspace_download.dart'
    as browser;
import 'package:ui/theme/theme_context.dart';
import 'package:ui/utils/ui.dart';
import 'package:ui/widgets/glass_popup.dart';
import 'package:ui/widgets/omni_circle_button.dart';
import 'package:ui/widgets/omni_menu.dart';

import 'web_chat_api.dart';

enum _Action { download, move, delete }

class WebWorkspacePane extends StatefulWidget {
  const WebWorkspacePane({
    super.key,
    required this.api,
    required this.root,
    required this.revision,
  });

  final WebChatApi api;
  final String root;
  final ValueListenable<int> revision;

  @override
  State<WebWorkspacePane> createState() => _WebWorkspacePaneState();
}

class _WebWorkspacePaneState extends State<WebWorkspacePane> {
  final _preview = GlobalKey<WorkspaceInlineFilePreviewState>();
  late String _directory = widget.root;
  String? _androidDirectory;
  List<Map<String, dynamic>> _entries = const [];
  Map<String, dynamic>? _file;
  String? _error;
  bool _loading = false;
  int _requestId = 0;
  VoidCallback? _removeWarning;
  bool get _english => Localizations.localeOf(context).languageCode == 'en';

  @override
  void initState() {
    super.initState();
    widget.revision.addListener(_changed);
    _reload();
  }

  @override
  void didUpdateWidget(WebWorkspacePane oldWidget) {
    super.didUpdateWidget(oldWidget);
    if (widget.revision != oldWidget.revision) {
      oldWidget.revision.removeListener(_changed);
      widget.revision.addListener(_changed);
      _changed();
    }
  }

  @override
  void dispose() {
    widget.revision.removeListener(_changed);
    _removeWarning?.call();
    super.dispose();
  }

  void _dirtyChanged(bool dirty) {
    _removeWarning?.call();
    _removeWarning = dirty ? browser.warnBeforeUnload() : null;
  }

  void _changed() {
    // Refreshing a listing must not overwrite an open editor or its draft.
    _reload();
  }

  void _notify(String message) {
    ScaffoldMessenger.maybeOf(context)
      ?..removeCurrentSnackBar()
      ..showSnackBar(
        SnackBar(
          content: Text(message, maxLines: 3, overflow: TextOverflow.ellipsis),
          behavior: SnackBarBehavior.floating,
          margin: const EdgeInsets.fromLTRB(16, 0, 16, 88),
        ),
      );
  }

  bool _inside(String path) =>
      (path == widget.root || path.startsWith('${widget.root}/')) &&
      !path.split('/').any((part) => part == '..' || part == '.');

  Future<void> _reload() async {
    final id = ++_requestId;
    setState(() {
      _loading = true;
      _error = null;
    });
    try {
      final listing = await widget.api.request(
        '/workspaces',
        query: {'path': _directory},
      );
      if (!mounted || id != _requestId) return;
      _androidDirectory = listing['androidPath'] as String?;
      _entries = (listing['items'] as List)
          .whereType<Map<String, dynamic>>()
          .where(
            (e) =>
                e['path'] is String &&
                e['path'] != widget.root &&
                _inside(e['path']),
          )
          .toList();
    } catch (error) {
      if (!mounted || id != _requestId) return;
      _error = error.toString();
    } finally {
      if (mounted && id == _requestId) setState(() => _loading = false);
    }
  }

  Future<void> _openDirectory(String path) async {
    if (!_inside(path)) return;
    final editor = _preview.currentState;
    if (editor != null && !await editor.confirmDiscardIfNeeded()) return;
    if (!mounted) return;
    _dirtyChanged(false);
    _file = null;
    if (path != _directory) _entries = const [];
    _directory = path;
    await _reload();
  }

  String _url(String path) =>
      widget.api.url('/workspaces/download', query: {'path': path});

  void _download(Map<String, dynamic> entry) {
    browser.download(_url(entry['path']), entry['name']);
  }

  Future<void> _actions(BuildContext source, Map<String, dynamic> entry) async {
    final anchor = glassPopupAnchorFromContext(source);
    if (anchor == null) return;
    final folder = entry['isDirectory'] == true;
    final action = await showOmniMenu<_Action>(
      context: context,
      sourceContext: source,
      anchor: anchor,
      width: 230,
      items: [
        if (!folder)
          OmniPopupMenuItem(
            value: _Action.download,
            child: Text(_english ? 'Download' : '下载'),
          ),
        OmniPopupMenuItem(
          value: _Action.move,
          child: Text(_english ? 'Move or rename' : '移动或重命名'),
        ),
        OmniPopupMenuItem(
          value: _Action.delete,
          destructive: true,
          child: Text(_english ? 'Delete' : '删除'),
        ),
      ],
    );
    if (!mounted || action == null) return;
    if (action == _Action.download) return _download(entry);

    final path = entry['path'] as String;
    final name = entry['name'] as String;
    try {
      if (action == _Action.move) {
        final target = (await AppDialog.input(
          context,
          title: _english ? 'Move or rename' : '移动或重命名',
          initialValue: path,
          hintText: _english ? 'Destination path' : '目标路径',
          confirmText: _english ? 'Move' : '移动',
        ))?.trim();
        if (!mounted || target == null || target == path) return;
        final destination = target.startsWith('/')
            ? target
            : '$_directory/$target';
        if (!_inside(destination) ||
            destination == widget.root ||
            destination == path ||
            destination.startsWith('$path/') ||
            destination.endsWith('/') ||
            destination.contains('//') ||
            destination.contains('\\') ||
            destination.contains('\u0000')) {
          _notify(_english ? 'Invalid destination' : '目标路径无效');
          return;
        }
        await widget.api.request(
          '/workspaces/move',
          method: 'POST',
          body: {
            'sourcePath': path,
            'targetPath': destination,
            'overwrite': false,
          },
        );
      } else {
        final approved = await AppDialog.confirm(
          context,
          title: _english ? 'Delete $name?' : '删除“$name”？',
          content: folder
              ? (_english
                    ? 'All files inside will be deleted. This cannot be undone.'
                    : '文件夹中的所有内容也会被删除，无法恢复。')
              : (_english ? 'This cannot be undone.' : '删除后无法恢复。'),
          confirmText: _english ? 'Delete' : '删除',
          confirmButtonColor: Theme.of(context).colorScheme.error,
        );
        if (!mounted || approved != true) return;
        await widget.api.request(
          '/workspaces/file',
          method: 'DELETE',
          query: {'path': path, 'recursive': folder},
        );
      }
      if (mounted) await _reload();
    } catch (error) {
      if (mounted) _notify(error.toString());
    }
  }

  Widget _entry(int index) {
    final entry = _entries[index];
    final path = entry['path'] as String;
    final name = entry['name'] as String;
    final folder = entry['isDirectory'] == true;
    // A mount or symlink resolves to its target on the host. Mutating that
    // target by the alias shown in this list could delete a whole mount.
    final alias =
        path != '$_directory/$name' ||
        (_androidDirectory != null &&
            entry['androidPath'] != null &&
            entry['androidPath'] != '$_androidDirectory/$name');
    return Builder(
      builder: (source) => WorkspaceEntryTile(
        title: name,
        borderRadius: BorderRadius.vertical(
          top: index == 0 ? const Radius.circular(10) : Radius.zero,
          bottom: index == _entries.length - 1
              ? const Radius.circular(10)
              : Radius.zero,
        ),
        leading: WorkspaceEntryIcon(path: path, isDirectory: folder),
        trailing: alias
            ? const Icon(Icons.link, size: 18)
            : IconButton(
                tooltip: _english ? 'More' : '更多',
                icon: const Icon(Icons.more_horiz_rounded, size: 18),
                onPressed: () => _actions(source, entry),
              ),
        onLongPress: alias ? null : () => _actions(source, entry),
        onTap: () {
          if (folder) {
            _openDirectory(path);
          } else {
            setState(() => _file = entry);
          }
        },
      ),
    );
  }

  Widget _fileBody(Map<String, dynamic> file) {
    final path = file['path'] as String;
    final name = file['name'] as String;
    final kind = file['previewKind'] as String? ?? 'file';
    final mime = file['mimeType'] as String? ?? 'application/octet-stream';
    final english = _english;
    if (kind == 'image') {
      return InteractiveViewer(
        child: Center(
          child: Image.network(
            _url(path),
            fit: BoxFit.contain,
            semanticLabel: name,
            errorBuilder: (_, _, _) => const Icon(Icons.broken_image_outlined),
          ),
        ),
      );
    }
    if (kind != 'text' && kind != 'code' && kind != 'html' && kind != 'file') {
      return Center(
        child: TextButton.icon(
          icon: const Icon(Icons.download_rounded),
          label: Text(_english ? 'Download' : '下载'),
          onPressed: () => _download(file),
        ),
      );
    }
    return WorkspaceInlineFilePreview(
      key: _preview,
      metadata: OmnibotResourceMetadata(
        path: path,
        shellPath: path,
        uri: null,
        title: name,
        previewKind: kind == 'code' ? 'code' : 'text',
        mimeType: mime,
        exists: true,
        isDirectory: false,
        embedKind: '',
        inlineRenderable: true,
      ),
      readText: () async {
        final result = await widget.api.request(
          '/workspaces/file',
          query: {'path': path},
        );
        final text = result['content'] as String;
        if (result['truncated'] == true ||
            text.contains('\u0000') ||
            text.contains('\uFFFD')) {
          throw FormatException(
            english ? 'Download this file to open it.' : '文件内容不完整或格式不支持，请下载查看。',
          );
        }
        return text;
      },
      writeText: (text) async {
        await widget.api.request(
          '/workspaces/file',
          method: 'PUT',
          body: {'path': path, 'content': text, 'append': false},
        );
      },
      onDirtyChanged: _dirtyChanged,
      onFeedback: _notify,
    );
  }

  Widget _listing() {
    if (_error != null) {
      return Center(child: SingleChildScrollView(child: Text(_error!)));
    }
    if (_entries.isEmpty) {
      return Center(
        child: _loading
            ? const CircularProgressIndicator.adaptive()
            : Text(
                _english ? 'Current directory is empty' : '当前目录为空',
                style: TextStyle(color: context.omniPalette.textSecondary),
              ),
      );
    }
    return RefreshIndicator(
      onRefresh: _reload,
      child: ListView.builder(
        key: ValueKey(_directory),
        padding: const EdgeInsets.fromLTRB(16, 12, 16, 16),
        physics: const AlwaysScrollableScrollPhysics(),
        itemCount: _entries.length,
        itemBuilder: (_, index) => _entry(index),
      ),
    );
  }

  @override
  Widget build(BuildContext context) {
    final file = _file;
    return Column(
      children: [
        Padding(
          padding: const EdgeInsets.fromLTRB(14, 12, 14, 8),
          child: Row(
            children: [
              Expanded(
                child: SingleChildScrollView(
                  scrollDirection: Axis.horizontal,
                  child: WorkspaceBreadcrumbs(
                    rootPath: widget.root,
                    targetPath: file?['path'] ?? _directory,
                    onNavigate: _openDirectory,
                  ),
                ),
              ),
              if (file != null)
                OmniCircleButton(
                  tooltip: _english ? 'Download' : '下载',
                  icon: Icons.download_rounded,
                  size: 36,
                  onPressed: () => _download(file),
                )
              else
                OmniCircleButton(
                  tooltip: _english ? 'Refresh' : '刷新',
                  icon: Icons.refresh_rounded,
                  size: 36,
                  onPressed: _loading ? null : _reload,
                ),
            ],
          ),
        ),
        Expanded(child: file == null ? _listing() : _fileBody(file)),
      ],
    );
  }
}
