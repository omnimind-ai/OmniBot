import 'dart:async';

import 'package:flutter/material.dart';

import 'dart:ui' show loadFontFromList;

import 'package:flutter_riverpod/flutter_riverpod.dart';
import 'package:http/http.dart' as http;
import 'package:ui/features/home/pages/chat/web/web_chat_api.dart';
import 'package:ui/features/home/pages/chat/web/web_chat_page.dart';
import 'package:ui/features/home/pages/chat/web/web_events_stub.dart'
    if (dart.library.js_interop) 'package:ui/features/home/pages/chat/web/web_events.dart';
import 'package:ui/l10n/generated/app_localizations.dart';
import 'package:ui/l10n/legacy_text_localizer.dart';
import 'package:ui/services/storage_service.dart';
import 'package:ui/theme/app_theme.dart';
import 'package:ui/widgets/flclash/liquid_glass.dart';

Future<void> main() async {
  WidgetsFlutterBinding.ensureInitialized();
  final token = takeLoginToken();
  await Future.wait([StorageService.init(), _loadLocalFont()]);
  runApp(
    ProviderScope(
      child: WebChatApp(api: WebChatApi(), token: token),
    ),
  );
}

Future<void> _loadLocalFont() async {
  // This font belongs to the web archive, not to the Android asset manifest.
  try {
    final bytes = await http.readBytes(
      Uri.base.resolve('/webchat/fonts/OmnibotWebCjk.woff2'),
    );
    await loadFontFromList(bytes, fontFamily: 'OmnibotWebCjk');
  } catch (error) {
    debugPrint('WebChat font could not load: $error');
  }
}

class WebChatApp extends StatefulWidget {
  const WebChatApp({super.key, required this.api, this.token});
  final WebChatApi api;
  final String? token;

  @override
  State<WebChatApp> createState() => _WebChatAppState();
}

class _WebChatAppState extends State<WebChatApp> {
  final _token = TextEditingController();
  Map<String, dynamic>? _bootstrap;
  bool _loading = true;
  String? _error;

  @override
  void initState() {
    super.initState();
    widget.api.onUnauthorized = () {
      if (mounted && _bootstrap != null) {
        setState(() {
          _bootstrap = null;
          _error = '连接已过期，请重新输入访问令牌';
        });
      }
    };
    unawaited(_connect(widget.token));
  }

  Future<void> _connect([String? token]) async {
    setState(() {
      _loading = true;
      _error = null;
    });
    try {
      if (token?.trim().isNotEmpty == true) {
        await widget.api.request(
          '/session/bootstrap',
          method: 'POST',
          body: {'token': token!.trim()},
        );
      }
      final bootstrap =
          await widget.api.request('/bootstrap') as Map<String, dynamic>;
      if (mounted) {
        _token.clear();
        setState(() => _bootstrap = bootstrap);
      }
    } catch (error) {
      if (mounted) {
        _error = switch (error) {
          WebChatFailure(status: 401) => null,
          WebChatFailure(status: 403) => '令牌无效或当前网络不允许访问',
          _ => '无法连接手机，请检查本机服务后重试',
        };
      }
    } finally {
      if (mounted) setState(() => _loading = false);
    }
  }

  @override
  void dispose() {
    widget.api.onUnauthorized = null;
    widget.api.close();
    _token.dispose();
    super.dispose();
  }

  ThemeData _withFont(ThemeData theme) => theme.copyWith(
    textTheme: theme.textTheme.apply(
      fontFamilyFallback: const ['OmnibotWebCjk'],
    ),
    primaryTextTheme: theme.primaryTextTheme.apply(
      fontFamilyFallback: const ['OmnibotWebCjk'],
    ),
  );

  @override
  Widget build(BuildContext context) => MaterialApp(
    title: 'OmniBot',
    debugShowCheckedModeBanner: false,
    theme: _withFont(AppTheme.lightTheme),
    darkTheme: _withFont(AppTheme.darkTheme),
    localizationsDelegates: AppLocalizations.localizationsDelegates,
    supportedLocales: AppLocalizations.supportedLocales,
    builder: (context, child) {
      LegacyTextLocalizer.setResolvedLocale(Localizations.localeOf(context));
      return LiquidGlassScope(
        enabled: true,
        quality: LiquidGlassQuality.standard,
        child: LiquidGlassHost(enabled: true, child: child!),
      );
    },
    home: _bootstrap != null
        ? WebChatPage(api: widget.api, bootstrap: _bootstrap!)
        : Scaffold(
            body: Center(
              child: SingleChildScrollView(
                padding: const EdgeInsets.all(24),
                child: ConstrainedBox(
                  constraints: const BoxConstraints(maxWidth: 360),
                  child: Column(
                    mainAxisSize: MainAxisSize.min,
                    children: [
                      Image.asset(
                        'assets/common/omnibot_launcher.png',
                        width: 64,
                        height: 64,
                      ),
                      const SizedBox(height: 18),
                      const Text(
                        'OmniBot',
                        style: TextStyle(
                          fontSize: 24,
                          fontWeight: FontWeight.w600,
                        ),
                      ),
                      const SizedBox(height: 24),
                      if (_loading)
                        const CircularProgressIndicator.adaptive()
                      else ...[
                        TextField(
                          controller: _token,
                          obscureText: true,
                          autocorrect: false,
                          enableSuggestions: false,
                          decoration: InputDecoration(
                            labelText: '访问令牌',
                            helperText: '在手机「设置 → 本机服务」中查看',
                            errorText: _error,
                          ),
                          onSubmitted: (value) => _connect(value),
                        ),
                        const SizedBox(height: 20),
                        SizedBox(
                          width: double.infinity,
                          child: FilledButton(
                            onPressed: () => _connect(_token.text),
                            child: const Text('连接手机'),
                          ),
                        ),
                      ],
                    ],
                  ),
                ),
              ),
            ),
          ),
  );
}
