import 'dart:async';

import 'package:flutter/material.dart';
import 'package:flutter/services.dart';
import 'package:flutter_test/flutter_test.dart';
import 'package:ui/features/home/widgets/na_continuation_bar.dart';
import 'package:ui/services/assists_core_service.dart';
import 'package:ui/services/na_continuation_service.dart';

void main() {
  TestWidgetsFlutterBinding.ensureInitialized();
  const channel = MethodChannel('cn.com.omnimind.bot/AgentRuntime');
  final messenger =
      TestDefaultBinaryMessengerBinding.instance.defaultBinaryMessenger;
  tearDown(() => messenger.setMockMethodCallHandler(channel, null));
  Map<String, dynamic> row(int id, String status) => {
    'agentId': 'na-cloud',
    'sessionId': 'owned/$id',
    'conversationId': id,
    'title': 'Quote $id',
    'continuation': {
      'runId': 'run-$id',
      'status': status,
      'acceptsImage': true,
      'note': 'Fourth quote',
    },
  };
  testWidgets(
    'home opens the chosen cloud conversation even with two open tasks',
    (tester) async {
      messenger.setMockMethodCallHandler(channel, (call) async {
        expect(call.method, 'session/list');
        expect(call.arguments['continuableOnly'], true);
        return {
          'sessions': [row(1, 'running'), row(2, 'awaiting_material')],
        };
      });
      NaContinuableTask? selected;
      await tester.pumpWidget(
        MaterialApp(
          home: Scaffold(
            body: NaContinuationBar(onOpen: (task) => selected = task),
          ),
        ),
      );
      await tester.pumpAndSettle();
      await tester.tap(find.byKey(const ValueKey('na-continue-task')));
      await tester.pumpAndSettle();
      await tester.tap(find.text('Quote 2'));
      await tester.pumpAndSettle();
      expect(selected?.target().conversationId, 2);
      expect(selected?.target().agentSessionId, 'owned/2');
      expect(selected?.waiting, true);
    },
  );

  testWidgets('home with no continuable tasks occupies no space', (
    tester,
  ) async {
    messenger.setMockMethodCallHandler(channel, (_) async => {'sessions': []});
    await tester.pumpWidget(
      MaterialApp(
        home: Scaffold(body: NaContinuationBar(onOpen: (_) {})),
      ),
    );
    await tester.pumpAndSettle();
    expect(find.byKey(const ValueKey('na-continue-task')), findsNothing);
  });

  test('ignores an old account response after a switch', () async {
    final response = Completer<Object?>();
    messenger.setMockMethodCallHandler(channel, (_) => response.future);
    final initial = AssistsMessageService.conversationVisibilityRevision;
    addTearDown(
      () => AssistsMessageService.conversationVisibilityRevision = initial,
    );
    final tasks = NaContinuableTask.list();
    AssistsMessageService.conversationVisibilityRevision++;
    response.complete({
      'sessions': [row(3, 'running')],
    });
    expect(await tasks, isEmpty);
  });
}
