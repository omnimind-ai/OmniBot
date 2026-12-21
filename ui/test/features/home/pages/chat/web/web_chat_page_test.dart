import 'dart:async';

import 'package:flutter/material.dart';
import 'package:flutter_riverpod/flutter_riverpod.dart';
import 'package:flutter_test/flutter_test.dart';
import 'package:shared_preferences/shared_preferences.dart';
import 'package:ui/features/home/pages/chat/web/web_chat_api.dart';
import 'package:ui/features/home/pages/chat/web/web_chat_page.dart';
import 'package:ui/features/home/pages/chat/web/web_conversations.dart';
import 'package:ui/features/home/pages/chat/widgets/chat_pane_resize_handle.dart';
import 'package:ui/features/home/pages/chat/widgets/chat_widgets.dart';
import 'package:ui/features/home/pages/chat/widgets/new_conversation_mode_selector.dart';
import 'package:ui/features/home/widgets/home_conversation_tile_content.dart';
import 'package:ui/services/storage_service.dart';
import 'package:ui/web_main.dart' show WebChatApp;

const bootstrap = <String, dynamic>{
  'agentProfiles': [
    {'id': 'xiaowan-acp', 'name': '小万', 'enabled': true},
    {'id': 'na-cloud', 'name': 'Na', 'enabled': true},
  ],
  'retiredAgentIds': ['retired'],
};

Map<String, dynamic> thread(int id, {String agent = 'xiaowan-acp'}) => {
  'id': id,
  'mode': 'agent',
  'title': 'Thread $id',
  'agentId': agent,
  'createdAt': 1000,
  'updatedAt': 1000 - id,
};

Map<String, dynamic> snapshot(String message, {String? task}) => {
  'messages': [
    {
      'id': 'query',
      'type': 1,
      'user': 1,
      'content': {'text': message},
      'createAt': 123,
    },
  ],
  if (task != null) 'activeRun': {'taskId': task, 'turnId': 'turn-$task'},
};

class _Api extends WebChatApi {
  final rows = [thread(1), thread(2)];
  final calls = <(String, String, Map<String, dynamic>?)>[];
  Completer<Map<String, dynamic>>? pending;
  Completer<void>? sending;
  String? active;
  bool fail = false;
  bool loggedIn = true;

  @override
  Future<dynamic> request(
    String path, {
    String method = 'GET',
    Map<String, dynamic>? body,
    Map<String, dynamic>? query,
  }) async {
    calls.add((method, path, body ?? query));
    if (path == '/session/bootstrap') {
      loggedIn = body!['token'] == 'abc';
      return {};
    }
    if (path == '/bootstrap') {
      if (!loggedIn) throw const WebChatFailure(401, 'Login');
      return bootstrap;
    }
    if (path == '/conversations' && method == 'POST') {
      final row = {...thread(3), ...body!};
      rows.add(row);
      return row;
    }
    if (path == '/conversations') return List.of(rows);
    if (path.endsWith('/messages')) {
      final wait = pending;
      pending = null;
      if (wait != null) return wait.future;
      return snapshot(path, task: active);
    }
    if (path.endsWith('/runs')) {
      if (fail) throw const WebChatFailure(409, 'not admitted');
      await sending?.future;
      return {'status': 'accepted'};
    }
    if (path.endsWith('/cancel')) {
      active = null;
      return {};
    }
    throw StateError(path);
  }
}

void main() {
  TestWidgetsFlutterBinding.ensureInitialized();
  late _Api api;
  late WebConversations chats;
  setUp(() async {
    SharedPreferences.setMockInitialValues({});
    await StorageService.init();
    api = _Api();
    chats = WebConversations(api, bootstrap);
  });
  tearDown(() {
    chats.dispose();
    api.close();
  });

  test(
    'late GET and SSE cannot replace another conversation or a newer snapshot',
    () async {
      await chats.refresh();
      final stale = api.pending = Completer();
      chats.select(chats.conversations.first);
      chats.event('messages_replaced', {
        'conversationId': 1,
        'mode': 'agent',
        ...snapshot('current', task: 'A'),
      });
      stale.complete(snapshot('old'));
      await Future<void>.delayed(Duration.zero);
      expect(chats.runtime!.messages.single.content!['text'], 'current');
      expect(chats.runtime!.activeAgentTurnIds, contains('turn-A'));
      chats.select(chats.conversations.last);
      chats.event('messages_replaced', {
        'conversationId': 1,
        'mode': 'agent',
        ...snapshot('stale'),
      });
      await Future<void>.delayed(Duration.zero);
      expect(
        chats.runtime!.messages.single.content!['text'],
        '/conversations/2/messages',
      );
      expect(chats.runtime!.isAiResponding, isFalse);
      chats.navigate(-1);
      expect(chats.selected?.id, 1);
      chats.navigate(1);
      expect(chats.selected?.id, 2);
    },
  );

  test(
    'a delayed event cannot remove a committed question during revalidation',
    () async {
      await chats.refresh(selectFirst: true);
      await Future<void>.delayed(Duration.zero);
      final confirmation = api.pending = Completer();
      chats.event('messages_replaced', {
        'conversationId': 1,
        'mode': 'agent',
        'messages': [],
      });
      expect(chats.runtime!.messages.single.id, 'query');
      confirmation.complete(snapshot('confirmed'));
      await Future<void>.delayed(Duration.zero);
      expect(chats.runtime!.messages.single.text, 'confirmed');
    },
  );

  test(
    'reconnect reads the host reservation and cancels exactly its task',
    () async {
      api.active = 'actor:123';
      await chats.refresh(selectFirst: true);
      await Future<void>.delayed(Duration.zero);
      expect(chats.runtime!.isAiResponding, isTrue);
      await chats.cancel();
      expect(api.calls.map((e) => e.$2), contains('/tasks/actor%3A123/cancel'));
      expect(chats.runtime!.isAiResponding, isFalse);
      expect(chats.runtime!.activeAgentTurnIds, isEmpty);
    },
  );

  test(
    'draft admits only one prompt, preserves owner, no replay after failure',
    () async {
      chats.chooseAgent('na-cloud');
      final sent = api.sending = Completer<void>();
      final first = chats.send('hello', [
        {'fileName': 'x.png', 'dataUrl': 'data:image/png;base64,AA=='},
      ]);
      await Future<void>.delayed(Duration.zero);
      expect(await chats.send('hello', []), isFalse);
      sent.complete();
      expect(await first, isTrue);
      final run = api.calls.singleWhere((c) => c.$2.endsWith('/runs'));
      expect(run.$3!['agentId'], 'na-cloud');
      expect(run.$3!['attachments'], hasLength(1));
      api.fail = true;
      expect(await chats.send('test', []), isFalse);
      expect(chats.error, 'not admitted');
      expect(api.calls.where((c) => c.$2.endsWith('/runs')), hasLength(2));
      expect(api.calls.where((c) => c.$1 == 'DELETE'), isEmpty);
    },
  );

  test(
    'Na owner change evicts stale views and ignores a late response',
    () async {
      api.rows[0] = thread(1, agent: 'na-cloud');
      await chats.refresh();
      final stale = api.pending = Completer();
      chats.select(chats.conversations.first);
      api.rows.removeAt(0);
      chats.event('conversation_updated', {
        'reason': 'na_history_owner_changed',
      });
      stale.complete(snapshot('private'));
      await Future<void>.delayed(Duration.zero);
      expect(chats.selected, isNull);
      expect(chats.runtime, isNull);
      expect(chats.conversations.single.id, 2);
    },
  );

  test('retired and ownerless conversations are view-only', () async {
    api.rows
      ..clear()
      ..addAll([thread(1, agent: 'retired'), thread(2, agent: '')]);
    await chats.refresh();
    for (final row in chats.conversations) {
      chats.select(row);
      await Future<void>.delayed(Duration.zero);
      expect(chats.unavailable, isNotNull);
      expect(await chats.send('no', []), isFalse);
    }
    expect(api.calls.where((c) => c.$1 == 'POST'), isEmpty);
  });

  testWidgets(
    'token login mounts shared tablet panes, search, draft and narrow layout',
    (tester) async {
      tester.view.devicePixelRatio = 1;
      tester.view.physicalSize = const Size(1300, 850);
      addTearDown(tester.view.reset);
      api.loggedIn = false;
      await tester.pumpWidget(ProviderScope(child: WebChatApp(api: api)));
      await tester.pump();
      await tester.enterText(find.byType(TextField), 'abc');
      await tester.tap(find.text('连接手机'));
      await tester.pump();
      await tester.pump(const Duration(milliseconds: 400));
      expect(find.byType(WebChatPage), findsOneWidget);
      expect(find.byType(ChatPaneResizeHandle), findsNWidgets(2));
      expect(find.byType(ChatMessageList), findsOneWidget);
      expect(find.byType(ChatInputWrapper), findsOneWidget);
      expect(find.byType(HomeConversationTileContent), findsNWidgets(2));
      await tester.enterText(find.byType(TextField).first, 'Thread 2');
      await tester.pump();
      expect(find.byType(HomeConversationTileContent), findsOneWidget);
      await tester.tap(find.byTooltip('新对话').first);
      await tester.pump();
      expect(find.byType(NewConversationModeSelector), findsOneWidget);
      expect(
        api.calls.where((c) => c.$2 == '/conversations' && c.$1 == 'POST'),
        isEmpty,
      );
      final input = find.descendant(
        of: find.byType(ChatInputWrapper),
        matching: find.byType(TextField),
      );
      await tester.enterText(input, 'hello');
      await tester.pump();
      await tester.tap(
        find.byKey(const ValueKey('chat-input-send-or-stop-button')),
      );
      await tester.pump();
      expect(api.calls.where((c) => c.$2.endsWith('/runs')), hasLength(1));
      tester.view.physicalSize = const Size(390, 780);
      await tester.pump();
      await tester.pump(const Duration(milliseconds: 500));
      expect(find.byType(ChatPaneResizeHandle), findsNothing);
      expect(find.byType(ChatMessageList), findsOneWidget);
      await tester.pumpWidget(const SizedBox());
    },
  );
}
