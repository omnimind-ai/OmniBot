part of 'chat_conversation_runtime_coordinator.dart';

/// The floating pet reflects the shared projection across conversations.
/// No event subscription, prompt ownership or message text crosses the overlay channel.
extension ChatRuntimePetSupport on ChatConversationRuntimeCoordinator {
  void setPetOverlayVisible(bool visible) {
    if (visible == (_lastPetAction != null)) return;
    if (!visible) {
      removeListener(_petListener);
      _lastPetAction = null;
      return;
    }
    // Preserve the native greeting when nothing is running.
    _lastPetAction = 'idle';
    addListener(_petListener);
    _syncPetAction();
  }

  void _syncPetAction({String? stopReason, String? error}) {
    if (_lastPetAction == null) return;
    final action = _livePetAction();
    if (action == 'idle' && _lastPetAction != 'idle') {
      final reaction = isFailedAcpPrompt(stopReason, error)
          ? 'failed'
          : isSuccessfulAcpPrompt(stopReason, error)
          ? 'jumping'
          : null;
      if (reaction != null) {
        _lastPetAction = 'idle';
        unawaited(OverlayService.playPetAction(reaction, loop: false));
        return;
      }
    }
    if (action == _lastPetAction) return;
    _lastPetAction = action;
    unawaited(OverlayService.playPetAction(action));
  }

  String _livePetAction() {
    var action = 'idle';
    for (final runtime in _runtimes.values) {
      if (!runtime.hasInFlightTask) continue;
      final runId = runtime.activeRunId;
      if (runId != null &&
          runtime.messages.any((message) {
            if (message.type != 2) return false;
            final card = message.cardData;
            return card?['status'] == 'pending' &&
                card?['requestId'] != null &&
                isAgentRequestMessage(message) &&
                message.runId == runId;
          })) {
        return 'waiting';
      }
      if (runtime.activeToolCardId != null || runtime.isExecutingTask) {
        action = 'running';
      } else if (action == 'idle') {
        action = 'review';
      }
    }
    return action;
  }
}
