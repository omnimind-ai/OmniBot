import 'dart:async';

import 'package:flutter/material.dart';
import 'package:flutter/services.dart';
import 'package:ui/widgets/omni_adaptive_layout.dart';
import 'package:ui/widgets/omni_glass.dart';
import 'package:lucide_icons_flutter/lucide_icons.dart';
import 'package:ui/core/router/go_router_manager.dart';
import 'package:ui/services/agent_runtime_service.dart';
import 'package:ui/services/agent_web_action_presenter.dart';
import 'package:ui/services/agent_web_status_service.dart';
import 'package:ui/services/omni_plugin_service.dart';
import 'package:ui/services/scene_model_config_service.dart';
import 'package:ui/services/storage_service.dart';
import 'package:ui/theme/theme_context.dart';
import 'package:ui/utils/ui.dart';
import 'package:ui/widgets/agent_brand_icon.dart';
import 'package:ui/widgets/flclash/page_activity.dart';
import 'package:ui/widgets/omni_menu.dart';
import 'package:ui/widgets/omni_root_toolbar.dart';
import 'package:ui/widgets/navigation/open_container.dart';
import 'package:ui/widgets/settings_detail_sheet.dart';
import 'package:ui/widgets/settings_ui.dart';

enum _AgentMenuAction { primaryAction, uninstall }

class AgentModeSettingPage extends StatefulWidget {
  const AgentModeSettingPage({
    super.key,
    this.embedded = false,
    this.active = true,
  });

  /// A root tab keeps its own title and actions, without a route back button.
  final bool embedded;

  /// Kept-alive tabs refresh cached catalog/configuration on becoming visible.
  final bool active;

  @override
  State<AgentModeSettingPage> createState() => _AgentModeSettingPageState();
}

class _AgentModeSettingPageState extends State<AgentModeSettingPage>
    with FlClashPageLoadMixin {
  AcpAgentCatalog? _catalog;
  bool _moreAgentsExpanded = false;
  String _query = '';
  final _searchController = TextEditingController();
  final _searchFocusNode = FocusNode();
  bool _searchVisible = false;
  bool _loading = true;
  bool _refreshing = false;
  bool _checkingUpdates = false;
  bool _upgradingAll = false;
  String? _error;
  final _checkingAgentIds = <String>{};
  String? _busyPluginActionKey;
  List<OmniPluginActionItem> _pluginActions = const <OmniPluginActionItem>[];
  Map<String, AgentWebStatus> _webActionStatuses =
      const <String, AgentWebStatus>{};
  int _catalogRequestId = 0;
  late Map<String, AgentPackageOperation> _packageOperations;
  StreamSubscription<Map<String, AgentPackageOperation>>?
  _packageOperationSubscription;
  String _sharedModelLabel = '';
  // 远程 PC Bridge 状态：先用缓存同步渲染，后台再刷新，避免一帧加载闪烁。
  bool _remoteBridgeEnabled =
      StorageService.getBool(StorageService.kRemoteBridgeEnabledKey) ?? false;

  bool get _english =>
      Localizations.localeOf(context).languageCode.toLowerCase() == 'en';

  String _text(String zh, String en) => _english ? en : zh;

  @override
  void initState() {
    super.initState();
    _packageOperations = AgentRuntimeService.agentPackageOperations;
    _packageOperationSubscription = AgentRuntimeService
        .agentPackageOperationChanges
        .listen((operations) {
          if (!mounted) return;
          final completed = _packageOperations.keys.any(
            (id) => !operations.containsKey(id),
          );
          // Package operation ownership stays immediate; only its repaint waits.
          _packageOperations = operations;
          unawaited(publishPageState(() {}));
          if (completed) unawaited(_load());
        });
    // The native agent/list endpoint returns cached health. Keep route entry
    // immediate; users can request the full terminal/proot probe with the
    // refresh action without blocking this page.
    unawaited(_load());
    unawaited(_loadPluginActions());
    unawaited(_loadSharedModel());
    unawaited(_loadRemoteBridge());
  }

  @override
  void didUpdateWidget(covariant AgentModeSettingPage oldWidget) {
    super.didUpdateWidget(oldWidget);
    if (!widget.active) _searchFocusNode.unfocus();
    if (widget.active && !oldWidget.active) {
      unawaited(_load());
      unawaited(_loadPluginActions());
      unawaited(_loadSharedModel());
      unawaited(_loadRemoteBridge());
    }
  }

  @override
  void dispose() {
    unawaited(_packageOperationSubscription?.cancel());
    _searchController.dispose();
    _searchFocusNode.dispose();
    super.dispose();
  }

  void _openSearch() => setState(() => _searchVisible = true);

  void _closeSearch() {
    _searchFocusNode.unfocus();
    _searchController.clear();
    setState(() {
      _searchVisible = false;
      _query = '';
    });
  }

  Future<void> _loadSharedModel() =>
      runPageLoad(#sharedModel, _readSharedModel, revalidate: true);

  Future<void> _readSharedModel() async {
    try {
      final catalog = await SceneModelConfigService.getSceneCatalog();
      final agentScene = catalog.firstWhere(
        (item) => item.sceneId == 'scene.dispatch.model',
        orElse: () => const SceneCatalogItem(
          sceneId: '',
          description: '',
          defaultModel: '',
          effectiveModel: '',
          effectiveProviderProfileId: '',
          effectiveProviderProfileName: '',
          boundProviderProfileId: '',
          boundProviderProfileName: '',
          transport: '',
          configSource: '',
          overrideApplied: false,
          overrideModel: '',
          providerConfigured: false,
          bindingExists: false,
          bindingProfileMissing: false,
        ),
      );
      final provider = agentScene.effectiveProviderProfileName.trim();
      final model = agentScene.effectiveModel.trim();
      if (!await waitForPageReady() || !pageLoadIsCurrent(#sharedModel)) return;
      setState(() {
        _sharedModelLabel = [
          provider,
          model,
        ].where((value) => value.isNotEmpty).join(' / ');
      });
    } catch (_) {
      // The Agent catalog remains usable when scene binding is unavailable.
    }
  }

  Future<void> _loadPluginActions() =>
      runPageLoad(#pluginActions, _readPluginActions, revalidate: true);

  Future<void> _readPluginActions() async {
    try {
      final actions = await OmniPluginService.listActions();
      if (!await waitForPageReady() || !pageLoadIsCurrent(#pluginActions)) {
        return;
      }
      setState(() {
        _pluginActions = actions
            .where((action) => action.supportsPlacement('agent_settings'))
            .toList(growable: false);
      });
      unawaited(_refreshWebActionStatuses());
    } catch (_) {
      // Agent configuration remains available if the optional action catalog
      // cannot be read during app startup.
    }
  }

  /// Probes the managed Web processes linked from the visible plugin actions.
  /// Each probe failure degrades to [AgentWebStatus.unknown], which renders
  /// the tile without a status badge.
  Future<void> _refreshWebActionStatuses() =>
      runPageLoad(#webActionStatuses, _readWebActionStatuses, revalidate: true);

  Future<void> _readWebActionStatuses() async {
    final actions = _pluginActions
        .where(AgentWebStatusService.supportsLifecycle)
        .toList(growable: false);
    if (actions.isEmpty) return;
    final statuses = await AgentWebStatusService.queryAll(actions);
    if (!await waitForPageReady() || !pageLoadIsCurrent(#webActionStatuses)) {
      return;
    }
    setState(() => _webActionStatuses = statuses);
  }

  Future<void> _load({bool refresh = false}) => refresh
      ? _readCatalog(refresh: true)
      : runPageLoad(#catalog, _readCatalog, revalidate: true);

  Future<void> _readCatalog({bool refresh = false}) async {
    if (!await waitForPageReady()) return;
    final requestId = ++_catalogRequestId;
    if (refresh) {
      setState(() => _refreshing = true);
    }
    try {
      final catalog = refresh
          ? await AgentRuntimeService.refreshAgents()
          : await AgentRuntimeService.listAgents();
      if (!await waitForPageReady() ||
          requestId != _catalogRequestId ||
          !pageLoadIsCurrent(#catalog)) {
        return;
      }
      setState(() {
        _catalog = catalog;
        _loading = false;
        _refreshing = false;
        _error = null;
      });
    } catch (error) {
      if (!await waitForPageReady() ||
          requestId != _catalogRequestId ||
          !pageLoadIsCurrent(#catalog)) {
        return;
      }
      setState(() {
        _loading = false;
        _refreshing = false;
        // The native ACP catalog is the only source of truth. Keep an
        // already loaded catalog on transient errors, but never invent a
        // second list in Dart.
        _error = formatAgentRuntimeErrorForUser(error, english: _english);
      });
    }
  }

  Future<void> _loadRemoteBridge() =>
      runPageLoad(#remoteBridge, _readRemoteBridge, revalidate: true);

  Future<void> _readRemoteBridge() async {
    try {
      final config = await AgentRuntimeService.readRemoteBridgeConfig();
      if (!await waitForPageReady() || !pageLoadIsCurrent(#remoteBridge)) {
        return;
      }
      final enabled = config.remoteEnabled;
      setState(() => _remoteBridgeEnabled = enabled);
      await StorageService.setBool(
        StorageService.kRemoteBridgeEnabledKey,
        enabled,
      );
    } catch (error) {
      debugPrint('Load remote bridge failed: $error');
    }
  }

  Future<void> _checkUpdates() async {
    if (_checkingUpdates || _packageOperations.isNotEmpty) return;
    setState(() => _checkingUpdates = true);
    try {
      final catalog = await AgentRuntimeService.checkAgentUpdates();
      if (!mounted) return;
      setState(() {
        _catalog = catalog;
        _error = null;
      });
    } catch (error) {
      if (!mounted) return;
      ScaffoldMessenger.of(context).showSnackBar(
        SnackBar(
          content: Text(
            _text('检查更新失败，请稍后重试。', 'Update check failed. Try again later.'),
          ),
        ),
      );
    } finally {
      if (mounted) setState(() => _checkingUpdates = false);
    }
  }

  List<AcpAgentProfile> get _updatableAgents =>
      (_catalog?.agents ?? const <AcpAgentProfile>[])
          .where((agent) => agent.enabled && _hasUpdate(agent))
          .toList(growable: false);

  Future<void> _upgradeAll() async {
    final agents = _updatableAgents;
    if (agents.isEmpty || _packageOperations.isNotEmpty || _upgradingAll) {
      return;
    }
    final english = _english;
    final distributionId = _catalog?.distributionId;
    String text(String zh, String en) => english ? en : zh;
    String failure(Object? error) => formatAgentRuntimeErrorForUser(
      error,
      english: english,
      fallback: text(
        '升级未完成，请检查网络后重试。',
        'Update did not finish. Check your connection and try again.',
      ),
    );
    setState(() => _upgradingAll = true);
    // Schedule the complete batch before awaiting it; the service owns its
    // lifetime and serial execution even if this settings page is closed.
    final results = await Future.wait(
      agents.map((agent) async {
        try {
          final result = await AgentRuntimeService.prepareAgentInBackground(
            agent.id,
            force: true,
            distributionId: distributionId,
          );
          final version = _resultVersion(result);
          final updated =
              version?.installedVersion != null &&
              version?.targetVersion != null &&
              version?.error == null &&
              version?.updateAvailable == false;
          final ready = result['ok'] == true;
          final label = updated
              ? ready
                    ? text('已升级', 'Updated')
                    : text('已升级，启动未完成', 'Updated; startup incomplete')
              : text('升级未完成', 'Update incomplete');
          return '${agent.name}：$label${updated ? ' ${version!.installedVersion}' : ''}'
              '${updated && ready ? '' : '\n${failure(result['error'])}'}';
        } catch (error) {
          return '${agent.name}：${text('升级失败', 'Update failed')}\n${failure(error)}';
        }
      }),
    );
    if (!mounted) return;
    setState(() => _upgradingAll = false);
    await _load();
    if (!mounted) return;
    await _showActionResult(
      agents.first,
      _text('升级结果', 'Update results'),
      results.join('\n\n'),
    );
  }

  AgentPackageVersion? _resultVersion(Map<String, dynamic> result) {
    final agent = result['agent'];
    return agent is Map && agent['packageVersion'] is Map
        ? AgentPackageVersion.fromMap(agent['packageVersion'] as Map)
        : null;
  }

  // A cached package version can establish presence when the catalog has no
  // installation result. It cannot override a missing launcher or prove readiness.
  bool? _installationStatus(AcpAgentProfile agent) {
    if (agent.status == 'missing' ||
        (agent.installed == false && agent.status != 'online')) {
      return false;
    }
    if (agent.installed == true ||
        agent.packageVersion?.installedVersion != null) {
      return true;
    }
    return null;
  }

  bool _hasUpdate(AcpAgentProfile agent) =>
      agent.managedAdapter &&
      _installationStatus(agent) == true &&
      agent.packageVersion?.updateAvailable == true;

  bool _isOptionalThirdParty(AcpAgentProfile agent) =>
      agent.builtIn &&
      agent.managedAdapter &&
      !_packageOperations.containsKey(agent.id) &&
      _installationStatus(agent) == false;

  List<AcpAgentProfile> get _visibleAgents {
    final normalizedQuery = _query.trim().toLowerCase();
    return (_catalog?.agents ?? const <AcpAgentProfile>[])
        .where((agent) {
          if (normalizedQuery.isEmpty) return true;
          return [
            agent.name,
            agent.description,
            agent.command,
          ].join(' ').toLowerCase().contains(normalizedQuery);
        })
        .toList(growable: false);
  }

  Future<void> _test(AcpAgentProfile agent) async {
    if (_checkingAgentIds.contains(agent.id) ||
        _packageOperations.containsKey(agent.id) ||
        !agent.enabled) {
      return;
    }
    await _runAgentAction(agent, prepare: false);
  }

  void _prepare(AcpAgentProfile agent) {
    if (_packageOperations.containsKey(agent.id) || !agent.enabled) return;
    unawaited(
      _runAgentAction(agent, prepare: true, upgrade: _hasUpdate(agent)),
    );
  }

  Future<void> _uninstall(AcpAgentProfile agent) async {
    if (!agent.uninstallable ||
        _packageOperations.containsKey(agent.id) ||
        _checkingAgentIds.contains(agent.id)) {
      return;
    }
    final distributionId = _catalog?.distributionId;
    if (distributionId == null || distributionId.isEmpty) {
      await _showActionResult(
        agent,
        _text('无法卸载', 'Could not uninstall'),
        _text('请刷新 Agent 列表后重试。', 'Refresh the Agent list and try again.'),
      );
      return;
    }
    final confirmed = await showSettingsDetailSheet<bool>(
      context: context,
      builder: (sheetContext) => SettingsDetailSheet(
        key: ValueKey('agent-uninstall-confirm-${agent.id}'),
        title: _text('卸载 ${agent.name}？', 'Uninstall ${agent.name}?'),
        body: Text(
          _text(
            '卸载当前终端环境中的程序，保留配置、登录信息和历史记录。',
            'Uninstall the program from the current terminal environment. Keep configuration, sign-in information, and history.',
          ),
        ),
        actions: [
          TextButton(
            key: Key('agent-uninstall-cancel-${agent.id}'),
            style: settingsDetailSheetActionStyle(sheetContext),
            onPressed: () => Navigator.of(sheetContext).pop(false),
            child: Text(_text('取消', 'Cancel')),
          ),
          TextButton(
            key: Key('agent-uninstall-confirm-action-${agent.id}'),
            style: settingsDetailSheetActionStyle(
              sheetContext,
              foregroundColor: Theme.of(sheetContext).colorScheme.error,
            ),
            onPressed: () => Navigator.of(sheetContext).pop(true),
            child: Text(_text('卸载', 'Uninstall')),
          ),
        ],
      ),
    );
    if (confirmed != true || !mounted) return;
    await _runUninstall(agent, distributionId);
  }

  Future<void> _runUninstall(
    AcpAgentProfile agent,
    String distributionId,
  ) async {
    // The service owns the queued operation after this page is disposed.
    // A retry stays attached to the originally confirmed distribution.
    while (mounted) {
      if (_packageOperations.containsKey(agent.id)) return;
      var ok = false;
      Object? failure;
      try {
        final result = await AgentRuntimeService.uninstallAgentInBackground(
          agent.id,
          distributionId: distributionId,
        );
        ok = result['ok'] == true;
        failure = ok
            ? null
            : PlatformException(
                code: 'agent_uninstall_failed',
                message: result['error']?.toString(),
                details: result,
              );
      } catch (error) {
        failure = error;
      }
      if (!mounted) return;
      await _load();
      if (!mounted) return;
      final retry = await showSettingsDetailSheet<bool>(
        context: context,
        builder: (sheetContext) => SettingsDetailSheet(
          key: ValueKey('agent-uninstall-result-${agent.id}'),
          title: ok
              ? _text('助手已卸载', 'Assistant uninstalled')
              : _text('卸载未完成', 'Uninstall did not finish'),
          body: SelectableText(
            ok
                ? _text(
                    '${agent.name} 已卸载。配置、登录信息和历史记录已保留。',
                    '${agent.name} was uninstalled. Configuration, sign-in information, and history were kept.',
                  )
                : formatAgentRuntimeErrorForUser(
                    failure,
                    english: _english,
                    fallback: _text(
                      '卸载未完成，请重试。',
                      'Uninstall did not finish. Try again.',
                    ),
                  ),
          ),
          actions: [
            TextButton(
              key: Key('agent-uninstall-result-close-${agent.id}'),
              style: settingsDetailSheetActionStyle(sheetContext),
              onPressed: () => Navigator.of(sheetContext).pop(false),
              child: Text(_text('关闭', 'Close')),
            ),
            if (!ok)
              TextButton(
                key: Key('agent-uninstall-retry-${agent.id}'),
                style: settingsDetailSheetActionStyle(sheetContext),
                onPressed: () => Navigator.of(sheetContext).pop(true),
                child: Text(_text('重试', 'Retry')),
              ),
          ],
        ),
      );
      if (retry != true || !mounted) return;
    }
  }

  Future<void> _runAgentAction(
    AcpAgentProfile agent, {
    required bool prepare,
    bool upgrade = false,
  }) async {
    if (!prepare) setState(() => _checkingAgentIds.add(agent.id));
    String title;
    String message;
    try {
      final result = prepare
          ? await AgentRuntimeService.prepareAgentInBackground(
              agent.id,
              force: true,
              distributionId: _catalog?.distributionId,
            )
          : await AgentRuntimeService.testAgent(agent.id);
      if (!mounted) return;
      await _load();
      if (!mounted) return;
      final version = _resultVersion(result);
      final verifiedUpgrade =
          version?.installedVersion != null &&
          version?.targetVersion != null &&
          version?.error == null &&
          version?.updateAvailable == false;
      final ok = result['ok'] == true && (!upgrade || verifiedUpgrade);
      final installed =
          result['agent'] is Map &&
          (result['agent'] as Map)['installed'] == true;
      final initializationFailed = prepare && !ok && installed;
      title = upgrade
          ? (ok
                ? _text('助手升级成功', 'Assistant updated')
                : verifiedUpgrade
                ? _text(
                    '版本已升级，助手未能启动',
                    'Updated, but the assistant could not start',
                  )
                : _text('升级未完成', 'Update incomplete'))
          : prepare
          ? (ok
                ? _text('助手安装成功', 'Assistant installed')
                : initializationFailed
                ? _text(
                    '安装已完成，但助手未能启动',
                    'Installed, but the assistant could not start',
                  )
                : _text('助手安装失败', 'Assistant installation failed'))
          : (ok
                ? _text('助手检查通过', 'Assistant is ready')
                : _text('助手暂时无法启动', 'Assistant could not start'));
      message = upgrade && ok
          ? _text(
              '已安装 ${version!.installedVersion}。已运行的助手将在下次启动时使用新版本。',
              'Installed ${version.installedVersion}. Running assistants will use it on their next launch.',
            )
          : upgrade && result['ok'] == true && !verifiedUpgrade
          ? _text(
              '尚未检测到目标版本，请检查网络后重试。',
              'The target version was not detected. Check your connection and try again.',
            )
          : ok
          ? _text('助手已准备好，可以开始对话。', 'The assistant is ready to chat.')
          : _actionError(result['error'], installation: prepare && !installed);
    } catch (error) {
      if (!mounted) return;
      title = upgrade
          ? _text('升级未完成', 'Update incomplete')
          : prepare
          ? _text('安装未完成', 'Installation did not finish')
          : _text('助手暂时无法启动', 'Assistant could not start');
      message = _actionError(error, installation: prepare);
    } finally {
      if (!prepare && mounted) {
        setState(() => _checkingAgentIds.remove(agent.id));
      }
    }
    await _showActionResult(agent, title, message);
  }

  Future<void> _showActionResult(
    AcpAgentProfile agent,
    String title,
    String message,
  ) async {
    await showSettingsDetailSheet<void>(
      context: context,
      builder: (sheetContext) => SettingsDetailSheet(
        key: ValueKey('agent-check-result-${agent.id}'),
        title: title,
        body: Semantics(
          container: true,
          liveRegion: true,
          label: title,
          child: SelectableText(message),
        ),
      ),
    );
  }

  String _actionError(Object? error, {bool installation = false}) {
    return formatAgentRuntimeErrorForUser(
      error,
      english: _english,
      fallback: installation
          ? _text(
              '安装未完成，请检查网络后重新安装。',
              'Installation did not finish. Check your connection and try again.',
            )
          : _text(
              '助手未能启动，请重试；若仍失败，可重新安装。',
              'The assistant could not start. Try again, or reinstall if the problem continues.',
            ),
    );
  }

  Future<void> _addCustomAgent() async {
    final result = await showOmniGlassCardSheet<AcpAgentProfile>(
      context: context,
      builder: (dialogContext) => _AddCustomAgentDialog(english: _english),
    );
    if (result == null) return;
    try {
      final catalog = await AgentRuntimeService.saveAgent(result);
      if (!mounted) return;
      setState(() {
        _catalog = catalog;
        _error = null;
      });
    } catch (error) {
      if (!mounted) return;
      showToast(
        formatAgentRuntimeErrorForUser(error, english: _english),
        type: ToastType.error,
      );
    }
  }

  Future<Object?> _openAgentConfig(
    AcpAgentProfile agent,
    OmniContainerSource source,
  ) async {
    if (_packageOperations.containsKey(agent.id)) return null;
    final extra = {omniContainerExtraKey: source};
    if (agent.id == 'na-cloud') {
      await GoRouterManager.pushForResult<Object?>(
        '/home/na/personal',
        extra: extra,
      );
      if (mounted) await _load();
      return null;
    }
    if (!agent.configurationAvailable) return null;
    final changed = await GoRouterManager.pushForResult<bool>(
      '/home/agent_config/${Uri.encodeComponent(agent.id)}',
      extra: extra,
    );
    if (changed == true && mounted) {
      await _load();
    }
    return changed;
  }

  String _pluginActionKey(OmniPluginActionItem action) =>
      '${action.pluginId}/${action.id}';

  Future<void> _invokePluginAction(OmniPluginActionItem action) async {
    final key = _pluginActionKey(action);
    if (_busyPluginActionKey != null) return;
    setState(() => _busyPluginActionKey = key);
    try {
      await AgentWebActionPresenter.invoke(action, english: _english);
      await _refreshWebActionStatuses();
    } finally {
      if (mounted && _busyPluginActionKey == key) {
        setState(() => _busyPluginActionKey = null);
      }
    }
  }

  Future<void> _stopPluginAction(OmniPluginActionItem action) async {
    final key = _pluginActionKey(action);
    if (_busyPluginActionKey != null) return;
    setState(() => _busyPluginActionKey = key);
    try {
      await AgentWebActionPresenter.stop(action, english: _english);
      await _refreshWebActionStatuses();
    } finally {
      if (mounted && _busyPluginActionKey == key) {
        setState(() => _busyPluginActionKey = null);
      }
    }
  }

  @override
  Widget build(BuildContext context) {
    final palette = context.omniPalette;
    final agents = _visibleAgents;
    final searching = _query.trim().isNotEmpty;
    // Grouping preserves the shared catalog's display order.
    // Built-in optional third-party agents that are not installed stay tucked
    // in a collapsible section so Xiaowan-only users see a calm, clean list.
    final activeBuiltIn = agents
        .where(
          (agent) =>
              agent.builtIn && (searching || !_isOptionalThirdParty(agent)),
        )
        .toList();
    final optionalThirdParty = searching
        ? const <AcpAgentProfile>[]
        : agents.where(_isOptionalThirdParty).toList();
    final custom = agents.where((agent) => !agent.builtIn).toList();
    return PopScope(
      canPop: !widget.active || !_searchVisible,
      onPopInvokedWithResult: (didPop, _) {
        if (!didPop && widget.active && _searchVisible) _closeSearch();
      },
      child: Scaffold(
        extendBodyBehindAppBar: true,
        backgroundColor: palette.pageBackground,
        appBar: OmniRootToolbar(
          title: 'Agents',
          primary: true,
          showBackButton: !widget.embedded,
          frostedBackdrop: true,
          search: OmniRootToolbarSearch(
            searching: _searchVisible,
            onSearch: _openSearch,
            onClose: _closeSearch,
            controller: _searchController,
            focusNode: _searchFocusNode,
            onChanged: (value) => setState(() => _query = value),
            hintText: _text('搜索 Agent', 'Search Agents'),
            searchTooltip: _text('搜索 Agent', 'Search Agents'),
            searchButtonKey: const Key('agent-search-button'),
            closeButtonKey: const Key('agent-close-search'),
            fieldKey: const Key('agent-contact-search'),
            showClearButton: false,
          ),
          actions: [
            IconButton(
              tooltip: _text('添加自定义 ACP Agent', 'Add custom ACP Agent'),
              onPressed: _addCustomAgent,
              icon: const Icon(LucideIcons.plus),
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
                  : _error != null && (_catalog?.agents.isEmpty ?? true)
                  ? Center(
                      child: Padding(
                        padding: const EdgeInsets.all(24),
                        child: Column(
                          mainAxisSize: MainAxisSize.min,
                          children: [
                            Text(_error!, textAlign: TextAlign.center),
                            const SizedBox(height: 12),
                            FilledButton(
                              onPressed: _load,
                              child: Text(_text('重试', 'Retry')),
                            ),
                          ],
                        ),
                      ),
                    )
                  : _buildList(
                      bodyContext: bodyContext,
                      activeBuiltIn: activeBuiltIn,
                      optionalThirdParty: optionalThirdParty,
                      custom: custom,
                    ),
            ),
          ),
        ),
      ),
    );
  }

  Widget _buildList({
    required BuildContext bodyContext,
    required List<AcpAgentProfile> activeBuiltIn,
    required List<AcpAgentProfile> optionalThirdParty,
    required List<AcpAgentProfile> custom,
  }) {
    final sections = <Widget>[
      if (activeBuiltIn.isNotEmpty)
        _buildContactSection(
          title: _text('我的助手', 'My Assistants'),
          agents: activeBuiltIn,
        ),
      if (custom.isNotEmpty)
        _buildContactSection(
          title: _text('自定义 Agent', 'Custom Agents'),
          agents: custom,
        ),
      if (optionalThirdParty.isNotEmpty)
        _buildOptionalThirdPartySection(optionalThirdParty),
      if (activeBuiltIn.isEmpty && optionalThirdParty.isEmpty && custom.isEmpty)
        OmniSettingsCard(
          padding: const EdgeInsets.symmetric(horizontal: 18, vertical: 32),
          child: Column(
            children: [
              Icon(
                LucideIcons.searchX,
                size: 24,
                color: context.omniPalette.textTertiary,
              ),
              const SizedBox(height: 12),
              Text(
                _text('没有匹配的 Agent', 'No matching Agents'),
                textAlign: TextAlign.center,
                style: TextStyle(
                  fontSize: 15,
                  color: context.omniPalette.textSecondary,
                ),
              ),
              const SizedBox(height: 6),
              Text(
                _text('换个关键词试试', 'Try a different keyword'),
                textAlign: TextAlign.center,
                style: TextStyle(
                  fontSize: 12,
                  height: 1.45,
                  color: context.omniPalette.textTertiary,
                ),
              ),
            ],
          ),
        ),
      if (!_searchVisible) ...[
        _buildGeneralSettings(),
        if (_pluginActions.isNotEmpty)
          OmniSettingsGroup(
            title: 'Agent WebUI',
            translateTitle: false,
            children: [
              for (final action in _pluginActions)
                _buildPluginActionTile(action),
            ],
          ),
        _buildMaintenanceSettings(),
      ],
    ];
    return ListView.separated(
      key: const PageStorageKey('agent-settings-list'),
      padding: edgeToEdgeScrollPadding(
        bodyContext,
        const EdgeInsets.fromLTRB(22, 10, 22, 32),
        includeTop: true,
      ),
      itemCount: sections.length,
      separatorBuilder: (_, _) => const SizedBox(height: 26),
      itemBuilder: (_, index) => sections[index],
    );
  }

  Widget _buildOptionalThirdPartySection(List<AcpAgentProfile> agents) {
    final palette = context.omniPalette;
    final previewNames = agents.take(2).map((agent) => agent.name).join('、');
    final subtitle = _english
        ? '${agents.length} available to install on demand'
        : agents.length <= 2
        ? '$previewNames 可按需安装'
        : '$previewNames 等 ${agents.length} 个可按需安装';
    return OmniSettingsGroup(
      title: _text('扩展助手', 'Optional Agents'),
      translateTitle: false,
      dividerIndent: _moreAgentsExpanded ? 76 : 54,
      children: [
        OmniSettingsTile(
          tileKey: const Key('agent-more-third-party-toggle'),
          icon: LucideIcons.blocks,
          title: _text('更多第三方 Agent', 'More third-party Agents'),
          subtitle: subtitle,
          translateText: false,
          showChevron: false,
          trailing: AnimatedRotation(
            turns: _moreAgentsExpanded ? 0.5 : 0.0,
            duration: const Duration(milliseconds: 200),
            curve: Curves.easeOutCubic,
            child: Icon(
              LucideIcons.chevronDown,
              size: 18,
              color: palette.textTertiary,
            ),
          ),
          onTap: () =>
              setState(() => _moreAgentsExpanded = !_moreAgentsExpanded),
        ),
        if (_moreAgentsExpanded)
          for (var index = 0; index < agents.length; index++)
            _buildAgentTile(
              agents[index],
              first: false,
              last: index == agents.length - 1,
            ),
      ],
    );
  }

  Widget _buildContactSection({
    required String title,
    required List<AcpAgentProfile> agents,
  }) => OmniSettingsGroup(
    title: title,
    translateTitle: false,
    dividerIndent: 76,
    children: [
      for (var index = 0; index < agents.length; index++)
        _buildAgentTile(
          agents[index],
          first: index == 0,
          last: index == agents.length - 1,
        ),
    ],
  );

  Widget _buildGeneralSettings() => OmniSettingsGroup(
    title: _text('通用配置', 'General'),
    translateTitle: false,
    children: [
      _buildGeneralSettingsRow(
        openKey: const ValueKey('agent-open-shared-model'),
        tileKey: const Key('agent-shared-model'),
        icon: LucideIcons.bot,
        title: _text('默认模型', 'Default model'),
        subtitle: _sharedModelLabel.isEmpty
            ? _text('尚未配置统一模型', 'No shared model configured')
            : _sharedModelLabel,
        route: '/home/scene_model_setting',
        first: true,
        last: false,
        onReturned: _loadSharedModel,
      ),
      _buildGeneralSettingsRow(
        openKey: const ValueKey('agent-open-remote-bridge'),
        tileKey: const Key('agent-remote-bridge'),
        icon: LucideIcons.monitorSmartphone,
        title: _text('远程 PC Bridge', 'Remote PC Bridge'),
        subtitle: _remoteBridgeEnabled
            ? _text('已启用', 'Enabled')
            : _text('未启用', 'Not enabled'),
        route: '/home/remote_codex_setting',
        first: false,
        last: true,
        onReturned: _loadRemoteBridge,
      ),
    ],
  );

  Widget _buildGeneralSettingsRow({
    required Key openKey,
    required Key tileKey,
    required IconData icon,
    required String title,
    required String subtitle,
    required String route,
    required bool first,
    required bool last,
    required Future<void> Function() onReturned,
  }) {
    final rowShape = RoundedRectangleBorder(
      borderRadius: BorderRadius.vertical(
        top: first ? const Radius.circular(22) : Radius.zero,
        bottom: last ? const Radius.circular(22) : Radius.zero,
      ),
    );
    return OmniOpenContainer(
      key: openKey,
      closedBuilder: (rowContext, open) => Material(
        color: rowContext.omniPalette.surfacePrimary,
        shape: rowShape,
        clipBehavior: Clip.antiAlias,
        child: OmniSettingsTile(
          tileKey: tileKey,
          icon: icon,
          title: title,
          subtitle: subtitle,
          translateText: false,
          onTap: open,
        ),
      ),
      onOpen: (source) => GoRouterManager.pushForResult<Object?>(
        route,
        extra: {omniContainerExtraKey: source},
      ),
      onClosed: (_) {
        if (mounted) unawaited(onReturned());
      },
    );
  }

  Future<void> _openAgentMenu(
    BuildContext anchorContext,
    AcpAgentProfile agent, {
    required String? primaryLabel,
    required VoidCallback? onPrimary,
    required bool canUninstall,
  }) async {
    final renderBox = anchorContext.findRenderObject() as RenderBox?;
    if (renderBox == null || !renderBox.hasSize) return;
    final topLeft = renderBox.localToGlobal(Offset.zero);
    final anchor = topLeft & renderBox.size;
    final palette = context.omniPalette;
    final items = <PopupMenuEntry<_AgentMenuAction>>[
      if (primaryLabel != null && onPrimary != null)
        OmniPopupMenuItem<_AgentMenuAction>(
          key: Key('agent-check-${agent.id}'),
          value: _AgentMenuAction.primaryAction,
          child: Row(
            children: [
              Icon(
                agent.managedAdapter
                    ? LucideIcons.rotateCw
                    : LucideIcons.refreshCw,
                size: 16,
                color: palette.textSecondary,
              ),
              const SizedBox(width: 10),
              Expanded(child: Text(primaryLabel)),
            ],
          ),
        ),
      if (canUninstall)
        OmniPopupMenuItem<_AgentMenuAction>(
          key: Key('agent-uninstall-${agent.id}'),
          value: _AgentMenuAction.uninstall,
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
    ];
    if (items.isEmpty) return;
    final selected = await showOmniMenu<_AgentMenuAction>(
      context: context,
      sourceContext: anchorContext,
      anchor: anchor,
      width: 200,
      items: items,
    );
    if (!mounted || selected == null) return;
    switch (selected) {
      case _AgentMenuAction.primaryAction:
        onPrimary?.call();
      case _AgentMenuAction.uninstall:
        await _uninstall(agent);
    }
  }

  OmniStatusTag _agentStatusTag(AcpAgentProfile agent) {
    OmniStatusTag tag(OmniStatusTone tone, String zh, String en) =>
        OmniStatusTag(label: _text(zh, en), tone: tone);

    final operation = _packageOperations[agent.id];
    if (operation != null) {
      final queued = AgentRuntimeService.queuedAgentIds.contains(agent.id);
      if (operation == AgentPackageOperation.uninstall) {
        return queued
            ? tag(OmniStatusTone.info, '等待卸载', 'Queued for uninstall')
            : tag(OmniStatusTone.info, '卸载中', 'Uninstalling');
      }
      if (_hasUpdate(agent)) {
        return queued
            ? tag(OmniStatusTone.info, '等待升级', 'Update queued')
            : tag(OmniStatusTone.info, '升级中', 'Updating');
      }
      return queued
          ? tag(OmniStatusTone.info, '等待安装', 'Install queued')
          : tag(OmniStatusTone.info, '安装中', 'Installing');
    }
    if (!agent.enabled) {
      return tag(OmniStatusTone.neutral, '已停用', 'Disabled');
    }
    if (_checkingAgentIds.contains(agent.id)) {
      return tag(OmniStatusTone.info, '检测中', 'Checking');
    }
    if (agent.status == 'online') {
      return tag(OmniStatusTone.success, '可用', 'Available');
    }
    final installed = _installationStatus(agent);
    if (installed == false) {
      return agent.managedAdapter
          ? tag(OmniStatusTone.neutral, '未安装', 'Not installed')
          : tag(OmniStatusTone.warning, '未找到启动命令', 'Command not found');
    }
    if (agent.status == 'offline') {
      return tag(OmniStatusTone.error, '启动失败', 'Could not start');
    }
    if (agent.lastCheckError != null) {
      return tag(OmniStatusTone.warning, '检测失败', 'Check failed');
    }
    if (agent.status != 'unchecked') {
      return tag(OmniStatusTone.neutral, '状态未知', 'Unknown status');
    }
    if (agent.id == 'na-cloud') {
      return tag(OmniStatusTone.warning, '连接待检测', 'Connection not checked');
    }
    if (agent.id == 'xiaowan-acp') {
      return tag(OmniStatusTone.warning, '内置 · 待检测', 'Built-in · Untested');
    }
    if (installed == true) {
      return tag(OmniStatusTone.warning, '已安装 · 待验证', 'Installed · Untested');
    }
    if (agent.lastCheckAt != null ||
        agent.packageVersion?.error == 'local_probe_failed') {
      return tag(OmniStatusTone.warning, '检测无结果', 'Check inconclusive');
    }
    return agent.managedAdapter
        ? tag(OmniStatusTone.warning, '安装状态待检测', 'Install not checked')
        : tag(OmniStatusTone.warning, '启动命令待检测', 'Command not checked');
  }

  Widget _buildAgentTile(
    AcpAgentProfile agent, {
    required bool first,
    required bool last,
  }) {
    final palette = context.omniPalette;
    final installed = _installationStatus(agent);
    final isUninstalled = installed == false;
    // Uninstalled optional agents are a normal neutral state, never an error.
    final hasError =
        agent.enabled &&
        !isUninstalled &&
        agent.lastCheckError != null &&
        agent.status != 'online';
    final canTest =
        agent.enabled && (agent.status != 'missing' || agent.managedAdapter);
    final busy =
        _checkingAgentIds.contains(agent.id) ||
        _packageOperations.containsKey(agent.id);
    final canUninstall =
        agent.builtIn &&
        agent.managedAdapter &&
        agent.uninstallable &&
        installed == true;
    final updateAvailable = _hasUpdate(agent);
    final testLabel = agent.managedAdapter
        ? updateAvailable
              ? _text('升级', 'Update')
              : installed == true
              ? _text('重新安装', 'Reinstall')
              : _text('安装', 'Install')
        : _text('重新检测', 'Check again');
    final action = agent.managedAdapter ? _prepare : _test;
    final showInlinePrimaryPill =
        canTest &&
        !busy &&
        (isUninstalled ||
            updateAvailable ||
            agent.status == 'offline' ||
            agent.packageVersion?.error != null ||
            hasError);
    // Tuck low-frequency maintenance ("Reinstall" / "Check again" / "Uninstall")
    // into a quiet overflow menu instead of cluttering the primary list.
    // Built-in core assistants (Xiaowan / Na) stay free of overflow buttons
    // when healthy.
    final menuPrimaryLabel =
        !showInlinePrimaryPill &&
            canTest &&
            agent.id != 'xiaowan-acp' &&
            agent.id != 'na-cloud'
        ? testLabel
        : null;
    final showOverflowMenu =
        !busy && (menuPrimaryLabel != null || canUninstall);
    final showChevron =
        !isUninstalled &&
        (agent.id == 'na-cloud' || agent.configurationAvailable);
    final versionError = !isUninstalled && agent.packageVersion?.error != null;
    final showVersion =
        !busy && (isUninstalled || updateAvailable || versionError);
    String? errorText;
    if (hasError && !busy) {
      errorText = agent.status == 'offline'
          ? _actionError(agent.lastCheckError)
          : formatAgentRuntimeErrorForUser(
              agent.lastCheckError,
              english: _english,
              fallback: '',
            );
    }
    Widget buildTile(VoidCallback? onTap) => _AgentContactTile(
      tileKey: Key('agent-config-${agent.id}'),
      leading: AgentBrandIcon(
        agentId: agent.id,
        size: 32,
        fallbackColor: palette.accentPrimary,
      ),
      title: agent.name,
      statusTag: _agentStatusTag(agent),
      subtitle: !agent.builtIn && agent.description.isNotEmpty
          ? agent.description
          : null,
      detailText: showVersion ? _versionSummary(agent) : null,
      detailIsError: versionError,
      errorText: errorText,
      primaryPillLabel: showInlinePrimaryPill ? testLabel : null,
      primaryPillKey: showInlinePrimaryPill
          ? Key('agent-check-${agent.id}')
          : null,
      primaryPillEmphasized: updateAvailable,
      onPrimaryPill: showInlinePrimaryPill ? () => action(agent) : null,
      moreButtonKey: showOverflowMenu ? Key('agent-more-${agent.id}') : null,
      moreTooltip: _text('更多操作', 'More actions'),
      onMore: showOverflowMenu
          ? (anchorContext) => _openAgentMenu(
              anchorContext,
              agent,
              primaryLabel: menuPrimaryLabel,
              onPrimary: menuPrimaryLabel != null ? () => action(agent) : null,
              canUninstall: canUninstall,
            )
          : null,
      navigationLabel: showChevron ? _text('配置', 'Configure') : null,
      navigationKey: showChevron ? Key('agent-navigation-${agent.id}') : null,
      busy: busy,
      onTap: onTap,
    );
    if ((agent.id != 'na-cloud' && !agent.configurationAvailable) || busy) {
      return buildTile(null);
    }
    final rowShape = RoundedRectangleBorder(
      borderRadius: BorderRadius.vertical(
        top: first ? const Radius.circular(22) : Radius.zero,
        bottom: last ? const Radius.circular(22) : Radius.zero,
      ),
    );
    return OmniOpenContainer(
      key: ValueKey('agent-open-${agent.id}'),
      closedBuilder: (rowContext, open) => Material(
        color: rowContext.omniPalette.surfacePrimary,
        shape: rowShape,
        clipBehavior: Clip.antiAlias,
        child: buildTile(open),
      ),
      onOpen: (source) => _openAgentConfig(agent, source),
    );
  }

  String? _versionSummary(AcpAgentProfile agent) {
    if (!agent.managedAdapter) return null;
    final version = agent.packageVersion;
    if (_installationStatus(agent) == false) {
      final target = version?.targetVersion;
      return agent.enabled && target != null
          ? _text('可安装版本 $target', 'Version $target available')
          : null;
    }
    if (version == null) return _text('版本未检测', 'Version not checked');
    final current = version.installedVersion;
    final prefix = current == null ? '' : '$current · ';
    if (version.error != null) {
      return '$prefix${version.error == 'local_probe_failed' ? _text('无法读取本地版本', 'Could not read installed version') : _text('检查更新失败，点击重试', 'Update check failed; try again')}';
    }
    if (version.updateAvailable) {
      return '$prefix${_text('有新版本', 'Update available')} ${version.targetVersion}';
    }
    if (version.pinned) {
      final upstream = version.latestVersion;
      return '$prefix${_text('版本由应用管理', 'Version managed by the app')}'
          '${upstream != null && upstream != current ? '\n${_text('上游版本', 'Upstream version')} $upstream' : ''}';
    }
    if (current == null) {
      return version.latestVersion == null
          ? null
          : '${_text('最新版本', 'Latest')} ${version.latestVersion}';
    }
    return version.checkedAt == null
        ? current
        : '$current · ${_text('无可用更新', 'No updates')}';
  }

  Widget _buildMaintenanceSettings() {
    final times =
        (_catalog?.agents ?? const <AcpAgentProfile>[])
            .map((agent) => agent.packageVersion?.checkedAt)
            .whereType<int>()
            .toList()
          ..sort();
    final checked = times.isEmpty
        ? null
        : DateTime.fromMillisecondsSinceEpoch(times.last);
    final timeLabel = checked == null
        ? _text('尚未检查更新', 'Updates not checked')
        : '${_text('上次检查', 'Last checked')} ${MaterialLocalizations.of(context).formatShortDate(checked)} '
              '${TimeOfDay.fromDateTime(checked).format(context)}';
    return OmniSettingsGroup(
      title: _text('维护', 'Maintenance'),
      translateTitle: false,
      children: [
        OmniSettingsTile(
          tileKey: const Key('agent-refresh'),
          icon: LucideIcons.refreshCw,
          title: _text('刷新检测', 'Refresh detection'),
          translateText: false,
          showChevron: false,
          trailing: _refreshing ? const _AgentBusyIndicator() : null,
          onTap:
              _refreshing || _checkingUpdates || _packageOperations.isNotEmpty
              ? null
              : () => _load(refresh: true),
        ),
        OmniSettingsTile(
          tileKey: const Key('agent-check-updates'),
          icon: LucideIcons.download,
          title: _checkingUpdates
              ? _text('正在检查', 'Checking')
              : _text('检查更新', 'Check updates'),
          subtitle: timeLabel,
          translateText: false,
          showChevron: false,
          trailing: _checkingUpdates ? const _AgentBusyIndicator() : null,
          onTap:
              _checkingUpdates || _refreshing || _packageOperations.isNotEmpty
              ? null
              : _checkUpdates,
        ),
        if (_updatableAgents.isNotEmpty || _upgradingAll)
          OmniSettingsTile(
            tileKey: const Key('agent-upgrade-all'),
            icon: LucideIcons.arrowUpCircle,
            title:
                '${_text('全部升级', 'Update all')} (${_updatableAgents.length})',
            translateText: false,
            showChevron: false,
            trailing: _upgradingAll ? const _AgentBusyIndicator() : null,
            onTap:
                _checkingUpdates ||
                    _packageOperations.isNotEmpty ||
                    _upgradingAll
                ? null
                : _upgradeAll,
          ),
        if (_catalog?.agents.any(_hasAgentDetails) == true)
          OmniSettingsTile(
            tileKey: const Key('agent-version-details'),
            icon: LucideIcons.info,
            title: _text('版本与能力', 'Versions & capabilities'),
            translateText: false,
            onTap: _showVersionDetails,
          ),
      ],
    );
  }

  bool _hasAgentDetails(AcpAgentProfile agent) =>
      agent.managedAdapter || _capabilitySubtitle(agent) != null;

  void _showVersionDetails() {
    final agents = (_catalog?.agents ?? const <AcpAgentProfile>[])
        .where(_hasAgentDetails)
        .toList();
    showSettingsDetailSheet<void>(
      context: context,
      builder: (context) => SettingsDetailSheet(
        title: _text('版本与能力', 'Versions & capabilities'),
        body: Column(
          mainAxisSize: MainAxisSize.min,
          children: [
            for (var index = 0; index < agents.length; index++) ...[
              OmniSettingsTile(
                title: agents[index].name,
                subtitle:
                    _versionSummary(agents[index]) ??
                    _capabilitySubtitle(agents[index]),
                bottomNote: _versionSummary(agents[index]) == null
                    ? null
                    : _capabilitySubtitle(agents[index]),
                showChevron: false,
                translateText: false,
                padding: const EdgeInsets.symmetric(vertical: 12),
              ),
              if (index < agents.length - 1)
                Divider(
                  height: 1,
                  thickness: 0.65,
                  color: context.omniPalette.borderSubtle,
                ),
            ],
          ],
        ),
      ),
    );
  }

  Widget _buildPluginActionTile(OmniPluginActionItem action) {
    final palette = context.omniPalette;
    final key = _pluginActionKey(action);
    final busy = _busyPluginActionKey == key;
    final disabled = _busyPluginActionKey != null;
    final status = _webActionStatuses[key] ?? AgentWebStatus.unknown;
    final active = status.active;
    final label = action.localizedPresentationValue(
      'label',
      english: _english,
      fallback: action.displayName,
    );
    final description = action.localizedPresentationValue(
      'description',
      english: _english,
      fallback: action.description,
    );
    final statusLabel = switch (status) {
      AgentWebStatus.running => _text('运行中', 'Running'),
      AgentWebStatus.starting => _text('启动中', 'Starting'),
      _ => null,
    };
    return OmniSettingsTile(
      tileKey: Key('plugin-action-$key'),
      icon: LucideIcons.globe2,
      title: label,
      subtitle: description,
      bottomNote: statusLabel,
      translateText: false,
      trailing: busy
          ? const _AgentBusyIndicator()
          : TextButton(
              key: Key(
                active
                    ? 'plugin-action-stop-$key'
                    : 'plugin-action-button-$key',
              ),
              onPressed: disabled
                  ? null
                  : () => active
                        ? _stopPluginAction(action)
                        : _invokePluginAction(action),
              style: TextButton.styleFrom(
                foregroundColor: active
                    ? Theme.of(context).colorScheme.error
                    : palette.accentPrimary,
                minimumSize: const Size(40, 40),
                padding: const EdgeInsets.symmetric(horizontal: 4),
                textStyle: const TextStyle(
                  fontSize: 13,
                  fontWeight: FontWeight.w400,
                ),
              ),
              child: Text(active ? _text('停止', 'Stop') : _text('打开', 'Open')),
            ),
      onTap: disabled ? null : () => _invokePluginAction(action),
    );
  }

  /// Surface the common plugin workflow without exposing a raw capability
  /// dump. The source remains the generic ACP profile capabilities map; this
  /// page does not branch the runtime by vendor.
  String? _capabilitySubtitle(AcpAgentProfile agent) {
    final plugin = agent.capabilities['plugin'];
    if (plugin is! Map || plugin['supported'] != true) return null;
    final authoring = plugin['authoring'] == true;
    final install = plugin['installViaHarness'] == true;
    if (!authoring && !install) return null;
    if (_english) {
      return authoring && install
          ? 'Plugins: create and install through the assistant'
          : authoring
          ? 'Plugins: create through the assistant'
          : 'Plugins: install through the assistant';
    }
    return authoring && install
        ? '插件：可通过助手创建和安装'
        : authoring
        ? '插件：可通过助手创建'
        : '插件：可通过助手安装';
  }
}

class _AddCustomAgentDialog extends StatefulWidget {
  const _AddCustomAgentDialog({required this.english});

  final bool english;

  @override
  State<_AddCustomAgentDialog> createState() => _AddCustomAgentDialogState();
}

class _AddCustomAgentDialogState extends State<_AddCustomAgentDialog> {
  String _name = '';
  String _command = '';
  String _arguments = '';
  String _environment = '';
  bool _enabled = true;

  String _text(String zh, String en) => widget.english ? en : zh;

  void _save() {
    final name = _name.trim();
    final command = _command.trim();
    if (name.isEmpty) {
      showToast(
        _text('名称不能为空', 'Agent name is required'),
        type: ToastType.warning,
      );
      return;
    }
    if (command.isEmpty) {
      showToast(
        _text('启动命令不能为空', 'Agent command is required'),
        type: ToastType.warning,
      );
      return;
    }
    Navigator.of(context).pop(
      AcpAgentProfile(
        id: '',
        name: name,
        command: command,
        arguments: _nonEmptyLines(_arguments),
        environment: _parseEnvironment(_environment),
        enabled: _enabled,
      ),
    );
  }

  @override
  Widget build(BuildContext context) {
    return OmniGlassAlertDialog(
      title: Text(_text('添加自定义 ACP Agent', 'Add custom ACP Agent')),
      content: SizedBox(
        width: 460,
        child: SingleChildScrollView(
          padding: const EdgeInsets.only(top: 8),
          child: Column(
            mainAxisSize: MainAxisSize.min,
            children: [
              TextField(
                onChanged: (value) => _name = value,
                decoration: InputDecoration(
                  labelText: _text('名称', 'Name'),
                  hintText: 'My ACP Agent',
                ),
              ),
              const SizedBox(height: 12),
              TextField(
                onChanged: (value) => _command = value,
                decoration: InputDecoration(
                  labelText: _text('启动命令或路径', 'Command or path'),
                  hintText: '/usr/local/bin/agent',
                ),
              ),
              const SizedBox(height: 12),
              TextField(
                onChanged: (value) => _arguments = value,
                minLines: 2,
                maxLines: 4,
                decoration: InputDecoration(
                  labelText: _text('启动参数（每行一个）', 'Arguments (one per line)'),
                ),
              ),
              const SizedBox(height: 12),
              TextField(
                onChanged: (value) => _environment = value,
                minLines: 3,
                maxLines: 6,
                decoration: InputDecoration(
                  labelText: _text('启动环境变量', 'Launch environment'),
                  hintText: 'KEY=VALUE',
                  helperText: _text(
                    '变量直接传给 Agent，由 Agent 自身决定如何使用。',
                    'Variables are passed directly to the Agent.',
                  ),
                ),
              ),
              const SizedBox(height: 12),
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
          ),
        ),
      ),
      actions: [
        TextButton(
          onPressed: () => Navigator.of(context).pop(),
          child: Text(_text('取消', 'Cancel')),
        ),
        FilledButton(onPressed: _save, child: Text(_text('保存', 'Save'))),
      ],
    );
  }
}

/// Keep the status beside the name when it fits. Give long labels and
/// maintenance actions their own space on compact layouts.
class _AgentContactTile extends StatelessWidget {
  const _AgentContactTile({
    required this.leading,
    required this.title,
    required this.statusTag,
    required this.onTap,
    this.tileKey,
    this.subtitle,
    this.errorText,
    this.detailText,
    this.detailIsError = false,
    this.primaryPillLabel,
    this.primaryPillKey,
    this.primaryPillEmphasized = false,
    this.onPrimaryPill,
    this.moreButtonKey,
    this.moreTooltip,
    this.onMore,
    this.navigationLabel,
    this.navigationKey,
    this.busy = false,
  });

  final Widget leading;
  final String title;
  final OmniStatusTag statusTag;
  final VoidCallback? onTap;
  final Key? tileKey;
  final String? subtitle;
  final String? errorText;
  final String? detailText;
  final bool detailIsError;
  final String? primaryPillLabel;
  final Key? primaryPillKey;
  final bool primaryPillEmphasized;
  final VoidCallback? onPrimaryPill;
  final Key? moreButtonKey;
  final String? moreTooltip;
  final void Function(BuildContext anchorContext)? onMore;
  final String? navigationLabel;
  final Key? navigationKey;
  final bool busy;

  @override
  Widget build(BuildContext context) {
    final palette = context.omniPalette;
    final showPrimaryPill =
        primaryPillLabel != null && onPrimaryPill != null && !busy;
    final showMore = onMore != null && !busy;
    final details = <Widget>[
      if ((subtitle ?? '').isNotEmpty)
        Text(
          subtitle!,
          maxLines: 2,
          overflow: TextOverflow.ellipsis,
          style: TextStyle(
            fontSize: 12,
            height: 1.45,
            color: palette.textSecondary,
          ),
        ),
      if ((detailText ?? '').isNotEmpty)
        Text(
          detailText!,
          style: TextStyle(
            fontSize: 12,
            height: 1.45,
            color: detailIsError
                ? Theme.of(context).colorScheme.error
                : palette.textSecondary,
          ),
        ),
      if ((errorText ?? '').isNotEmpty)
        Text(
          errorText!,
          maxLines: 2,
          overflow: TextOverflow.ellipsis,
          style: TextStyle(
            fontSize: 12,
            height: 1.45,
            color: Theme.of(context).colorScheme.error,
          ),
        ),
    ];
    return Material(
      color: Colors.transparent,
      child: InkWell(
        key: tileKey,
        onTap: onTap,
        child: LayoutBuilder(
          builder: (context, constraints) {
            final largeText = MediaQuery.textScalerOf(context).scale(15) >= 18;
            final twoActions = showMore && navigationLabel != null;
            final compactWidth =
                constraints.maxWidth < (twoActions ? 340 : 300) ||
                (constraints.maxWidth < 380 && largeText);
            final inlinePill = showPrimaryPill && !compactWidth;
            final statusBelow =
                largeText && compactWidth && (twoActions || busy);
            return Padding(
              padding: const EdgeInsets.symmetric(horizontal: 18, vertical: 14),
              child: Column(
                crossAxisAlignment: CrossAxisAlignment.stretch,
                children: [
                  Row(
                    children: [
                      SizedBox(
                        key: ValueKey('agent-avatar-$title'),
                        width: 44,
                        height: 44,
                        child: Center(child: leading),
                      ),
                      const SizedBox(width: 14),
                      Expanded(
                        child: Wrap(
                          spacing: 8,
                          runSpacing: 4,
                          crossAxisAlignment: WrapCrossAlignment.center,
                          children: [
                            Text(
                              title,
                              maxLines: 2,
                              overflow: TextOverflow.ellipsis,
                              style: TextStyle(
                                fontSize: 15,
                                fontWeight: FontWeight.w500,
                                color: palette.textPrimary,
                                height: 1.35,
                              ),
                            ),
                            if (!statusBelow) statusTag,
                          ],
                        ),
                      ),
                      if (busy) ...[
                        const SizedBox(width: 10),
                        const SizedBox.square(
                          dimension: 40,
                          child: Center(child: _AgentBusyIndicator()),
                        ),
                      ] else ...[
                        if (inlinePill) ...[
                          const SizedBox(width: 8),
                          _pillButton(
                            context,
                            key: primaryPillKey,
                            label: primaryPillLabel!,
                            emphasized: primaryPillEmphasized,
                            compact: twoActions,
                            onPressed: onPrimaryPill,
                          ),
                        ],
                        if (showMore)
                          Builder(
                            builder: (buttonContext) => IconButton(
                              key: moreButtonKey,
                              onPressed: () => onMore!(buttonContext),
                              tooltip: moreTooltip,
                              icon: const Icon(LucideIcons.ellipsis, size: 18),
                              style: IconButton.styleFrom(
                                foregroundColor: palette.textTertiary,
                                minimumSize: const Size(38, 44),
                                padding: EdgeInsets.zero,
                                tapTargetSize: MaterialTapTargetSize.padded,
                              ),
                            ),
                          ),
                      ],
                      if (navigationLabel != null)
                        IconButton(
                          key: navigationKey,
                          onPressed: onTap,
                          tooltip: navigationLabel,
                          icon: const Icon(LucideIcons.chevronRight, size: 18),
                          style: IconButton.styleFrom(
                            foregroundColor: palette.textTertiary,
                            minimumSize: const Size(34, 44),
                            padding: EdgeInsets.zero,
                            tapTargetSize: MaterialTapTargetSize.padded,
                          ),
                        ),
                    ],
                  ),
                  if (statusBelow ||
                      details.isNotEmpty ||
                      (showPrimaryPill && !inlinePill))
                    Padding(
                      padding: const EdgeInsets.only(left: 58, top: 6),
                      child: Column(
                        crossAxisAlignment: CrossAxisAlignment.start,
                        children: [
                          if (statusBelow) ...[
                            statusTag,
                            if (details.isNotEmpty) const SizedBox(height: 6),
                          ],
                          ...details,
                          if (showPrimaryPill && !inlinePill) ...[
                            if (statusBelow || details.isNotEmpty)
                              const SizedBox(height: 8),
                            _pillButton(
                              context,
                              key: primaryPillKey,
                              label: primaryPillLabel!,
                              emphasized: primaryPillEmphasized,
                              onPressed: onPrimaryPill,
                            ),
                          ],
                        ],
                      ),
                    ),
                ],
              ),
            );
          },
        ),
      ),
    );
  }

  Widget _pillButton(
    BuildContext context, {
    required String label,
    required Key? key,
    required bool emphasized,
    bool compact = false,
    required VoidCallback? onPressed,
  }) {
    final palette = context.omniPalette;
    final background = emphasized
        ? palette.brandSurface
        : palette.surfaceSecondary;
    final foreground = emphasized ? palette.brandPrimary : palette.textPrimary;
    return FilledButton(
      key: key,
      onPressed: onPressed,
      style: FilledButton.styleFrom(
        elevation: 0,
        shadowColor: Colors.transparent,
        backgroundColor: background,
        foregroundColor: foreground,
        minimumSize: const Size(56, 32),
        padding: EdgeInsets.symmetric(
          horizontal: compact ? 8 : 14,
          vertical: 6,
        ),
        shape: const StadiumBorder(),
        tapTargetSize: MaterialTapTargetSize.padded,
        visualDensity: VisualDensity.compact,
        textStyle: const TextStyle(fontSize: 13, fontWeight: FontWeight.w500),
      ),
      child: Text(label, maxLines: 1, overflow: TextOverflow.ellipsis),
    );
  }
}

class _AgentBusyIndicator extends StatelessWidget {
  const _AgentBusyIndicator();

  @override
  Widget build(BuildContext context) => const SizedBox(
    width: 18,
    height: 18,
    child: CircularProgressIndicator(strokeWidth: 2),
  );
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
