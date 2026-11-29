import 'dart:async';

import 'package:flutter/material.dart';
import 'package:ui/services/assists_core_service.dart';
import 'package:ui/services/na_continuation_service.dart';

String _stateLabel(NaContinuableTask task, bool english) =>
    switch (task.status) {
      'awaiting_material' => english ? 'Waiting for material' : '等你补材料',
      'queued' => english ? 'Queued' : '排队中',
      _ => english ? 'In progress' : '进行中',
    };

Future<NaContinuableTask?> chooseNaTask(
  BuildContext context,
  List<NaContinuableTask> tasks, {
  bool sharing = false,
}) {
  final english = Localizations.localeOf(context).languageCode != 'zh';
  return showModalBottomSheet<NaContinuableTask>(
    context: context,
    isScrollControlled: true,
    showDragHandle: true,
    builder: (sheet) => SafeArea(
      child: ConstrainedBox(
        constraints: BoxConstraints(
          maxHeight: MediaQuery.sizeOf(sheet).height * 0.65,
        ),
        child: ListView(
          shrinkWrap: true,
          children: [
            Padding(
              padding: const EdgeInsets.symmetric(horizontal: 20, vertical: 8),
              child: Text(
                sharing
                    ? (english ? 'Share a screenshot to' : '把截图补充到')
                    : (english ? 'Continue a Na task' : '继续 Na 任务'),
                style: Theme.of(sheet).textTheme.titleMedium,
              ),
            ),
            for (final task in tasks)
              ListTile(
                title: Text(
                  task.title,
                  maxLines: 2,
                  overflow: TextOverflow.ellipsis,
                ),
                subtitle: Text(
                  [
                    _stateLabel(task, english),
                    if (task.waiting) task.note,
                  ].where((s) => s.isNotEmpty).join(' · '),
                  maxLines: 2,
                  overflow: TextOverflow.ellipsis,
                ),
                onTap: () => Navigator.pop(sheet, task),
              ),
            if (sharing)
              ListTile(
                leading: const Icon(Icons.add_comment_outlined),
                title: Text(english ? 'New Xiaowan chat' : '小万新对话'),
                onTap: () => Navigator.pop(sheet),
              ),
          ],
        ),
      ),
    ),
  );
}

class NaContinuationBar extends StatefulWidget {
  const NaContinuationBar({super.key, required this.onOpen});
  final ValueChanged<NaContinuableTask> onOpen;
  @override
  State<NaContinuationBar> createState() => _NaContinuationBarState();
}

class _NaContinuationBarState extends State<NaContinuationBar> {
  List<NaContinuableTask> _tasks = const [];
  StreamSubscription<Map<String, dynamic>>? _events;
  AppLifecycleListener? _lifecycle;
  Timer? _timer;
  bool _reading = false, _again = false;

  @override
  void initState() {
    super.initState();
    _events = AssistsMessageService.conversationListChangedStream.listen((
      event,
    ) {
      if (event['reason'] == 'na_history_owner_changed') {
        setState(() => _tasks = const []);
      }
      _timer ??= Timer(const Duration(milliseconds: 400), () {
        _timer = null;
        unawaited(_refresh());
      });
    });
    _lifecycle = AppLifecycleListener(onResume: _refresh);
    unawaited(_refresh());
  }

  Future<void> _refresh() async {
    if (_reading) {
      _again = true;
      return;
    }
    _reading = true;
    try {
      do {
        _again = false;
        List<NaContinuableTask> tasks;
        try {
          tasks = await NaContinuableTask.list();
        } catch (_) {
          tasks = const [];
        }
        if (!mounted) return;
        setState(() => _tasks = tasks);
      } while (_again);
    } finally {
      _reading = false;
    }
  }

  @override
  void dispose() {
    _timer?.cancel();
    _events?.cancel();
    _lifecycle?.dispose();
    super.dispose();
  }

  @override
  Widget build(BuildContext context) {
    if (_tasks.isEmpty) return const SizedBox.shrink();
    final english = Localizations.localeOf(context).languageCode != 'zh';
    final first = _tasks.first;
    return ListTile(
      key: const ValueKey('na-continue-task'),
      leading: Icon(
        first.waiting ? Icons.hourglass_empty : Icons.play_circle_outline,
      ),
      title: Text(
        _tasks.length == 1
            ? 'Na · ${_stateLabel(first, english)}'
            : (english
                  ? '${_tasks.length} Na tasks'
                  : 'Na 有 ${_tasks.length} 个待继续任务'),
      ),
      subtitle: Text(first.title, maxLines: 1, overflow: TextOverflow.ellipsis),
      trailing: Text(english ? 'Continue ›' : '继续 ›'),
      onTap: () async {
        final owner = AssistsMessageService.conversationVisibilityRevision;
        final selected = _tasks.length == 1
            ? first
            : await chooseNaTask(context, _tasks);
        if (mounted &&
            selected != null &&
            owner == AssistsMessageService.conversationVisibilityRevision &&
            _tasks.any((task) => task.sessionId == selected.sessionId))
          widget.onOpen(selected);
      },
    );
  }
}
