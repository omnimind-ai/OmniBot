import 'dart:async';

import 'package:flutter/foundation.dart';
import 'package:ui/models/chat_message_model.dart';
import 'package:ui/models/conversation_model.dart';

import '../services/chat_conversation_runtime_coordinator.dart';
import '../widgets/chat_widgets.dart' show ChatAcpAgentModeOption;
import '../widgets/new_conversation_mode_selector.dart';
import 'web_chat_api.dart';

/// Browser navigation and requests only. The phone owns ACP prompts,
/// cancellation and durable history. Both HTTP and SSE carry its display
/// snapshots through the same Flutter conversation coordinator.
class WebConversations extends ChangeNotifier {
  WebConversations(this.api, Map<String, dynamic> bootstrap) {
    final retired = (bootstrap['retiredAgentIds'] as List? ?? []).toSet();
    agents = [
      for (final profile
          in (bootstrap['agentProfiles'] as List? ?? []).whereType<Map>())
        if (!retired.contains(profile['id']) && profile['id'] is String)
          ChatAcpAgentModeOption(
            id: profile['id'] as String,
            name: (profile['name'] ?? profile['id']).toString(),
            enabled: profile['enabled'] != false,
          ),
    ];
    _retired = retired;
  }

  final WebChatApi api;
  final _coordinator = ChatConversationRuntimeCoordinator.instance;
  late final List<ChatAcpAgentModeOption> agents;
  late final Set<dynamic> _retired;
  List<ConversationModel> conversations = [];
  ConversationModel? selected;
  String draftAgent = 'xiaowan-acp';
  String? error;
  bool loading = false;
  bool _disposed = false;
  int _listRevision = 0;
  int _readRevision = 0;
  int _selection = 0;
  int _account = 0;
  final List<int> _navigation = [];
  int _position = -1;
  final Set<int> _pending = {};
  int get selection => _selection;
  int get _requestKey => selected?.id ?? -_selection;
  bool get sending => _pending.contains(_requestKey);
  String get agent => selected == null
      ? draftAgent
      : selected!.mode == ConversationMode.chatOnly
      ? kNewConversationPureChatModeId
      : selected!.agentId ?? '';
  String? get unavailable {
    if (selected != null &&
        ![
          ConversationMode.chatOnly,
          ConversationMode.agent,
        ].contains(selected!.mode)) {
      return '此会话仅支持查看历史，请新建对话';
    }
    if (agent.isEmpty || _retired.contains(agent)) return '此助手已不可用，请新建对话';
    return null;
  }

  ChatConversationRuntimeState? get runtime {
    final item = selected;
    return item == null
        ? null
        : _coordinator.runtimeFor(
            conversationId: item.id,
            mode: item.mode.storageValue,
          );
  }

  @override
  void dispose() {
    _disposed = true;
    _readRevision++;
    _listRevision++;
    for (final item in conversations) {
      _discard(item);
    }
    super.dispose();
  }

  void _discard(ConversationModel item) =>
      _coordinator.discardConversationRuntime(
        conversationId: item.id,
        mode: item.mode.storageValue,
      );

  void showError(Object? value) {
    if (_disposed) return;
    error = value == null
        ? null
        : value is WebChatFailure
        ? value.message
        : '连接失败，请检查手机上的本机服务';
    notifyListeners();
  }

  Future<void> refresh({bool selectFirst = false, bool reload = false}) async {
    final revision = ++_listRevision;
    final selection = _selection;
    try {
      final result = await api.request(
        '/conversations',
        query: {'includeArchived': true},
      ) as List;
      if (_disposed || revision != _listRevision) return;
      final next =
          result
              .whereType<Map<String, dynamic>>()
              .map(ConversationModel.fromJson)
              .toList()
            ..sort(
              (a, b) => a.isPinned == b.isPinned
                  ? b.updatedAt.compareTo(a.updatedAt)
                  : a.isPinned
                  ? -1
                  : 1,
            );
      final ids = next.map((item) => item.threadKey).toSet();
      for (final item in conversations) {
        if (!ids.contains(item.threadKey)) _discard(item);
      }
      conversations = next;
      final current = next
          .where((c) => c.threadKey == selected?.threadKey)
          .firstOrNull;
      if ((selectFirst && selection == _selection && selected == null) ||
          (selected != null &&
              (current == null ||
                  (current.isArchived && !selected!.isArchived)))) {
        select(next.where((item) => !item.isArchived).firstOrNull);
        return;
      }
      selected = current;
      notifyListeners();
      if (reload) await read();
    } catch (e) {
      if (revision == _listRevision) showError(e);
    }
  }

  void select(ConversationModel? item, {bool record = true}) {
    _selection++;
    _readRevision++;
    selected = item;
    error = null;
    loading = item != null && runtime == null;
    if (item != null) {
      _coordinator.restoreNaHistoryView(item);
      if (record && (_position < 0 || _navigation[_position] != item.id)) {
        _navigation.removeRange(_position + 1, _navigation.length);
        _navigation.add(item.id);
        _position++;
      }
      unawaited(read());
    }
    notifyListeners();
  }

  int? historyTarget(int step) {
    for (
      var i = _position + step;
      i >= 0 && i < _navigation.length;
      i += step
    ) {
      if (conversations.any((c) => c.id == _navigation[i] && !c.isArchived)) {
        return i;
      }
    }
    return null;
  }

  void navigate(int step) {
    final i = historyTarget(step);
    if (i == null) return;
    _position = i;
    select(
      conversations.firstWhere((c) => c.id == _navigation[i]),
      record: false,
    );
  }

  void chooseAgent(String id) {
    draftAgent = id;
    notifyListeners();
  }

  Future<void> read() async {
    final item = selected;
    if (item == null || _disposed) return;
    final revision = ++_readRevision;
    try {
      final result = await api.request(
        '/conversations/${item.id}/messages',
        query: {'mode': item.mode.storageValue, 'withRun': true},
      );
      if (revision != _readRevision || _disposed) return;
      _display(
        item,
        result is List ? {'messages': result} : result as Map<String, dynamic>,
      );
    } catch (e) {
      if (revision == _readRevision) {
        loading = false;
        showError(e);
      }
    }
  }

  void _display(
    ConversationModel item,
    Map<String, dynamic> data, {
    bool pushed = false,
  }) {
    final messages = (data['messages'] as List)
        .whereType<Map<String, dynamic>>()
        .map(ChatMessageModel.fromJson)
        .toList();
    if (pushed) {
      // A queued event can precede the HTTP history we already displayed.
      // Only a fresh read from the owner can confirm removal of a query.
      final ids = messages.map((message) => message.id).toSet();
      if (runtime?.messages.any((m) => m.user == 1 && !ids.contains(m.id)) ==
          true) {
        unawaited(read());
        return;
      }
    }
    final run = data['activeRun'] as Map?;
    final taskId = run?['taskId'] as String?;
    _coordinator.replaceConversationSnapshot(
      conversationId: item.id,
      mode: item.mode.storageValue,
      conversation: item,
      messages: messages,
      isAiResponding: taskId != null,
      currentDispatchTurnId: taskId,
      lastAgentTurnId: run?['turnId'] as String?,
    );
    loading = false;
    notifyListeners();
  }

  void event(String name, Map<String, dynamic> data) {
    if (_disposed) return;
    if (name == 'conversation_updated' &&
        data['reason'] == 'na_history_owner_changed') {
      _account++;
      _coordinator.discardNaHistoryViews();
      conversations.removeWhere((c) => c.agentId == 'na-cloud');
      if (selected?.agentId == 'na-cloud' ||
          selected == null && draftAgent == 'na-cloud') {
        select(null);
      }
      notifyListeners();
      unawaited(refresh(reload: true, selectFirst: _selection == 0));
      return;
    }
    if (name.startsWith('conversation_')) {
      unawaited(refresh(selectFirst: _selection == 0));
      return;
    }
    final item = selected;
    if (item == null || data['conversationId'] != item.id) return;
    final mode = data['conversationMode'] ?? data['mode'];
    if (mode != null &&
        ConversationMode.fromStorageValue(mode.toString()) != item.mode) {
      return;
    }
    if (name == 'messages_replaced' && data['messages'] is List) {
      _readRevision++;
      _display(item, data, pushed: true);
    } else if (name == 'chat_task_event') {
      if (data['kind'] == 'error' && data['error'] != null) {
        showError(WebChatFailure(409, data['error'].toString()));
      }
      unawaited(read());
    }
  }

  Future<void> modify(
    ConversationModel item,
    Map<String, dynamic>? changes,
  ) async {
    try {
      await api.request(
        '/conversations/${item.id}',
        method: changes == null ? 'DELETE' : 'PATCH',
        body: changes,
      );
      if (!_disposed) await refresh();
    } catch (e) {
      showError(e);
    }
  }

  Future<bool> send(String text, List<Map<String, dynamic>> attachments) async {
    if (unavailable != null ||
        sending ||
        loading ||
        runtime?.isAiResponding == true ||
        (text.isEmpty && attachments.isEmpty)) {
      return false;
    }
    var target = selected;
    final original = _requestKey;
    final selection = _selection;
    final account = _account;
    final owner = agent;
    final pure = owner == kNewConversationPureChatModeId;
    final agentId = pure ? 'xiaowan-acp' : owner;
    bool current() =>
        !_disposed &&
        _selection == selection &&
        (owner != 'na-cloud' || account == _account);
    _pending.add(original);
    error = null;
    notifyListeners();
    try {
      if (target == null) {
        final result = await api.request(
          '/conversations',
          method: 'POST',
          body: {
            'title': '新对话',
            'mode': pure ? 'chat_only' : 'agent',
            'agentId': agentId,
          },
        );
        if (!current()) return false;
        target = ConversationModel.fromJson(result as Map<String, dynamic>);
        _listRevision++;
        selected = target;
        _pending.add(target.id);
        conversations = [
          target,
          ...conversations.where((c) => c.id != target!.id),
        ];
        _coordinator.restoreNaHistoryView(target);
        _navigation.removeRange(_position + 1, _navigation.length);
        _navigation.add(target.id);
        _position++;
        notifyListeners();
      }
      // The native service allocates the task ID and commits the user entry
      // before sending session/prompt. Never replay an ambiguous HTTP failure.
      await api.request(
        '/conversations/${target.id}/runs',
        method: 'POST',
        body: {
          'userMessage': text,
          'userMessageCreatedAt': DateTime.now().millisecondsSinceEpoch,
          'conversationMode': target.mode.storageValue,
          'agentId': agentId,
          'attachments': attachments,
        },
      );
      return current();
    } catch (e) {
      if (current()) showError(e);
      return false;
    } finally {
      _pending.remove(original);
      _pending.remove(target?.id);
      if (!_disposed) {
        notifyListeners();
        if (current() && target != null) unawaited(read());
      }
    }
  }

  Future<void> cancel() async {
    final id = runtime?.currentDispatchTurnId;
    final selection = _selection;
    if (id == null) return;
    try {
      await api.request(
        '/tasks/${Uri.encodeComponent(id)}/cancel',
        method: 'POST',
      );
      if (!_disposed && _selection == selection) await read();
    } catch (e) {
      if (_selection == selection) showError(e);
    }
  }
}
