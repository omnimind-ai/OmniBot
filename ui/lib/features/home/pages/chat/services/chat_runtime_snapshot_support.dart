part of 'chat_conversation_runtime_coordinator.dart';

extension ChatRuntimeSnapshotSupport on ChatConversationRuntimeCoordinator {
  /// Import a server history projection without admitting/ending a local ACP
  /// prompt. Another phone's running items may change while this device's own
  /// prompt is queued, so protect only messages belonging to our bound task.
  void mergeNaHistoryMessages({
    required int conversationId,
    required List<ChatMessageModel> messages,
  }) {
    if (_hiddenNaHistoryViews.contains(conversationId)) return;
    final runtime = runtimeFor(
      conversationId: conversationId,
      mode: kChatRuntimeModeAgent,
    );
    if (runtime == null || runtime.conversation?.agentId != 'na-cloud') return;
    final boundTasks = _taskBindings.entries
        .where(
          (entry) =>
              entry.value.conversationId == conversationId &&
              entry.value.mode == kChatRuntimeModeAgent &&
              isTaskActive(
                taskId: entry.key,
                conversationId: conversationId,
                mode: kChatRuntimeModeAgent,
              ),
        )
        .map((entry) => entry.key)
        .toSet();
    final incoming = {for (final message in messages) message.id: message};
    for (final existing in runtime.messages) {
      if (existing.streamMeta?['steerStatus'] != null && incoming.containsKey(existing.id)) continue;
      if (boundTasks.contains(existing.runId) ||
          boundTasks.contains(existing.id) ||
          boundTasks.contains(existing.streamMeta?['parentTaskId'])) {
        incoming[existing.id] = existing;
      }
    }
    final merged = incoming.values.toList()
      ..sort((a, b) => b.createAt.compareTo(a.createAt));
    _replaceRuntimeMessagesIfChanged(runtime, merged);
    final pending = runtime._unconfirmedSteeringInput;
    if (pending != null && !runtime.isSteeringInputPending &&
        merged.any((row) => row.streamMeta?['steeringRequestId'] == pending.id &&
            row.streamMeta?['steerStatus'] != null)) {
      // Cloud history proves admission even when the POST reply was lost.
      // Per-key storage writes are ordered ahead of the next submission.
      runtime._unconfirmedSteeringInput = null;
      unawaited(_persistSteeringReceipt(runtime).catchError((Object error) {
        debugPrint('Na steering receipt storage: ${error.runtimeType}');
      }));
    }
    _notifyRuntimeListeners();
  }

  void replaceConversationSnapshot({
    required int conversationId,
    required String mode,
    required List<ChatMessageModel> messages,
    ConversationModel? conversation,
    bool isAiResponding = false,
    bool isContextCompressing = false,
    bool isCheckingExecutableTask = false,
    Map<String, String>? currentAiMessages,
    Map<String, String>? currentThinkingMessages,
    String deepThinkingContent = '',
    bool isDeepThinking = false,
    String? currentDispatchTurnId,
    int currentThinkingStage = 1,
    bool isInputAreaVisible = true,
    bool isExecutingTask = false,
    String? lastAgentTurnId,
    String? activeToolCardId,
    String? activeThinkingCardId,
    String? activeContextCompactionMarkerId,
    String? pendingAgentTextTaskId,
    bool pendingThinkingRoundSplit = false,
    int toolCardSequence = 0,
    int thinkingRound = 0,
    ChatIslandDisplayLayer chatIslandDisplayLayer = ChatIslandDisplayLayer.mode,
    String? lastAgentToolType,
    ChatBrowserSessionSnapshot? browserSessionSnapshot,
    bool preserveLiveStreamingState = false,
  }) {
    if (_hiddenNaHistoryViews.contains(conversationId)) return;
    var normalizedMessages = _normalizeIdleAgentRequestCards(
      _normalizeIdleThinkingCards(
        _dedupeEquivalentAgentUserMessages(messages),
        isAiResponding: isAiResponding,
        preserveLiveStreamingState: preserveLiveStreamingState,
      ),
      isAiResponding: isAiResponding,
      preserveLiveStreamingState: preserveLiveStreamingState,
    );
    final runtime = ensureRuntime(
      conversationId: conversationId,
      mode: mode,
      conversation: conversation,
    );
    final hasBoundLiveTask = _taskBindings.entries.any((entry) {
      final binding = entry.value;
      if (binding.conversationId != conversationId || binding.mode != mode) {
        return false;
      }
      final taskId = entry.key;
      return runtime.activeRunId == taskId ||
          runtime.currentDispatchTurnId == taskId ||
          runtime.lastAgentTurnId == taskId;
    });
    // When the caller is polling a remote codex thread while reducer push
    // events are still actively streaming into this runtime, we MUST NOT
    // blow away the push-driven streaming state. Otherwise the chat list
    // collapses for a single frame between each poll tick — the symptom
    // the user calls "codex 输出时自动折叠了一下又展开"。
    //
    // In that mode we only refresh the visible message list and conversation
    // metadata; everything else (isAiResponding, currentAiMessages,
    // currentThinkingMessages, currentDispatchTurnId, …) stays exactly as
    // the reducer left it.
    if (preserveLiveStreamingState || hasBoundLiveTask) {
      // A snapshot's render flags cannot re-admit a live turn or clear its
      // official ACP identity. Keep reducer-owned items and add genuinely new
      // history/user items by identity; stale copies cannot roll back updates.
      final knownIds = runtime.messages.map((message) => message.id).toSet();
      final mergedMessages = <ChatMessageModel>[
        ..._normalizeIdleAgentRequestCards(
          runtime.messages,
          isAiResponding: true,
          preserveLiveStreamingState: true,
        ),
        ...normalizedMessages.where((message) => knownIds.add(message.id)),
      ];
      _replaceRuntimeMessagesIfChanged(runtime, mergedMessages);
      runtime.conversation = conversation ?? runtime.conversation;
      _pruneAgentReplayDeltaOffsets(runtime, mergedMessages);
      notifyListeners();
      return;
    }
    // History reads can finish after PromptResponse. Preserve a committed
    // item when the same item in an older snapshot lacks its official terminal
    // result. Completed history may still enrich it (for example with usage).
    final committedItems = <String, ChatMessageModel>{
      for (final message in _normalizeIdleAgentRequestCards(
        runtime.messages,
        isAiResponding: true,
        preserveLiveStreamingState: true,
      ))
        if (message.streamMeta?['stopReason']?.toString().trim().isNotEmpty ==
            true)
          message.id: message,
    };
    normalizedMessages = normalizedMessages.map((message) {
      if (message.streamMeta?['stopReason']?.toString().trim().isNotEmpty !=
          true) {
        return committedItems[message.id] ?? message;
      }
      return message;
    }).toList();
    final hadInFlightTask = runtime.hasInFlightTask;
    final snapshotHasLiveWork =
        isAiResponding || isCheckingExecutableTask || isExecutingTask;
    // Page projection refreshes must not discard the admitted prompt's clock.
    // Only the matching live request may retain it; a restored snapshot cannot
    // manufacture timing for another request.
    final preservedPromptTimingKey =
        hasBoundLiveTask &&
            currentDispatchTurnId != null &&
            currentDispatchTurnId == runtime.currentDispatchTurnId
        ? 'prompt:$currentDispatchTurnId'
        : null;
    // Text maps are projection buffers, not lifecycle evidence. A partial
    // stream can survive a transport failure after ACP has already ended the
    // turn; using it here would resurrect a completed run during polling or
    // history restore.
    if (!snapshotHasLiveWork) {
      final previousRunId =
          runtime.activeRunId?.trim() ??
          runtime.currentDispatchTurnId?.trim() ??
          runtime.lastAgentTurnId?.trim() ??
          '';
      final previousTurnId = runtime.activeAcpTurnId?.trim() ?? '';
      if (previousRunId.isNotEmpty) {
        _rememberCompletedTurn(runtime, previousRunId);
      }
      if (previousTurnId.isNotEmpty) {
        _rememberCompletedTurn(runtime, previousTurnId);
        runtime.rememberCompletedAcpTurn(previousTurnId);
      }
    }
    _flushRuntimeStreamingText(runtime);
    _replaceRuntimeMessagesIfChanged(runtime, normalizedMessages);
    runtime.conversation = conversation ?? runtime.conversation;
    runtime.isAiResponding = isAiResponding;
    runtime.isContextCompressing = isContextCompressing;
    runtime.isCheckingExecutableTask = isCheckingExecutableTask;
    runtime.currentAiMessages
      ..clear()
      ..addAll(currentAiMessages ?? const <String, String>{});
    runtime.currentThinkingMessages
      ..clear()
      ..addAll(currentThinkingMessages ?? const <String, String>{});
    runtime.deepThinkingContent = deepThinkingContent;
    runtime.isDeepThinking = isDeepThinking;
    runtime.currentDispatchTurnId = currentDispatchTurnId;
    final snapshotRunId = normalizedMessages
        .map((message) => message.runId)
        .whereType<String>()
        .map((value) => value.trim())
        .firstWhere((value) => value.isNotEmpty, orElse: () => '');
    runtime.activeRunId = snapshotHasLiveWork
        ? (currentDispatchTurnId?.trim().isNotEmpty == true
              ? currentDispatchTurnId
              : (snapshotRunId.isEmpty ? null : snapshotRunId))
        : null;
    // A snapshot carries only a render hint. The official ACP turn identity
    // must be admitted by `turn/started`/`session/update`, never guessed from
    // a local placeholder id.
    runtime.activeAcpTurnId = null;
    // An idle persisted snapshot is authoritative during restore. Do not
    // carry the previous session into a completed conversation merely because
    // the runtime still had a stale dispatch id before this replacement.
    runtime.activeAcpSessionId = snapshotHasLiveWork && hadInFlightTask
        ? runtime.activeAcpSessionId
        : null;
    runtime.currentThinkingStage = currentThinkingStage;
    runtime.isInputAreaVisible = isInputAreaVisible;
    runtime.isExecutingTask = isExecutingTask;
    runtime.lastAgentTurnId = lastAgentTurnId;
    runtime.activeToolCardId = activeToolCardId;
    runtime.activeThinkingCardId = activeThinkingCardId;
    runtime.activeContextCompactionMarkerId = activeContextCompactionMarkerId;
    runtime.pendingAgentTextTaskId = pendingAgentTextTaskId;
    runtime.waitingThinkingBeforeAgentTextTaskId = null;
    runtime.pendingThinkingRoundSplit = pendingThinkingRoundSplit;
    runtime.toolCardSequence = toolCardSequence;
    runtime.thinkingRound = thinkingRound;
    runtime.chatIslandDisplayLayer = chatIslandDisplayLayer;
    runtime.lastAgentToolType = lastAgentToolType;
    runtime.browserSessionSnapshot = browserSessionSnapshot;
    runtime._streamingTextBatches.clear();
    runtime.agentEntrySequences.clear();
    runtime.agentEntryStartTimes.removeWhere(
      (key, _) => key != preservedPromptTimingKey,
    );
    _pruneAgentReplayDeltaOffsets(runtime, normalizedMessages);
    runtime.agentNextEntrySequence = 0;
    notifyListeners();
  }

  /// Updates the runtime projection and persists the same snapshot through
  /// the coordinator. Page-level link preview, edit, retry, and external
  /// message paths must use this seam instead of writing the destructive
  /// history replacement directly. When a live ACP turn exists, merge by
  /// message id so a stale page snapshot cannot erase streamed items.
  Future<void> persistConversationMessageSnapshot({
    required int conversationId,
    required String mode,
    required List<ChatMessageModel> messages,
    ConversationModel? conversation,
    bool allowHistoryRemoval = false,
    List<String>? removedMessageIds,
  }) async {
    if (_hiddenNaHistoryViews.contains(conversationId)) return;
    if (allowHistoryRemoval && removedMessageIds == null) {
      throw ArgumentError('History removal requires explicit message IDs');
    }
    final removals = Set<String>.of(removedMessageIds ?? const []);
    if ((!allowHistoryRemoval && removals.isNotEmpty) ||
        messages.any((message) => removals.contains(message.id))) {
      throw ArgumentError(
        'History removal conflicts with the retained snapshot',
      );
    }
    final runtime = ensureRuntime(
      conversationId: conversationId,
      mode: mode,
      conversation: conversation,
    );
    if (allowHistoryRemoval && runtime.hasInFlightTask) {
      throw StateError('Wait for the active prompt before editing history');
    }
    final incoming = List<ChatMessageModel>.from(messages);
    final incomingById = <String, ChatMessageModel>{
      for (final message in incoming) message.id: message,
    };
    final merged = runtime.messages
        .map((message) => incomingById.remove(message.id) ?? message)
        .toList();
    if (incomingById.isNotEmpty) {
      merged.addAll(incomingById.values);
    }
    // Removal becomes visible only after its native transaction commits. The
    // persistence owner filters these identities from the outgoing snapshot.
    _replaceRuntimeMessagesIfChanged(runtime, merged);
    runtime.conversation = conversation ?? runtime.conversation;
    notifyListeners();
    await persistRuntimeConversation(
      conversationId: conversationId,
      mode: mode,
      persistMessages: true,
      allowEphemeralPersistence: true,
      allowHistoryRemoval: allowHistoryRemoval,
      removedMessageIds: removedMessageIds,
    );
  }

  /// A persisted snapshot can outlive the terminal ACP event (for example if
  /// the app was backgrounded during the final frame). Never resurrect its
  /// pre-created thinking spinner when the runtime is already idle.
  List<ChatMessageModel> _normalizeIdleThinkingCards(
    List<ChatMessageModel> messages, {
    required bool isAiResponding,
    required bool preserveLiveStreamingState,
  }) {
    if (isAiResponding || preserveLiveStreamingState) {
      return messages;
    }
    final now = DateTime.now().millisecondsSinceEpoch;
    return messages
        .map((message) {
          final existingCardData = message.cardData;
          if (message.type != 2 ||
              existingCardData?['type'] != 'deep_thinking' ||
              existingCardData?['isLoading'] != true) {
            return message;
          }
          final cardData = Map<String, dynamic>.from(existingCardData!);
          cardData['isLoading'] = false;
          cardData['stage'] = ThinkingStage.complete.value;
          cardData['endTime'] ??= now;
          cardData['isCollapsible'] = true;
          return message.copyWith(
            content: <String, dynamic>{'cardData': cardData, 'id': message.id},
          );
        })
        .toList(growable: false);
  }

  /// A server request is a live ACP JSON-RPC request. Its id is not a
  /// resumable conversation item: after the process/session ends there is no
  /// transport request left for the UI to answer. Persisting it as `pending`
  /// makes the composer offer a response that can only fail with "unknown
  /// request". Keep the history item for auditability, but make the lifecycle
  /// terminal when restoring an idle snapshot.
  List<ChatMessageModel> _normalizeIdleAgentRequestCards(
    List<ChatMessageModel> messages, {
    required bool isAiResponding,
    required bool preserveLiveStreamingState,
  }) {
    return messages
        .map((message) {
          final existingCardData = message.cardData;
          if (message.type != 2 ||
              existingCardData?['type'] != 'agent_request' ||
              existingCardData?['status']?.toString().trim().toLowerCase() !=
                  'pending' ||
              existingCardData?['requestId'] == null ||
              existingCardData?['interactionUnavailable'] == true) {
            return message;
          }
          final hasPromptOutcome =
              message.streamMeta?['stopReason']?.toString().trim().isNotEmpty ==
              true;
          if (!hasPromptOutcome &&
              (isAiResponding || preserveLiveStreamingState)) {
            return message;
          }
          final cardData = Map<String, dynamic>.from(existingCardData!);
          // A persisted PromptResponse owns this old request even while a
          // different prompt is active. Do not infer the new prompt's state.
          cardData['status'] = hasPromptOutcome ? 'cancelled' : 'expired';
          cardData['interactionUnavailable'] = true;
          cardData['interactionUnavailableReason'] = 'session_ended';
          return message.copyWith(
            content: <String, dynamic>{
              ...?message.content,
              'cardData': cardData,
              'id': message.id,
            },
          );
        })
        .toList(growable: false);
  }

  void _replaceRuntimeMessagesIfChanged(
    ChatConversationRuntimeState runtime,
    List<ChatMessageModel> messages,
  ) {
    final current = runtime.messages;
    if (current.length == messages.length) {
      var sameInstancesInOrder = true;
      for (var index = 0; index < messages.length; index += 1) {
        if (!identical(current[index], messages[index])) {
          sameInstancesInOrder = false;
          break;
        }
      }
      if (sameInstancesInOrder) {
        return;
      }
    }
    current.replaceAllMessages(messages);
  }

  void _pruneAgentReplayDeltaOffsets(
    ChatConversationRuntimeState runtime,
    List<ChatMessageModel> messages,
  ) {
    if (runtime.agentReplayDeltaOffsets.isEmpty) {
      return;
    }
    final liveEntryIds = <String>{};
    for (final message in messages) {
      liveEntryIds.add(message.id);
      final entryId = message.streamMeta?['entryId']?.toString().trim();
      if (entryId != null && entryId.isNotEmpty) {
        liveEntryIds.add(entryId);
      }
      final cardId = message.cardData?['cardId']?.toString().trim();
      if (cardId != null && cardId.isNotEmpty) {
        liveEntryIds.add(cardId);
      }
    }
    runtime.agentReplayDeltaOffsets.removeWhere(
      (entryId, _) => !liveEntryIds.contains(entryId),
    );
  }
}
