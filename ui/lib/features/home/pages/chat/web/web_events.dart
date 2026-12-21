import 'dart:async';
import 'dart:convert';
import 'dart:js_interop';

import 'package:web/web.dart' as web;

/// EventSource owns reconnects. Every connection receives an owner-change
/// notice from the server before subsequent conversation updates.
Stream<(String, Map<String, dynamic>)> openWebEvents(String url) {
  late web.EventSource source;
  late StreamController<(String, Map<String, dynamic>)> events;
  events = StreamController(
    onListen: () {
      source = web.EventSource(url);
      source.onopen = ((web.Event _) {
        if (!events.isClosed) events.add(('open', <String, dynamic>{}));
      }).toJS;
      source.onerror = ((web.Event _) {
        if (events.isClosed) return;
        events.add(('offline', <String, dynamic>{}));
        if (source.readyState == web.EventSource.CLOSED) {
          unawaited(events.close());
        }
      }).toJS;
      for (final name in const [
        'conversation_created',
        'conversation_updated',
        'conversation_deleted',
        'messages_replaced',
        'chat_task_event',
        'browser_snapshot_updated',
        'workspace_changed',
      ]) {
        source.addEventListener(
          name,
          ((web.MessageEvent event) {
            try {
              final json = jsonDecode((event.data as JSString).toDart);
              if (json is Map<String, dynamic> && !events.isClosed) {
                events.add((name, json));
              }
            } on FormatException {
              // A malformed notification must not tear down the connection.
            }
          }).toJS,
        );
      }
    },
    onCancel: () => source.close(),
  );
  return events.stream;
}

String? takeLoginToken() {
  final uri = Uri.base;
  final query = Map.of(uri.queryParameters);
  final token = query.remove('token');
  if (token != null) {
    web.window.history.replaceState(
      null,
      '',
      uri.replace(queryParameters: query).toString(),
    );
  }
  // Migrate the previous client's saved credential to an HTTP-only session.
  try {
    final saved = web.window.localStorage.getItem('omnibot_webchat_token');
    web.window.localStorage.removeItem('omnibot_webchat_token');
    return token ?? saved;
  } catch (_) {
    return token;
  }
}
