import 'package:flutter/foundation.dart';
import 'package:flutter/services.dart';

enum WebChatPhase { idle, preparing, downloading, verifying, ready, failed }

@immutable
class WebChatProgress {
  const WebChatProgress({
    required this.phase,
    required this.downloadedBytes,
    required this.totalBytes,
    required this.available,
  });

  final WebChatPhase phase;
  final int downloadedBytes;
  final int totalBytes;
  final bool available;

  double get fraction =>
      totalBytes > 0 ? (downloadedBytes / totalBytes).clamp(0.0, 1.0) : 0;

  factory WebChatProgress.fromMap(Map<dynamic, dynamic> raw) => WebChatProgress(
    phase: WebChatPhase.values.firstWhere(
      (phase) => phase.name == raw['phase'],
      orElse: () => WebChatPhase.idle,
    ),
    downloadedBytes: raw['downloadedBytes'] as int? ?? 0,
    totalBytes: raw['totalBytes'] as int? ?? 0,
    available: raw['available'] == true,
  );
}

class McpServerInfo {
  final bool enabled;
  final bool running;
  final String? host;
  final int port;
  final String token;

  const McpServerInfo({
    required this.enabled,
    required this.running,
    required this.host,
    required this.port,
    required this.token,
  });

  String get endpoint => host == null ? '' : 'http://$host:$port';

  bool get isLoopbackOnly =>
      running && (host == '127.0.0.1' || host == 'localhost' || host == '::1');

  static McpServerInfo? fromMap(Map<dynamic, dynamic>? raw) {
    if (raw == null) return null;
    return McpServerInfo(
      enabled: raw['enabled'] == true,
      running: raw['running'] == true,
      host: raw['host'] as String?,
      port: (raw['port'] as int?) ?? 0,
      token: (raw['token'] as String?) ?? '',
    );
  }
}

class McpServerService {
  static const MethodChannel _channel = MethodChannel(
    'cn.com.omnimind.bot/McpServer',
  );

  static Future<WebChatProgress?> webChatProgress({bool retry = false}) async {
    try {
      final raw = await _channel.invokeMethod<Map<dynamic, dynamic>>(
        retry ? 'retryWebChat' : 'webChatProgress',
      );
      return raw == null ? null : WebChatProgress.fromMap(raw);
    } on MissingPluginException {
      return null;
    } on PlatformException catch (e) {
      debugPrint('WebUI status unavailable: ${e.code}');
      return null;
    }
  }

  static Future<McpServerInfo?> getState() async {
    try {
      final raw = await _channel.invokeMethod<Map<dynamic, dynamic>>('state');
      return McpServerInfo.fromMap(raw);
    } on PlatformException catch (e) {
      debugPrint('getState failed: ${e.message}');
      return null;
    }
  }

  static Future<McpServerInfo?> setEnabled(bool enable, {int? port}) async {
    try {
      final raw = await _channel.invokeMethod<Map<dynamic, dynamic>>(
        'setEnabled',
        {'enable': enable, if (port != null) 'port': port},
      );
      return McpServerInfo.fromMap(raw);
    } on PlatformException catch (e) {
      debugPrint('setEnabled failed: ${e.message}');
      rethrow;
    }
  }

  static Future<McpServerInfo> setToken(String token) =>
      _updateToken('setToken', {'token': token});

  static Future<McpServerInfo> refreshToken() => _updateToken('refreshToken');

  static Future<McpServerInfo> _updateToken(
    String method, [
    Map<String, String>? arguments,
  ]) async {
    final raw = await _channel.invokeMethod<Map<dynamic, dynamic>>(
      method,
      arguments,
    );
    final info = McpServerInfo.fromMap(raw);
    if (info == null || info.token.isEmpty) {
      throw PlatformException(code: 'MCP_TOKEN_UPDATE_FAILED');
    }
    return info;
  }
}
