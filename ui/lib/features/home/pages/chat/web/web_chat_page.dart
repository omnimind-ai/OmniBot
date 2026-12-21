import 'dart:async';
import 'dart:convert';

import 'package:file_picker/file_picker.dart';
import 'package:flutter/material.dart';
import 'package:flutter/services.dart';
import 'package:lucide_icons_flutter/lucide_icons.dart';
import 'package:ui/features/home/pages/command_overlay/widgets/chat_input_area.dart';
import 'package:ui/features/home/widgets/home_conversation_tile_content.dart';
import 'package:ui/features/home/widgets/home_drawer_search_field.dart';
import 'package:ui/models/conversation_model.dart';
import 'package:ui/theme/theme_context.dart';

import '../chat_page_models.dart';
import '../widgets/chat_tablet_layout.dart';
import '../widgets/chat_widgets.dart';
import '../widgets/new_conversation_mode_selector.dart';
import 'web_chat_api.dart';
import 'web_context_pane.dart';
import 'web_conversations.dart';
import 'web_events_stub.dart' if (dart.library.js_interop) 'web_events.dart';

class WebChatPage extends StatefulWidget {
  const WebChatPage({super.key, required this.api, required this.bootstrap});
  final WebChatApi api;
  final Map<String, dynamic> bootstrap;

  @override
  State<WebChatPage> createState() => _WebChatPageState();
}

class _WebChatPageState extends State<WebChatPage>
    with ChatTabletLayout<WebChatPage> {
  late final WebConversations _chats;
  final _text = TextEditingController();
  final _focus = FocusNode();
  final _scroll = ScrollController();
  final _search = TextEditingController();
  final _searchFocus = FocusNode();
  final _composer = GlobalKey<ChatInputAreaState>();
  final _contextKey = GlobalKey();
  final _workspace = ValueNotifier(0);
  final _browser = ValueNotifier<Map<String, dynamic>?>(null);
  final _attachments = <ChatInputAttachment>[];
  StreamSubscription<(String, Map<String, dynamic>)>? _events;
  int _selection = 0;
  int _mobilePane = 1;
  bool _archived = false;
  bool _offline = false;
  bool _closed = false;
  int _attachmentSerial = 0;

  @override
  void initState() {
    super.initState();
    loadHdPadPanePreferences();
    _chats = WebConversations(widget.api, widget.bootstrap)
      ..addListener(_changed);
    _search.addListener(_changed);
    _listen();
    unawaited(_chats.refresh(selectFirst: true));
  }

  void _listen() {
    _events = openWebEvents(widget.api.url('/events')).listen(
      (event) {
        if (!mounted) return;
        final (name, data) = event;
        switch (name) {
          case 'open':
            setState(() {
              _offline = false;
              _closed = false;
            });
          case 'offline':
            setState(() => _offline = true);
          case 'workspace_changed':
            _workspace.value++;
          case 'browser_snapshot_updated':
            _browser.value = data['snapshot'] as Map<String, dynamic>?;
          default:
            _chats.event(name, data);
        }
      },
      onDone: () {
        if (mounted && _offline) {
          setState(() => _closed = true);
          unawaited(_chats.refresh(reload: true));
        }
      },
    );
  }

  void _changed() {
    if (_selection != _chats.selection) {
      _selection = _chats.selection;
      _text.clear();
      _attachments.clear();
      if (_scroll.hasClients && _scroll.positions.length == 1) {
        _scroll.jumpTo(0);
      }
    }
    setState(() {});
  }

  @override
  void dispose() {
    unawaited(_events?.cancel());
    _chats.dispose();
    _search.dispose();
    _searchFocus.dispose();
    _text.dispose();
    _focus.dispose();
    _scroll.dispose();
    _workspace.dispose();
    _browser.dispose();
    super.dispose();
  }

  @override
  void dismissPaneFocus() => FocusManager.instance.primaryFocus?.unfocus();

  Future<void> _pick(FileType type) async {
    final selection = _selection;
    try {
      final files = await FilePicker.pickFiles(type: type);
      for (final file in files) {
        final bytes = await file.readAsBytes();
        if (!mounted || _selection != selection) return;
        final mime =
            file.xFile.mimeType ??
            switch (file.extension?.toLowerCase()) {
              'jpg' || 'jpeg' => 'image/jpeg',
              'png' => 'image/png',
              'gif' => 'image/gif',
              'webp' => 'image/webp',
              'pdf' => 'application/pdf',
              'txt' => 'text/plain',
              _ => 'application/octet-stream',
            };
        setState(
          () => _attachments.add(
            ChatInputAttachment(
              id: 'web-${_attachmentSerial++}',
              name: file.name,
              path: '',
              size: bytes.length,
              mimeType: mime,
              isImage: mime.startsWith('image/'),
              previewBytes: bytes,
            ),
          ),
        );
      }
    } catch (_) {
      if (mounted && _selection == selection) {
        _chats.showError(const WebChatFailure(0, '无法读取所选文件'));
      }
    }
  }

  Future<void> _send({String? text}) async {
    if (_chats.sending || _chats.runtime?.isAiResponding == true) return;
    final source = text ?? _text.text;
    final files = List.of(_attachments);
    final selection = _selection;
    final sent = await _chats.send(source.trim(), [
      for (final item in files)
        {
          'fileName': item.name,
          'mimeType': item.mimeType,
          'size': item.size,
          'isImage': item.isImage,
          'dataUrl':
              'data:${item.mimeType};base64,${base64Encode(item.previewBytes!)}',
        },
    ]);
    if (!sent || !mounted || _selection != selection) return;
    if (_text.text == source) _text.clear();
    setState(() => _attachments.removeWhere(files.contains));
    _focus.requestFocus();
  }

  void _select(ConversationModel? item) {
    dismissPaneFocus();
    _mobilePane = 1;
    _chats.select(item);
  }

  Future<void> _delete(ConversationModel item) async {
    final confirmed = await showDialog<bool>(
      context: context,
      builder: (context) => AlertDialog(
        title: const Text('删除会话？'),
        content: Text('“${item.title}”将从手机删除，此操作无法撤销。'),
        actions: [
          TextButton(
            onPressed: () => Navigator.pop(context, false),
            child: const Text('取消'),
          ),
          FilledButton(
            onPressed: () => Navigator.pop(context, true),
            child: const Text('删除'),
          ),
        ],
      ),
    );
    if (mounted && confirmed == true) await _chats.modify(item, null);
  }

  Widget _sidebar({bool compact = false}) {
    final palette = context.omniPalette;
    final term = _search.text.trim().toLowerCase();
    final items = _chats.conversations
        .where(
          (item) =>
              item.isArchived == _archived &&
              [
                item.title,
                item.lastMessage,
                item.summary,
              ].any((s) => s?.toLowerCase().contains(term) == true),
        )
        .toList();
    return Column(
      children: [
        Padding(
          padding: const EdgeInsets.fromLTRB(12, 12, 6, 8),
          child: Row(
            children: [
              if (compact)
                BackButton(onPressed: () => setState(() => _mobilePane = 1)),
              Expanded(
                child: Text(
                  _archived ? '已归档' : '会话',
                  style: Theme.of(context).textTheme.titleMedium,
                ),
              ),
              IconButton(
                tooltip: _archived ? '返回会话' : '已归档',
                onPressed: () => setState(() => _archived = !_archived),
                icon: Icon(
                  _archived ? LucideIcons.arrowLeft : LucideIcons.archive,
                  size: 19,
                ),
              ),
              IconButton(
                tooltip: '新对话',
                icon: const Icon(LucideIcons.squarePen, size: 20),
                onPressed: () => _select(null),
              ),
            ],
          ),
        ),
        Padding(
          padding: const EdgeInsets.symmetric(horizontal: 10),
          child: HomeDrawerSearchField(
            controller: _search,
            focusNode: _searchFocus,
            isSearching: false,
            textColor: palette.textPrimary,
            hintText: '搜索会话',
          ),
        ),
        const SizedBox(height: 8),
        Expanded(
          child: items.isEmpty
              ? Center(
                  child: Text(
                    term.isNotEmpty
                        ? '未找到会话'
                        : _archived
                        ? '暂无归档'
                        : '暂无会话',
                    style: TextStyle(color: palette.textSecondary),
                  ),
                )
              : ListView.builder(
                  itemCount: items.length,
                  itemBuilder: (context, index) {
                    final item = items[index];
                    return Material(
                      key: ValueKey(item.threadKey),
                      color: _chats.selected?.threadKey == item.threadKey
                          ? palette.accentPrimary.withValues(alpha: 0.10)
                          : Colors.transparent,
                      borderRadius: BorderRadius.circular(12),
                      child: InkWell(
                        onTap: () => _select(item),
                        borderRadius: BorderRadius.circular(12),
                        child: Padding(
                          padding: const EdgeInsetsDirectional.only(start: 8),
                          child: Row(
                            children: [
                              Expanded(
                                child: HomeConversationTileContent(
                                  conversation: item,
                                  title: item.title.isEmpty
                                      ? '新对话'
                                      : item.title,
                                  badge: item.isPinned
                                      ? const Icon(LucideIcons.pin, size: 13)
                                      : null,
                                  isExecuting:
                                      _chats.selected?.id == item.id &&
                                      _chats.runtime?.isAiResponding == true,
                                ),
                              ),
                              PopupMenuButton<String>(
                                tooltip: '会话操作',
                                icon: const Icon(
                                  LucideIcons.ellipsis,
                                  size: 18,
                                ),
                                padding: EdgeInsets.zero,
                                constraints: const BoxConstraints(
                                  minWidth: 130,
                                ),
                                onSelected: (action) {
                                  switch (action) {
                                    case 'pin':
                                      unawaited(
                                        _chats.modify(item, {
                                          'isPinned': !item.isPinned,
                                        }),
                                      );
                                    case 'archive':
                                      unawaited(
                                        _chats.modify(item, {
                                          'isArchived': !item.isArchived,
                                        }),
                                      );
                                    case 'delete':
                                      unawaited(_delete(item));
                                  }
                                },
                                itemBuilder: (_) => [
                                  PopupMenuItem(
                                    value: 'pin',
                                    child: Text(item.isPinned ? '取消置顶' : '置顶'),
                                  ),
                                  PopupMenuItem(
                                    value: 'archive',
                                    child: Text(item.isArchived ? '恢复' : '归档'),
                                  ),
                                  const PopupMenuItem(
                                    value: 'delete',
                                    child: Text('删除'),
                                  ),
                                ],
                              ),
                            ],
                          ),
                        ),
                      ),
                    );
                  },
                ),
        ),
      ],
    );
  }

  Widget _workspacePane() => WebContextPane(
    key: _contextKey,
    api: widget.api,
    bootstrap: widget.bootstrap,
    workspaceRevision: _workspace,
    browserSnapshot: _browser,
  );

  Widget _chat(
    BuildContext context,
    BoxConstraints box,
    bool leftHidden,
    bool rightHidden, {
    bool compact = false,
  }) {
    final current = _chats.selected;
    final runtime = _chats.runtime;
    final processing = runtime?.isAiResponding == true;
    final agent = _chats.agent;
    final pure = agent == kNewConversationPureChatModeId;
    void conversations() => compact
        ? setState(() => _mobilePane = 0)
        : toggleHdPadLeftPaneCollapsed();
    void workspace() => compact
        ? setState(() => _mobilePane = 2)
        : toggleHdPadRightPaneCollapsed();
    return Column(
      children: [
        ChatAppBar(
          title: current?.title,
          activeMode: ChatSurfaceMode.normal,
          onMenuTap: conversations,
          onModeChanged: (_) => workspace(),
          onDisplayLayerChanged: (_) {},
          onTerminalEnvironmentTap: (_) {},
          onTerminalTap: () {},
          onBrowserTap: workspace,
          showTerminalActions: false,
          usePadLayout: true,
          showMenuButton: compact,
          showSurfaceSwitcher: false,
          showWorkspacePaneButton: true,
          onWorkspacePaneTap: workspace,
          onConversationPaneTap: compact ? null : conversations,
          conversationPaneVisible: !leftHidden,
          workspacePaneVisible: !rightHidden,
          activeAcpAgentId: agent,
          acpAgentModes: _chats.agents,
          isPureChatSelected: pure,
          actions: [
            ChatAppBarAction(
              label: '新对话',
              icon: LucideIcons.squarePen,
              onSelected: (_) => _select(null),
            ),
            for (final step in [-1, 1])
              if (_chats.historyTarget(step) != null)
                ChatAppBarAction(
                  label: step < 0 ? '上一会话' : '下一会话',
                  icon: step < 0
                      ? LucideIcons.arrowLeft
                      : LucideIcons.arrowRight,
                  onSelected: (_) => _chats.navigate(step),
                ),
          ],
        ),
        if (_offline || _chats.error != null)
          Row(
            children: [
              const SizedBox(width: 16),
              Expanded(
                child: Text(
                  _chats.error ?? '与手机的连接已断开',
                  maxLines: 2,
                  overflow: TextOverflow.ellipsis,
                  style: TextStyle(color: Theme.of(context).colorScheme.error),
                ),
              ),
              if (_closed)
                TextButton(
                  onPressed: () {
                    setState(() => _closed = false);
                    _listen();
                  },
                  child: const Text('重新连接'),
                ),
              if (_chats.error != null)
                IconButton(
                  onPressed: () => _chats.showError(null),
                  icon: const Icon(Icons.close),
                ),
            ],
          ),
        Expanded(
          child: _chats.loading
              ? const Center(child: CircularProgressIndicator.adaptive())
              : ChatMessageList(
                  key: ValueKey(current?.threadKey),
                  messages: runtime?.messages ?? const [],
                  scrollController: _scroll,
                  onBeforeTaskExecute: () async {},
                  onCancelTask: (_) => _chats.cancel(),
                  useAcpPresentation: true,
                  hideToolCards: pure,
                  activeAcpAgentId: pure ? null : agent,
                  activeAgentTurnIds: runtime?.activeAgentTurnIds ?? const {},
                  emptyGreetingAgentName: _chats.agents
                      .where((a) => a.id == agent)
                      .firstOrNull
                      ?.name,
                ),
        ),
        if (current == null)
          NewConversationModeSelector(
            selectedId: agent,
            agentModes: _chats.agents,
            onSelected: _chats.chooseAgent,
            enabled: !_chats.sending,
          ),
        Focus(
          canRequestFocus: false,
          onKeyEvent: (_, event) {
            if (event.logicalKey != LogicalKeyboardKey.enter ||
                HardwareKeyboard.instance.isShiftPressed ||
                !_text.value.composing.isCollapsed) {
              return KeyEventResult.ignored;
            }
            if (event is KeyDownEvent) unawaited(_send());
            return KeyEventResult.handled;
          },
          child: ChatInputWrapper(
            inputAreaKey: _composer,
            controller: _text,
            focusNode: _focus,
            isProcessing: processing,
            onSendMessage: _send,
            onCancelTask: _chats.cancel,
            onPopupVisibilityChanged: (_) {},
            onPickAttachment: () => _pick(FileType.any),
            onPickImages: () => _pick(FileType.image),
            useAttachmentPickerForPlus: true,
            attachments: List.of(_attachments),
            unavailableMessage: _chats.unavailable,
            onRemoveAttachment: (id) => setState(
              () => _attachments.removeWhere((item) => item.id == id),
            ),
            topBanner: _chats.sending && !processing
                ? const LinearProgressIndicator()
                : null,
          ),
        ),
        const SizedBox(height: 8),
      ],
    );
  }

  @override
  Widget build(BuildContext context) => Scaffold(
    backgroundColor: context.omniPalette.pageBackground,
    body: SafeArea(
      child: LayoutBuilder(
        builder: (context, box) {
          if (!isChatWorkspaceViewport(box.biggest)) {
            return IndexedStack(
              index: _mobilePane,
              children: [
                _sidebar(compact: true),
                _chat(context, box, true, true, compact: true),
                Column(
                  children: [
                    Align(
                      alignment: AlignmentDirectional.centerStart,
                      child: BackButton(
                        onPressed: () => setState(() => _mobilePane = 1),
                      ),
                    ),
                    Expanded(child: _workspacePane()),
                  ],
                ),
              ],
            );
          }
          return CallbackShortcuts(
            bindings: {
              const SingleActivator(LogicalKeyboardKey.keyB, control: true):
                  toggleHdPadLeftPaneCollapsed,
              const SingleActivator(LogicalKeyboardKey.keyE, control: true):
                  toggleHdPadRightPaneCollapsed,
            },
            child: buildTabletWorkspace(
              conversations: (_) => _sidebar(),
              chat: _chat,
              workspace: _workspacePane,
            ),
          );
        },
      ),
    ),
  );
}
