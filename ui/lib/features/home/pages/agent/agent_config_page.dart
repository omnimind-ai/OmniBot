import 'package:ui/widgets/omni_adaptive_layout.dart';
import 'package:ui/widgets/conversation_model_selector.dart';
import 'package:ui/core/router/go_router_manager.dart';

import 'dart:async';
import 'dart:convert';

import 'package:ui/widgets/glass_popup.dart';
import 'package:ui/widgets/flclash/popup.dart';
import 'package:flutter/material.dart';
import 'package:lucide_icons_flutter/lucide_icons.dart';
import 'package:url_launcher/url_launcher.dart';
import 'package:ui/services/agent_runtime_service.dart';
import 'package:ui/services/model_provider_config_service.dart';
import 'package:ui/services/scene_model_config_service.dart';
import 'package:ui/theme/theme_context.dart';
import 'package:ui/utils/ui.dart';
import 'package:ui/widgets/common_app_bar.dart';
import 'package:ui/widgets/omni_circle_button.dart';
import 'package:ui/widgets/omni_menu.dart';
import 'package:ui/widgets/settings_detail_sheet.dart';
import 'package:ui/widgets/settings_section_title.dart';
import 'package:ui/widgets/settings_ui.dart';

class AgentConfigPage extends StatefulWidget {
  const AgentConfigPage({super.key, required this.agentId});

  final String agentId;

  @override
  State<AgentConfigPage> createState() => _AgentConfigPageState();
}

class _AgentConfigPageState extends State<AgentConfigPage> {
  late final TextEditingController _baseUrlController;
  late final TextEditingController _modelController;
  late final TextEditingController _apiKeyController;
  late final TextEditingController _contentController;
  late final TextEditingController _commandController;
  late final TextEditingController _argumentsController;
  late final TextEditingController _environmentController;
  late final TextEditingController _gcpProjectController;
  late final TextEditingController _gcpLocationController;
  late final TextEditingController _oauthCodeController;
  final _sharedModelContentKey = GlobalKey();

  AcpAgentProfile? _agent;
  String? _distributionId;
  String _kind = '';
  String _configPath = '';
  String _authPath = '';
  String _antigravityAuthMethod = 'oauth-personal';
  bool _antigravitySignedIn = false;
  bool _antigravityAuthBusy = false;
  String? _antigravityLoginId;
  String? _antigravityAuthUrl;
  int _configRevision = 0;
  bool _loading = true;
  bool _saving = false;
  bool _obscureApiKey = true;
  bool _enabled = true;
  bool _changed = false;
  bool _naDevelopment = false;
  bool _naDevelopmentAvailable = false;
  bool _naSignedIn = false;
  bool _sharedModelLoading = true;
  bool _sharedModelSaving = false;
  List<ModelProviderProfileSummary> _providerProfiles = const [];
  Map<String, List<ProviderModelOption>> _providerModels = {};
  SceneModelBindingEntry? _sharedModelBinding;
  String? _error;

  bool get _english =>
      Localizations.localeOf(context).languageCode.toLowerCase() == 'en';

  String _text(String zh, String en) => _english ? en : zh;

  @override
  void initState() {
    super.initState();
    _baseUrlController = TextEditingController();
    _modelController = TextEditingController();
    _apiKeyController = TextEditingController();
    _contentController = TextEditingController();
    _commandController = TextEditingController();
    _argumentsController = TextEditingController();
    _environmentController = TextEditingController();
    _gcpProjectController = TextEditingController();
    _gcpLocationController = TextEditingController();
    _oauthCodeController = TextEditingController();
    unawaited(_load());
  }

  @override
  void dispose() {
    _baseUrlController.dispose();
    _modelController.dispose();
    _apiKeyController.dispose();
    _contentController.dispose();
    _commandController.dispose();
    _argumentsController.dispose();
    _environmentController.dispose();
    _gcpProjectController.dispose();
    _gcpLocationController.dispose();
    _oauthCodeController.dispose();
    super.dispose();
  }

  Future<void> _load() async {
    setState(() {
      _loading = true;
      _error = null;
    });
    try {
      final catalog = await AgentRuntimeService.listAgents();
      final agent = catalog.agents
          .where((candidate) => candidate.id == widget.agentId)
          .firstOrNull;
      if (agent == null) {
        throw StateError('Unknown ACP Agent: ${widget.agentId}');
      }
      Map<String, dynamic> payload = const {};
      if (agent.builtIn && agent.configurationAvailable) {
        payload = await AgentRuntimeService.readAgentConfig(agent.id);
      }
      if (!mounted) return;
      _syncAgent(agent);
      _syncPayload(payload);
      setState(() {
        _agent = agent;
        _distributionId = catalog.distributionId;
        _kind = !agent.configurationAvailable
            ? ''
            : agent.builtIn
            ? (payload['kind']?.toString() ?? '')
            : 'profile';
        _loading = false;
        _error = null;
      });
      if (agent.builtIn &&
          agent.configurationAvailable &&
          _kind != 'na-cloud' &&
          _kind != 'antigravity') {
        unawaited(_loadSharedModelSelection());
      }
    } catch (error) {
      if (!mounted) return;
      setState(() {
        _loading = false;
        _error = error.toString();
      });
    }
  }

  void _syncAgent(AcpAgentProfile agent) {
    _setText(_commandController, agent.command);
    _setText(_argumentsController, agent.arguments.join('\n'));
    _setText(
      _environmentController,
      agent.environment.entries
          .map((entry) => '${entry.key}=${entry.value}')
          .join('\n'),
    );
    _enabled = agent.enabled;
  }

  void _syncPayload(Map<String, dynamic> payload) {
    _naDevelopmentAvailable = payload['developmentAvailable'] == true;
    _naDevelopment =
        _naDevelopmentAvailable && payload['connectionMode'] == 'development';
    _naSignedIn = payload['signedIn'] == true;
    _configRevision = switch (payload['revision']) {
      int value => value,
      num value => value.toInt(),
      String value => int.tryParse(value) ?? 0,
      _ => 0,
    };
    _setText(_baseUrlController, payload['baseUrl']?.toString() ?? '');
    _setText(_modelController, payload['model']?.toString() ?? '');
    _setText(_apiKeyController, payload['apiKey']?.toString() ?? '');
    _setText(_contentController, payload['content']?.toString() ?? '');
    _setText(_gcpProjectController, payload['gcpProject']?.toString() ?? '');
    _setText(_gcpLocationController, payload['gcpLocation']?.toString() ?? '');
    final method = payload['authMethod']?.toString().trim() ?? '';
    if (method.isNotEmpty) {
      _antigravityAuthMethod = method;
    }
    _antigravitySignedIn = payload['signedIn'] == true;
    _configPath =
        payload['configPath']?.toString() ?? payload['path']?.toString() ?? '';
    _authPath = payload['authPath']?.toString() ?? '';
  }

  Future<void> _loadSharedModelSelection() async {
    try {
      final profilesPayload = await ModelProviderConfigService.listProfiles();
      final bindings = await SceneModelConfigService.getSceneModelBindings();
      final models = <String, List<ProviderModelOption>>{};
      for (final profile in profilesPayload.profiles) {
        // This page reads the persisted Provider document. It must not turn
        // merely opening Agent settings into a serialized /models sweep.
        models[profile.id] = profile.configured
            ? await ModelProviderConfigService.getStoredModelOptionsForProfile(
                profile.id,
                profile: profile,
                enrichMetadata: false,
              )
            : const <ProviderModelOption>[];
      }
      final persistedBinding = bindings
          .where((item) => item.sceneId == 'scene.dispatch.model')
          .firstOrNull;
      final binding = persistedBinding;
      if (!mounted) return;
      setState(() {
        _providerProfiles = profilesPayload.profiles;
        _providerModels = models;
        _sharedModelBinding = binding;
        _sharedModelLoading = false;
      });
    } catch (error) {
      if (!mounted) return;
      setState(() {
        _sharedModelLoading = false;
      });
      debugPrint('Load shared Agent Provider selection failed: $error');
    }
  }

  Future<void> _selectSharedModel(BuildContext anchorContext) async {
    if (_sharedModelSaving || _sharedModelLoading) return;
    final anchor = glassPopupAnchorFromContext(anchorContext);
    if (anchor == null) return;
    final selection = await showGlassPopup<ConversationModelSelection>(
      context: context,
      sourceContext: anchorContext,
      anchor: anchor,
      child: Builder(
        builder: (popupContext) => LayoutBuilder(
          builder: (context, constraints) => ConversationModelSelectorContent(
            width: 320,
            maxHeight: constraints.maxHeight.clamp(220.0, 460.0),
            loadLiveProviders: true,
            currentSelection: _sharedModelBinding == null
                ? null
                : ConversationModelSelection(
                    providerProfileId: _sharedModelBinding!.providerProfileId,
                    modelId: _sharedModelBinding!.modelId,
                  ),
            onSelect: (value) => Navigator.of(popupContext).pop(value),
          ),
        ),
      ),
    );
    if (!mounted || selection == null) return;
    await _saveSharedModel(
      _SharedModelSelection(
        providerProfileId: selection.providerProfileId,
        modelId: selection.modelId,
      ),
    );
  }

  Future<void> _saveSharedModel(_SharedModelSelection selection) async {
    setState(() {
      _sharedModelSaving = true;
      _error = null;
    });
    try {
      final bindings = await SceneModelConfigService.saveSceneModelBinding(
        sceneId: 'scene.dispatch.model',
        providerProfileId: selection.providerProfileId,
        modelId: selection.modelId,
      );
      if (!mounted) return;
      setState(() {
        _sharedModelBinding = bindings
            .where((item) => item.sceneId == 'scene.dispatch.model')
            .firstOrNull;
        _sharedModelSaving = false;
        _changed = true;
      });
      showToast(
        _text('Agent Provider / 模型已更新。', 'Agent Provider / model updated.'),
        type: ToastType.success,
      );
    } catch (error) {
      if (!mounted) return;
      setState(() {
        _sharedModelSaving = false;
        _error = error.toString();
      });
      showToast(error.toString(), type: ToastType.error);
    }
  }

  void _setText(TextEditingController controller, String value) {
    controller.value = TextEditingValue(
      text: value,
      selection: TextSelection.collapsed(offset: value.length),
    );
  }

  Future<void> _save() async {
    if (_saving || _agent == null || !_agent!.configurationAvailable) return;
    setState(() {
      _saving = true;
      _error = null;
    });
    try {
      switch (_kind) {
        case 'na-cloud':
          final payload = await AgentRuntimeService.writeAgentConfig(
            _agent!.id,
            connectionMode: _naDevelopment ? 'development' : 'managed',
            baseUrl: _naDevelopment ? _baseUrlController.text.trim() : null,
            apiKey: _naDevelopment ? _apiKeyController.text.trim() : null,
          );
          if (!mounted) return;
          _syncPayload(payload);
          if (!_naDevelopment) {
            final status = await AgentRuntimeService.testAgent(_agent!.id);
            if (status['connected'] != true) {
              throw StateError(
                status['error']?.toString() ??
                    _text('暂时无法连接云端。', 'Cloud is unavailable.'),
              );
            }
          }
          break;
        case 'codex':
          final payload = await AgentRuntimeService.writeAgentConfig(
            _agent!.id,
            expectedRevision: _configRevision > 0 ? _configRevision : null,
          );
          if (!mounted) return;
          _syncPayload(payload);
          break;
        case 'antigravity':
          final payload = await AgentRuntimeService.writeAgentConfig(
            _agent!.id,
            authMethod: _antigravityAuthMethod,
            apiKey: _apiKeyController.text.trim(),
            gcpProject: _gcpProjectController.text.trim(),
            gcpLocation: _gcpLocationController.text.trim(),
            expectedRevision: _configRevision > 0 ? _configRevision : null,
          );
          if (!mounted) return;
          _syncPayload(payload);
          break;
        case 'json':
          final content = _contentController.text;
          final decoded = jsonDecode(content);
          if (decoded is! Map) {
            throw const FormatException(
              'settings.json must contain a JSON object.',
            );
          }
          final payload = await AgentRuntimeService.writeAgentConfig(
            _agent!.id,
            content: content,
            expectedRevision: _configRevision > 0 ? _configRevision : null,
          );
          if (!mounted) return;
          _syncPayload(payload);
          break;
        case 'jsonc':
          final payload = await AgentRuntimeService.writeAgentConfig(
            _agent!.id,
            content: _contentController.text,
            expectedRevision: _configRevision > 0 ? _configRevision : null,
          );
          if (!mounted) return;
          _syncPayload(payload);
          break;
        case 'profile':
          final command = _commandController.text.trim();
          if (command.isEmpty) {
            throw ArgumentError(
              _text('启动命令不能为空。', 'Launch command is required.'),
            );
          }
          final catalog = await AgentRuntimeService.saveAgent(
            AcpAgentProfile(
              id: _agent!.id,
              name: _agent!.name,
              description: _agent!.description,
              command: command,
              arguments: _nonEmptyLines(_argumentsController.text),
              environment: _parseEnvironment(_environmentController.text),
              enabled: _enabled,
              builtIn: false,
              source: _agent!.source,
            ),
          );
          if (!mounted) return;
          final saved = catalog.agents
              .where((candidate) => candidate.id == _agent!.id)
              .firstOrNull;
          if (saved != null) {
            _agent = saved;
            _syncAgent(saved);
          }
          break;
        default:
          throw UnsupportedError(
            _text(
              '该 Agent 没有可编辑的本地配置。',
              'This Agent has no editable local configuration.',
            ),
          );
      }
      if (!mounted) return;
      setState(() => _changed = true);
      showToast(
        _kind == 'na-cloud' && !_naDevelopment
            ? _text('已连接你的云端空间。', 'Connected to your cloud workspace.')
            : _text('配置已保存。', 'Configuration saved.'),
        type: ToastType.success,
      );
    } catch (error) {
      if (!mounted) return;
      final message = error is StateError
          ? error.message.toString()
          : error.toString();
      setState(() => _error = message);
      showToast(message, type: ToastType.error);
    } finally {
      if (mounted) setState(() => _saving = false);
    }
  }

  Future<void> _deleteCustomAgent() async {
    final agent = _agent;
    if (agent == null || agent.builtIn || _saving) return;
    final confirmed = await showSettingsDetailSheet<bool>(
      context: context,
      builder: (sheetContext) => SettingsDetailSheet(
        title: _text('删除 Agent？', 'Delete Agent?'),
        body: Text(
          _text(
            '将删除“${agent.name}”的配置，不会卸载对应命令。',
            'This removes “${agent.name}” without uninstalling its command.',
          ),
        ),
        actions: [
          TextButton(
            style: settingsDetailSheetActionStyle(sheetContext),
            onPressed: () => Navigator.of(sheetContext).pop(false),
            child: Text(_text('取消', 'Cancel')),
          ),
          TextButton(
            style: settingsDetailSheetActionStyle(
              sheetContext,
              foregroundColor: const Color(0xFFE05252),
            ),
            onPressed: () => Navigator.of(sheetContext).pop(true),
            child: Text(_text('删除', 'Delete')),
          ),
        ],
      ),
    );
    if (confirmed != true) return;
    setState(() => _saving = true);
    try {
      await AgentRuntimeService.deleteAgent(agent.id);
      if (!mounted) return;
      Navigator.of(context).pop(true);
    } catch (error) {
      if (!mounted) return;
      setState(() {
        _saving = false;
        _error = error.toString();
      });
      showToast(error.toString(), type: ToastType.error);
    }
  }

  bool get _canManageBuiltInPackage {
    final agent = _agent;
    if (agent == null || !agent.builtIn || !agent.managedAdapter) return false;
    return agent.installed == true ||
        agent.packageVersion?.installedVersion != null;
  }

  Future<void> _openManagedPackageMenu(BuildContext anchorContext) async {
    final agent = _agent;
    if (agent == null || _saving) return;
    final renderBox = anchorContext.findRenderObject() as RenderBox?;
    if (renderBox == null || !renderBox.hasSize) return;
    final topLeft = renderBox.localToGlobal(Offset.zero);
    final anchor = topLeft & renderBox.size;
    final palette = context.omniPalette;
    final selected = await showOmniMenu<String>(
      context: context,
      sourceContext: anchorContext,
      anchor: anchor,
      width: 200,
      items: [
        OmniPopupMenuItem<String>(
          key: Key('agent-config-reinstall-${agent.id}'),
          value: 'reinstall',
          child: Row(
            children: [
              Icon(LucideIcons.rotateCw, size: 16, color: palette.textSecondary),
              const SizedBox(width: 10),
              Expanded(child: Text(_text('重新安装', 'Reinstall'))),
            ],
          ),
        ),
        if (agent.uninstallable)
          OmniPopupMenuItem<String>(
            key: Key('agent-config-uninstall-${agent.id}'),
            value: 'uninstall',
            destructive: true,
            child: Row(
              children: [
                Icon(
                  LucideIcons.trash2,
                  size: 16,
                  color: Theme.of(context).colorScheme.error,
                ),
                const SizedBox(width: 10),
                Expanded(child: Text(_text('卸载', 'Uninstall'))),
              ],
            ),
          ),
      ],
    );
    if (!mounted || selected == null) return;
    if (selected == 'reinstall') {
      await _reinstallManagedAgent(agent);
    } else if (selected == 'uninstall') {
      await _uninstallManagedAgent(agent);
    }
  }

  Future<void> _reinstallManagedAgent(AcpAgentProfile agent) async {
    if (_saving ||
        AgentRuntimeService.agentPackageOperations.containsKey(agent.id)) {
      return;
    }
    setState(() => _saving = true);
    try {
      final result = await AgentRuntimeService.prepareAgentInBackground(
        agent.id,
        force: true,
        distributionId: _distributionId,
      );
      if (!mounted) return;
      _changed = true;
      await _load();
      if (!mounted) return;
      final ok = result['ok'] == true;
      showToast(
        ok
            ? _text('重新安装完成', 'Reinstalled')
            : formatAgentRuntimeErrorForUser(
                result['error'],
                english: _english,
                fallback: _text(
                  '重新安装未完成，请检查网络后重试。',
                  'Reinstallation did not finish. Check your connection and try again.',
                ),
              ),
        type: ok ? ToastType.success : ToastType.error,
      );
    } catch (error) {
      if (!mounted) return;
      showToast(
        formatAgentRuntimeErrorForUser(error, english: _english),
        type: ToastType.error,
      );
    } finally {
      if (mounted) setState(() => _saving = false);
    }
  }

  Future<void> _uninstallManagedAgent(AcpAgentProfile agent) async {
    if (_saving ||
        !agent.uninstallable ||
        AgentRuntimeService.agentPackageOperations.containsKey(agent.id)) {
      return;
    }
    final distributionId = _distributionId?.trim();
    if (distributionId == null || distributionId.isEmpty) {
      showToast(
        _text('无法确认当前终端环境，请刷新后重试。', 'Could not determine the active terminal environment.'),
        type: ToastType.error,
      );
      return;
    }
    final confirmed = await showSettingsDetailSheet<bool>(
      context: context,
      builder: (sheetContext) => SettingsDetailSheet(
        title: _text('卸载 ${agent.name}？', 'Uninstall ${agent.name}?'),
        body: Text(
          _text(
            '卸载当前终端环境中的程序，保留配置、登录信息和历史记录。',
            'Removes the program from the current terminal environment. Configuration, sign-in information, and history are kept.',
          ),
        ),
        actions: [
          TextButton(
            style: settingsDetailSheetActionStyle(sheetContext),
            onPressed: () => Navigator.of(sheetContext).pop(false),
            child: Text(_text('取消', 'Cancel')),
          ),
          TextButton(
            style: settingsDetailSheetActionStyle(
              sheetContext,
              foregroundColor: const Color(0xFFE05252),
            ),
            onPressed: () => Navigator.of(sheetContext).pop(true),
            child: Text(_text('卸载', 'Uninstall')),
          ),
        ],
      ),
    );
    if (confirmed != true || !mounted) return;
    setState(() => _saving = true);
    try {
      final result = await AgentRuntimeService.uninstallAgentInBackground(
        agent.id,
        distributionId: distributionId,
      );
      if (!mounted) return;
      if (result['ok'] == true) {
        showToast(_text('${agent.name} 已卸载', '${agent.name} uninstalled'));
        Navigator.of(context).pop(true);
        return;
      }
      showToast(
        formatAgentRuntimeErrorForUser(
          result['error'],
          english: _english,
          fallback: _text('卸载未完成，请重试。', 'Uninstall did not finish. Try again.'),
        ),
        type: ToastType.error,
      );
    } catch (error) {
      if (!mounted) return;
      showToast(
        formatAgentRuntimeErrorForUser(error, english: _english),
        type: ToastType.error,
      );
    } finally {
      if (mounted) setState(() => _saving = false);
    }
  }

  void _close() {
    Navigator.of(context).pop(_changed);
  }

  @override
  Widget build(BuildContext context) {
    final palette = context.omniPalette;
    return PopScope(
      // Built-in Agent configuration does not mutate the catalog entry, so it
      // does not need to intercept system back just to return `_changed`.
      // A poppable route also lets the shared pointer gesture return.
      canPop: _agent?.builtIn == true,
      onPopInvokedWithResult: (didPop, _) {
        if (!didPop) _close();
      },
      child: Scaffold(
        extendBodyBehindAppBar: true,
        backgroundColor: palette.pageBackground,
        appBar: CommonAppBar(
          title: _agent?.name ?? _text('Agent 配置', 'Agent configuration'),
          primary: true,
          frostedBackdrop: true,
          onBackPressed: _close,
          actions: [
            if (_agent?.builtIn == false)
              IconButton(
                tooltip: _text('删除 Agent', 'Delete Agent'),
                onPressed: _saving ? null : _deleteCustomAgent,
                icon: const Icon(LucideIcons.trash2),
              ),
            if (_canManageBuiltInPackage)
              Padding(
                padding: const EdgeInsets.only(right: 16),
                child: Center(
                  child: Builder(
                    builder: (buttonContext) => OmniCircleButton(
                      key: Key('agent-config-more-${widget.agentId}'),
                      icon: LucideIcons.ellipsis,
                      tooltip: _text('更多操作', 'More actions'),
                      onPressed: _saving
                          ? null
                          : () => _openManagedPackageMenu(buttonContext),
                    ),
                  ),
                ),
              ),
          ],
        ),
        body: Builder(
          builder: (bodyContext) => OmniContentWidth(
            child: SafeArea(
              top: false,
              bottom: false,
              child: _loading
                  ? const Center(child: CircularProgressIndicator())
                  : _error != null && _agent == null
                  ? _ErrorState(error: _error!, onRetry: _load)
                  : _agent?.configurationAvailable == false
                  ? _buildManagedAccountNotice()
                  : ListView(
                      padding: edgeToEdgeScrollPadding(
                        bodyContext,
                        const EdgeInsets.fromLTRB(22, 12, 22, 28),
                        includeTop: true,
                      ),
                    children: [
                      SettingsSectionTitle(
                        label: _pageTitle,
                        subtitle: _pageSubtitle,
                      ),
                      OmniSettingsCard(
                        padding: const EdgeInsets.all(16),
                        child: _buildEditor(),
                      ),
                      if (_error != null) ...[
                        const SizedBox(height: 12),
                        Text(
                          _error!,
                          style: TextStyle(
                            color: Theme.of(context).colorScheme.error,
                            fontSize: 12,
                          ),
                        ),
                      ],
                      if (_kind.isNotEmpty) ...[
                        const SizedBox(height: 18),
                        FilledButton.icon(
                          key: const Key('agent-config-save'),
                          onPressed:
                              _saving ||
                                  (_kind == 'na-cloud' &&
                                      !_naDevelopment &&
                                      !_naSignedIn)
                              ? null
                              : _save,
                          icon: _saving
                              ? const SizedBox(
                                  width: 16,
                                  height: 16,
                                  child: CircularProgressIndicator(
                                    strokeWidth: 2,
                                  ),
                                )
                              : const Icon(LucideIcons.save),
                          label: Text(
                            _kind == 'na-cloud' && !_naDevelopment
                                ? _text('连接我的云端空间', 'Connect my workspace')
                                : _text('保存配置', 'Save configuration'),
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

  Widget _buildManagedAccountNotice() {
    return Center(
      child: Padding(
        padding: const EdgeInsets.all(24),
        child: Column(
          mainAxisSize: MainAxisSize.min,
          children: [
            Text(
              _text(
                'Na 自动使用当前登录账号，无需配置。',
                'Na uses your signed-in account automatically. No configuration is needed.',
              ),
              textAlign: TextAlign.center,
            ),
            const SizedBox(height: 12),
            TextButton(
              key: const Key('na-account'),
              onPressed: () => GoRouterManager.push('/my/account'),
              child: Text(_text('管理账号', 'Manage account')),
            ),
          ],
        ),
      ),
    );
  }

  String get _pageTitle {
    return switch (_kind) {
      'na-cloud' => _text('Na 云端连接', 'Na cloud connection'),
      'antigravity' => _text('Antigravity 配置', 'Antigravity configuration'),
      'codex' => _text('Codex API 配置', 'Codex API configuration'),
      'json' => _text('Claude Code 配置', 'Claude Code configuration'),
      'jsonc' => _text('OpenCode 配置', 'OpenCode configuration'),
      'profile' => _text('ACP 启动配置', 'ACP launch configuration'),
      _ => _text('Agent 配置', 'Agent configuration'),
    };
  }

  String get _pageSubtitle {
    return switch (_kind) {
      'na-cloud' => _text(
        'Na 自动使用当前登录账号连接你的云端空间。模型与使用额度由平台管理。',
        'Na connects to your workspace using your signed-in account. The platform manages models and usage.',
      ),
      'antigravity' => _text(
        '通过官方 Antigravity CLI (agy acp) 运行 Gemini 模型，支持 Google 账号订阅或 Gemini API Key。',
        'Runs Gemini models through the official Antigravity CLI (agy acp) using your Google account or Gemini API key.',
      ),
      'codex' => _text(
        '默认直接复用统一 Provider；这里仅查看或覆盖官方 Codex 文件，保存后下一次启动 ACP 时生效。',
        'The shared Provider is used by default. This page only views or overrides the official Codex files; changes apply on the next ACP start.',
      ),
      'json' => _text(
        '直接编辑 $_configPath。这里显示的就是配置文件当前内容。',
        'Edit $_configPath directly. This is the current file content.',
      ),
      'jsonc' => _text(
        '直接编辑 $_configPath；OpenCode 支持 JSON 和 JSONC。',
        'Edit $_configPath directly. OpenCode supports JSON and JSONC.',
      ),
      'profile' => _text(
        '保存不会中断当前对话；启动命令、参数与环境变量在下次启动 Agent 进程时生效。Provider 和模型由该 Agent 自身的配置管理。',
        'Saving does not interrupt the current conversation. Command, arguments, and environment changes apply when the Agent process next starts. Provider and model settings are managed by the Agent itself.',
      ),
      _ => '',
    };
  }

  Widget _buildEditor() {
    return switch (_kind) {
      'na-cloud' => _buildNaConnectionEditor(),
      'antigravity' => _buildAntigravityEditor(),
      'codex' => _buildCodexEditor(),
      'json' || 'jsonc' => _buildRawFileEditor(),
      'profile' => _buildProfileEditor(),
      _ => Text(_text('没有可编辑的配置。', 'No editable configuration.')),
    };
  }

  bool get _antigravityUsesBrowser =>
      _antigravityAuthMethod == 'oauth-personal' ||
      _antigravityAuthMethod == 'oauth-business';

  bool get _antigravityUsesApiKey =>
      _antigravityAuthMethod == 'gemini-api-key' ||
      _antigravityAuthMethod == 'agent-platform';

  bool get _antigravityUsesGcp =>
      _antigravityAuthMethod == 'oauth-business' ||
      _antigravityAuthMethod == 'agent-platform';

  Future<void> _startAntigravityLogin() async {
    final agent = _agent;
    if (agent == null || _antigravityAuthBusy) return;
    setState(() {
      _antigravityAuthBusy = true;
      _error = null;
    });
    try {
      final result = await AgentRuntimeService.startAgentAuthLogin(
        agent.id,
        authMethod: _antigravityAuthMethod,
        gcpProject: _gcpProjectController.text.trim(),
        gcpLocation: _gcpLocationController.text.trim(),
      );
      if (!mounted) return;
      final authUrl = result['authorizationUrl']?.toString().trim() ?? '';
      final loginId = result['loginId']?.toString().trim();
      setState(() {
        _antigravityLoginId = loginId;
        _antigravityAuthUrl = authUrl.isNotEmpty ? authUrl : null;
        _oauthCodeController.clear();
      });
      if (authUrl.isNotEmpty) {
        final uri = Uri.tryParse(authUrl);
        if (uri != null) {
          await launchUrl(uri, mode: LaunchMode.externalApplication);
        }
      }
    } catch (error) {
      if (!mounted) return;
      final message = error.toString();
      setState(() => _error = message);
      showToast(message, type: ToastType.error);
    } finally {
      if (mounted) setState(() => _antigravityAuthBusy = false);
    }
  }

  Future<void> _submitAntigravityLoginCode() async {
    final agent = _agent;
    final code = _oauthCodeController.text.trim();
    if (agent == null || _antigravityAuthBusy || code.isEmpty) return;
    setState(() {
      _antigravityAuthBusy = true;
      _error = null;
    });
    try {
      await AgentRuntimeService.submitAgentAuthLogin(
        agent.id,
        loginId: _antigravityLoginId,
        code: code,
      );
      if (!mounted) return;
      setState(() {
        _antigravitySignedIn = true;
        _antigravityLoginId = null;
        _antigravityAuthUrl = null;
        _oauthCodeController.clear();
        _changed = true;
      });
      showToast(
        _text('Antigravity 登录成功。', 'Signed in to Antigravity.'),
        type: ToastType.success,
      );
    } catch (error) {
      if (!mounted) return;
      final message = error.toString();
      setState(() => _error = message);
      showToast(message, type: ToastType.error);
    } finally {
      if (mounted) setState(() => _antigravityAuthBusy = false);
    }
  }

  Future<void> _cancelAntigravityLogin() async {
    final agent = _agent;
    if (agent == null) return;
    final loginId = _antigravityLoginId;
    setState(() {
      _antigravityLoginId = null;
      _antigravityAuthUrl = null;
      _oauthCodeController.clear();
    });
    unawaited(AgentRuntimeService.cancelAgentAuthLogin(agent.id, loginId: loginId));
  }

  Future<void> _logoutAntigravity() async {
    final agent = _agent;
    if (agent == null || _antigravityAuthBusy) return;
    setState(() {
      _antigravityAuthBusy = true;
      _error = null;
    });
    try {
      await AgentRuntimeService.logoutAgentAuth(agent.id);
      if (!mounted) return;
      setState(() {
        _antigravitySignedIn = false;
        _antigravityLoginId = null;
        _antigravityAuthUrl = null;
        _changed = true;
      });
      showToast(
        _text('已退出 Antigravity 登录。', 'Signed out of Antigravity.'),
        type: ToastType.success,
      );
    } catch (error) {
      if (!mounted) return;
      final message = error.toString();
      setState(() => _error = message);
      showToast(message, type: ToastType.error);
    } finally {
      if (mounted) setState(() => _antigravityAuthBusy = false);
    }
  }

  Widget _buildAntigravityEditor() {
    final palette = context.omniPalette;
    return Column(
      crossAxisAlignment: CrossAxisAlignment.start,
      children: [
        Text(
          _text('认证方式', 'Authentication method'),
          style: TextStyle(
            fontSize: 13,
            fontWeight: FontWeight.w600,
            color: palette.textPrimary,
          ),
        ),
        const SizedBox(height: 8),
        DropdownButtonFormField<String>(
          key: const Key('antigravity-auth-method'),
          initialValue: _antigravityAuthMethod,
          decoration: const InputDecoration(border: OutlineInputBorder()),
          items: [
            DropdownMenuItem(
              value: 'oauth-personal',
              child: Text(_text('Google 账号（订阅额度）', 'Google account (OAuth)')),
            ),
            DropdownMenuItem(
              value: 'gemini-api-key',
              child: Text(_text('Gemini API Key', 'Gemini API key')),
            ),
            DropdownMenuItem(
              value: 'oauth-business',
              child: Text(_text('Gemini Enterprise', 'Gemini Enterprise')),
            ),
            DropdownMenuItem(
              value: 'agent-platform',
              child: Text(_text('Agent Platform', 'Agent Platform')),
            ),
          ],
          onChanged: _saving || _antigravityAuthBusy
              ? null
              : (value) {
                  if (value == null) return;
                  setState(() {
                    _antigravityAuthMethod = value;
                    _error = null;
                  });
                },
        ),
        if (_antigravityUsesGcp) ...[
          const SizedBox(height: 14),
          TextField(
            key: const Key('antigravity-gcp-project'),
            controller: _gcpProjectController,
            enabled: !_saving && !_antigravityAuthBusy,
            decoration: InputDecoration(
              labelText: _text('GCP Project', 'GCP Project'),
              border: const OutlineInputBorder(),
            ),
          ),
          const SizedBox(height: 12),
          TextField(
            key: const Key('antigravity-gcp-location'),
            controller: _gcpLocationController,
            enabled: !_saving && !_antigravityAuthBusy,
            decoration: InputDecoration(
              labelText: _text('GCP Location', 'GCP Location'),
              hintText: 'us-central1',
              border: const OutlineInputBorder(),
            ),
          ),
        ],
        if (_antigravityUsesApiKey) ...[
          const SizedBox(height: 14),
          TextField(
            key: const Key('antigravity-api-key'),
            controller: _apiKeyController,
            enabled: !_saving && !_antigravityAuthBusy,
            obscureText: _obscureApiKey,
            decoration: InputDecoration(
              labelText: _antigravityAuthMethod == 'gemini-api-key'
                  ? 'Gemini API Key'
                  : 'Google API Key',
              border: const OutlineInputBorder(),
              suffixIcon: IconButton(
                onPressed: () => setState(() => _obscureApiKey = !_obscureApiKey),
                icon: Icon(
                  _obscureApiKey ? LucideIcons.eye : LucideIcons.eyeOff,
                  size: 18,
                ),
              ),
            ),
          ),
        ],
        if (_antigravityUsesBrowser) ...[
          const SizedBox(height: 16),
          Row(
            children: [
              Icon(
                _antigravitySignedIn ? LucideIcons.circleCheck : LucideIcons.circleAlert,
                size: 16,
                color: _antigravitySignedIn
                    ? const Color(0xFF2E9E5B)
                    : palette.textSecondary,
              ),
              const SizedBox(width: 8),
              Expanded(
                child: Text(
                  _antigravitySignedIn
                      ? _text('已登录 Google 账号', 'Signed in with Google')
                      : _text('尚未登录，请先完成 Google 授权', 'Not signed in yet'),
                  style: TextStyle(fontSize: 13, color: palette.textPrimary),
                ),
              ),
            ],
          ),
          const SizedBox(height: 12),
          Wrap(
            spacing: 10,
            runSpacing: 8,
            children: [
              FilledButton.tonalIcon(
                key: const Key('antigravity-oauth-start'),
                onPressed: _antigravityAuthBusy ? null : _startAntigravityLogin,
                icon: _antigravityAuthBusy
                    ? const SizedBox(
                        width: 14,
                        height: 14,
                        child: CircularProgressIndicator(strokeWidth: 2),
                      )
                    : const Icon(LucideIcons.externalLink, size: 16),
                label: Text(
                  _antigravitySignedIn
                      ? _text('重新登录', 'Sign in again')
                      : _text('登录 Google 账号', 'Sign in with Google'),
                ),
              ),
              if (_antigravitySignedIn)
                OutlinedButton.icon(
                  key: const Key('antigravity-oauth-logout'),
                  onPressed: _antigravityAuthBusy ? null : _logoutAntigravity,
                  icon: const Icon(LucideIcons.logOut, size: 16),
                  label: Text(_text('退出登录', 'Sign out')),
                ),
            ],
          ),
          if (_antigravityLoginId != null) ...[
            const SizedBox(height: 14),
            Text(
              _text(
                '请在浏览器完成 Google 登录后，将页面显示的授权码或回调链接粘贴到下方：',
                'Finish Google sign-in in your browser, then paste the authorization code or callback URL below:',
              ),
              style: TextStyle(fontSize: 12, color: palette.textSecondary),
            ),
            const SizedBox(height: 8),
            TextField(
              key: const Key('antigravity-oauth-code'),
              controller: _oauthCodeController,
              enabled: !_antigravityAuthBusy,
              decoration: InputDecoration(
                labelText: _text('授权码 / 回调链接', 'Authorization code / callback URL'),
                border: const OutlineInputBorder(),
              ),
            ),
            const SizedBox(height: 10),
            Row(
              children: [
                FilledButton(
                  key: const Key('antigravity-oauth-submit'),
                  onPressed: _antigravityAuthBusy ? null : _submitAntigravityLoginCode,
                  child: Text(_text('完成登录', 'Complete sign-in')),
                ),
                const SizedBox(width: 8),
                TextButton(
                  key: const Key('antigravity-oauth-cancel'),
                  onPressed: _antigravityAuthBusy ? null : _cancelAntigravityLogin,
                  child: Text(_text('取消', 'Cancel')),
                ),
                if (_antigravityAuthUrl != null) ...[
                  const Spacer(),
                  TextButton(
                    onPressed: () {
                      final uri = Uri.tryParse(_antigravityAuthUrl!);
                      if (uri != null) {
                        unawaited(launchUrl(uri, mode: LaunchMode.externalApplication));
                      }
                    },
                    child: Text(_text('重新打开链接', 'Reopen link')),
                  ),
                ],
              ],
            ),
          ],
        ],
      ],
    );
  }

  Widget _buildNaConnectionEditor() {
    return Column(
      crossAxisAlignment: CrossAxisAlignment.start,
      children: [
        if (_naDevelopmentAvailable)
          OmniSettingsTile(
            tileKey: const Key('na-development-connection'),
            padding: const EdgeInsets.symmetric(vertical: 8),
            title: _text('使用独立测试服务', 'Use a development server'),
            translateText: false,
            trailing: OmniSettingsSwitch(
              value: _naDevelopment,
              enabled: !_saving,
              onToggle: (value) => setState(() {
                _naDevelopment = value;
                _apiKeyController.clear();
                if (value) {
                  _baseUrlController.text = 'http://127.0.0.1:8787';
                }
              }),
            ),
          ),
        if (!_naDevelopment) ...[
          Text(
            _naSignedIn
                ? _text(
                    '已登录。首次连接会自动领取已授权的空间；重新打开 App 无需填写访问令牌。',
                    'Signed in. Your authorized workspace is allocated automatically. No token entry is needed after restarting the App.',
                  )
                : _text(
                    '请先登录已开通 Na 权限的账号。',
                    'Sign in with an account that has Na access.',
                  ),
          ),
          const SizedBox(height: 14),
          TextButton(
            key: const Key('na-account'),
            onPressed: () async {
              await GoRouterManager.pushForResult('/my/account');
              if (mounted) await _load();
            },
            child: Text(
              _naSignedIn
                  ? _text('管理账号', 'Manage account')
                  : _text('登录账号', 'Sign in'),
            ),
          ),
        ] else ...[
          TextField(
            key: const Key('na-service-address'),
            controller: _baseUrlController,
            keyboardType: TextInputType.url,
            autocorrect: false,
            decoration: InputDecoration(
              labelText: _text('服务地址', 'Service address'),
            ),
          ),
          const SizedBox(height: 14),
          TextField(
            key: const Key('na-access-token'),
            controller: _apiKeyController,
            obscureText: _obscureApiKey,
            autocorrect: false,
            enableSuggestions: false,
            decoration: InputDecoration(
              labelText: _text('账户访问令牌', 'Account access token'),
              suffixIcon: IconButton(
                onPressed: () =>
                    setState(() => _obscureApiKey = !_obscureApiKey),
                icon: Icon(
                  _obscureApiKey ? LucideIcons.eye : LucideIcons.eyeOff,
                ),
              ),
            ),
          ),
          const SizedBox(height: 14),
          Text(
            _text(
              '保存后，在聊天页的 Agent 列表选择 Na。',
              'After saving, choose Na from the Agent list in chat.',
            ),
          ),
        ],
      ],
    );
  }

  Widget _buildCodexEditor() {
    return Column(
      children: [
        _buildSharedProviderModelSelector(),
        const SizedBox(height: 12),
        Text(
          _text(
            '连接与认证由所选 Provider 管理，ChatGPT 登录无需另填 API Key。官方配置文件：$_configPath；认证文件：$_authPath',
            'The selected Provider manages the connection and authentication. ChatGPT sign-in requires no separate API key. Official config: $_configPath; auth: $_authPath',
          ),
          style: Theme.of(context).textTheme.bodySmall,
        ),
      ],
    );
  }

  Widget _buildSharedProviderModelSelector() {
    final binding = _sharedModelBinding;
    final profile = binding == null
        ? null
        : _providerProfiles
              .where((item) => item.id == binding.providerProfileId)
              .firstOrNull;
    final label = binding == null
        ? _text('请选择 Provider / 模型', 'Select Provider / model')
        : '${profile?.name ?? binding.providerProfileId} / ${binding.modelId}';
    final decoration = InputDecoration(
      labelText: _text(
        '统一 Agent Provider / 模型',
        'Shared Agent Provider / model',
      ),
      suffixIcon: _sharedModelSaving
          ? const Padding(
              padding: EdgeInsets.all(12),
              child: SizedBox(
                width: 16,
                height: 16,
                child: CircularProgressIndicator(strokeWidth: 2),
              ),
            )
          : const Icon(LucideIcons.chevronDown),
    ).applyDefaults(Theme.of(context).inputDecorationTheme);
    return FlClashPopupSource(
      glass: false,
      color: decoration.filled == true
          ? decoration.fillColor ?? Colors.transparent
          : Colors.transparent,
      shape: decoration.enabledBorder ?? decoration.border ?? InputBorder.none,
      captureRect: (context) => glassPopupInputContainerRect(
        context,
        _sharedModelContentKey.currentContext,
      ),
      captureOverflow: (context) => glassPopupInputLabelRects(
        context,
        _sharedModelContentKey.currentContext,
      ),
      builder: (anchorContext) => InkWell(
        key: const Key('agent-shared-provider-model-selector'),
        onTap: _sharedModelSaving || _sharedModelLoading
            ? null
            : () => _selectSharedModel(anchorContext),
        borderRadius: BorderRadius.circular(10),
        child: InputDecorator(
          decoration: decoration,
          child: Text(
            _sharedModelLoading
                ? _text('正在加载 Provider…', 'Loading Providers…')
                : label,
            key: _sharedModelContentKey,
            maxLines: 1,
            overflow: TextOverflow.ellipsis,
          ),
        ),
      ),
    );
  }

  Widget _buildRawFileEditor() {
    return Column(
      children: [
        _buildSharedProviderModelSelector(),
        const SizedBox(height: 14),
        TextField(
          key: const Key('agent-raw-config-content'),
          controller: _contentController,
          minLines: 16,
          maxLines: 28,
          keyboardType: TextInputType.multiline,
          style: const TextStyle(fontFamily: 'monospace', fontSize: 12),
          decoration: InputDecoration(
            labelText: _text('高级配置：$_configPath', 'Advanced: $_configPath'),
            alignLabelWithHint: true,
            hintText: '{\n}\n',
          ),
        ),
        const SizedBox(height: 8),
        Align(
          alignment: Alignment.centerLeft,
          child: Text(
            _text(
              '仅在需要 Adapter 专属参数时编辑。Provider 凭据不在这里填写。',
              'Edit this only for Adapter-specific options. Provider credentials are not entered here.',
            ),
            style: Theme.of(context).textTheme.bodySmall,
          ),
        ),
      ],
    );
  }

  Widget _buildProfileEditor() {
    return Column(
      children: [
        TextField(
          controller: _commandController,
          decoration: InputDecoration(
            labelText: _text('启动命令或路径', 'Command or path'),
          ),
        ),
        const SizedBox(height: 14),
        TextField(
          controller: _argumentsController,
          minLines: 3,
          maxLines: 6,
          decoration: InputDecoration(
            labelText: _text('启动参数（每行一个）', 'Arguments (one per line)'),
          ),
        ),
        const SizedBox(height: 14),
        TextField(
          controller: _environmentController,
          minLines: 5,
          maxLines: 10,
          decoration: InputDecoration(
            labelText: _text('环境变量', 'Environment variables'),
            hintText: 'KEY=VALUE',
          ),
        ),
        const SizedBox(height: 14),
        Row(
          children: [
            Expanded(
              child: Text(
                _text('启用 Agent', 'Enable Agent'),
                style: TextStyle(
                  fontSize: 15,
                  fontWeight: FontWeight.w500,
                  color: context.omniPalette.textPrimary,
                ),
              ),
            ),
            OmniSettingsSwitch(
              value: _enabled,
              onToggle: (value) => setState(() => _enabled = value),
            ),
          ],
        ),
      ],
    );
  }
}

class _SharedModelSelection {
  const _SharedModelSelection({
    required this.providerProfileId,
    required this.modelId,
  });

  final String providerProfileId;
  final String modelId;
}

class _ErrorState extends StatelessWidget {
  const _ErrorState({required this.error, required this.onRetry});

  final String error;
  final VoidCallback onRetry;

  @override
  Widget build(BuildContext context) {
    final english =
        Localizations.localeOf(context).languageCode.toLowerCase() == 'en';
    return Center(
      child: Padding(
        padding: const EdgeInsets.all(24),
        child: Column(
          mainAxisSize: MainAxisSize.min,
          children: [
            Text(error, textAlign: TextAlign.center),
            const SizedBox(height: 12),
            FilledButton(
              onPressed: onRetry,
              child: Text(english ? 'Retry' : '重试'),
            ),
          ],
        ),
      ),
    );
  }
}

List<String> _nonEmptyLines(String source) {
  return source
      .split('\n')
      .map((value) => value.trim())
      .where((value) => value.isNotEmpty)
      .toList(growable: false);
}

Map<String, String> _parseEnvironment(String source) {
  final environment = <String, String>{};
  for (final line in source.split('\n')) {
    final separator = line.indexOf('=');
    if (separator <= 0) continue;
    final key = line.substring(0, separator).trim();
    if (key.isEmpty) continue;
    environment[key] = line.substring(separator + 1);
  }
  return environment;
}
