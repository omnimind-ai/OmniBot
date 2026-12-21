import 'dart:async';
import 'dart:convert';

import 'package:http/http.dart' as http;

class WebChatFailure implements Exception {
  const WebChatFailure(this.status, this.message);
  final int status;
  final String message;
  @override
  String toString() => message;
}

/// Same-origin requests use the session cookie set by the host. Sending a
/// prompt is never retried, even if its HTTP response is lost.
class WebChatApi {
  WebChatApi({http.Client? client, Uri? origin})
    : _client = client ?? http.Client(),
      _origin = origin ?? Uri.base;

  final http.Client _client;
  final Uri _origin;
  void Function()? onUnauthorized;

  String url(String path, {Map<String, dynamic>? query}) {
    final uri = _origin.resolve('/webchat/api$path');
    if (query == null || query.isEmpty) return uri.toString();
    return uri
        .replace(
          queryParameters: {
            for (final item in query.entries)
              if (item.value != null) item.key: item.value.toString(),
          },
        )
        .toString();
  }

  Future<dynamic> request(
    String path, {
    String method = 'GET',
    Map<String, dynamic>? body,
    Map<String, dynamic>? query,
  }) async {
    final request = http.Request(method, Uri.parse(url(path, query: query)));
    request.headers['Accept'] = 'application/json';
    if (body != null) {
      request.headers['Content-Type'] = 'application/json; charset=utf-8';
      request.bodyBytes = utf8.encode(jsonEncode(body));
    }
    final response = await http.Response.fromStream(
      await _client.send(request),
    );
    if (response.statusCode == 401) onUnauthorized?.call();
    final text = utf8.decode(response.bodyBytes);
    if (response.statusCode >= 400) {
      String? reason;
      try {
        final payload = jsonDecode(text);
        if (payload is Map) reason = payload['error']?.toString();
      } on FormatException {
        // A gateway error can be plain text or HTML.
      }
      throw WebChatFailure(
        response.statusCode,
        reason ?? '请求失败 (${response.statusCode})',
      );
    }
    return text.isEmpty ? null : jsonDecode(text);
  }

  void close() => _client.close();
}
