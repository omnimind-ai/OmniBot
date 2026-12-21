import 'package:flutter/material.dart';
import 'package:flutter/services.dart';
import 'package:lucide_icons_flutter/lucide_icons.dart';
import 'package:ui/features/home/pages/settings/local_web_ui_status.dart';
import 'package:ui/l10n/l10n.dart';
import 'package:ui/services/mcp_server_service.dart';
import 'package:ui/theme/theme_context.dart';
import 'package:ui/utils/ui.dart';
import 'package:ui/widgets/settings_detail_sheet.dart';
import 'package:ui/widgets/settings_ui.dart';

class LocalServiceSheet extends StatefulWidget {
  const LocalServiceSheet({
    super.key,
    required this.initialInfo,
    required this.onEnableLan,
    required this.onUpdateToken,
    this.initialProgress,
  });

  final McpServerInfo initialInfo;
  final WebChatProgress? initialProgress;
  final VoidCallback onEnableLan;

  /// A null value requests a fresh app-generated token.
  final Future<McpServerInfo> Function(String? token) onUpdateToken;

  @override
  State<LocalServiceSheet> createState() => _LocalServiceSheetState();
}

class _LocalServiceSheetState extends State<LocalServiceSheet> {
  late McpServerInfo _info = widget.initialInfo;
  bool _editing = false;
  bool _saving = false;
  bool _obscure = true;
  String _draft = '';
  String? _error;

  void _endEditing() {
    _editing = false;
    _obscure = true;
    _draft = '';
    _error = null;
  }

  Future<void> _updateToken(String? token) async {
    if (_saving) return;
    final l10n = context.l10n;
    if (token != null && !RegExp(r'^[A-Za-z0-9._~+/-]+=*$').hasMatch(token)) {
      setState(() => _error = l10n.settingsTokenInvalid);
      return;
    }
    setState(() => _saving = true);
    try {
      final updated = await widget.onUpdateToken(token);
      if (!mounted) return;
      setState(() {
        _info = updated;
        _endEditing();
      });
      showToast(
        token == null ? l10n.settingsTokenRefreshed : l10n.settingsTokenSaved,
      );
    } catch (_) {
      if (!mounted) return;
      if (_editing) {
        setState(() => _error = l10n.settingsSaveFailed);
      } else {
        showToast(l10n.settingsTokenRefreshFailed, type: ToastType.error);
      }
    } finally {
      if (mounted) setState(() => _saving = false);
    }
  }

  @override
  Widget build(BuildContext context) {
    final l10n = context.l10n;
    final isEnglish = Localizations.localeOf(context).languageCode != 'zh';
    final info = _info;
    final sheetPalette = context.omniPalette;
    final labelStyle = TextStyle(
      fontSize: 12,
      fontWeight: FontWeight.w500,
      color: sheetPalette.textTertiary,
    );
    final valueStyle = TextStyle(
      fontSize: 13,
      color: sheetPalette.textPrimary,
      height: 1.4,
    );
    final actionStyle = settingsDetailSheetActionStyle(context);

    Widget buildInfoBox(String label, String value) {
      return Container(
        width: double.infinity,
        padding: const EdgeInsets.symmetric(horizontal: 12, vertical: 10),
        decoration: BoxDecoration(
          color: sheetPalette.surfaceSecondary,
          borderRadius: BorderRadius.circular(12),
        ),
        child: Column(
          crossAxisAlignment: CrossAxisAlignment.start,
          children: [
            Text(label, style: labelStyle),
            const SizedBox(height: 4),
            SelectableText(value, style: valueStyle),
          ],
        ),
      );
    }

    return SettingsDetailSheet(
      key: const ValueKey('local-service-sheet'),
      title: l10n.settingsMcpLocalService,
      avoidKeyboard: true,
      body: Column(
        mainAxisSize: MainAxisSize.min,
        crossAxisAlignment: CrossAxisAlignment.start,
        children: [
          LocalWebUiStatus(initialProgress: widget.initialProgress),
          const SizedBox(height: 14),
          if (info.isLoopbackOnly) ...[
            Text(
              isEnglish
                  ? 'This address works only on this device. To use the WebUI or MCP from a computer, connect to a local network and enable local network access.'
                  : '此地址仅能在当前设备访问。电脑访问 WebUI 或 MCP 前，请连接局域网并开启局域网访问。',
              style: valueStyle,
            ),
            const SizedBox(height: 12),
          ],
          buildInfoBox(l10n.settingsMcpAddress, info.endpoint),
          const SizedBox(height: 8),
          if (_editing)
            TextField(
              key: const ValueKey('local-service-token-input'),
              autofocus: true,
              enabled: !_saving,
              obscureText: _obscure,
              autocorrect: false,
              enableSuggestions: false,
              enableIMEPersonalizedLearning: false,
              keyboardType: TextInputType.visiblePassword,
              textDirection: TextDirection.ltr,
              textInputAction: TextInputAction.done,
              style: context.omniInputTextStyle,
              decoration: omniSettingsInputDecoration(
                context,
                labelText: l10n.settingsMcpToken,
                hintText: l10n.settingsTokenHint,
                errorText: _error,
                suffixIcon: IconButton(
                  tooltip: _obscure
                      ? l10n.settingsShowToken
                      : l10n.settingsHideToken,
                  onPressed: () => setState(() => _obscure = !_obscure),
                  icon: Icon(
                    _obscure ? LucideIcons.eye : LucideIcons.eyeOff,
                    size: 18,
                  ),
                ),
              ),
              onChanged: (value) {
                _draft = value;
                if (_error != null) setState(() => _error = null);
              },
              onSubmitted: (value) => _updateToken(value.trim()),
            )
          else
            buildInfoBox(
              l10n.settingsMcpToken,
              info.token.isEmpty ? l10n.settingsNotGenerated : info.token,
            ),
        ],
      ),
      actionsKey: const ValueKey('local-service-actions'),
      actions: [
        if (_saving)
          const Padding(
            padding: EdgeInsets.all(14),
            child: SizedBox.square(
              dimension: 20,
              child: CircularProgressIndicator(strokeWidth: 2),
            ),
          )
        else if (_editing) ...[
          TextButton(
            style: actionStyle,
            onPressed: () => setState(_endEditing),
            child: Text(l10n.dialogCancel),
          ),
          TextButton(
            style: actionStyle,
            onPressed: () => _updateToken(_draft.trim()),
            child: Text(l10n.dialogSave),
          ),
        ] else ...[
          if (info.isLoopbackOnly)
            TextButton(
              key: const ValueKey('local-service-enable-lan'),
              style: actionStyle,
              onPressed: () {
                Navigator.of(context).pop();
                widget.onEnableLan();
              },
              child: Text(
                isEnglish ? 'Enable local network access' : '开启局域网访问',
              ),
            ),
          TextButton(
            style: actionStyle,
            onPressed: () {
              Clipboard.setData(ClipboardData(text: info.endpoint));
              Navigator.of(context).pop();
              showToast(l10n.settingsCopiedAddress);
            },
            child: Text(l10n.settingsCopyAddress),
          ),
          TextButton(
            style: actionStyle,
            onPressed: () {
              Clipboard.setData(ClipboardData(text: info.token));
              Navigator.of(context).pop();
              showToast(l10n.settingsCopiedToken);
            },
            child: Text(l10n.settingsCopyToken),
          ),
          TextButton(
            style: actionStyle,
            onPressed: () => setState(() => _editing = true),
            child: Text(l10n.settingsSetToken),
          ),
          TextButton(
            style: actionStyle,
            onPressed: () => _updateToken(null),
            child: Text(l10n.settingsRefreshToken),
          ),
        ],
      ],
      footer: Text(
        _editing
            ? l10n.settingsTokenNotice
            : info.isLoopbackOnly
            ? (isEnglish
                  ? 'The local service remains available to agents on this device.'
                  : '本机 Agent 仍可使用本地服务。')
            : l10n.settingsMcpSecurityNotice,
        style: TextStyle(fontSize: 12, color: sheetPalette.textSecondary),
      ),
    );
  }
}
