import 'dart:async';
import 'package:flutter/services.dart';
import 'package:ui/features/home/pages/chat/utils/agent_run_timeline.dart';
import 'package:flutter_test/flutter_test.dart';
import 'package:ui/features/home/pages/chat/chat_page_models.dart';
import 'package:ui/features/home/pages/chat/services/chat_conversation_runtime_coordinator.dart';
import 'package:ui/models/chat_message_model.dart';
import 'package:ui/models/conversation_model.dart';
import 'package:ui/services/voice_playback_coordinator.dart';

void main() {
  TestWidgetsFlutterBinding.ensureInitialized();

  const channelName = 'cn.com.omnimind.bot/AssistCoreEvent';
  const codec = StandardMethodCodec();
  const methodChannel = MethodChannel(channelName);
  const voiceChannel = MethodChannel('cn.com.omnimind.bot/VoicePlayback');
  const agentEventsChannel = MethodChannel(
    'cn.com.omnimind.bot/AgentRuntimeEvents',
  );
  final coordinator = ChatConversationRuntimeCoordinator.instance;
  final recordedMethodCalls = <MethodCall>[];

  test('compaction observations cannot overwrite the saved user threshold', () {
    final runtime = coordinator.ensureRuntime(
      conversationId: 99109,
      mode: kChatRuntimeModeAgent,
    );
    runtime.conversation = ConversationModel(
      id: 99109,
      title: 'budget',
      status: 0,
      messageCount: 0,
      promptTokenThreshold: 64000,
      createdAt: 1,
      updatedAt: 1,
    );
    coordinator.beginContextCompaction(
      conversationId: 99109,
      mode: kChatRuntimeModeAgent,
      latestPromptTokens: 31000,
      promptTokenThreshold: 32000,
    );
    expect(runtime.conversation!.latestPromptTokens, 31000);
    expect(runtime.conversation!.promptTokenThreshold, 64000);
    coordinator.finishContextCompaction(
      conversationId: 99109,
      mode: kChatRuntimeModeAgent,
      latestPromptTokens: 8000,
      promptTokenThreshold: 32000,
    );
    expect(runtime.conversation!.promptTokenThreshold, 64000);
  });

  Map<String, dynamic> acpEvent(
    String method, {
    required String turnId,
    String? sessionId,
    Map<String, dynamic> params = const <String, dynamic>{},
    String agentId = 'xiaowan-acp',
    String agentName = '小万',
    int? conversationId,
    bool hostAssignedTurn = false,
  }) {
    return <String, dynamic>{
      if (conversationId != null) 'conversationId': conversationId,
      if (sessionId != null) 'sessionId': sessionId,
      // A host reservation can admit the first event when the Agent omits
      // turn/started. Once an explicit session is present, later events must
      // still prove that they belong to the admitted session.
      if (hostAssignedTurn || method == 'turn/started' || sessionId == null)
        'allowImplicitTurnAdmission': true,
      'agentId': agentId,
      'agentName': agentName,
      'threadId': turnId,
      'turnId': turnId,
      'message': <String, dynamic>{
        'method': method,
        'params': <String, dynamic>{
          if (!hostAssignedTurn) 'turnId': turnId,
          if (sessionId != null) 'sessionId': sessionId,
          ...params,
        },
      },
    };
  }

  void applyAcp(
    int conversationId,
    String method, {
    required String turnId,
    String? sessionId,
    Map<String, dynamic> params = const <String, dynamic>{},
    String mode = kChatRuntimeModeAgent,
    String agentId = 'xiaowan-acp',
    String agentName = '小万',
    bool hostAssignedTurn = false,
  }) {
    if (method == 'turn/started' &&
        coordinator
                .runtimeFor(conversationId: conversationId, mode: mode)
                ?.currentDispatchTurnId ==
            null) {
      coordinator.beginAcpTurn(
        taskId: turnId,
        conversationId: conversationId,
        mode: mode,
      );
    }
    coordinator.applyAgentEvent(
      conversationId: conversationId,
      mode: mode,
      event: acpEvent(
        method,
        turnId: turnId,
        sessionId: sessionId,
        params: params,
        agentId: agentId,
        agentName: agentName,
        conversationId: conversationId,
        hostAssignedTurn: hostAssignedTurn,
      ),
    );
  }

  void completePrompt(
    int conversationId, {
    required String turnId,
    String? sessionId,
    String mode = kChatRuntimeModeAgent,
    Map<String, dynamic> params = const {},
  }) {
    final runtime = coordinator.runtimeFor(
      conversationId: conversationId,
      mode: mode,
    )!;
    coordinator.applyAcpPromptResponse(
      taskId: runtime.activeRunId ?? runtime.currentDispatchTurnId ?? turnId,
      conversationId: conversationId,
      mode: mode,
      sessionId: sessionId ?? runtime.activeAcpSessionId,
      turnId: turnId,
      stopReason: params['stopReason'] as String? ?? 'end_turn',
    );
  }

  Future<void> emitPlatformEvent(String method, [dynamic arguments]) async {
    await TestDefaultBinaryMessengerBinding.instance.defaultBinaryMessenger
        .handlePlatformMessage(
          channelName,
          codec.encodeMethodCall(MethodCall(method, arguments)),
          (ByteData? _) {},
        );
    await Future<void>.delayed(Duration.zero);
  }

  test('committed title updates cached conversation without changing turn or messages', () async {
    coordinator.ensureInitialized();
    final runtime = coordinator.ensureRuntime(
      conversationId: 99119,
      mode: kChatRuntimeModeAgent,
      conversation: ConversationModel(
        id: 99119,
        title: 'Question',
        status: 0,
        messageCount: 1,
        createdAt: 1,
        updatedAt: 2,
      ),
      initialMessages: [ChatMessageModel.userMessage('Question')],
    );
    final other = coordinator.ensureRuntime(
      conversationId: 99120,
      mode: kChatRuntimeModeAgent,
      conversation: ConversationModel(
        id: 99120,
        title: 'Other',
        status: 0,
        messageCount: 0,
        createdAt: 1,
        updatedAt: 2,
      ),
    );
    final messages = List<ChatMessageModel>.from(runtime.messages);
    final turn = runtime.currentDispatchTurnId;
    await emitPlatformEvent('onConversationListChanged', {
      'reason': 'conversation_updated',
      'conversation': {'id': 99119, 'title': 'Generated title'},
    });
    expect(runtime.conversation!.title, 'Generated title');
    expect(runtime.conversation!.updatedAt, 2);
    expect(runtime.currentDispatchTurnId, turn);
    expect(runtime.messages, messages);
    expect(other.conversation!.title, 'Other');
  });

  Future<void> emitAgentEvent(Map<String, dynamic> event) async {
    await TestDefaultBinaryMessengerBinding.instance.defaultBinaryMessenger
        .handlePlatformMessage(
          agentEventsChannel.name,
          codec.encodeSuccessEnvelope(event),
          (ByteData? _) {},
        );
    await Future<void>.delayed(Duration.zero);
  }

  Map<String, dynamic> textUpdate(
    String session,
    String message,
    String text,
  ) => {
    'method': 'session/update',
    'allowImplicitTurnAdmission': true,
    'params': {
      'sessionId': session,
      'update': {
        'sessionUpdate': 'agent_message_chunk',
        'messageId': message,
        'content': {'type': 'text', 'text': text},
      },
    },
  };

  setUp(() async {
    coordinator.resetForTest();
    await VoicePlaybackCoordinator.instance.debugResetForTest();
    recordedMethodCalls.clear();
    TestDefaultBinaryMessengerBinding.instance.defaultBinaryMessenger
        .setMockMethodCallHandler(methodChannel, (call) async {
          recordedMethodCalls.add(call);
          switch (call.method) {
            case 'getConversations':
              return <Map<String, dynamic>>[];
            case 'getSceneModelBindings':
              return <Map<String, dynamic>>[];
            case 'getSceneVoiceConfig':
              return <String, dynamic>{'autoPlay': false};
            default:
              return 'SUCCESS';
          }
        });
    TestDefaultBinaryMessengerBinding.instance.defaultBinaryMessenger
        .setMockMethodCallHandler(voiceChannel, (call) async => true);
    TestDefaultBinaryMessengerBinding.instance.defaultBinaryMessenger
        .setMockMethodCallHandler(agentEventsChannel, (call) async => null);
    coordinator.ensureInitialized();
    await Future<void>.delayed(Duration.zero);
  });

  tearDown(() async {
    coordinator.resetForTest();
    await VoicePlaybackCoordinator.instance.debugResetForTest();
    TestDefaultBinaryMessengerBinding.instance.defaultBinaryMessenger
        .setMockMethodCallHandler(methodChannel, null);
    TestDefaultBinaryMessengerBinding.instance.defaultBinaryMessenger
        .setMockMethodCallHandler(voiceChannel, null);
    TestDefaultBinaryMessengerBinding.instance.defaultBinaryMessenger
        .setMockMethodCallHandler(agentEventsChannel, null);
  });

  for (final fail in [false, true]) {
    test(
      'history removal becomes visible only after native commit, fail=$fail',
      () async {
        const id = 88203;
        final runtime = coordinator.ensureRuntime(
          conversationId: id,
          mode: kChatRuntimeModeAgent,
        );
        final removed = ChatMessageModel.userMessage('original', id: 'removed');
        final retained = ChatMessageModel.userMessage('older', id: 'retained');
        runtime.messages.addAll([removed, retained]);
        final entered = Completer<void>();
        final release = Completer<void>();
        TestDefaultBinaryMessengerBinding.instance.defaultBinaryMessenger
            .setMockMethodCallHandler(methodChannel, (call) async {
              recordedMethodCalls.add(call);
              if (call.method == 'replaceConversationMessages') {
                entered.complete();
                await release.future;
                if (fail) throw PlatformException(code: 'storage-failure');
              }
              return 'SUCCESS';
            });
        final write = coordinator.persistConversationMessageSnapshot(
          conversationId: id,
          mode: kChatRuntimeModeAgent,
          messages: [retained],
          allowHistoryRemoval: true,
          removedMessageIds: ['removed'],
        );
        final completion = fail ? expectLater(write, throwsStateError) : write;
        await entered.future;
        expect(runtime.messages.map((message) => message.id), [
          'removed',
          'retained',
        ]);
        final request = recordedMethodCalls.lastWhere(
          (call) => call.method == 'replaceConversationMessages',
        );
        expect(
          (request.arguments['messages'] as List).map((row) => row['id']),
          ['retained'],
        );
        runtime.messages.insert(
          0,
          ChatMessageModel.userMessage('new', id: 'concurrent'),
        );
        if (fail) {
          coordinator.beginAcpTurn(
            taskId: 'new-turn',
            conversationId: id,
            mode: kChatRuntimeModeAgent,
          );
        }
        release.complete();
        await completion;
        expect(
          runtime.messages.map((message) => message.id),
          fail
              ? ['concurrent', 'removed', 'retained']
              : ['concurrent', 'retained'],
        );
        if (fail) {
          expect(identical(runtime.messages[1], removed), isTrue);
          expect(runtime.activeRunId, 'new-turn');
          expect(runtime.isAiResponding, isTrue);
        }
      },
    );
  }

  test('native ACP projection persists while chat observers detach', () async {
    const conversationId = 99201;
    const taskId = 'home-background-prompt';
    const sessionId = 'home-background-session';
    coordinator.beginAcpTurn(
      taskId: taskId,
      conversationId: conversationId,
      mode: kChatRuntimeModeAgent,
    );
    expect(
      coordinator.bindAcpSession(
        taskId: taskId,
        conversationId: conversationId,
        mode: kChatRuntimeModeAgent,
        sessionId: sessionId,
      ),
      isTrue,
    );
    var viewNotifications = 0;
    void observeView() => viewNotifications++;
    coordinator.addListener(observeView);
    await emitAgentEvent(textUpdate(sessionId, 'reply', 'before '));
    expect(viewNotifications, 1);

    coordinator.removeListener(observeView);
    await emitAgentEvent(textUpdate(sessionId, 'reply', 'during '));
    expect(viewNotifications, 1);
    final runtime = coordinator.runtimeFor(
      conversationId: conversationId,
      mode: kChatRuntimeModeAgent,
    )!;
    expect(runtime.messages.single.text, 'before during ');
    expect(runtime.isAiResponding, isTrue);

    coordinator.addListener(observeView);
    await emitAgentEvent(textUpdate(sessionId, 'reply', 'after'));
    coordinator.removeListener(observeView);
    expect(viewNotifications, 2);
    expect(runtime.messages.single.text, 'before during after');
    coordinator.applyAcpPromptResponse(
      taskId: taskId,
      conversationId: conversationId,
      mode: kChatRuntimeModeAgent,
      sessionId: sessionId,
      stopReason: 'end_turn',
    );
    await coordinator.flushPendingPersistence(
      conversationId: conversationId,
      mode: kChatRuntimeModeAgent,
    );
    expect(runtime.isAiResponding, isFalse);
    final saved =
        recordedMethodCalls
                .where((call) => call.method == 'replaceConversationMessages')
                .last
                .arguments
            as Map;
    expect(saved['conversationId'], conversationId);
    final reply = (saved['messages'] as List).cast<Map>().single;
    expect(reply['content']['text'], 'before during after');
    expect(reply['streamMeta']['isFinal'], isTrue);
  });

  test('native ACP attribution stays scoped with no visible chat', () async {
    final cachedNormalRuntime = coordinator.ensureRuntime(
      conversationId: 99203,
      mode: kChatRuntimeModeNormal,
    );
    cachedNormalRuntime.knownAcpSessionIds.add('agent-session');
    const owners = [
      (id: 99202, mode: kChatRuntimeModeNormal, session: 'normal-session'),
      (id: 99203, mode: kChatRuntimeModeAgent, session: 'agent-session'),
      (id: -99204, mode: kChatRuntimeModeAgent, session: 'remote-session'),
    ];
    for (final owner in owners) {
      if (owner.id < 0) {
        coordinator.ensureEphemeralRuntime(
          conversationId: owner.id,
          mode: owner.mode,
        );
      }
      coordinator.beginAcpTurn(
        taskId: 'prompt-${owner.id}',
        conversationId: owner.id,
        mode: owner.mode,
      );
      expect(
        coordinator.bindAcpSession(
          taskId: 'prompt-${owner.id}',
          conversationId: owner.id,
          mode: owner.mode,
          sessionId: owner.session,
        ),
        isTrue,
      );
    }
    for (final owner in owners.reversed) {
      await emitAgentEvent(textUpdate(owner.session, 'reply', owner.session));
    }
    await emitAgentEvent({
      ...textUpdate('normal-session', 'wrong-owner', 'must not cross'),
      'conversationId': 99203,
      'allowImplicitTurnAdmission': false,
    });
    await emitAgentEvent(textUpdate('unknown-session', 'unknown', 'unowned'));
    await emitAgentEvent({
      'method': 'error',
      'params': {'message': 'unscoped transport error'},
    });
    for (final owner in owners) {
      final runtime = coordinator.runtimeFor(
        conversationId: owner.id,
        mode: owner.mode,
      )!;
      expect(runtime.messages.single.text, owner.session);
      expect(runtime.isAiResponding, isTrue);
      expect(
        coordinator.conversationIdForAcpEvent(sessionId: owner.session),
        owner.id,
      );
    }
    expect(coordinator.latestAgentEventProjection!.conversationId, isNull);
    expect(cachedNormalRuntime.messages, isEmpty);
    for (final owner in owners) {
      await coordinator.flushPendingPersistence(
        conversationId: owner.id,
        mode: owner.mode,
      );
    }
    final savedIds = recordedMethodCalls
        .where((call) => call.method == 'replaceConversationMessages')
        .map((call) => (call.arguments as Map)['conversationId']);
    expect(savedIds, containsAll([99202, 99203]));
    expect(savedIds, isNot(contains(-99204)));
  });

  test(
    'host-bound commands arrive before a prompt without creating a turn',
    () {
      Map<String, dynamic> commands(String session, bool admitted) => {
        'method': 'session/update',
        'threadId': session,
        'allowImplicitTurnAdmission': admitted,
        'params': {
          'sessionId': session,
          'update': {
            'sessionUpdate': 'available_commands_update',
            'availableCommands': [
              {'name': 'compact', 'description': 'Compact context'},
            ],
          },
        },
      };
      final rejected = coordinator.applyAgentEvent(
        conversationId: 2002,
        event: commands('unknown', false),
      );
      expect(rejected.handled, isFalse);
      final accepted = coordinator.applyAgentEvent(
        conversationId: 2002,
        event: commands('bound', true),
      );
      expect(accepted.handled, isTrue);
      final runtime = coordinator.runtimeFor(
        conversationId: 2002,
        mode: kChatRuntimeModeAgent,
      )!;
      expect(runtime.availableAcpCommands.single['name'], 'compact');
      expect(runtime.activeAcpSessionId, 'bound');
      expect(runtime.activeAcpTurnId, isNull);
      expect(runtime.isAiResponding, isFalse);
      runtime.retiredAcpSessionIds.add('old');
      expect(
        coordinator
            .applyAgentEvent(conversationId: 2002, event: commands('old', true))
            .handled,
        isFalse,
      );
      expect(runtime.activeAcpSessionId, 'bound');
    },
  );

  test('pet follows live work and never celebrates a cancellation or stale response', () async {
    const channel = MethodChannel('cn.com.omnimind.bot/overlay');
    final messenger =
        TestDefaultBinaryMessengerBinding.instance.defaultBinaryMessenger;
    final actions = <String>[];
    messenger.setMockMethodCallHandler(channel, (call) async {
      expect(call.method, 'playPetAction');
      final args = call.arguments as Map;
      expect(args.keys, unorderedEquals(['action', 'loop']));
      actions.add('${args['action']}:${args['loop']}');
      return true;
    });
    addTearDown(() => messenger.setMockMethodCallHandler(channel, null));
    const id = 706;
    const other = 707;
    applyAcp(id, 'turn/started', turnId: 'task');
    expect(actions, isEmpty);
    coordinator.setPetOverlayVisible(true);
    coordinator.setPetOverlayVisible(true);
    applyAcp(
      id,
      'session/update',
      turnId: 'task',
      params: {
        'sessionId': 'task',
        'update': {
          'sessionUpdate': 'tool_call',
          'toolCallId': 'tool-1',
          'kind': 'execute',
          'title': 'Test',
          'status': 'running',
        },
      },
    );
    coordinator.applyAgentEvent(
      conversationId: id,
      event: {
        'message': {
          'method': 'session/request_permission',
          'id': 'approval-1',
          'params': {
            'turnId': 'task',
            'sessionId': 'task',
            'toolCallId': 'tool-1',
            'title': 'Test',
          },
        },
      },
    );
    applyAcp(other, 'turn/started', turnId: 'other');
    completePrompt(id, turnId: 'task');
    completePrompt(id, turnId: 'task');
    completePrompt(other, turnId: 'other', params: {'stopReason': 'cancelled'});
    applyAcp(id, 'turn/started', turnId: 'second');
    completePrompt(id, turnId: 'second', params: {'stopReason': 'error'});
    applyAcp(id, 'turn/started', turnId: 'third');
    completePrompt(id, turnId: 'third');
    coordinator.setPetOverlayVisible(false);
    applyAcp(id, 'turn/started', turnId: 'hidden');
    await Future<void>.delayed(Duration.zero);
    expect(actions, [
      'review:true',
      'running:true',
      'waiting:true',
      'review:true',
      'idle:true',
      'review:true',
      'failed:false',
      'review:true',
      'jumping:false',
    ]);
  });

  test('renders ACP assistant, reasoning, and tool updates in one turn', () {
    const conversationId = 2002;
    const turnId = 'turn-xiaowan';
    applyAcp(conversationId, 'turn/started', turnId: turnId);
    applyAcp(
      conversationId,
      'session/update',
      turnId: turnId,
      params: <String, dynamic>{
        'sessionId': turnId,
        'update': <String, dynamic>{
          'sessionUpdate': 'agent_thought_chunk',
          'messageId': 'thought-1',
          'content': <String, dynamic>{'text': '先分析任务。'},
        },
      },
    );
    applyAcp(
      conversationId,
      'session/update',
      turnId: turnId,
      params: <String, dynamic>{
        'sessionId': turnId,
        'update': <String, dynamic>{
          'sessionUpdate': 'agent_message_chunk',
          'messageId': 'message-1',
          'content': <String, dynamic>{'text': '已经开始处理。'},
        },
      },
    );
    applyAcp(
      conversationId,
      'session/update',
      turnId: turnId,
      params: <String, dynamic>{
        'sessionId': turnId,
        'update': <String, dynamic>{
          'sessionUpdate': 'tool_call',
          'toolCallId': 'tool-1',
          'kind': 'execute',
          'title': '检查工作区',
          'status': 'running',
        },
      },
    );

    final runtime = coordinator.runtimeFor(
      conversationId: conversationId,
      mode: kChatRuntimeModeAgent,
    )!;
    expect(runtime.messages.any((message) => message.user == 2), isTrue);
    expect(
      runtime.messages.any(
        (message) => message.cardData?['type'] == 'deep_thinking',
      ),
      isTrue,
    );
    expect(
      runtime.messages.any(
        (message) => message.cardData?['type'] == 'agent_tool_summary',
      ),
      isTrue,
    );
    expect(runtime.isAiResponding, isTrue);
  });

  test('projects the official session prompt response without turn events', () {
    const conversationId = 2048;
    coordinator.beginAcpTurn(
      taskId: 'local-prompt',
      conversationId: conversationId,
      mode: kChatRuntimeModeAgent,
    );
    coordinator.bindAcpSession(
      taskId: 'local-prompt',
      conversationId: conversationId,
      mode: kChatRuntimeModeAgent,
      sessionId: 'session-official',
    );
    coordinator.applyAgentEvent(
      conversationId: conversationId,
      mode: kChatRuntimeModeAgent,
      event: acpEvent(
        'turn/started',
        turnId: 'turn-official',
        sessionId: 'session-official',
      ),
    );
    coordinator.applyAgentEvent(
      conversationId: conversationId,
      mode: kChatRuntimeModeAgent,
      event: acpEvent(
        'session/update',
        turnId: 'turn-official',
        sessionId: 'session-official',
        params: <String, dynamic>{
          'update': <String, dynamic>{
            'sessionUpdate': 'agent_message_chunk',
            'messageId': 'message-official',
            'content': <String, dynamic>{'text': 'ACP 输出'},
          },
        },
      ),
    );
    final result = coordinator.applyAcpPromptResponse(
      taskId: 'local-prompt',
      conversationId: conversationId,
      mode: kChatRuntimeModeAgent,
      sessionId: 'session-official',
      turnId: 'turn-official',
      stopReason: 'end_turn',
    );
    final runtime = coordinator.runtimeFor(
      conversationId: conversationId,
      mode: kChatRuntimeModeAgent,
    )!;

    expect(result.method, 'session/prompt');
    expect(runtime.isAiResponding, isFalse);
    expect(runtime.activeAcpTurnId, isNull);
    expect(runtime.messages.any((message) => message.text == 'ACP 输出'), isTrue);
  });

  test(
    'persists legacy normal ACP events into canonical agent history',
    () async {
      const conversationId = 2005;
      const turnId = 'turn-xiaowan-normal-history';

      applyAcp(
        conversationId,
        'turn/started',
        turnId: turnId,
        mode: kChatRuntimeModeNormal,
      );
      applyAcp(
        conversationId,
        'session/update',
        turnId: turnId,
        mode: kChatRuntimeModeNormal,
        params: <String, dynamic>{
          'sessionId': 'session-xiaowan-normal-history',
          'update': <String, dynamic>{
            'sessionUpdate': 'agent_message_chunk',
            'messageId': 'message-normal-history',
            'content': <String, dynamic>{'text': '第一轮回复'},
          },
        },
      );

      await Future<void>.delayed(const Duration(milliseconds: 500));

      final replaceCalls = recordedMethodCalls
          .where((call) => call.method == 'replaceConversationMessages')
          .toList();
      expect(replaceCalls, isNotEmpty);
      expect(replaceCalls.last.arguments['conversationId'], conversationId);
      expect(
        replaceCalls.last.arguments['mode'],
        ConversationMode.agent.storageValue,
      );
    },
  );

  test(
    'begins a turn without a visible thinking placeholder before ACP output',
    () {
      const conversationId = 2003;
      const taskId = 'local-task-before-acp';

      coordinator.beginAcpTurn(
        taskId: taskId,
        conversationId: conversationId,
        mode: kChatRuntimeModeAgent,
      );
      final generationAfterFirstBegin = coordinator
          .runtimeFor(
            conversationId: conversationId,
            mode: kChatRuntimeModeAgent,
          )!
          .persistenceGeneration;
      coordinator.beginAcpTurn(
        taskId: taskId,
        conversationId: conversationId,
        mode: kChatRuntimeModeAgent,
      );

      final runtime = coordinator.runtimeFor(
        conversationId: conversationId,
        mode: kChatRuntimeModeAgent,
      )!;
      expect(runtime.persistenceGeneration, generationAfterFirstBegin);
      expect(runtime.isAiResponding, isTrue);
      expect(runtime.currentDispatchTurnId, taskId);
      expect(
        runtime.messages
            .where((message) => message.cardData?['type'] == 'deep_thinking')
            .length,
        0,
      );
    },
  );

  test(
    'admits an official session update without wire turn id via host reservation',
    () {
      const conversationId = 2004;
      const localRunId = 'local-reserved-turn';
      coordinator.beginAcpTurn(
        taskId: localRunId,
        conversationId: conversationId,
        mode: kChatRuntimeModeAgent,
      );

      final result = coordinator.applyAgentEvent(
        conversationId: conversationId,
        mode: kChatRuntimeModeAgent,
        event: <String, dynamic>{
          'method': 'session/update',
          'allowImplicitTurnAdmission': true,
          'params': <String, dynamic>{
            'sessionId': 'session-no-wire-turn',
            'update': <String, dynamic>{
              'sessionUpdate': 'agent_message_chunk',
              'messageId': 'message-no-wire-turn',
              'content': <String, dynamic>{
                'type': 'text',
                'text': '标准 ACP session/update',
              },
            },
          },
        },
      );

      final runtime = coordinator.runtimeFor(
        conversationId: conversationId,
        mode: kChatRuntimeModeAgent,
      )!;
      expect(result.handled, isTrue);
      expect(runtime.messages.single.text, '标准 ACP session/update');
      expect(runtime.activeAcpSessionId, 'session-no-wire-turn');
      expect(runtime.activeAcpTurnId, isNull);
      expect(runtime.activeRunId, localRunId);
    });

  test('keeps the local run identity separate from the official ACP turn', () {
    final runtime = coordinator.ensureRuntime(
      conversationId: 2008,
      mode: kChatRuntimeModeAgent,
    );

    runtime.currentDispatchTurnId = 'local-run-1';
    runtime.activeAcpTurnId = 'acp-turn-1';

    expect(runtime.activeRunId, 'local-run-1');
    expect(runtime.currentDispatchTurnId, 'local-run-1');
    expect(runtime.activeAcpTurnId, 'acp-turn-1');

    runtime.currentDispatchTurnId = null;
    expect(runtime.activeRunId, isNull);
    expect(runtime.activeAcpTurnId, 'acp-turn-1');
  });

  test('projection buffers do not keep a completed runtime in flight', () {
    final runtime = coordinator.ensureRuntime(
      conversationId: 2009,
      mode: kChatRuntimeModeAgent,
    );

    // A stream can terminate between writing a chunk and clearing its cache.
    // Those buffers must not become a second lifecycle fact source.
    runtime.currentAiMessages['message-1'] = 'partial answer';
    runtime.currentThinkingMessages['message-1'] = 'partial reasoning';

    expect(runtime.hasInFlightTask, isFalse);
    expect(runtime.activeAgentTurnIds, isEmpty);
  });

  test('routes ACP lifecycle by admitted turn identity', () {
    final runtime = coordinator.ensureRuntime(
      conversationId: 42,
      mode: kChatRuntimeModeNormal,
    );
    runtime.activeAcpTurnId = 'turn-normal-1';
    runtime.currentDispatchTurnId = 'turn-normal-1';

    expect(
      coordinator.modeForAcpEvent(conversationId: 42, turnId: 'turn-normal-1'),
      kChatRuntimeModeNormal,
    );
    expect(
      coordinator.modeForAcpEvent(conversationId: 42, turnId: 'turn-agent-1'),
      isNull,
    );
  });

  test('retains ACP dedupe and turn ownership across a long conversation', () {
    final runtime = coordinator.ensureRuntime(
      conversationId: 4201,
      mode: kChatRuntimeModeAgent,
    );
    for (var index = 0; index < 700; index += 1) {
      runtime.rememberProcessedAcpEventId('event-$index');
      runtime.rememberCompletedAcpTurn('turn-$index');
      runtime.resolveRunId(
        sessionId: 'session-$index',
        turnId: 'turn-$index',
        fallback: 'run-$index',
      );
    }

    expect(runtime.processedAcpEventIds, hasLength(700));
    expect(runtime.completedAcpTurnIds, hasLength(700));
    expect(runtime.acpTurnToRunIds, hasLength(700));
    expect(runtime.processedAcpEventIds, contains('event-0'));
    expect(runtime.processedAcpEventIds, contains('event-699'));
    expect(
      runtime.resolveKnownRunId(sessionId: 'session-0', turnId: 'turn-0'),
      'run-0',
    );
    expect(
      runtime.resolveKnownRunId(sessionId: 'session-699', turnId: 'turn-699'),
      'run-699',
    );
  });

  test('routes a known legacy process to its owning conversation', () {
    final runtime = coordinator.ensureRuntime(
      conversationId: 4202,
      mode: kChatRuntimeModeAgent,
    );
    runtime.standaloneProcessOwner('process-known', 'turn-1');

    expect(
      coordinator.conversationIdForStandaloneProcess('process-known'),
      4202,
    );
    expect(
      coordinator.conversationIdForStandaloneProcess('process-unknown'),
      isNull,
    );
  });

  test('does not restore a completed run as an active timeline group', () {
    const conversationId = 2004;
    final runtime = coordinator.ensureRuntime(
      conversationId: conversationId,
      mode: kChatRuntimeModeAgent,
    );
    runtime.isAiResponding = true;
    runtime.isExecutingTask = true;
    runtime.currentDispatchTurnId = 'completed-run';
    runtime.activeRunId = 'completed-run';
    runtime.lastAgentTurnId = 'completed-run';
    runtime.activeAcpSessionId = 'old-session';

    coordinator.replaceConversationSnapshot(
      conversationId: conversationId,
      mode: kChatRuntimeModeAgent,
      messages: <ChatMessageModel>[ChatMessageModel.userMessage('已经完成的请求')],
      isAiResponding: false,
      isExecutingTask: false,
      currentDispatchTurnId: null,
      lastAgentTurnId: null,
    );

    expect(runtime.activeAgentTurnIds, isEmpty);
    expect(runtime.activeRunId, isNull);
    expect(runtime.currentDispatchTurnId, isNull);
    expect(runtime.activeAcpSessionId, isNull);
  });

  test('cancelled cloud history keeps submitted user identities and repeated text', () {
    const conversationId = 99209;
    final runtime = coordinator.ensureRuntime(
      conversationId: conversationId, mode: kChatRuntimeModeAgent,
    );
    runtime.messages.addAll([
      ChatMessageModel.userMessage('same query', id: 'cloud-user-first'),
      ChatMessageModel.userMessage('same query', id: 'cloud-user-second'),
    ]);
    coordinator.registerTask(taskId: 'cloud-cancel-turn', conversationId: conversationId, mode: kChatRuntimeModeAgent,
    );
    coordinator.beginAcpTurn(
      taskId: 'cloud-cancel-turn',
      conversationId: conversationId,
      mode: kChatRuntimeModeAgent,
    );
    coordinator.applyAcpPromptResponse(
      taskId: 'cloud-cancel-turn',
      conversationId: conversationId,
      mode: kChatRuntimeModeAgent,
      sessionId: 'na:instance:session',
      turnId: 'cloud-cancel-turn',
      stopReason: 'cancelled',
    );
    // Durable adapter snapshots retain actual host user ids, including retries
    // whose retained user id differs from the new prompt reservation.
    final history = [
      ChatMessageModel.userMessage('same query', id: 'cloud-user-first'),
      ChatMessageModel.userMessage('same query', id: 'cloud-user-second'),
    ];
    for (var read = 0; read < 3; read++) {
      coordinator.replaceConversationSnapshot(conversationId: conversationId, mode: kChatRuntimeModeAgent,
        messages: history, preserveLiveStreamingState: runtime.isAiResponding,
      );
      expect(runtime.messages.where((message) => message.user == 1).map((message) => message.id).toSet(),
        {'cloud-user-first', 'cloud-user-second'},
      );
      expect(
        runtime.messages.where((message) => message.user == 1),
        hasLength(2),
      );
      expect(runtime.hasInFlightTask, isFalse);
    }
  });

  test('an idle snapshot cannot demote an admitted ACP turn', () {
    const conversationId = 2005;
    final runtime = coordinator.ensureRuntime(
      conversationId: conversationId,
      mode: kChatRuntimeModeAgent,
    );
    coordinator.registerTask(
      taskId: 'live-run',
      conversationId: conversationId,
      mode: kChatRuntimeModeAgent,
    );
    coordinator.beginAcpTurn(
      taskId: 'live-run',
      conversationId: conversationId,
      mode: kChatRuntimeModeAgent,
    );
    runtime.activeAcpSessionId = 'live-session';
    runtime.activeAcpTurnId = 'official-live-turn';
    runtime.messages.add(
      ChatMessageModel.userMessage('正在执行的请求', id: 'live-user'),
    );
    expect(
      coordinator.isTaskActive(
        taskId: 'live-run',
        conversationId: conversationId,
        mode: kChatRuntimeModeAgent,
      ),
      isTrue,
    );

    coordinator.replaceConversationSnapshot(
      conversationId: conversationId,
      mode: kChatRuntimeModeAgent,
      messages: <ChatMessageModel>[
        ChatMessageModel.userMessage('旧的历史快照', id: 'history-user'),
      ],
      isAiResponding: false,
      isExecutingTask: false,
    );

    expect(runtime.isAiResponding, isTrue);
    expect(runtime.currentDispatchTurnId, 'live-run');
    expect(runtime.activeRunId, 'live-run');
    expect(runtime.activeAcpSessionId, 'live-session');
    expect(runtime.activeAcpTurnId, 'official-live-turn');
    expect(
      runtime.messages.map((message) => message.text),
      containsAll(<String>['正在执行的请求', '旧的历史快照']),
    );
  });

  test('a snapshot with running flags cannot clear the admitted ACP identity', () {
    const conversationId = 20051;
    final runtime = coordinator.ensureRuntime(conversationId: conversationId, mode: kChatRuntimeModeAgent,
      );
      coordinator.registerTask(
        taskId: 'host-run',
        conversationId: conversationId,
        mode: kChatRuntimeModeAgent,
      );
      coordinator.beginAcpTurn(
        taskId: 'host-run',
        conversationId: conversationId,
        mode: kChatRuntimeModeAgent,
      );
      runtime.activeAcpSessionId = 'official-session';
      runtime.activeAcpTurnId = 'official-turn';
      final latest = ChatMessageModel.assistantMessage(
        'latest streamed output',
        id: 'item',
      );
      runtime.messages.add(latest);
      coordinator.replaceConversationSnapshot(
        conversationId: conversationId,
        mode: kChatRuntimeModeAgent,
        messages: [
          ChatMessageModel.assistantMessage('stale output', id: 'item'),
        ],
      isAiResponding: true, currentDispatchTurnId: 'host-run',
    );
    expect(runtime.activeAcpSessionId, 'official-session');
    expect(runtime.activeAcpTurnId, 'official-turn');
    expect(runtime.messages.single, same(latest));
    expect(runtime.hasInFlightTask, isTrue);
  },
  );

  test('an authoritative idle snapshot can finish only its matching turn', () {
    const conversationId = 2008;
    final runtime = coordinator.ensureRuntime(
      conversationId: conversationId,
      mode: kChatRuntimeModeAgent,
    );
    coordinator.registerTask(
      taskId: 'remote-run',
      conversationId: conversationId,
      mode: kChatRuntimeModeAgent,
    );
    coordinator.beginAcpTurn(
      taskId: 'remote-run',
      conversationId: conversationId,
      mode: kChatRuntimeModeAgent,
    );
    runtime.activeAcpSessionId = 'remote-thread';
    runtime.activeAcpTurnId = 'remote-turn';

    expect(
      coordinator.finishTaskFromAuthoritativeSnapshot(
        taskId: 'remote-run',
        conversationId: conversationId,
        mode: kChatRuntimeModeAgent,
        sessionId: 'other-thread',
        turnId: 'remote-turn',
      ),
      isFalse,
    );
    expect(runtime.isAiResponding, isTrue);

    expect(
      coordinator.finishTaskFromAuthoritativeSnapshot(
        taskId: 'remote-run',
        conversationId: conversationId,
        mode: kChatRuntimeModeAgent,
        sessionId: 'remote-thread',
        turnId: 'remote-turn',
      ),
      isTrue,
    );
    expect(runtime.isAiResponding, isFalse);
    expect(runtime.activeRunId, isNull);
    expect(runtime.activeAcpTurnId, isNull);
  });

  test(
    'expires persisted ACP request cards when restoring an idle session',
    () {
      const conversationId = 2006;
      final runtime = coordinator.ensureRuntime(
        conversationId: conversationId,
        mode: kChatRuntimeModeAgent,
      );

      coordinator.replaceConversationSnapshot(
        conversationId: conversationId,
        mode: kChatRuntimeModeAgent,
        messages: <ChatMessageModel>[
          ChatMessageModel(
            id: 'request-card-1',
            type: 2,
            user: 3,
            content: <String, dynamic>{
              'cardData': <String, dynamic>{
                'type': 'agent_request',
                'requestId': 'request-1',
                'status': 'pending',
                'requestKind': 'user_input',
              },
            },
          ),
        ],
        isAiResponding: false,
        isExecutingTask: false,
      );

      final card = runtime.messages.single.cardData!;
      expect(card['status'], 'expired');
      expect(card['interactionUnavailable'], isTrue);
      expect(card['interactionUnavailableReason'], 'session_ended');
    },
  );

  for (final preserveLive in [false, true]) {
    test('terminal historical requests stay closed during active restore $preserveLive', () {
      final runtime = coordinator.ensureRuntime(conversationId: 2018, mode: kChatRuntimeModeAgent,
        );
      coordinator.replaceConversationSnapshot(
        conversationId: 2018, mode: kChatRuntimeModeAgent,
        isAiResponding: true, preserveLiveStreamingState: preserveLive,
        messages: [
          for (final id in ['old', 'answered', 'current'])
            ChatMessageModel(id: id, type: 2, user: 3,
              content: {'extra': 'preserve', 'cardData': {
                'type': 'agent_request', 'requestId': id,
                'status': id == 'answered' ? 'accepted' : 'pending',
              },
                },
                streamMeta: {
                  'parentTaskId': id == 'current' ? 'new-turn' : 'old-turn',
                  if (id != 'current') 'stopReason': 'cancelled',
                },
            ),
        ],
      );
      {
        final index = runtime.messages.indexWhere((m) => m.id == 'old');
        final old = runtime.messages[index];
        runtime.messages[index] = old.copyWith(content: {
          ...?old.content,
          'cardData': {'type': 'agent_request', 'requestId': 'old', 'status': 'pending',
              },
            },
          );
        coordinator.replaceConversationSnapshot(
          conversationId: 2018, mode: kChatRuntimeModeAgent,
          messages: preserveLive ? [] : runtime.messages.map((m) =>
            m.id == 'old' ? m.copyWith(streamMeta: {'parentTaskId': 'old-turn'},
                              )
                            : m,
                      ).toList(),
          isAiResponding: true, preserveLiveStreamingState: preserveLive,
        );
      }
      final byId = {for (final m in runtime.messages) m.id: m};
      expect(byId['old']!.cardData!['status'], 'cancelled');
      expect(byId['old']!.cardData!['interactionUnavailable'], true);
      expect(byId['old']!.content!['extra'], 'preserve');
      expect(byId['answered']!.cardData!['status'], 'accepted');
      expect(byId['current']!.cardData!['status'], 'pending');
      expect(byId['current']!.cardData!['interactionUnavailable'], isNull);
    },
    );
  }

  test('keeps a live ACP request card pending during an active snapshot', () {
    const conversationId = 2007;
    final runtime = coordinator.ensureRuntime(
      conversationId: conversationId,
      mode: kChatRuntimeModeAgent,
    );

    coordinator.replaceConversationSnapshot(
      conversationId: conversationId,
      mode: kChatRuntimeModeAgent,
      messages: <ChatMessageModel>[
        ChatMessageModel(
          id: 'request-card-live',
          type: 2,
          user: 3,
          content: <String, dynamic>{
            'cardData': <String, dynamic>{
              'type': 'agent_request',
              'requestId': 'request-live',
              'status': 'pending',
              'requestKind': 'user_input',
            },
          },
        ),
      ],
      isAiResponding: true,
      isExecutingTask: true,
    );

    expect(runtime.messages.single.cardData?['status'], 'pending');
    expect(runtime.messages.single.cardData?['interactionUnavailable'], isNull);
  });

  test('binds ACP events to one session as well as one turn', () {
    const conversationId = 43;
    applyAcp(
      conversationId,
      'turn/started',
      turnId: 'turn-current',
      sessionId: 'session-current',
    );

    final runtime = coordinator.runtimeFor(
      conversationId: conversationId,
      mode: kChatRuntimeModeAgent,
    )!;
    expect(runtime.activeAcpSessionId, 'session-current');
    expect(
      coordinator.modeForAcpEvent(
        conversationId: conversationId,
        sessionId: 'session-current',
      ),
      kChatRuntimeModeAgent,
    );

    applyAcp(
      conversationId,
      'session/update',
      turnId: 'turn-stale',
      sessionId: 'session-old',
      params: <String, dynamic>{
        'update': <String, dynamic>{
          'sessionUpdate': 'agent_message_chunk',
          'messageId': 'stale-message',
          'content': <String, dynamic>{'text': 'stale'},
        },
      },
    );

    expect(runtime.messages, isEmpty);

    runtime.activeAcpTurnId = null;
    runtime.currentDispatchTurnId = 'local-new-turn';
    runtime.isAiResponding = true;
    applyAcp(
      conversationId,
      'session/update',
      sessionId: 'session-next',
      turnId: 'late-old-turn',
      params: <String, dynamic>{'delta': 'new session'},
    );
    expect(runtime.activeAcpSessionId, 'session-current');

    applyAcp(
      conversationId,
      'turn/started',
      turnId: 'turn-next',
      sessionId: 'session-next',
    );
    expect(runtime.activeAcpSessionId, 'session-next');
  });

  test('does not let a completed old session reclaim a new Xiaowan turn', () {
    const conversationId = 44;
    applyAcp(
      conversationId,
      'turn/started',
      turnId: 'turn-xiaowan-old',
      sessionId: 'session-xiaowan-old',
    );
    completePrompt(
      conversationId,
      turnId: 'turn-xiaowan-old',
      sessionId: 'session-xiaowan-old',
    );

    coordinator.primeAcpThinking(
      taskId: 'local-xiaowan-new',
      conversationId: conversationId,
      mode: kChatRuntimeModeAgent,
    );
    applyAcp(
      conversationId,
      'session/update',
      turnId: 'turn-xiaowan-old',
      sessionId: 'session-xiaowan-old',
      params: <String, dynamic>{
        'update': <String, dynamic>{
          'sessionUpdate': 'agent_message_chunk',
          'messageId': 'late-old-message',
          'content': <String, dynamic>{'text': '旧会话延迟输出'},
        },
      },
    );

    final runtime = coordinator.runtimeFor(
      conversationId: conversationId,
      mode: kChatRuntimeModeAgent,
    )!;
    expect(runtime.activeAcpSessionId, 'session-xiaowan-old');
    expect(
      runtime.messages.where((message) => message.text == '旧会话延迟输出'),
      isEmpty,
    );

    applyAcp(
      conversationId,
      'turn/started',
      turnId: 'turn-xiaowan-new',
      sessionId: 'session-xiaowan-new',
    );
    expect(runtime.activeAcpSessionId, 'session-xiaowan-new');
    expect(runtime.activeAcpTurnId, 'turn-xiaowan-new');
  });

  test(
    'ignores a stale private terminal event without claiming the current turn',
    () {
      const conversationId = 45;
      applyAcp(
        conversationId,
        'turn/started',
        turnId: 'turn-current',
        sessionId: 'session-current',
      );

      final result = coordinator.applyAgentEvent(
        conversationId: conversationId,
        mode: kChatRuntimeModeAgent,
        event: acpEvent(
          'turn/completed',
          turnId: 'turn-old',
          sessionId: 'session-current',
        ),
      );
      final runtime = coordinator.runtimeFor(
        conversationId: conversationId,
        mode: kChatRuntimeModeAgent,
      )!;

      expect(result.handled, isFalse);
      expect(result.affectsActiveTurn, isFalse);
      expect(runtime.activeAcpTurnId, 'turn-current');
      expect(runtime.isAiResponding, isTrue);
      // A stale event must not learn the current render id merely because the
      // current turn is active. Otherwise a later stale update can be
      // projected into the new turn's message/card scope.
      expect(
        runtime.acpTurnToRunIds.keys,
        isNot(contains('session-current:turn-old')),
      );
    },
  );

  test('marks an event from a rejected session as not current-turn-owned', () {
    const conversationId = 46;
    applyAcp(
      conversationId,
      'turn/started',
      turnId: 'turn-current',
      sessionId: 'session-current',
    );

    final result = coordinator.applyAgentEvent(
      conversationId: conversationId,
      mode: kChatRuntimeModeAgent,
      event: acpEvent(
        'session/update',
        turnId: 'turn-old',
        sessionId: 'session-old',
        params: <String, dynamic>{
          'update': <String, dynamic>{
            'sessionUpdate': 'agent_message_chunk',
            'content': <String, dynamic>{'type': 'text', 'text': '旧输出'},
          },
        },
      ),
    );

    expect(result.handled, isFalse);
    expect(result.affectsActiveTurn, isFalse);
  });

  test('rejects a new unscoped ACP turn without host admission', () {
    const conversationId = 47;
    coordinator.beginAcpTurn(
      taskId: 'local-reservation',
      conversationId: conversationId,
      mode: kChatRuntimeModeAgent,
    );

    final result = coordinator.applyAgentEvent(
      conversationId: conversationId,
      mode: kChatRuntimeModeAgent,
      event: <String, dynamic>{
        'method': 'turn/started',
        'turnId': 'unscoped-new-turn',
        'params': <String, dynamic>{'turnId': 'unscoped-new-turn'},
      },
    );

    expect(result.handled, isFalse);
    expect(result.affectsActiveTurn, isFalse);
    expect(
      coordinator
          .runtimeFor(
            conversationId: conversationId,
            mode: kChatRuntimeModeAgent,
          )!
          .activeAcpTurnId,
      isNull,
    );
  });

  test('keeps ACP turns isolated by conversation and finalizes them', () {
    const firstConversation = 2101;
    const secondConversation = 2102;
    coordinator.beginAcpTurn(
      taskId: 'turn-first',
      conversationId: firstConversation,
      mode: kChatRuntimeModeAgent,
    );
    coordinator.beginAcpTurn(
      taskId: 'turn-second',
      conversationId: secondConversation,
      mode: kChatRuntimeModeAgent,
    );
    applyAcp(
      firstConversation,
      'session/update',
      turnId: 'turn-first',
      params: <String, dynamic>{
        'update': <String, dynamic>{
          'sessionUpdate': 'agent_message_chunk',
          'messageId': 'message-first',
          'content': <String, dynamic>{'text': '第一条回复'},
        },
      },
    );
    applyAcp(
      secondConversation,
      'session/update',
      turnId: 'turn-second',
      params: <String, dynamic>{
        'update': <String, dynamic>{
          'sessionUpdate': 'agent_message_chunk',
          'messageId': 'message-second',
          'content': <String, dynamic>{'text': '第二条回复'},
        },
      },
    );
    completePrompt(
      firstConversation,
      turnId: 'turn-first',
      params: <String, dynamic>{'status': 'completed'},
    );

    final first = coordinator.runtimeFor(
      conversationId: firstConversation,
      mode: kChatRuntimeModeAgent,
    )!;
    final second = coordinator.runtimeFor(
      conversationId: secondConversation,
      mode: kChatRuntimeModeAgent,
    )!;
    expect(first.messages.single.text, '第一条回复');
    expect(first.isAiResponding, isFalse);
    expect(second.messages.single.text, '第二条回复');
    expect(second.isAiResponding, isTrue);
  });

  test(
    'routes a session-only background reply to its original conversation after chat switching',
    () {
      const firstConversation = 2104;
      const secondConversation = 2105;
      const firstSession = 'session-first-background';
      const secondSession = 'session-current-visible';

      final first = coordinator.ensureRuntime(
        conversationId: firstConversation,
        mode: kChatRuntimeModeAgent,
        initialMessages: <ChatMessageModel>[
          ChatMessageModel.userMessage('请先整理第一份资料', id: 'first-user'),
        ],
      );
      final second = coordinator.ensureRuntime(
        conversationId: secondConversation,
        mode: kChatRuntimeModeAgent,
        initialMessages: <ChatMessageModel>[
          ChatMessageModel.userMessage('我现在查看第二份资料', id: 'second-user'),
        ],
      );
      applyAcp(
        firstConversation,
        'turn/started',
        turnId: 'turn-first-background',
        sessionId: firstSession,
      );
      applyAcp(
        secondConversation,
        'turn/started',
        turnId: 'turn-second-visible',
        sessionId: secondSession,
      );

      // The user is now viewing the second conversation.  A background ACP
      // update may omit the host conversation id, so the established ACP
      // session identity—not the visible page—must select its owner.
      final owningConversation = coordinator.conversationIdForAcpEvent(
        sessionId: firstSession,
      );
      expect(owningConversation, firstConversation);
      coordinator.applyAgentEvent(
        conversationId: owningConversation!,
        mode: kChatRuntimeModeAgent,
        event: acpEvent(
          'session/update',
          turnId: 'turn-first-background',
          sessionId: firstSession,
          params: const <String, dynamic>{
            'update': <String, dynamic>{
              'sessionUpdate': 'agent_message_chunk',
              'messageId': 'first-background-answer',
              'content': <String, dynamic>{
                'type': 'text',
                'text': '第一份资料已整理完成'},
            },
          },
        ),
      );

      expect(
        first.messages.map((message) => message.text),
        containsAll(<String>['请先整理第一份资料', '第一份资料已整理完成']),
      );
      expect(second.messages.map((message) => message.text), <String>[
        '我现在查看第二份资料',
      ]);
      expect(first.activeAcpSessionId, firstSession);
      expect(second.activeAcpSessionId, secondSession);
    });

  test(
    'a cancelled prompt leaves the next user prompt intact when an old terminal event arrives late',
    () {
      const conversationId = 2106;
      const firstTask = 'local-first-task';
      const firstTurn = 'turn-first-cancelled';
      const firstSession = 'session-first-cancelled';
      const secondTask = 'local-second-task';
      const secondTurn = 'turn-second-active';
      const secondSession = 'session-second-active';
      final runtime = coordinator.ensureRuntime(
        conversationId: conversationId,
        mode: kChatRuntimeModeAgent,
        initialMessages: <ChatMessageModel>[
          ChatMessageModel.userMessage('先分析第一件事', id: 'first-user'),
        ],
      );

      coordinator.beginAcpTurn(
        taskId: firstTask,
        conversationId: conversationId,
        mode: kChatRuntimeModeAgent,
      );
      applyAcp(
        conversationId,
        'turn/started',
        turnId: firstTurn,
        sessionId: firstSession,
      );
      applyAcp(
        conversationId,
        'session/update',
        turnId: firstTurn,
        sessionId: firstSession,
        params: const <String, dynamic>{
          'update': <String, dynamic>{
            'sessionUpdate': 'agent_message_chunk',
            'messageId': 'first-answer',
            'content': <String, dynamic>{'type': 'text', 'text': '第一件事的部分结果'},
          },
        },
      );
      completePrompt(
        conversationId,
        turnId: firstTurn,
        sessionId: firstSession,
        params: const <String, dynamic>{
          'status': 'completed',
          'stopReason': 'cancelled',
        },
      );
      expect(runtime.isAiResponding, isFalse);

      // The second user message is a new real prompt, never a replay of the
      // cancelled first request.
      runtime.messages.insert(
        0,
        ChatMessageModel.userMessage('改为处理第二件事', id: 'second-user'),
      );
      coordinator.beginAcpTurn(
        taskId: secondTask,
        conversationId: conversationId,
        mode: kChatRuntimeModeAgent,
      );
      applyAcp(
        conversationId,
        'turn/started',
        turnId: secondTurn,
        sessionId: secondSession,
      );

      // A duplicated/late terminal event for the first ACP prompt must not
      // retire or attribute the second one.
      applyAcp(
        conversationId,
        'turn/completed',
        turnId: firstTurn,
        sessionId: firstSession,
        params: const <String, dynamic>{
          'status': 'completed',
          'stopReason': 'cancelled',
        },
      );
      expect(runtime.isAiResponding, isTrue);
      expect(runtime.activeAcpTurnId, secondTurn);
      expect(runtime.activeAcpSessionId, secondSession);

      applyAcp(
        conversationId,
        'session/update',
        turnId: secondTurn,
        sessionId: secondSession,
        params: const <String, dynamic>{
          'update': <String, dynamic>{
            'sessionUpdate': 'agent_message_chunk',
            'messageId': 'second-answer',
            'content': <String, dynamic>{'type': 'text', 'text': '第二件事已完成'},
          },
        },
      );
      completePrompt(
        conversationId,
        turnId: secondTurn,
        sessionId: secondSession,
      );

      expect(
        runtime.messages.reversed.map((message) => message.text),
        containsAllInOrder(<String>[
          '先分析第一件事',
          '第一件事的部分结果',
          '改为处理第二件事',
          '第二件事已完成',
        ]),
      );
      expect(runtime.isAiResponding, isFalse);
      expect(runtime.activeAcpTurnId, isNull);
    });

  for (final nextSession in <String>['first-session', 'second-session']) {
    for (final lateStopReason in <String>['cancelled', 'error', 'end_turn']) {
      for (final lateHasTurnId in <bool>[true, false]) {
        test(
          'official prompt cancellation preserves history: next=$nextSession late=$lateStopReason turnId=$lateHasTurnId',
          () async {
            const conversationId = 2110;
            final runtime = coordinator.ensureRuntime(
              conversationId: conversationId,
              mode: kChatRuntimeModeAgent,
              initialMessages: <ChatMessageModel>[
                ChatMessageModel.userMessage('请整理第一份资料', id: 'first-user'),
              ],
            );
            coordinator.beginAcpTurn(
              taskId: 'first-request',
              conversationId: conversationId,
              mode: kChatRuntimeModeAgent,
            );
            expect(
              coordinator.bindAcpSession(
                taskId: 'first-request',
                conversationId: conversationId,
                mode: kChatRuntimeModeAgent,
                sessionId: 'first-session',
              ),
              isTrue,
            );
            applyAcp(
              conversationId,
              'session/update',
              turnId: 'first-turn',
              sessionId: 'first-session',
              hostAssignedTurn: true,
              params: const <String, dynamic>{
                'update': <String, dynamic>{
                  'sessionUpdate': 'agent_message_chunk',
                  'messageId': 'first-answer',
                  'content': <String, dynamic>{
                    'type': 'text',
                    'text': '第一份资料的部分结果',
                  },
                },
              },
            );
            expect(runtime.activeAcpTurnId, 'first-turn');
            coordinator.applyAcpPromptResponse(
              taskId: 'first-request',
              conversationId: conversationId,
              sessionId: 'first-session',
              turnId: 'first-turn',
              stopReason: 'cancelled',
            );
            expect(runtime.isAiResponding, isFalse);

            runtime.messages.insert(
              0,
              ChatMessageModel.userMessage('改为处理第二份资料', id: 'second-user'),
            );
            coordinator.beginAcpTurn(
              taskId: 'second-request',
              conversationId: conversationId,
              mode: kChatRuntimeModeAgent,
            );
            expect(
              coordinator.bindAcpSession(
                taskId: 'second-request',
                conversationId: conversationId,
                mode: kChatRuntimeModeAgent,
                sessionId: nextSession,
              ),
              isTrue,
            );
            // No synthetic turn/started or turn/completed events: a delayed result
            // must be attributed to its original official prompt request, even
            // before the next prompt has produced its first session/update.
            final lateResult = coordinator.applyAcpPromptResponse(
              taskId: 'first-request',
              conversationId: conversationId,
              sessionId: 'first-session',
              turnId: lateHasTurnId ? 'first-turn' : null,
              stopReason: lateStopReason,
              error: lateStopReason == 'error'
                  ? 'Old ACP transport disconnected'
                  : null,
            );
            expect(lateResult.handled, isFalse);
            expect(runtime.isAiResponding, isTrue);
            expect(runtime.activeAcpSessionId, nextSession);
            expect(
              coordinator.isTaskActive(
                taskId: 'second-request',
                conversationId: conversationId,
                mode: kChatRuntimeModeAgent,
              ),
              isTrue,
            );

            applyAcp(
              conversationId,
              'session/update',
              turnId: 'second-turn',
              sessionId: nextSession,
              hostAssignedTurn: true,
              params: const <String, dynamic>{
                'update': <String, dynamic>{
                  'sessionUpdate': 'agent_message_chunk',
                  'messageId': 'second-answer',
                  'content': <String, dynamic>{
                    'type': 'text',
                    'text': '第二份资料已完成',
                  },
                },
              },
            );
            final lateAfterOutput = coordinator.applyAcpPromptResponse(
              taskId: 'first-request',
              conversationId: conversationId,
              sessionId: 'first-session',
              turnId: lateHasTurnId ? 'first-turn' : null,
              stopReason: lateStopReason,
              error: lateStopReason == 'error'
                  ? 'Old ACP transport disconnected'
                  : null,
            );
            expect(lateAfterOutput.handled, isFalse);
            expect(runtime.isAiResponding, isTrue);
            expect(runtime.activeAcpTurnId, 'second-turn');
            coordinator.applyAcpPromptResponse(
              taskId: 'second-request',
              conversationId: conversationId,
              sessionId: nextSession,
              turnId: 'second-turn',
              stopReason: 'end_turn',
            );
            expect(runtime.isAiResponding, isFalse);
            final texts = runtime.messages.reversed.map(
              (message) => message.text,
            );
            expect(
              texts,
              containsAllInOrder(<String>[
                '请整理第一份资料',
                '第一份资料的部分结果',
                '改为处理第二份资料',
                '第二份资料已完成',
              ]),
            );
            expect(
              runtime.messages.where((message) => message.id == 'first-user'),
              hasLength(1),
            );
            expect(
              runtime.messages.where((message) => message.id == 'second-user'),
              hasLength(1),
            );
            await coordinator.flushPendingPersistence(
              conversationId: conversationId,
              mode: kChatRuntimeModeAgent,
            );
            final saved = Map<String, dynamic>.from(
              recordedMethodCalls
                      .lastWhere(
                        (call) => call.method == 'replaceConversationMessages',
                      )
                      .arguments
                  as Map,
            );
            expect(saved['conversationId'], conversationId);
            final savedTexts = (saved['messages'] as List).map(
              (message) => (message as Map)['content']?['text'],
            );
            expect(
              savedTexts,
              containsAll(texts.where((text) => text?.isNotEmpty == true)),
            );
          },
        );
      }
    }
  }

  for (final legacyMethod in [
    'state_change',
    'state_update',
    'thread/status/changed',
    'turn/completed',
    'turn/failed',
    'thread/closed',
    'error',
    'legacy:completed',
    'legacy:error',
  ]) {
    for (final stopReason in ['end_turn', 'cancelled', 'error']) {
      test(
        'legacy status cannot terminate the owning prompt: $legacyMethod $stopReason',
        () {
          const conversationId = 2110;
          const taskId = 'status-request';
          const sessionId = 'status-session';
          coordinator.beginAcpTurn(
            taskId: taskId,
            conversationId: conversationId,
            mode: kChatRuntimeModeAgent,
          );
          coordinator.bindAcpSession(
            taskId: taskId,
            conversationId: conversationId,
            mode: kChatRuntimeModeAgent,
            sessionId: sessionId,
          );
          final runtime = coordinator.runtimeFor(
            conversationId: conversationId,
            mode: kChatRuntimeModeAgent,
          )!;
          for (final status in ['running', 'idle', 'failed', 'cancelled']) {
            coordinator.applyAgentEvent(
              conversationId: conversationId,
              mode: kChatRuntimeModeAgent,
              event: {
                if (legacyMethod.startsWith('legacy:')) ...{
                  'kind': legacyMethod.split(':').last,
                  'taskId': taskId,
                  'error': 'legacy stream failure',
                } else
                  'method': legacyMethod.startsWith('state_')
                      ? 'session/update'
                      : legacyMethod,
                'params': {
                  'sessionId': sessionId,
                  if (!legacyMethod.startsWith('state_')) ...{
                    'status': status,
                    'willRetry': status == 'running',
                    'error': 'legacy status failure',
                  } else
                    'update': {
                      'sessionUpdate': legacyMethod,
                      'state': status,
                      'stopReason': 'error',
                      'error': 'legacy status failure',
                    },
                },
              },
            );
            expect(runtime.isAiResponding, isTrue, reason: status);
            expect(runtime.messages, isEmpty, reason: status);
            expect(
              coordinator.isTaskActive(
                taskId: taskId,
                conversationId: conversationId,
                mode: kChatRuntimeModeAgent,
              ),
              isTrue,
              reason: status,
            );
          }
          final result = coordinator.applyAcpPromptResponse(
            taskId: taskId,
            conversationId: conversationId,
            sessionId: sessionId,
            stopReason: stopReason,
            error: stopReason == 'error' ? 'real provider failure' : null,
          );
          expect(result.handled, isTrue);
          expect(runtime.isAiResponding, isFalse);
          final failures = runtime.messages.where(
            (message) => message.cardData?['title'] == '本轮执行失败',
          );
          expect(failures, hasLength(stopReason == 'error' ? 1 : 0));
          final messageCount = runtime.messages.length;
          expect(
            coordinator
                .applyAcpPromptResponse(
                  taskId: taskId,
                  conversationId: conversationId,
                  sessionId: sessionId,
                  stopReason: 'error',
                  error: 'late duplicate failure',
                )
                .handled,
            isFalse,
          );
          expect(runtime.messages, hasLength(messageCount));
        },
      );
    }
  }

  test(
    'official cancellation after partial output survives reload and duplicate completion',
    () {
      const id = 2990;
      final runtime = coordinator.ensureRuntime(
        conversationId: id,
        mode: kChatRuntimeModeAgent,
      );
      coordinator.beginAcpTurn(
        taskId: 'cancel-request',
        conversationId: id,
        mode: kChatRuntimeModeAgent,
      );
      coordinator.bindAcpSession(
        taskId: 'cancel-request',
        conversationId: id,
        mode: kChatRuntimeModeAgent,
        sessionId: 'cancel-session',
      );
      applyAcp(
        id,
        'session/update',
        turnId: 'cancel-turn',
        sessionId: 'cancel-session',
        hostAssignedTurn: true,
        params: const {
          'update': {
            'sessionUpdate': 'agent_message_chunk',
            'messageId': 'partial',
            'content': {'type': 'text', 'text': 'KEEP_PARTIAL'},
          },
        },
      );
      coordinator.applyAcpPromptResponse(
        taskId: 'cancel-request',
        conversationId: id,
        sessionId: 'cancel-session',
        turnId: 'cancel-turn',
        stopReason: 'cancelled',
      );
      expect(runtime.isAiResponding, isFalse);
      final restored = runtime.messages
          .map((m) => ChatMessageModel.fromJson(m.toJson()))
          .toList();
      final group = buildAgentRunTimelineEntries(
        restored).where((e) => e.group != null).single.group!;
      expect(group.status, AgentRunStatus.cancelled);
      expect(
        group.visibleMessagesOldestFirst.any((m) => m.text == 'KEEP_PARTIAL'),
        isTrue,
      );
      expect(
        coordinator
            .applyAcpPromptResponse(
              taskId: 'cancel-request',
              conversationId: id,
              sessionId: 'cancel-session',
              turnId: 'cancel-turn',
              stopReason: 'end_turn',
            )
            .handled,
        isFalse,
      );
      expect(
        runtime.messages
            .where((m) => m.text == 'KEEP_PARTIAL')
            .single
            .streamMeta?['stopReason'],
        'cancelled',
      );
    });

  for (final stopReason in <String>['end_turn', 'cancelled', 'error']) {
    test(
      'official prompt without streamed output ends its own request: $stopReason',
      () {
        const conversationId = 2111;
        final runtime = coordinator.ensureRuntime(
          conversationId: conversationId,
          mode: kChatRuntimeModeAgent,
          initialMessages: <ChatMessageModel>[
            ChatMessageModel.userMessage('执行这个请求', id: 'user-no-stream'),
          ],
        );
        coordinator.beginAcpTurn(
          taskId: 'request-no-stream',
          conversationId: conversationId,
          mode: kChatRuntimeModeAgent,
        );
        coordinator.bindAcpSession(
          taskId: 'request-no-stream',
          conversationId: conversationId,
          mode: kChatRuntimeModeAgent,
          sessionId: 'session-no-stream',
        );
        final result = coordinator.applyAcpPromptResponse(
          taskId: 'request-no-stream',
          conversationId: conversationId,
          sessionId: 'session-no-stream',
          stopReason: stopReason,
        );
        expect(result.handled, isTrue);
        expect(runtime.isAiResponding, isFalse);
        expect(
          runtime.messages.where((message) => message.id == 'user-no-stream'),
          hasLength(1),
        );
        expect(
          coordinator.isTaskActive(
            taskId: 'request-no-stream',
            conversationId: conversationId,
            mode: kChatRuntimeModeAgent,
          ),
          isFalse,
        );
      },
    );
  }

  test(
    'a stale prompt result cannot recreate a discarded conversation runtime',
    () {
      coordinator.beginAcpTurn(
        taskId: 'discarded-request',
        conversationId: 2112,
        mode: kChatRuntimeModeAgent,
      );
      coordinator.resetForTest();
      final result = coordinator.applyAcpPromptResponse(
        taskId: 'discarded-request',
        conversationId: 2112,
        sessionId: 'discarded-session',
        stopReason: 'cancelled',
      );
      expect(result.handled, isFalse);
      expect(
        coordinator.runtimeFor(
          conversationId: 2112,
          mode: kChatRuntimeModeAgent,
        ),
        isNull,
      );
    },
  );

  test('a background conversation still accepts its own prompt response', () {
    for (final id in <int>[2113, 2114]) {
      coordinator.beginAcpTurn(
        taskId: 'request-$id',
        conversationId: id,
        mode: kChatRuntimeModeAgent,
      );
      coordinator.bindAcpSession(
        taskId: 'request-$id',
        conversationId: id,
        mode: kChatRuntimeModeAgent,
        sessionId: 'session-$id',
      );
    }
    final result = coordinator.applyAcpPromptResponse(
      taskId: 'request-2113',
      conversationId: 2113,
      sessionId: 'session-2113',
      stopReason: 'end_turn',
    );
    expect(result.handled, isTrue);
    expect(
      coordinator
          .runtimeFor(conversationId: 2113, mode: kChatRuntimeModeAgent)!
          .isAiResponding,
      isFalse,
    );
    expect(
      coordinator.isTaskActive(
        taskId: 'request-2114',
        conversationId: 2114,
        mode: kChatRuntimeModeAgent,
      ),
      isTrue,
    );
    expect(
      coordinator
          .runtimeFor(conversationId: 2114, mode: kChatRuntimeModeAgent)!
          .isAiResponding,
      isTrue,
    );
  });

  test('keeps ACP reasoning interleaved around tool activity', () {
    const conversationId = 2103;
    const turnId = 'kimi-turn';
    applyAcp(
      conversationId,
      'item/reasoning/delta',
      turnId: turnId,
      agentId: 'kimi-code-acp',
      agentName: 'Kimi Code',
      params: <String, dynamic>{'itemId': 'thought-1', 'delta': '第一阶段：分析工作区。'},
    );
    applyAcp(
      conversationId,
      'item/started',
      turnId: turnId,
      agentId: 'kimi-code-acp',
      agentName: 'Kimi Code',
      params: <String, dynamic>{
        'item': <String, dynamic>{
          'id': 'tool-1',
          'type': 'commandExecution',
          'command': 'pwd',
          'status': 'running',
        },
      },
    );
    applyAcp(
      conversationId,
      'item/reasoning/delta',
      turnId: turnId,
      agentId: 'kimi-code-acp',
      agentName: 'Kimi Code',
      params: <String, dynamic>{'itemId': 'thought-2', 'delta': '第二阶段：根据结果判断。'},
    );

    final runtime = coordinator.runtimeFor(
      conversationId: conversationId,
      mode: kChatRuntimeModeAgent,
    )!;
    final thinking = runtime.messages
        .where((message) => message.cardData?['type'] == 'deep_thinking')
        .toList();
    expect(thinking, hasLength(2));
    expect(
      runtime.messages.reversed.map(
        (message) => message.cardData?['type'] ?? 'assistant_text',
      ),
      <String>['deep_thinking', 'agent_tool_summary', 'deep_thinking'],
    );
    expect(
      thinking.reversed.map((message) => message.cardData?['thinkingContent']),
      <String>['第一阶段：分析工作区。', '第二阶段：根据结果判断。'],
    );
  });

  test(
    'continuous updates cannot postpone durable history indefinitely',
    () async {
      const conversationId = 99112;
      final runtime = coordinator.ensureRuntime(
        conversationId: conversationId,
        mode: kChatRuntimeModeAgent,
      );
      runtime.messages.add(
        ChatMessageModel.userMessage('long running synthetic task'),
      );
      for (var index = 0; index < 5; index++) {
        coordinator.schedulePersistRuntimeConversation(
          conversationId: conversationId,
          mode: kChatRuntimeModeAgent,
          persistMessages: index == 2,
        );
        await Future<void>.delayed(const Duration(milliseconds: 100));
      }
      // Commit during continuous output; preserve flags merged into the batch.
      expect(
        recordedMethodCalls.where(
          (call) => call.method == 'replaceConversationMessages',
        ),
        isNotEmpty,
      );
      await coordinator.flushPendingPersistence(
        conversationId: conversationId, mode: kChatRuntimeModeAgent,
      );
    },
  );

  test('an old history snapshot cannot downgrade an officially completed item', () {
    const conversationId = 99202;
    const turn = 'completed-history-turn';
    coordinator.beginAcpTurn(taskId: turn, conversationId: conversationId, mode: kChatRuntimeModeAgent,
      );
      applyAcp(
        conversationId,
        'session/update',
        turnId: turn,
        params: {
          'update': {
            'sessionUpdate': 'agent_message_chunk',
            'messageId': 'reply',
            'content': {'text': 'partial '},
          },
        },
      );
      final runtime = coordinator.runtimeFor(
        conversationId: conversationId,
        mode: kChatRuntimeModeAgent,
      )!;
    final old = runtime.messages.firstWhere((m) => m.user == 2);
    applyAcp(conversationId, 'session/update', turnId: turn, params: {
      'update': {'sessionUpdate': 'agent_message_chunk', 'messageId': 'reply',
        'content': {'text': 'complete'},
          },
        },
      );
    completePrompt(conversationId, turnId: turn);
    final committed = runtime.messages.firstWhere((m) => m.user == 2);
    for (final snapshot in [[old], [old.copyWith(streamMeta: const {})],
      ]) {
        coordinator.replaceConversationSnapshot(
          conversationId: conversationId,
          mode: kChatRuntimeModeAgent,
          messages: snapshot,
        );
      expect(runtime.messages.single.text, 'partial complete');
      expect(runtime.messages.single.streamMeta?['stopReason'], 'end_turn');
      expect(runtime.messages.single.streamMeta?['isFinal'], true);
      expect(runtime.hasInFlightTask, false);
    }
    // A durable completed projection may still supply additional metadata.
    final restored = committed.copyWith(turnUsage: {'inputTokens': 123});
    coordinator.replaceConversationSnapshot(conversationId: conversationId,
        mode: kChatRuntimeModeAgent, messages: [restored],
      );
      expect(runtime.messages.single.turnUsage?['inputTokens'], 123);
    },
  );

  test('persistence uses the completed projection after awaiting metadata I/O', () async {
    const conversationId = 99201;
    const turn = 'metadata-race-turn';
    final entered = Completer<void>();
    final release = Completer<void>();
    var held = false;
    TestDefaultBinaryMessengerBinding.instance.defaultBinaryMessenger
        .setMockMethodCallHandler(methodChannel, (call) async {
      recordedMethodCalls.add(call);
      if (call.method == 'updateConversation' && !held) {
        held = true;
        entered.complete();
        await release.future;
      }
      if (call.method == 'getConversations' || call.method == 'getSceneModelBindings') return <Map<String, dynamic>>[];
      if (call.method == 'getSceneVoiceConfig') return <String, dynamic>{'autoPlay': false};
      return 'SUCCESS';
    });
    coordinator.beginAcpTurn(taskId: turn, conversationId: conversationId, mode: kChatRuntimeModeAgent,
      );
      applyAcp(
        conversationId,
        'session/update',
        turnId: turn,
        params: {
          'update': {
            'sessionUpdate': 'agent_message_chunk',
            'messageId': 'reply',
            'content': {'text': 'partial '},
          },
        },
      );
      final saving = coordinator.persistRuntimeConversation(
        conversationId: conversationId,
        mode: kChatRuntimeModeAgent,
        persistMessages: true,
      );
      await entered.future;
      applyAcp(
        conversationId,
        'session/update',
        turnId: turn,
        params: {
          'update': {
            'sessionUpdate': 'agent_message_chunk',
            'messageId': 'reply',
            'content': {'text': 'complete'},
          },
        },
      );
      completePrompt(
        conversationId,
        turnId: turn,
        params: {'stopReason': 'end_turn'},
      );
      final current = coordinator.runtimeFor(
        conversationId: conversationId,
        mode: kChatRuntimeModeAgent,
      )!;
      expect(
        current.messages
            .firstWhere((m) => m.user == 2)
            .streamMeta?['stopReason'],
        'end_turn',
      );
      release.complete();
      await saving;
      await coordinator.flushAllPendingPersistence();
      final write = recordedMethodCalls.firstWhere(
        (c) => c.method == 'replaceConversationMessages',
      );
    final rows = (write.arguments['messages'] as List).cast<Map>();
    final answer = rows.singleWhere((r) => r['user'] == 2);
    expect(answer['content']['text'], 'partial complete');
    expect(answer['streamMeta']['isFinal'], true);
    expect(answer['streamMeta']['stopReason'], 'end_turn');
  },
  );

  test('persists ACP runtime messages back to native history', () async {
    const conversationId = 2201;
    final runtime = coordinator.ensureRuntime(
      conversationId: conversationId,
      mode: kChatRuntimeModeAgent,
    );
    runtime.messages.insert(0, ChatMessageModel.userMessage('用户输入'));
    applyAcp(
      conversationId,
      'session/update',
      turnId: 'turn-persist',
      params: <String, dynamic>{
        'update': <String, dynamic>{
          'sessionUpdate': 'agent_message_chunk',
          'messageId': 'message-persist',
          'content': <String, dynamic>{'text': 'ACP 回复'},
        },
      },
    );
    await coordinator.flushPendingPersistence(
      conversationId: conversationId,
      mode: kChatRuntimeModeAgent,
    );

    final replaceCalls = recordedMethodCalls
        .where((call) => call.method == 'replaceConversationMessages')
        .toList();
    expect(replaceCalls, isNotEmpty);
    final args = Map<String, dynamic>.from(
      (replaceCalls.last.arguments as Map).cast<String, dynamic>(),
    );
    expect(args['conversationId'], conversationId);
    expect(args['mode'], kChatRuntimeModeAgent);
    expect(
      (args['messages'] as List).any(
        (message) => (message as Map)['content']?['text'] == 'ACP 回复',
      ),
      isTrue,
    );
  });

  test('partial idle page updates preserve committed messages', () async {
    final runtime = coordinator.ensureRuntime(
      conversationId: 99111,
      mode: kChatRuntimeModeAgent,
    );
    final old = ChatMessageModel.userMessage('keep original task');
    runtime.messages.add(old);
    await coordinator.persistConversationMessageSnapshot(
      conversationId: 99111,
      mode: kChatRuntimeModeAgent,
      messages: [],
    );
    expect(runtime.messages.map((m) => m.id), contains(old.id));
    final calls = recordedMethodCalls.where(
      (c) => c.method == 'replaceConversationMessages',
    );
    expect(calls.last.arguments['allowHistoryRemoval'], false);
    expect(calls.last.arguments['messages'], isNotEmpty);
  });

  test(
    'ordinary completion persistence cannot clear an empty runtime history',
    () async {
      coordinator.ensureRuntime(
        conversationId: 99110,
        mode: kChatRuntimeModeAgent,
      );
      await coordinator.persistRuntimeConversation(
        conversationId: 99110,
        mode: kChatRuntimeModeAgent,
        persistMessages: true,
      );
      expect(
        recordedMethodCalls.where(
          (c) => c.method == 'replaceConversationMessages',
        ),
        isEmpty,
      );
    },
  );

  test(
    'persists explicit removals when the remaining snapshot is empty',
    () async {
      const conversationId = 2200;
      coordinator.ensureRuntime(
        conversationId: conversationId,
        mode: kChatRuntimeModeAgent,
      );

      await coordinator.persistRuntimeConversation(
        conversationId: conversationId,
        mode: kChatRuntimeModeAgent,
        persistMessages: true,
        allowHistoryRemoval: true,
        removedMessageIds: const ['removed-message'],
      );

      final replaceCalls = recordedMethodCalls
          .where((call) => call.method == 'replaceConversationMessages')
          .toList();
      expect(replaceCalls, isNotEmpty);
      expect(replaceCalls.last.arguments['conversationId'], conversationId);
      expect(replaceCalls.last.arguments['messages'], isEmpty);
      expect(replaceCalls.last.arguments['removedMessageIds'], [
        'removed-message',
      ]);
    },
  );

  test(
    'explicit removal preserves runtime items missing from a partial page',
    () async {
      const id = 88201;
      final runtime = coordinator.ensureRuntime(
        conversationId: id,
        mode: kChatRuntimeModeAgent,
      );
      runtime.messages.addAll([
        ChatMessageModel.userMessage('new', id: 'concurrent'),
        ChatMessageModel.userMessage('delete', id: 'removed'),
        ChatMessageModel.userMessage('keep', id: 'retained'),
      ]);
      await coordinator.persistConversationMessageSnapshot(
        conversationId: id,
        mode: kChatRuntimeModeAgent,
        messages: [ChatMessageModel.userMessage('keep', id: 'retained')],
        allowHistoryRemoval: true,
        removedMessageIds: ['removed'],
      );
      expect(runtime.messages.map((message) => message.id), [
        'concurrent',
        'retained',
      ]);
      final write = recordedMethodCalls.lastWhere(
        (call) => call.method == 'replaceConversationMessages',
      );
      expect(write.arguments['removedMessageIds'], ['removed']);
      expect((write.arguments['messages'] as List).map((row) => row['id']), [
        'concurrent',
        'retained',
      ]);
    },
  );

  test('missing removal scope leaves runtime history intact', () async {
    const id = 88202;
    final runtime = coordinator.ensureRuntime(
      conversationId: id,
      mode: kChatRuntimeModeAgent,
    );
    runtime.messages.add(ChatMessageModel.userMessage('keep', id: 'keep'));
    await expectLater(
      coordinator.persistConversationMessageSnapshot(
        conversationId: id,
        mode: kChatRuntimeModeAgent,
        messages: [],
        allowHistoryRemoval: true,
      ),
      throwsArgumentError,
    );
    expect(runtime.messages.single.id, 'keep');
  });

  test(
    'page snapshot preserves admitted prompt timing through history',
    () async {
      const conversationId = 2211;
      const turnId = 'snapshot-timed-request';
      coordinator.beginAcpTurn(
        taskId: turnId,
        conversationId: conversationId,
        mode: kChatRuntimeModeAgent,
      );
      final runtime = coordinator.runtimeFor(
        conversationId: conversationId,
        mode: kChatRuntimeModeAgent,
      )!;
      final startedAt = runtime.agentEntryStartTimes['prompt:$turnId'];
      expect(startedAt, isA<int>());
      coordinator.replaceConversationSnapshot(
        conversationId: conversationId,
        mode: kChatRuntimeModeAgent,
        messages: List<ChatMessageModel>.from(runtime.messages),
        isAiResponding: runtime.isAiResponding,
        currentDispatchTurnId: runtime.currentDispatchTurnId,
        lastAgentTurnId: runtime.lastAgentTurnId,
      );
      applyAcp(
        conversationId,
        'session/update',
        turnId: turnId,
        params: {
          'update': {
            'sessionUpdate': 'agent_message_chunk',
            'content': {'type': 'text', 'text': '完成'},
          },
        },
      );
      completePrompt(conversationId, turnId: turnId);
      final reply = runtime.messages.singleWhere(
        (m) => m.type == 1 && m.user == 2,
      );
      expect(reply.turnUsage?['endedAt'], greaterThanOrEqualTo(startedAt!));
      expect(reply.turnUsage?['durationMs'], isNonNegative);
      await coordinator.flushPendingPersistence(
        conversationId: conversationId,
        mode: kChatRuntimeModeAgent,
      );
      final saved = recordedMethodCalls.lastWhere(
        (call) => call.method == 'replaceConversationMessages',
      );
      final json = (saved.arguments['messages'] as List)
          .cast<Map>()
          .singleWhere((message) => message['id'] == reply.id);
      expect(
        ChatMessageModel.fromJson(Map<String, dynamic>.from(json)).turnUsage,
        reply.turnUsage,
      );
    },
  );

  test(
    'prompt timing belongs to the final visible reply in a multi-message turn',
    () {
      const conversationId = 2210;
      const turnId = 'multi-reply';
      applyAcp(conversationId, 'turn/started', turnId: turnId);
      final runtime = coordinator.runtimeFor(
        conversationId: conversationId,
        mode: kChatRuntimeModeAgent,
      )!;
      runtime.agentEntryStartTimes['prompt:$turnId'] =
          DateTime.now().millisecondsSinceEpoch - 65000;
      for (final entry in [('progress', '我先检查一下'), ('answer', '最终结果')]) {
        applyAcp(
          conversationId,
          'session/update',
          turnId: turnId,
          params: {
            'update': {
              'sessionUpdate': 'agent_message_chunk',
              'messageId': entry.$1,
              'content': {'type': 'text', 'text': entry.$2},
            },
          },
        );
      }
      coordinator.applyAcpPromptResponse(
        taskId: turnId,
        conversationId: conversationId,
        mode: kChatRuntimeModeAgent,
        stopReason: 'end_turn',
        sessionId: null,
      );
      final replies = runtime.messages
          .where((message) => message.type == 1 && message.user == 2)
          .toList();
      expect(replies, hasLength(2));
      final answer = replies.singleWhere((message) => message.text == '最终结果');
      final progress = replies.singleWhere(
        (message) => message.text == '我先检查一下',
      );
      expect(answer.turnUsage?['durationMs'], greaterThanOrEqualTo(65000));
      expect(answer.turnUsage?['endedAt'], isA<int>());
      expect(progress.turnUsage?['endedAt'], isNull);
    },
  );

  for (final reason in ['end_turn', 'cancelled', 'error']) {
    test('prompt timing is finalized once and isolated: $reason', () {
      const conversationId = 2209;
      const turnId = 'timed-request';
      applyAcp(conversationId, 'turn/started', turnId: turnId);
      final runtime = coordinator.runtimeFor(
        conversationId: conversationId,
        mode: kChatRuntimeModeAgent,
      )!;
      runtime.agentEntryStartTimes['prompt:$turnId'] =
          DateTime.now().millisecondsSinceEpoch - 65000;
      applyAcp(
        conversationId,
        'session/update',
        turnId: turnId,
        params: {
          'update': {
            'sessionUpdate': 'agent_message_chunk',
            'content': {'type': 'text', 'text': '已有结果'},
          },
        },
      );
      expect(runtime.messages.where((m) => m.user == 2).last.turnUsage, isNull);
      coordinator.applyAcpPromptResponse(
        taskId: turnId,
        conversationId: conversationId,
        mode: kChatRuntimeModeAgent,
        stopReason: reason,
        sessionId: null,
      );
      final reply = runtime.messages
          .where((m) => m.type == 1 && m.user == 2)
          .last;
      expect(reply.turnUsage?['durationMs'], greaterThanOrEqualTo(65000));
      expect(reply.turnUsage?['endedAt'], isA<int>());
      final restored = ChatMessageModel.fromJson(reply.toJson());
      expect(restored.turnUsage, reply.turnUsage);
      applyAcp(conversationId, 'turn/started', turnId: 'next-request');
      coordinator.applyAcpPromptResponse(
        taskId: turnId,
        conversationId: conversationId,
        mode: kChatRuntimeModeAgent,
        stopReason: reason,
        sessionId: null,
      );
      expect(
        runtime.messages.singleWhere((m) => m.id == reply.id).turnUsage,
        restored.turnUsage,
      );
      expect(runtime.currentDispatchTurnId, 'next-request');
    });
  }

  test(
    'accepts final ACP turn usage after the turn completion fence',
    () async {
      const conversationId = 2202;
      const turnId = 'turn-late-usage';
      const sessionId = 'session-late-usage';
      const messageId = 'message-late-usage';

      applyAcp(
        conversationId,
        'turn/started',
        turnId: turnId,
        sessionId: sessionId,
      );
      applyAcp(
        conversationId,
        'session/update',
        turnId: turnId,
        sessionId: sessionId,
        params: const <String, dynamic>{
          'update': <String, dynamic>{
            'sessionUpdate': 'agent_message_chunk',
            'messageId': messageId,
            'content': <String, dynamic>{'type': 'text', 'text': '最终回复'},
          },
        },
      );
      completePrompt(conversationId, turnId: turnId, sessionId: sessionId);
      applyAcp(
        conversationId,
        'session/update',
        turnId: turnId,
        sessionId: sessionId,
        params: const <String, dynamic>{
          'update': <String, dynamic>{
            'sessionUpdate': 'agent_message_chunk',
            'messageId': messageId,
            'content': <String, dynamic>{'type': 'text', 'text': ''},
            '_meta': <String, dynamic>{
              'cn.com.omnimind.agent': <String, dynamic>{
                'usage': <String, dynamic>{
                  'latestPromptTokens': 16076,
                  'promptTokenThreshold': 128000,
                  'turnUsage': <String, dynamic>{
                    'ctx': 16076,
                    'in': 16076,
                    'out': 1470,
                    'cache': 10770,
                  },
                },
              },
            },
          },
        },
      );

      final runtime = coordinator.runtimeFor(
        conversationId: conversationId,
        mode: kChatRuntimeModeAgent,
      )!;
      final answer = runtime.messages.singleWhere(
        (message) => message.id == '$turnId-$messageId-agent-message',
      );
      expect(answer.turnUsage, <String, dynamic>{
        'endedAt': isA<int>(),
        'durationMs': isNonNegative,
        'ctx': 16076,
        'in': 16076,
        'out': 1470,
        'cache': 10770,
      });
      expect(runtime.isAiResponding, isFalse);

      await coordinator.flushPendingPersistence(
        conversationId: conversationId,
        mode: kChatRuntimeModeAgent,
      );
      final replaceCalls = recordedMethodCalls
          .where((call) => call.method == 'replaceConversationMessages')
          .toList();
      expect(replaceCalls, isNotEmpty);
      final persisted = Map<String, dynamic>.from(
        ((replaceCalls.last.arguments as Map)['messages'] as List)
            .cast<Map>()
            .singleWhere((message) => message['id'] == answer.id)
            .cast<String, dynamic>(),
      );
      expect(persisted['turnUsage'], answer.turnUsage);
    },
  );

  test(
    'ignores automatic compaction metadata instead of persisting a private card',
    () async {
      const conversationId = 2203;
      const turnId = 'turn-compaction-persist';
      const sessionId = 'session-compaction-persist';

      applyAcp(
        conversationId,
        'turn/started',
        turnId: turnId,
        sessionId: sessionId,
      );
      applyAcp(
        conversationId,
        'session/update',
        turnId: turnId,
        sessionId: sessionId,
        params: const <String, dynamic>{
          'update': <String, dynamic>{
            'sessionUpdate': 'agent_thought_chunk',
            'messageId': 'thought-compaction-persist',
            'content': <String, dynamic>{'type': 'text', 'text': ''},
            '_meta': <String, dynamic>{
              'cn.com.omnimind.agent': <String, dynamic>{
                'compaction': <String, dynamic>{
                  'status': 'completed',
                  'trigger': 'auto',
                  'latestPromptTokens': 126000,
                  'promptTokenThreshold': 128000,
                },
              },
            },
          },
        },
      );
      await Future<void>.delayed(Duration.zero);

      final runtime = coordinator.runtimeFor(
        conversationId: conversationId,
        mode: kChatRuntimeModeAgent,
      )!;
      expect(runtime.messages, isEmpty);
      expect(runtime.isContextCompressing, isFalse);
      expect(
        recordedMethodCalls.where(
          (call) => call.method == 'upsertConversationUiCard',
        ),
        isEmpty,
      );
    });

  test(
    'manual compaction marker does not manufacture an automatic or user turn',
    () {
      const conversationId = 2204;
      final runtime = coordinator.ensureRuntime(
        conversationId: conversationId,
        mode: kChatRuntimeModeAgent,
      );

      coordinator.beginContextCompaction(
        conversationId: conversationId,
        mode: kChatRuntimeModeAgent,
      );

      final marker = runtime.messages.single;
      expect(marker.user, 3);
      expect(marker.cardData?['type'], 'context_compaction_marker');
      expect(marker.cardData?['trigger'], 'manual');
      expect(runtime.messages.where((message) => message.user == 1), isEmpty);
    },
  );

  test('routes normal chat chunks through the ACP stream', () {
    const conversationId = 2301;
    const turnId = 'turn-normal';
    coordinator.beginAcpTurn(
      taskId: turnId,
      conversationId: conversationId,
      mode: kChatRuntimeModeNormal,
    );
    final runtime = coordinator.ensureRuntime(
      conversationId: conversationId,
      mode: kChatRuntimeModeNormal,
    );
    applyAcp(
      conversationId,
      'session/update',
      turnId: turnId,
      mode: kChatRuntimeModeNormal,
      params: <String, dynamic>{
        'update': <String, dynamic>{
          'sessionUpdate': 'agent_message_chunk',
          'messageId': 'message-normal',
          'content': <String, dynamic>{'text': '普通聊天回复'},
        },
      },
    );
    completePrompt(
      conversationId,
      turnId: turnId,
      mode: kChatRuntimeModeNormal,
      params: <String, dynamic>{'status': 'completed'},
    );

    expect(runtime.messages.single.text, '普通聊天回复');
    expect(runtime.isAiResponding, isFalse);
  });

  test('clears transient runtime state when an ACP session ends', () {
    const conversationId = 2401;
    final runtime = coordinator.ensureRuntime(
      conversationId: conversationId,
      mode: kChatRuntimeModeAgent,
    );
    runtime.currentDispatchTurnId = 'turn-clear';
    runtime.lastAgentTurnId = 'turn-clear';
    runtime.activeRunId = 'run-clear';
    runtime.activeAcpTurnId = 'acp-turn-clear';
    runtime.activeAcpSessionId = 'session-clear';
    runtime.currentAiMessages['message-clear'] = 'stale text';
    runtime.agentReplayDeltaOffsets['message-clear'] = 4;
    runtime.pendingAcpAssistantPresentation['pending-clear'] = {
      'recovery': {'error': 'stale'},
    };
    runtime.isAiResponding = true;
    runtime.isDeepThinking = true;
    runtime.activeThinkingCardId = 'thought';
    runtime.activeToolCardId = 'tool';

    coordinator.clearConversationRuntimeSession(
      conversationId: conversationId,
      mode: kChatRuntimeModeAgent,
    );

    expect(runtime.currentDispatchTurnId, isNull);
    expect(runtime.lastAgentTurnId, isNull);
    expect(runtime.activeRunId, isNull);
    expect(runtime.currentAiMessages, isEmpty);
    expect(runtime.agentReplayDeltaOffsets, isEmpty);
    expect(runtime.pendingAcpAssistantPresentation, isEmpty);
    expect(runtime.isAiResponding, isFalse);
    expect(runtime.isDeepThinking, isFalse);
    expect(runtime.activeThinkingCardId, isNull);
    expect(runtime.activeToolCardId, isNull);
    expect(runtime.completedAgentTurnIds, contains('run-clear'));
    expect(runtime.completedAgentTurnIds, contains('acp-turn-clear'));
    expect(runtime.completedAcpTurnIds, contains('acp-turn-clear'));
  });

  test(
    'unregistering a local task also clears its distinct official ACP turn',
    () {
      const conversationId = 2404;
      const taskId = 'local-run-2404';
      const officialTurnId = 'acp-turn-2404';
      final runtime = coordinator.ensureRuntime(
        conversationId: conversationId,
        mode: kChatRuntimeModeAgent,
      );
      coordinator.beginAcpTurn(
        taskId: taskId,
        conversationId: conversationId,
        mode: kChatRuntimeModeAgent,
      );
      applyAcp(conversationId, 'turn/started', turnId: officialTurnId);

      expect(runtime.activeAcpTurnId, officialTurnId);
      expect(runtime.isAiResponding, isTrue);

      coordinator.unregisterTask(taskId);

      expect(runtime.activeAcpTurnId, isNull);
      expect(runtime.activeAcpSessionId, isNull);
      expect(runtime.isAiResponding, isFalse);
      expect(runtime.isContextCompressing, isFalse);
      expect(runtime.isInputAreaVisible, isTrue);
      expect(runtime.completedAcpTurnIds, contains(officialTurnId));
    },
  );

  test('late thinking cleanup for an old task cannot clear the new task', () {
    const conversationId = 2405;
    final runtime = coordinator.ensureRuntime(
      conversationId: conversationId,
      mode: kChatRuntimeModeAgent,
    );
    coordinator.beginAcpTurn(
      taskId: 'local-old-2405',
      conversationId: conversationId,
      mode: kChatRuntimeModeAgent,
    );
    applyAcp(conversationId, 'turn/started', turnId: 'acp-old-2405');
    coordinator.registerTask(
      taskId: 'local-new-2405',
      conversationId: conversationId,
      mode: kChatRuntimeModeAgent,
    );
    coordinator.beginAcpTurn(
      taskId: 'local-new-2405',
      conversationId: conversationId,
      mode: kChatRuntimeModeAgent,
    );
    runtime.isDeepThinking = true;
    runtime.deepThinkingContent = 'new turn reasoning';
    runtime.activeThinkingCardId = 'local-new-2405-thinking';

    coordinator.clearTaskThinkingPresentation(
      taskId: 'local-old-2405',
      conversationId: conversationId,
      mode: kChatRuntimeModeAgent,
    );

    expect(runtime.isDeepThinking, isTrue);
    expect(runtime.deepThinkingContent, 'new turn reasoning');
    expect(runtime.activeThinkingCardId, 'local-new-2405-thinking');
  });

  test('beginAcpTurn admits a pure chat runtime when it is created lazily', () {
    const conversationId = 2406;
    const taskId = 'pure-chat-lazy-runtime';
    final runtime = coordinator.ensureRuntime(
      conversationId: conversationId,
      mode: kChatRuntimeModeNormal,
    );

    coordinator.registerTask(
      taskId: taskId,
      conversationId: conversationId,
      mode: kChatRuntimeModeNormal,
    );
    coordinator.beginAcpTurn(
      taskId: taskId,
      conversationId: conversationId,
      mode: kChatRuntimeModeNormal,
    );

    expect(runtime.isAiResponding, isTrue);
    expect(runtime.currentDispatchTurnId, taskId);
    expect(runtime.activeRunId, taskId);
    expect(
      coordinator.isTaskActive(
        taskId: taskId,
        conversationId: conversationId,
        mode: kChatRuntimeModeNormal,
      ),
      isTrue,
    );
  });

  test(
    'bindAcpSession reserves the official identity before prompt events',
    () {
      const conversationId = 24061;
      const taskId = 'session-reservation-task';
      final runtime = coordinator.ensureRuntime(
        conversationId: conversationId,
        mode: kChatRuntimeModeAgent,
      );
      coordinator.beginAcpTurn(
        taskId: taskId,
        conversationId: conversationId,
        mode: kChatRuntimeModeAgent,
      );

      expect(
        coordinator.bindAcpSession(
          taskId: taskId,
          conversationId: conversationId,
          mode: kChatRuntimeModeAgent,
          sessionId: 'session-reserved',
        ),
        isTrue,
      );
      expect(runtime.activeAcpSessionId, 'session-reserved');
      expect(runtime.knownAcpSessionIds, contains('session-reserved'));

      coordinator.unregisterTask(
        taskId,
        conversationId: conversationId,
        mode: kChatRuntimeModeAgent,
      );
    },
  );

  test('official terminal event retires only the matching task binding', () {
    const conversationId = 24062;
    const taskId = 'terminal-binding-task';
    const sessionId = 'terminal-binding-session';
    const turnId = 'terminal-binding-turn';

    coordinator.beginAcpTurn(
      taskId: taskId,
      conversationId: conversationId,
      mode: kChatRuntimeModeAgent,
    );
    expect(
      coordinator.bindAcpSession(
        taskId: taskId,
        conversationId: conversationId,
        mode: kChatRuntimeModeAgent,
        sessionId: sessionId,
      ),
      isTrue,
    );

    completePrompt(conversationId, turnId: turnId, sessionId: sessionId);

    final runtime = coordinator.runtimeFor(
      conversationId: conversationId,
      mode: kChatRuntimeModeAgent,
    )!;
    expect(runtime.isAiResponding, isFalse);
    expect(
      coordinator.isTaskActive(
        taskId: taskId,
        conversationId: conversationId,
        mode: kChatRuntimeModeAgent,
      ),
      isFalse,
    );
  });

  test('rebinds a task without leaving the old runtime active', () {
    const oldConversationId = 2407;
    const newConversationId = 2408;
    const taskId = 'handoff-task';
    final oldRuntime = coordinator.ensureRuntime(
      conversationId: oldConversationId,
      mode: kChatRuntimeModeAgent,
    );
    final newRuntime = coordinator.ensureRuntime(
      conversationId: newConversationId,
      mode: kChatRuntimeModeAgent,
    );
    coordinator.beginAcpTurn(
      taskId: taskId,
      conversationId: oldConversationId,
      mode: kChatRuntimeModeAgent,
    );

    coordinator.registerTask(
      taskId: taskId,
      conversationId: newConversationId,
      mode: kChatRuntimeModeAgent,
    );
    coordinator.beginAcpTurn(
      taskId: taskId,
      conversationId: newConversationId,
      mode: kChatRuntimeModeAgent,
    );

    expect(oldRuntime.hasInFlightTask, isFalse);
    expect(newRuntime.isAiResponding, isTrue);
    expect(
      coordinator.isTaskActive(
        taskId: taskId,
        conversationId: newConversationId,
        mode: kChatRuntimeModeAgent,
      ),
      isTrue,
    );
  });

  test('scoped late cleanup cannot clear a task after it changes runtime', () {
    const oldConversationId = 2409;
    const newConversationId = 2410;
    const taskId = 'reused-task-id';
    final oldRuntime = coordinator.ensureRuntime(
      conversationId: oldConversationId,
      mode: kChatRuntimeModeAgent,
    );
    final newRuntime = coordinator.ensureRuntime(
      conversationId: newConversationId,
      mode: kChatRuntimeModeAgent,
    );

    coordinator.beginAcpTurn(
      taskId: taskId,
      conversationId: oldConversationId,
      mode: kChatRuntimeModeAgent,
    );
    coordinator.registerTask(
      taskId: taskId,
      conversationId: newConversationId,
      mode: kChatRuntimeModeAgent,
    );
    coordinator.beginAcpTurn(
      taskId: taskId,
      conversationId: newConversationId,
      mode: kChatRuntimeModeAgent,
    );

    // This is the old runtime's delayed callback. Its identity must be
    // checked before the shared task binding is used for cleanup.
    coordinator.unregisterTask(
      taskId,
      conversationId: oldConversationId,
      mode: kChatRuntimeModeAgent,
    );

    expect(oldRuntime.hasInFlightTask, isFalse);
    expect(newRuntime.isAiResponding, isTrue);
    expect(newRuntime.activeRunId, taskId);
  });

  test('beginAcpTurn rebinds through the same task admission path', () {
    const oldConversationId = 2411;
    const newConversationId = 2412;
    const taskId = 'direct-begin-rebind';
    final oldRuntime = coordinator.ensureRuntime(
      conversationId: oldConversationId,
      mode: kChatRuntimeModeAgent,
    );
    final newRuntime = coordinator.ensureRuntime(
      conversationId: newConversationId,
      mode: kChatRuntimeModeAgent,
    );

    coordinator.beginAcpTurn(
      taskId: taskId,
      conversationId: oldConversationId,
      mode: kChatRuntimeModeAgent,
    );
    coordinator.beginAcpTurn(
      taskId: taskId,
      conversationId: newConversationId,
      mode: kChatRuntimeModeAgent,
    );

    expect(oldRuntime.hasInFlightTask, isFalse);
    expect(newRuntime.isAiResponding, isTrue);
    expect(
      coordinator.isTaskActive(
        taskId: taskId,
        conversationId: oldConversationId,
        mode: kChatRuntimeModeAgent,
      ),
      isFalse,
    );
    expect(
      coordinator.isTaskActive(
        taskId: taskId,
        conversationId: newConversationId,
        mode: kChatRuntimeModeAgent,
      ),
      isTrue,
    );
  });

  test('fences a sessionless late turn event after runtime reset', () {
    const conversationId = 2403;
    final runtime = coordinator.ensureRuntime(
      conversationId: conversationId,
      mode: kChatRuntimeModeAgent,
    );
    coordinator.beginAcpTurn(
      taskId: 'run-reset',
      conversationId: conversationId,
      mode: kChatRuntimeModeAgent,
    );
    runtime.activeAcpSessionId = 'session-reset';
    runtime.activeAcpTurnId = 'acp-turn-reset';

    coordinator.clearConversationRuntimeSession(
      conversationId: conversationId,
      mode: kChatRuntimeModeAgent,
    );

    expect(runtime.acceptsAcpEvent(turnId: 'acp-turn-reset'), isFalse);
    // A new sessionless turn remains compatible with the legacy wire shape.
    expect(runtime.acceptsAcpEvent(turnId: 'acp-turn-new'), isTrue);
  });

  test(
    'fences late events from a reset session but allows a new turn to reuse it',
    () {
      const conversationId = 2402;
      final runtime = coordinator.ensureRuntime(
        conversationId: conversationId,
        mode: kChatRuntimeModeAgent,
      );

      expect(
        runtime.acceptsAcpEvent(
          sessionId: 'session-retired',
          turnId: 'turn-old',
          allowSessionAdmission: true,
        ),
        isTrue,
      );
      coordinator.clearConversationRuntimeSession(
        conversationId: conversationId,
        mode: kChatRuntimeModeAgent,
      );

      expect(
        runtime.acceptsAcpEvent(
          sessionId: 'session-retired',
          turnId: 'turn-old',
        ),
        isFalse,
      );

      coordinator.beginAcpTurn(
        taskId: 'run-new',
        conversationId: conversationId,
        mode: kChatRuntimeModeAgent,
      );
      expect(
        runtime.acceptsAcpEvent(
          sessionId: 'session-retired',
          turnId: 'turn-new',
          allowSessionAdmission: true,
        ),
        isTrue,
      );
    },
  );

  test('projects active Xiaowan conversations for the drawer', () {
    const conversationId = 2010;
    const taskId = 'drawer-running-task';

    coordinator.beginAcpTurn(
      taskId: taskId,
      conversationId: conversationId,
      mode: kChatRuntimeModeAgent,
    );

    expect(coordinator.activeAgentConversationIds, contains(conversationId));
    expect(coordinator.isAgentConversationActive(conversationId), isTrue);

    coordinator.unregisterTask(taskId);
    expect(
      coordinator.activeAgentConversationIds,
      isNot(contains(conversationId)),
    );
    expect(coordinator.isAgentConversationActive(conversationId), isFalse);
  });

  test('maps ACP tool updates to the tools island', () {
    const conversationId = 2501;
    applyAcp(
      conversationId,
      'item/started',
      turnId: 'turn-tool',
      params: <String, dynamic>{
        'item': <String, dynamic>{
          'id': 'tool-1',
          'type': 'commandExecution',
          'command': 'pwd',
          'status': 'running',
        },
      },
    );
    final runtime = coordinator.runtimeFor(
      conversationId: conversationId,
      mode: kChatRuntimeModeAgent,
    )!;
    expect(runtime.chatIslandDisplayLayer, ChatIslandDisplayLayer.tools);
    expect(runtime.lastAgentToolType, 'terminal');
  });
}
