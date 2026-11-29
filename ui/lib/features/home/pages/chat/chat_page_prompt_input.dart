part of 'chat_page.dart';

extension _ChatPagePromptInput on _ChatPageStateBase {
  void _showSharedTaskChanged() => showToast(LegacyTextLocalizer.isEnglish
      ? 'The selected task has changed. Your screenshot is still in the draft.'
      : '所选任务状态已变化，截图已保留在草稿里。');

  Widget? _naMaterialBanner() {
    final shared = _currentSharedNaTask;
    final waiting = _activeAcpAgentId == 'na-cloud' ? _activeRuntime?.naAwaitingMaterial : null;
    if (shared == null && waiting == null) return null;
    final english = LegacyTextLocalizer.isEnglish;
    if (shared == null) return ListTile(dense: true, leading: const Icon(Icons.hourglass_empty),
        title: Text(english ? 'Waiting for material' : '等你补材料'), subtitle: Text(waiting!.note));
    final current = _shareOwner == AssistsMessageService.conversationVisibilityRevision &&
        (shared.waiting ? waiting?.runId : _activeRuntime?.naSteeringTarget?.runId) == shared.runId;
    return ListTile(dense: true, leading: const Icon(Icons.image_outlined),
      title: Text(shared.title, maxLines: 1, overflow: TextOverflow.ellipsis),
      subtitle: Text(current ? (english ? 'Review the screenshot before sending.' : '确认截图后发送给这个任务。')
          : (english ? 'The task changed. The screenshot is in your draft.' : '任务状态已变化，截图保留在草稿中。')),
      trailing: TextButton(
        onPressed: current ? () => unawaited(_sendMessage()) :
            () => setState(() { _sharedNaTask = null; _sharedImageId = null; }),
        child: Text(current ? (english ? 'Send' : '确认补充') : (english ? 'Keep draft' : '转为普通草稿')),
      ),
    );
  }

  bool get _canSteerNaPrompt =>
      _activeMode == ChatPageMode.agent && _activeAcpAgentId == 'na-cloud' &&
      _activeRuntime?.naSteeringTarget != null && _editingUserMessageId == null &&
      !_hasPendingAgentUserInputRequest;

  bool get _canAcceptActivePromptInput =>
      _activeAcpAgentId == _kXiaowanAcpAgentId &&
      _activeMode != ChatPageMode.openclaw &&
      _isAiResponding &&
      _editingUserMessageId == null &&
      !_hasPendingAgentUserInputRequest &&
      _activeRuntime?.activeAcpSessionId != null;

  Future<void> _submitActivePromptInput({
    bool steer = false,
    String? text,
  }) async {
    final runtime = _activeRuntime;
    final shared = _currentSharedNaTask;
    if (shared != null && (!steer || shared.waiting ||
        _shareOwner != AssistsMessageService.conversationVisibilityRevision ||
        runtime?.naSteeringTarget?.runId != shared.runId)) {
      _showSharedTaskChanged();
      return;
    }
    final sessionId = _canSteerNaPrompt ? runtime?.naSteeringTarget?.sessionId : runtime?.activeAcpSessionId;
    final agentId = _activeAcpAgentId;
    if (runtime == null || sessionId == null || agentId == null) return;
    final inputValue = _messageController.value;
    final submittedText = (text ?? inputValue.text).trim();
    final attachments = List<ChatInputAttachment>.of(_pendingAttachments);
    if (submittedText.isEmpty && attachments.isEmpty) return;
    if (steer && attachments.isNotEmpty &&
        (!_canSteerNaPrompt || !runtime.naSteeringSupportsImage ||
            attachments.length != 1 || !attachments.single.isImage)) return;
    if (runtime.isSteeringInputPending) return;
    final targetGeneration = _conversationTargetRequestId;
    final draftMode = _modeState(_activeMode);
    final requestId = 'input-${DateTime.now().microsecondsSinceEpoch}';
    final queued = ChatQueuedPrompt(
      id: requestId,
      sessionId: sessionId,
      agentId: agentId,
      text: submittedText,
      attachments: attachments
          .map((item) => item.toMap())
          .toList(growable: false),
      conversationMode: activeConversationModeValue.storageValue,
      model: _activeMode == ChatPageMode.agent
          ? _activeAgentModelId
          : _activeDispatchSceneSelection?.modelId,
      effort: _activeMode == ChatPageMode.agent
          ? _activeAgentReasoningEffort
          : _activeConversationReasoningEffort,
      approvalPolicy: _agentPermissionMode.approvalPolicy,
      approvalsReviewer: _agentPermissionMode.approvalsReviewer,
      sandboxPolicy: _agentPermissionMode.sandboxPolicy,
      terminalEnvironment: _buildAgentTerminalEnvironmentPayload(),
    );
    try {
      final injected =
          steer &&
          await _runtimeCoordinator.steerActivePrompt(
            conversationId: runtime.conversationId,
            mode: runtime.mode,
            agentId: agentId,
            text: submittedText,
            attachments: queued.attachments,
            requestId: requestId,
          );
      if (!injected) {
        if (agentId == 'na-cloud') {
          showToast(LegacyTextLocalizer.isEnglish ? 'This task has ended. Your draft is saved.' : '本轮已结束，草稿已保留。');
          return;
        }
        await _runtimeCoordinator.enqueuePrompt(
          conversationId: runtime.conversationId,
          mode: runtime.mode,
          prompt: queued,
        );
      }
      // Keep edits made during steering admission, and never clear another
      // conversation's composer after the page has switched targets.
      if (!mounted || targetGeneration != _conversationTargetRequestId) return;
      setState(() {
        draftMode.consumeMessageAttachments(queued.attachments);
        if (_messageController.value == inputValue) {
          _messageController.clear();
          draftMode.draftMessage = '';
        }
      });
      if (steer && !injected) {
        showToast(
          LegacyTextLocalizer.isEnglish ? 'Follow-up queued.' : '已加入队列',
        );
      }
    } catch (error) {
      if (mounted && targetGeneration == _conversationTargetRequestId) {
        showToast(formatAgentRuntimeErrorForUser(error), type: ToastType.error);
      }
    }
  }

  Widget? _buildPendingPromptQueue() {
    final runtime = _activeRuntime;
    if (runtime == null) return null;
    final unconfirmed = runtime.isSteeringInputPending
        ? null
        : runtime.unconfirmedSteeringText;
    if (runtime.pendingPrompts.isEmpty && unconfirmed == null) return null;
    final english = Localizations.localeOf(context).languageCode == 'en';
    final palette = context.omniPalette;
    return Padding(
      key: const ValueKey('chat-prompt-queue'),
      padding: const EdgeInsets.fromLTRB(4, 0, 4, 4),
      child: Column(
        mainAxisSize: MainAxisSize.min,
        children: [
          if (unconfirmed != null) ...[
            Row(
              children: [
                Expanded(
                  child: Text(
                    english ? 'Follow-up awaiting confirmation' : '补充状态待确认',
                    style: TextStyle(
                      fontSize: 12,
                      color: palette.textSecondary,
                    ),
                  ),
                ),
                TextButton(
                  key: const ValueKey('chat-steering-receipt-dismiss'),
                  onPressed: () async {
                    try {
                      await _runtimeCoordinator.dismissUnconfirmedSteering(
                        conversationId: runtime.conversationId,
                        mode: runtime.mode,
                      );
                    } catch (error) {
                      if (mounted)
                        showToast(
                          formatAgentRuntimeErrorForUser(error),
                          type: ToastType.error,
                        );
                    }
                  },
                  child: Text(english ? 'Reviewed' : '已查看'),
                ),
              ],
            ),
            Align(
              alignment: Alignment.centerLeft,
              child: Text(
                [unconfirmed, ?runtime.unconfirmedSteeringImageName]
                    .where((part) => part.isNotEmpty).join(' · '),
                maxLines: 2,
                overflow: TextOverflow.ellipsis,
                style: TextStyle(fontSize: 13, color: palette.textPrimary),
              ),
            ),
            Align(
              alignment: Alignment.centerLeft,
              child: Text(
                english
                    ? 'Check the conversation before sending it again.'
                    : '请先查看对话记录，再决定是否重发',
                style: TextStyle(fontSize: 12, color: palette.textSecondary),
              ),
            ),
          ],
          if (runtime.pendingPrompts.isNotEmpty)
            Row(
              children: [
                Icon(
                  LucideIcons.listOrdered,
                  size: 14,
                  color: palette.textSecondary,
                ),
                const SizedBox(width: 6),
                Expanded(
                  child: Text(
                    runtime.promptQueuePaused
                        ? (english ? 'Queue paused' : '队列已暂停')
                        : (english
                              ? '${runtime.pendingPrompts.length} queued'
                              : '${runtime.pendingPrompts.length} 条待发送'),
                    style: TextStyle(
                      fontSize: 12,
                      color: palette.textSecondary,
                    ),
                  ),
                ),
                if (runtime.promptQueuePaused && !runtime.hasInFlightTask)
                  TextButton(
                    key: const ValueKey('chat-prompt-queue-resume'),
                    onPressed: () => _runtimeCoordinator.resumePromptQueue(
                      conversationId: runtime.conversationId,
                      mode: runtime.mode,
                    ),
                    child: Text(english ? 'Resume' : '继续发送'),
                  ),
              ],
            ),
          ConstrainedBox(
            constraints: const BoxConstraints(maxHeight: 100),
            child: ListView.builder(
              padding: EdgeInsets.zero,
              shrinkWrap: true,
              itemCount: runtime.pendingPrompts.length,
              itemBuilder: (context, index) {
                final prompt = runtime.pendingPrompts[index];
                return Row(
                  key: ValueKey('queued-prompt-${prompt.id}'),
                  children: [
                    Expanded(
                      child: Text(
                        prompt.text.isNotEmpty
                            ? prompt.text
                            : (english ? 'Attachment' : '附件'),
                        maxLines: 1,
                        overflow: TextOverflow.ellipsis,
                        style: TextStyle(
                          fontSize: 13,
                          color: palette.textPrimary,
                        ),
                      ),
                    ),
                    IconButton(
                      visualDensity: VisualDensity.compact,
                      tooltip: english ? 'Remove from queue' : '移出队列',
                      icon: const Icon(LucideIcons.x, size: 15),
                      onPressed: () => _runtimeCoordinator.removeQueuedPrompt(
                        conversationId: runtime.conversationId,
                        mode: runtime.mode,
                        promptId: prompt.id,
                      ),
                    ),
                  ],
                );
              },
            ),
          ),
        ],
      ),
    );
  }
}
