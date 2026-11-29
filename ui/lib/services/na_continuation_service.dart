import 'package:ui/models/conversation_thread_target.dart';
import 'package:ui/services/agent_runtime_service.dart';
import 'package:ui/services/assists_core_service.dart';

class NaContinuableTask {
  const NaContinuableTask(
    this.conversationId,
    this.sessionId,
    this.runId,
    this.status,
    this.title,
    this.note,
    this.acceptsImage,
  );

  final int conversationId;
  final String sessionId, runId, status, title, note;
  final bool acceptsImage;

  bool get waiting => status == 'awaiting_material';
  ConversationThreadTarget target({String? requestKey}) =>
      ConversationThreadTarget.existing(
        conversationId: conversationId,
        agentId: 'na-cloud',
        agentSessionId: sessionId,
        agentRuntime: 'na',
        requestKey: requestKey,
        fromNativeRoute: requestKey != null,
      );

  static Future<List<NaContinuableTask>> list() async {
    final owner = AssistsMessageService.conversationVisibilityRevision;
    final result = await AgentRuntimeService.listSessions(
      agentId: 'na-cloud',
      continuableOnly: true,
    );
    if (owner != AssistsMessageService.conversationVisibilityRevision)
      return [];
    return [
      for (final row in (result['sessions'] as List? ?? const []))
        if (row case {
          'agentId': 'na-cloud',
          'conversationId': final int local,
          'sessionId': final String session,
          'title': final String title,
          'continuation': final Map task,
        })
          if (task case {
            'runId': final String run,
            'status': final String status,
          })
            if (local > 0 &&
                session.isNotEmpty &&
                run.isNotEmpty &&
                const {
                  'running',
                  'queued',
                  'awaiting_material',
                }.contains(status))
              NaContinuableTask(
                local,
                session,
                run,
                status,
                title,
                task['note'] as String? ?? '',
                task['acceptsImage'] == true,
              ),
    ];
  }
}
