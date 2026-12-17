import 'dart:async';

import 'package:file_picker/file_picker.dart';
import 'package:flutter/material.dart';
import 'package:ui/widgets/omni_adaptive_layout.dart';
import 'package:ui/widgets/omni_segmented_slider.dart';
import 'package:ui/widgets/omni_glass.dart';
import 'package:flutter/rendering.dart' show ScrollCacheExtent;
import 'package:flutter/services.dart';
import 'package:lucide_icons_flutter/lucide_icons.dart';
import 'package:ui/l10n/l10n.dart';
import 'package:ui/services/omnibot_resource_service.dart';
import 'package:ui/services/special_permission.dart';
import 'package:ui/services/workspace_mount_service.dart';
import 'package:ui/theme/theme_context.dart';
import 'package:ui/utils/ui.dart';
import 'package:ui/widgets/common_app_bar.dart';
import 'package:ui/widgets/flclash/page_activity.dart';
import 'package:ui/widgets/settings_section_title.dart';
import 'package:ui/widgets/settings_ui.dart';
import 'package:ui/widgets/omni_circle_button.dart';

class _EnvironmentDefinition {
  const _EnvironmentDefinition({
    required this.id,
    required this.title,
    required this.descriptionKey,
    required this.groupKey,
  });

  final String id;
  final String title;
  final String descriptionKey;
  final String groupKey;
}

class _EnvironmentViewModel {
  const _EnvironmentViewModel({
    required this.definition,
    required this.ready,
    required this.version,
  });

  final _EnvironmentDefinition definition;
  final bool? ready;
  final String? version;
}

const List<_EnvironmentDefinition> _environmentDefinitions =
    <_EnvironmentDefinition>[
      _EnvironmentDefinition(
        id: 'nodejs',
        title: 'nodejs',
        descriptionKey: 'alpineNodeJs',
        groupKey: 'alpineDevEnv',
      ),
      _EnvironmentDefinition(
        id: 'npm',
        title: 'npm',
        descriptionKey: 'alpineNpm',
        groupKey: 'alpineDevEnv',
      ),
      _EnvironmentDefinition(
        id: 'git',
        title: 'git',
        descriptionKey: 'alpineGit',
        groupKey: 'alpineDevEnv',
      ),
      _EnvironmentDefinition(
        id: 'python',
        title: 'python',
        descriptionKey: 'alpinePython',
        groupKey: 'alpineDevEnv',
      ),
      _EnvironmentDefinition(
        id: 'uv',
        title: 'uv',
        descriptionKey: 'alpinePip',
        groupKey: 'alpineDevEnv',
      ),
      _EnvironmentDefinition(
        id: 'pip',
        title: 'pip',
        descriptionKey: 'alpinePipInstall',
        groupKey: 'alpineDevEnv',
      ),
      _EnvironmentDefinition(
        id: 'codex',
        title: 'codex',
        descriptionKey: 'alpineCodex',
        groupKey: 'alpineAiAgent',
      ),
      _EnvironmentDefinition(
        id: 'claude_code',
        title: 'Claude Code',
        descriptionKey: 'alpineClaudeCode',
        groupKey: 'alpineAiAgent',
      ),
      _EnvironmentDefinition(
        id: 'opencode',
        title: 'OpenCode',
        descriptionKey: 'alpineOpenCode',
        groupKey: 'alpineAiAgent',
      ),
      _EnvironmentDefinition(
        id: 'pi',
        title: 'Pi',
        descriptionKey: 'alpinePi',
        groupKey: 'alpineAiAgent',
      ),
      _EnvironmentDefinition(
        id: 'kimi',
        title: 'Kimi Code',
        descriptionKey: 'alpineKimiCode',
        groupKey: 'alpineAiAgent',
      ),
      _EnvironmentDefinition(
        id: 'ssh_client',
        title: 'ssh',
        descriptionKey: 'alpineSshClient',
        groupKey: 'alpineSsh',
      ),
      _EnvironmentDefinition(
        id: 'sshpass',
        title: 'sshpass',
        descriptionKey: 'alpineSshpass',
        groupKey: 'alpineSsh',
      ),
      _EnvironmentDefinition(
        id: 'openssh_server',
        title: 'sshd',
        descriptionKey: 'alpineOpenSshServer',
        groupKey: 'alpineSsh',
      ),
    ];

class TermuxSettingPage extends StatefulWidget {
  const TermuxSettingPage({super.key, this.focusPackageId});

  final String? focusPackageId;

  @override
  State<TermuxSettingPage> createState() => _TermuxSettingPageState();
}

class _TermuxSettingPageState extends State<TermuxSettingPage>
    with WidgetsBindingObserver, FlClashPageLoadMixin {
  bool _isOpeningSetup = false;
  bool _isDetecting = true;
  bool _isRepairingEnvironment = false;
  bool _isDistributionLoading = true;
  bool _isDistributionSwitching = false;
  bool _isDistributionCancelling = false;
  bool _isAutoStartLoading = true;
  bool _isAutoStartBusy = false;
  bool _isMountsLoading = true;
  bool _isMountsBusy = false;
  bool _hasInitializedSelection = false;
  String? _detectError;
  String? _startupInitError;
  int _inventoryRequest = 0;
  int _distributionRequest = 0;
  String? _autoStartError;
  String? _mountsError;
  Map<String, EmbeddedTerminalSetupInventoryItem> _inventory =
      const <String, EmbeddedTerminalSetupInventoryItem>{};
  List<EmbeddedTerminalAutoStartTask> _autoStartTasks =
      const <EmbeddedTerminalAutoStartTask>[];
  List<WorkspaceMountEntry> _workspaceMounts = const <WorkspaceMountEntry>[];
  Set<String> _selectedPackageIds = <String>{};
  EmbeddedTerminalDistribution _selectedDistribution =
      EmbeddedTerminalDistribution.alpine;
  EmbeddedTerminalDistribution? _switchingDistribution;
  StreamSubscription<EmbeddedTerminalInitProgress>?
  _terminalInitProgressSubscription;
  double? _distributionSwitchProgress;
  String? _distributionSwitchStage;

  List<_EnvironmentViewModel> get _items {
    return _environmentDefinitions
        .map((definition) {
          final item = _inventory[definition.id];
          return _EnvironmentViewModel(
            definition: definition,
            ready: item?.ready,
            version: item?.version,
          );
        })
        .toList(growable: false);
  }

  int get _selectedLostCount {
    return _items
        .where(
          (item) =>
              item.ready == false &&
              _selectedPackageIds.contains(item.definition.id),
        )
        .length;
  }

  bool get _canStartSetup =>
      !_isDetecting &&
      !_isDistributionLoading &&
      !_isDistributionSwitching &&
      _detectError == null &&
      _selectedLostCount > 0;

  Color get _pageBackground => context.omniPalette.pageBackground;
  Color get _primaryTextColor => context.omniPalette.textPrimary;
  Color get _secondaryTextColor => context.omniPalette.textSecondary;
  Color get _tertiaryTextColor => context.omniPalette.textTertiary;
  Color get _mutedSurfaceColor => context.omniPalette.surfaceSecondary;

  String get _workspaceMountSectionTitle => context.trLegacy('Workspace 挂载');
  String get _workspaceMountSectionDesc =>
      context.trLegacy('把设备目录连接到工作区，终端和聊天可直接访问。移除挂载不会删除原文件。');
  String get _workspaceMountAddLabel => context.trLegacy('新增挂载');
  String get _workspaceMountEmptyDesc => context.trLegacy('还没有挂载任何宿主目录。');
  String get _workspaceMountPickTitle => context.trLegacy('选择宿主目录');
  String get _workspaceMountAliasTitle => context.trLegacy('挂载名称');
  String get _workspaceMountAliasHint => context.trLegacy('会显示为 `/workspace/<名称>`');
  String get _workspaceMountAliasSave => context.trLegacy('挂载');
  String get _workspaceMountUnmountTitle => context.trLegacy('卸载挂载');
  String _workspaceMountUnmountMessage(String alias) =>
      context.trLegacy('确认卸载 `/workspace/$alias` 吗？原始宿主目录和里面的文件都不会被删除。');
  String _workspaceMountBrokenMessage(String sourcePath) =>
      context.trLegacy('原始目录不存在或当前不可读：$sourcePath');
  String _workspaceMountedToast(String alias) =>
      context.trLegacy('已挂载到 /workspace/$alias');
  String _workspaceUnmountedToast(String alias) =>
      context.trLegacy('已卸载 /workspace/$alias');

  String _resolveL10nKey(String key) {
    // Returns the localized string for a given ARB key.
    final l10n = context.l10n;
    switch (key) {
      case 'alpineNodeJs':
        return l10n.alpineNodeJs;
      case 'alpineNpm':
        return l10n.alpineNpm;
      case 'alpineGit':
        return l10n.alpineGit;
      case 'alpinePython':
        return l10n.alpinePython;
      case 'alpinePip':
        return l10n.alpinePip;
      case 'alpinePipInstall':
        return l10n.alpinePipInstall;
      case 'alpineCodex':
        return l10n.alpineCodex;
      case 'alpineClaudeCode':
        return l10n.alpineClaudeCode;
      case 'alpineOpenCode':
        return l10n.alpineOpenCode;
      case 'alpineKimiCode':
        return l10n.alpineKimiCode;
      case 'alpinePi':
        return l10n.alpinePi;
      case 'alpineSshClient':
        return l10n.alpineSshClient;
      case 'alpineSshpass':
        return l10n.alpineSshpass;
      case 'alpineOpenSshServer':
        return l10n.alpineOpenSshServer;
      case 'alpineDevEnv':
        return l10n.alpineDevEnv;
      case 'alpineAiAgent':
        return l10n.alpineAiAgent;
      case 'alpineSsh':
        return 'SSH';
      default:
        return key;
    }
  }

  @override
  void initState() {
    super.initState();
    WidgetsBinding.instance.addObserver(this);
    _terminalInitProgressSubscription = embeddedTerminalInitProgressStream
        .listen(_handleTerminalInitProgress);
    unawaited(_loadDistributionAndInventory(selectMissingByDefault: true));
    unawaited(_refreshAutoStartTasks());
    unawaited(_refreshWorkspaceMounts());
  }

  @override
  void dispose() {
    WidgetsBinding.instance.removeObserver(this);
    unawaited(_terminalInitProgressSubscription?.cancel());
    super.dispose();
  }

  @override
  void didChangeAppLifecycleState(AppLifecycleState state) {
    if (state == AppLifecycleState.resumed) {
      if (!_isDistributionSwitching) {
        unawaited(_loadDistributionAndInventory());
      }
      unawaited(_refreshAutoStartTasks());
      unawaited(_refreshWorkspaceMounts());
    }
  }

  void _handleTerminalInitProgress(EmbeddedTerminalInitProgress progress) {
    if (!mounted) return;
    if (!_isDistributionSwitching) {
      if (progress.phase == 'ready' || progress.phase == 'error') {
        unawaited(_refreshCompletedDistribution());
      }
      return;
    }
    final switchingDistribution = _switchingDistribution;
    if (progress.distribution != null &&
        progress.distribution != switchingDistribution) {
      return;
    }
    setState(() {
      _distributionSwitchProgress = progress.progress;
      if (progress.message.isNotEmpty) {
        _distributionSwitchStage = context.trLegacy(progress.message.trim());
      }
    });
  }

  Future<void> _refreshCompletedDistribution() async {
    final request = _distributionRequest;
    try {
      // Download readiness precedes verification and selection. Only a completed
      // native request can change the system shown after a notification retry.
      final snapshot = await getEmbeddedTerminalInitSnapshot();
      if (!mounted ||
          _isDistributionSwitching ||
          request != _distributionRequest ||
          !snapshot.completed) {
        return;
      }
      if (snapshot.success == true) {
        if (_startupInitError != null) {
          setState(() {
            _startupInitError = null;
          });
        }
        await _loadDistributionAndInventory(selectMissingByDefault: true);
      } else if (snapshot.success == false &&
          (snapshot.distribution == null ||
              snapshot.distribution == _selectedDistribution)) {
        final rawError = snapshot.error?.trim();
        setState(() {
          _startupInitError = rawError != null && rawError.isNotEmpty
              ? context.trLegacy(rawError)
              : context.trLegacy('内嵌终端环境初始化失败。');
        });
      }
    } catch (_) {
      // An observation failure does not change the selected distribution.
    }
  }

  Future<void> _cancelDistributionSwitch() async {
    if (!_isDistributionSwitching || _isDistributionCancelling) return;
    setState(() {
      _isDistributionCancelling = true;
      _distributionSwitchStage = context.trLegacy('正在取消下载…');
    });
    try {
      await cancelEmbeddedTerminalInit();
    } finally {
      if (mounted) {
        setState(() {
          _isDistributionCancelling = false;
        });
      }
    }
  }

  Future<void> _repairTerminalEnvironment() async {
    if (_isRepairingEnvironment ||
        _isDistributionSwitching ||
        _isDistributionLoading) {
      return;
    }
    setState(() {
      _isRepairingEnvironment = true;
    });
    try {
      final result = await retryEmbeddedTerminalInit();
      if (!mounted) return;
      final success = result['success'] == true;
      if (!success) {
        final rawMsg = (result['message'] as String?)?.trim();
        final localizedMsg = rawMsg != null && rawMsg.isNotEmpty
            ? context.trLegacy(rawMsg)
            : context.trLegacy('修复终端环境失败');
        setState(() {
          _startupInitError = localizedMsg;
        });
        showToast(localizedMsg, type: ToastType.error);
      } else {
        setState(() {
          _startupInitError = null;
        });
        showToast(context.trLegacy('终端环境已修复'));
      }
      await _loadDistributionAndInventory(selectMissingByDefault: true);
    } on PlatformException catch (error) {
      if (!mounted) return;
      final rawMsg = error.message?.trim();
      showToast(
        rawMsg != null && rawMsg.isNotEmpty
            ? context.trLegacy(rawMsg)
            : context.trLegacy('修复终端环境失败'),
        type: ToastType.error,
      );
    } catch (_) {
      if (!mounted) return;
      showToast(context.trLegacy('修复终端环境失败'), type: ToastType.error);
    } finally {
      if (mounted) {
        setState(() {
          _isRepairingEnvironment = false;
        });
      }
    }
  }

  Future<void> _loadDistributionAndInventory({
    bool selectMissingByDefault = false,
  }) async {
    if (!await waitForPageReady()) return;
    if (_isDistributionSwitching) return;
    final request = ++_distributionRequest;
    ++_inventoryRequest;
    try {
      final distribution = await getEmbeddedTerminalDistribution();
      EmbeddedTerminalInitSnapshot? initSnapshot;
      try {
        initSnapshot = await getEmbeddedTerminalInitSnapshot();
      } catch (_) {
        initSnapshot = null;
      }
      if (!await waitForPageReady() || request != _distributionRequest) return;
      final changed = distribution != _selectedDistribution;
      final nextStartupError =
          initSnapshot != null &&
              initSnapshot.completed &&
              initSnapshot.success == false &&
              (initSnapshot.distribution == null ||
                  initSnapshot.distribution == distribution)
          ? (initSnapshot.error?.trim().isNotEmpty == true
                ? context.trLegacy(initSnapshot.error!.trim())
                : context.trLegacy('内嵌终端环境初始化失败。'))
          : null;
      setState(() {
        _selectedDistribution = distribution;
        _isDistributionLoading = false;
        _startupInitError = nextStartupError;
        if (changed) {
          _hasInitializedSelection = false;
          _inventory = const <String, EmbeddedTerminalSetupInventoryItem>{};
          _selectedPackageIds = <String>{};
        }
      });
    } catch (_) {
      if (!await waitForPageReady() || request != _distributionRequest) return;
      setState(() {
        _isDistributionLoading = false;
      });
    }
    await _refreshInventory(selectMissingByDefault: selectMissingByDefault);
  }

  Future<void> _switchDistribution(
    EmbeddedTerminalDistribution distribution,
  ) async {
    if (_isDistributionLoading ||
        _isDistributionSwitching ||
        distribution == _selectedDistribution) {
      return;
    }
    final previous = _selectedDistribution;
    ++_distributionRequest;
    ++_inventoryRequest;
    setState(() {
      _selectedDistribution = distribution;
      _isDistributionSwitching = true;
      _isDistributionCancelling = false;
      _switchingDistribution = distribution;
      _distributionSwitchProgress = null;
      _distributionSwitchStage = context.trLegacy(
          '正在准备 ${distribution == EmbeddedTerminalDistribution.ubuntu ? 'Ubuntu' : 'Alpine'}…');
      _hasInitializedSelection = false;
      _inventory = const <String, EmbeddedTerminalSetupInventoryItem>{};
      _selectedPackageIds = <String>{};
    });
    var switched = false;
    try {
      final saved = await switchEmbeddedTerminalDistribution(distribution);
      if (!mounted) return;
      setState(() {
        _selectedDistribution = saved;
      });
      switched = true;
      showToast(
        context.trLegacy(
            '终端系统已切换为 ${saved == EmbeddedTerminalDistribution.ubuntu ? 'Ubuntu' : 'Alpine'}'),
      );
    } on PlatformException catch (error) {
      if (!mounted) return;
      setState(() {
        _selectedDistribution = previous;
      });
      final rawMessage = error.message?.trim();
      showToast(
        rawMessage != null && rawMessage.isNotEmpty
            ? context.trLegacy(rawMessage)
            : context.trLegacy('切换终端系统失败'),
        type: ToastType.error,
      );
    } catch (_) {
      if (!mounted) return;
      setState(() {
        _selectedDistribution = previous;
      });
      showToast(
        context.trLegacy('切换终端系统失败'),
        type: ToastType.error,
      );
    } finally {
      if (mounted) {
        setState(() {
          _isDistributionSwitching = false;
          _isDistributionCancelling = false;
          _switchingDistribution = null;
          _distributionSwitchProgress = null;
          _distributionSwitchStage = null;
        });
      }
    }
    // The native switch has finished. Component detection has its own loading
    // state and must not keep a completed or failed download cancellable.
    if (!mounted) return;
    await _refreshInventory(selectMissingByDefault: switched);
    if (switched && mounted) {
      await _refreshAutoStartTasks();
    }
  }

  Future<void> _refreshInventory({bool selectMissingByDefault = false}) async {
    final request = ++_inventoryRequest;
    final distribution = _selectedDistribution;
    bool isCurrent() =>
        mounted &&
        request == _inventoryRequest &&
        distribution == _selectedDistribution;
    if (!await waitForPageReady() || !isCurrent()) return;
    if (mounted) {
      setState(() {
        _isDetecting = true;
        _detectError = null;
        _inventory = const {};
      });
    }
    try {
      final inventory = await getEmbeddedTerminalSetupInventory();
      final nextSelected = <String>{};
      final focusPackageId = widget.focusPackageId?.trim();
      final shouldSelectMissing =
          selectMissingByDefault || !_hasInitializedSelection;
      for (final definition in _environmentDefinitions) {
        final item = inventory.packages[definition.id];
        if (item?.ready != false) {
          continue;
        }
        if (_selectedPackageIds.contains(definition.id) ||
            shouldSelectMissing ||
            focusPackageId == definition.id) {
          nextSelected.add(definition.id);
        }
      }
      if (!await waitForPageReady() || !isCurrent()) {
        return;
      }
      setState(() {
        _inventory = inventory.packages;
        _selectedPackageIds = nextSelected;
        _hasInitializedSelection = true;
        _isDetecting = false;
      });
    } on PlatformException catch (e) {
      if (!await waitForPageReady() || !isCurrent()) {
        return;
      }
      final rawError = e.message?.trim();
      setState(() {
        _inventory = const <String, EmbeddedTerminalSetupInventoryItem>{};
        _selectedPackageIds = <String>{};
        _hasInitializedSelection = true;
        _isDetecting = false;
        _detectError = rawError != null && rawError.isNotEmpty
            ? context.trLegacy(rawError)
            : context.l10n.alpineDetectFailed;
      });
    } catch (_) {
      if (!await waitForPageReady() || !isCurrent()) {
        return;
      }
      setState(() {
        _inventory = const <String, EmbeddedTerminalSetupInventoryItem>{};
        _selectedPackageIds = <String>{};
        _hasInitializedSelection = true;
        _isDetecting = false;
        _detectError = context.l10n.alpineDetectFailed;
      });
    }
  }

  Future<void> _refreshAutoStartTasks() async {
    if (!await waitForPageReady()) return;
    if (mounted) {
      setState(() {
        _isAutoStartLoading = true;
        _autoStartError = null;
      });
    }
    try {
      final tasks = await getEmbeddedTerminalAutoStartTasks();
      if (!await waitForPageReady()) {
        return;
      }
      setState(() {
        _autoStartTasks = tasks.tasks;
        _isAutoStartLoading = false;
      });
    } on PlatformException catch (e) {
      if (!await waitForPageReady()) {
        return;
      }
      setState(() {
        _autoStartTasks = const <EmbeddedTerminalAutoStartTask>[];
        _isAutoStartLoading = false;
        _autoStartError = e.message ?? context.l10n.alpineBootTasksLoadFailed;
      });
    } catch (_) {
      if (!await waitForPageReady()) {
        return;
      }
      setState(() {
        _autoStartTasks = const <EmbeddedTerminalAutoStartTask>[];
        _isAutoStartLoading = false;
        _autoStartError = context.l10n.alpineBootTasksLoadFailed;
      });
    }
  }

  Future<void> _refreshWorkspaceMounts() async {
    if (!await waitForPageReady()) return;
    if (mounted) {
      setState(() {
        _isMountsLoading = true;
        _mountsError = null;
      });
    }
    try {
      final mounts = await WorkspaceMountService.listMountedDirectories();
      if (!await waitForPageReady()) {
        return;
      }
      setState(() {
        _workspaceMounts = mounts;
        _isMountsLoading = false;
      });
    } catch (error) {
      if (!await waitForPageReady()) {
        return;
      }
      setState(() {
        _workspaceMounts = const <WorkspaceMountEntry>[];
        _isMountsLoading = false;
        _mountsError = error.toString();
      });
    }
  }

  Future<void> _pickAndMountWorkspaceDirectory() async {
    if (_isMountsBusy) {
      return;
    }
    try {
      await OmnibotResourceService.ensureWorkspacePathsLoaded();
      final selectedDirectoryPath = await FilePicker.getDirectoryPath(
        dialogTitle: _workspaceMountPickTitle,
      );
      if (!mounted ||
          selectedDirectoryPath == null ||
          selectedDirectoryPath.trim().isEmpty) {
        return;
      }
      final suggestedAlias = WorkspaceMountService.suggestUniqueAlias(
        selectedDirectoryPath,
        rootPath: OmnibotResourceService.rootPath,
      );
      final alias = (await AppDialog.input(
        context,
        title: _workspaceMountAliasTitle,
        hintText: _workspaceMountAliasHint,
        initialValue: suggestedAlias,
        confirmText: _workspaceMountAliasSave,
        cancelText: context.trLegacy('取消'),
      ))?.trim();
      if (!mounted || alias == null) {
        return;
      }
      final aliasValidationError = WorkspaceMountService.validateAlias(alias);
      if (aliasValidationError != null) {
        showToast(aliasValidationError, type: ToastType.warning);
        return;
      }
      setState(() {
        _isMountsBusy = true;
      });
      final mountedEntry = await WorkspaceMountService.mountDirectory(
        sourcePath: selectedDirectoryPath,
        alias: alias,
      );
      await _refreshWorkspaceMounts();
      if (!mounted) return;
      showToast(_workspaceMountedToast(mountedEntry.alias));
    } catch (error) {
      if (!mounted) {
        return;
      }
      showToast(error.toString(), type: ToastType.error);
    } finally {
      if (mounted) {
        setState(() {
          _isMountsBusy = false;
        });
      }
    }
  }

  Future<void> _unmountWorkspaceDirectory(WorkspaceMountEntry entry) async {
    if (_isMountsBusy) {
      return;
    }
    final confirmed = await AppDialog.confirm(
      context,
      title: _workspaceMountUnmountTitle,
      content: _workspaceMountUnmountMessage(entry.alias),
      cancelText: context.trLegacy('取消'),
      confirmText: context.trLegacy('卸载'),
    );
    if (confirmed != true || _isMountsBusy) {
      return;
    }
    setState(() {
      _isMountsBusy = true;
    });
    try {
      await WorkspaceMountService.unmountDirectory(entry);
      await _refreshWorkspaceMounts();
      if (!mounted) return;
      showToast(_workspaceUnmountedToast(entry.alias));
    } catch (error) {
      if (!mounted) {
        return;
      }
      showToast(error.toString(), type: ToastType.error);
    } finally {
      if (mounted) {
        setState(() {
          _isMountsBusy = false;
        });
      }
    }
  }

  Future<void> _handleOpenSetupPage() async {
    if (_isOpeningSetup || !_canStartSetup) {
      return;
    }
    final configOpenFailedMessage = context.l10n.alpineConfigOpenFailed;
    setState(() {
      _isOpeningSetup = true;
    });
    try {
      await openNativeTerminal(
        openSetup: true,
        setupPackageIds: _selectedPackageIds.toList(growable: false),
      );
    } on PlatformException catch (e) {
      showToast(e.message ?? configOpenFailedMessage, type: ToastType.error);
    } catch (_) {
      showToast(configOpenFailedMessage, type: ToastType.error);
    } finally {
      if (mounted) {
        setState(() {
          _isOpeningSetup = false;
        });
      }
    }
  }

  Future<void> _openAutoStartTaskDialog({
    EmbeddedTerminalAutoStartTask? task,
  }) async {
    final saveFailedMessage = context.l10n.alpineBootTaskSaveFailed;
    final addedMessage = context.l10n.alpineBootTaskAdded;
    final updatedMessage = context.l10n.alpineBootTaskUpdated;
    final formResult = await showOmniGlassCardSheet<_AutoStartTaskFormResult>(
      context: context,
      builder: (dialogContext) => _AutoStartTaskDialog(task: task),
    );
    if (formResult == null || _isAutoStartBusy) {
      return;
    }
    setState(() {
      _isAutoStartBusy = true;
    });
    try {
      await saveEmbeddedTerminalAutoStartTask(
        id: task?.id,
        name: formResult.name,
        command: formResult.command,
        workingDirectory: formResult.workingDirectory,
        enabled: formResult.enabled,
      );
      await _refreshAutoStartTasks();
      if (!mounted) return;
      showToast(task == null ? addedMessage : updatedMessage);
    } on PlatformException catch (e) {
      showToast(e.message ?? saveFailedMessage, type: ToastType.error);
    } catch (_) {
      showToast(saveFailedMessage, type: ToastType.error);
    } finally {
      if (mounted) {
        setState(() {
          _isAutoStartBusy = false;
        });
      }
    }
  }

  Future<void> _toggleAutoStartTask(
    EmbeddedTerminalAutoStartTask task,
    bool enabled,
  ) async {
    if (_isAutoStartBusy) {
      return;
    }
    final updateFailedMessage = context.l10n.alpineBootTaskUpdateFailed;
    final enabledMessage = context.l10n.alpineBootEnabled;
    final disabledMessage = context.l10n.alpineBootDisabled;
    setState(() {
      _isAutoStartBusy = true;
    });
    try {
      await saveEmbeddedTerminalAutoStartTask(
        id: task.id,
        name: task.name,
        command: task.command,
        workingDirectory: task.workingDirectory,
        enabled: enabled,
      );
      await _refreshAutoStartTasks();
      if (!mounted) return;
      showToast(enabled ? enabledMessage : disabledMessage);
    } on PlatformException catch (e) {
      showToast(e.message ?? updateFailedMessage, type: ToastType.error);
    } catch (_) {
      showToast(updateFailedMessage, type: ToastType.error);
    } finally {
      if (mounted) {
        setState(() {
          _isAutoStartBusy = false;
        });
      }
    }
  }

  Future<void> _deleteAutoStartTask(EmbeddedTerminalAutoStartTask task) async {
    if (_isAutoStartBusy) {
      return;
    }
    final deleteFailedMessage = context.l10n.alpineBootTaskDeleteFailed;
    final deletedMessage = context.l10n.alpineBootTaskDeleted;
    final confirmed = await AppDialog.confirm(
      context,
      title: context.l10n.alpineDeleteBootTask,
      content: context.l10n.alpineDeleteBootTaskMsg(task.name),
      cancelText: context.trLegacy('取消'),
      confirmText: context.trLegacy('删除'),
    );
    if (confirmed != true || _isAutoStartBusy) {
      return;
    }
    setState(() {
      _isAutoStartBusy = true;
    });
    try {
      await deleteEmbeddedTerminalAutoStartTask(task.id);
      await _refreshAutoStartTasks();
      if (!mounted) return;
      showToast(deletedMessage);
    } on PlatformException catch (e) {
      showToast(e.message ?? deleteFailedMessage, type: ToastType.error);
    } catch (_) {
      showToast(deleteFailedMessage, type: ToastType.error);
    } finally {
      if (mounted) {
        setState(() {
          _isAutoStartBusy = false;
        });
      }
    }
  }

  Future<void> _runAutoStartTask(EmbeddedTerminalAutoStartTask task) async {
    if (_isAutoStartBusy) {
      return;
    }
    setState(() {
      _isAutoStartBusy = true;
    });
    try {
      final result = await runEmbeddedTerminalAutoStartTask(task.id);
      await _refreshAutoStartTasks();
      if (!mounted) return;
      showToast(
        result.message.isNotEmpty
            ? result.message
            : context.l10n.alpineCommandSent,
      );
    } on PlatformException catch (e) {
      showToast(
        e.message ?? context.l10n.alpineStartFailed,
        type: ToastType.error,
      );
    } catch (_) {
      showToast(context.l10n.alpineStartFailed, type: ToastType.error);
    } finally {
      if (mounted) {
        setState(() {
          _isAutoStartBusy = false;
        });
      }
    }
  }

  void _togglePackage(String packageId, bool? value) {
    setState(() {
      if (value == true) {
        _selectedPackageIds = <String>{..._selectedPackageIds, packageId};
      } else {
        _selectedPackageIds = _selectedPackageIds
            .where((id) => id != packageId)
            .toSet();
      }
    });
  }

  @override
  Widget build(BuildContext context) {
    final groupedItems = <String, List<_EnvironmentViewModel>>{};
    for (final item in _items) {
      final group = _resolveL10nKey(item.definition.groupKey);
      groupedItems.putIfAbsent(group, () => <_EnvironmentViewModel>[]);
      groupedItems[group]!.add(item);
    }

    final visibleError = _detectError ?? _startupInitError;
    final sections = <Widget Function()>[
      _buildDistributionCard,
      _buildIntroCard,
      if (visibleError != null)
        () => _buildErrorCard(
          visibleError,
          onRepair: _repairTerminalEnvironment,
          repairBusy: _isRepairingEnvironment,
        ),
      for (final entry in groupedItems.entries)
        () => OmniSettingsGroup(
          title: entry.key,
          dividerIndent: 54,
          dividerEndIndent: 18,
          children: entry.value.map(_buildEnvironmentTile).toList(),
        ),
      () => SizedBox(
        width: double.infinity,
        child: FilledButton.icon(
          onPressed: _canStartSetup && !_isOpeningSetup
              ? _handleOpenSetupPage
              : null,
          icon: _isOpeningSetup
              ? SizedBox(
                  width: 18,
                  height: 18,
                  child: CircularProgressIndicator(
                    strokeWidth: 2.2,
                    color: Theme.of(context).colorScheme.onPrimary,
                  ),
                )
              : const Icon(LucideIcons.squareTerminal),
          label: Text(
            _isDetecting
                ? context.l10n.alpineDetecting
                : _selectedLostCount > 0
                ? context.l10n.alpineStartConfig(_selectedLostCount)
                : context.l10n.alpineAllReady,
          ),
        ),
      ),
      _buildAutoStartSection,
      _buildWorkspaceMountSection,
    ];

    return Scaffold(
      extendBodyBehindAppBar: true,
      backgroundColor: _pageBackground,
      appBar: CommonAppBar(
        title: context.l10n.settingsAlpineTitle,
        primary: true,
        frostedBackdrop: true,
      ),
      body: Builder(
        builder: (bodyContext) => OmniContentWidth(
          child: SafeArea(
            top: false,
            bottom: false,
            child: RefreshIndicator(
              edgeOffset: MediaQuery.paddingOf(bodyContext).top,
              onRefresh: () async {
                if (_isDistributionSwitching || _isDistributionLoading) return;
                await _refreshInventory();
                await _refreshAutoStartTasks();
              },
              child: ListView.separated(
                scrollCacheExtent: const ScrollCacheExtent.pixels(0),
                padding: edgeToEdgeScrollPadding(
                  bodyContext,
                  const EdgeInsets.fromLTRB(16, 16, 16, 24),
                  includeTop: true,
                ),
                itemCount: sections.length,
                separatorBuilder: (context, index) => const SizedBox(height: 28),
                itemBuilder: (context, index) => sections[index](),
              ),
            ),
          ),
        ),
      ),
    );
  }

  Widget _buildDistributionCard() {
    final busy = _isDistributionLoading || _isDistributionSwitching;
    return _buildSectionCard(
      title: context.trLegacy('终端系统'),
      child: Column(
        crossAxisAlignment: CrossAxisAlignment.start,
        children: [
          Text(
            context.trLegacy('选择终端与 Agent 共用的 Linux 系统。'),
            style: TextStyle(
              color: _secondaryTextColor,
              fontSize: 13,
              fontWeight: FontWeight.w500,
              height: 1.6,
            ),
          ),
          const SizedBox(height: 14),
          SizedBox(
            width: double.infinity,
            child: OmniSegmentedSlider<EmbeddedTerminalDistribution>(
              keyPrefix: 'terminal-distribution',
              value: _selectedDistribution,
              options: const [
                OmniSegmentedOption(
                  value: EmbeddedTerminalDistribution.alpine,
                  label: 'Alpine',
                ),
                OmniSegmentedOption(
                  value: EmbeddedTerminalDistribution.ubuntu,
                  label: 'Ubuntu',
                ),
              ],
              onChanged: busy
                  ? null
                  : (distribution) =>
                        unawaited(_switchDistribution(distribution)),
            ),
          ),
          if (busy) ...[
            const SizedBox(height: 12),
            LinearProgressIndicator(
              minHeight: 2,
              value: _isDistributionSwitching
                  ? _distributionSwitchProgress
                  : null,
            ),
            if (_isDistributionSwitching) ...[
              const SizedBox(height: 8),
              Row(
                crossAxisAlignment: CrossAxisAlignment.center,
                children: [
                  Expanded(
                    child: Text(
                      _distributionSwitchStage ??
                          context.trLegacy('正在准备终端系统…'),
                      style: TextStyle(
                        color: _secondaryTextColor,
                        fontSize: 12,
                        fontWeight: FontWeight.w500,
                      ),
                    ),
                  ),
                  const SizedBox(width: 8),
                  TextButton(
                    onPressed: _isDistributionCancelling
                        ? null
                        : () => unawaited(_cancelDistributionSwitch()),
                    child: Text(context.trLegacy('取消下载')),
                  ),
                ],
              ),
            ],
          ],
        ],
      ),
    );
  }

  Widget _buildIntroCard() {
    final readyCount = _items.where((item) => item.ready == true).length;
    return Padding(
      padding: const EdgeInsets.symmetric(horizontal: 18),
      child: Row(
        children: [
          Expanded(
            child: Column(
              crossAxisAlignment: CrossAxisAlignment.start,
              children: [
                Text(
                  context.l10n.alpineEnvConfig,
                  style: TextStyle(
                    fontSize: 17,
                    fontWeight: FontWeight.w600,
                    color: _primaryTextColor,
                  ),
                ),
                const SizedBox(height: 6),
                Text(
                  _isDetecting
                      ? context.l10n.alpineDetectingDesc
                      : _detectError != null ||
                            _items.any((item) => item.ready == null)
                      ? context.trLegacy('检测未完成，请重新检测以确认组件状态。')
                      : context.l10n.alpineReadyCount(
                          readyCount,
                          _items.length,
                        ),
                  style: TextStyle(
                    color: _secondaryTextColor,
                    fontSize: 12,
                    height: 1.45,
                  ),
                ),
              ],
            ),
          ),
          OmniCircleButton(
            tooltip: context.trLegacy('刷新'),
            onPressed: _isDetecting ||
                    _isDistributionSwitching ||
                    _isRepairingEnvironment
                ? null
                : () => _refreshInventory(),
            icon: LucideIcons.refreshCw,
          ),
        ],
      ),
    );
  }

  Widget _buildWorkspaceMountSection() {
    return _buildSectionCard(
      title: _workspaceMountSectionTitle,
      child: Column(
        crossAxisAlignment: CrossAxisAlignment.start,
        children: [
          Text(
            _workspaceMountSectionDesc,
            style: TextStyle(
              color: _secondaryTextColor,
              fontSize: 13,
              fontWeight: FontWeight.w500,
              height: 1.6,
            ),
          ),
          const SizedBox(height: 14),
          SizedBox(
            width: double.infinity,
            child: OutlinedButton.icon(
              onPressed: _isMountsBusy ? null : _pickAndMountWorkspaceDirectory,
              icon: _isMountsBusy
                  ? const SizedBox(
                      width: 18,
                      height: 18,
                      child: CircularProgressIndicator(strokeWidth: 2.2),
                    )
                  : const Icon(LucideIcons.folderPlus),
              label: Text(_workspaceMountAddLabel),
            ),
          ),
          const SizedBox(height: 14),
          if (_mountsError != null) ...[
            _buildErrorCard(_mountsError!),
          ] else if (_isMountsLoading) ...[
            const Center(
              child: Padding(
                padding: EdgeInsets.symmetric(vertical: 16),
                child: CircularProgressIndicator(strokeWidth: 2.2),
              ),
            ),
          ] else if (_workspaceMounts.isEmpty) ...[
            Padding(
              padding: const EdgeInsets.symmetric(vertical: 8),
              child: Text(
                _workspaceMountEmptyDesc,
                style: TextStyle(
                  color: _tertiaryTextColor,
                  fontSize: 12,
                  height: 1.5,
                ),
              ),
            ),
          ] else ...[
            for (int index = 0; index < _workspaceMounts.length; index++) ...[
              _buildWorkspaceMountTile(_workspaceMounts[index]),
              if (index != _workspaceMounts.length - 1)
                const Divider(height: 20, thickness: 0.6),
            ],
          ],
        ],
      ),
    );
  }

  Widget _buildErrorCard(
    String message, {
    Future<void> Function()? onRepair,
    bool repairBusy = false,
  }) {
    final colors = Theme.of(context).colorScheme;
    return Container(
      width: double.infinity,
      padding: const EdgeInsets.all(14),
      decoration: BoxDecoration(
        color: colors.errorContainer,
        borderRadius: BorderRadius.circular(14),
        border: Border.all(color: colors.error.withValues(alpha: 0.22)),
      ),
      child: Column(
        crossAxisAlignment: CrossAxisAlignment.start,
        children: [
          Text(
            message,
            style: TextStyle(
              color: colors.onErrorContainer,
              fontSize: 13,
              fontWeight: FontWeight.w600,
              height: 1.5,
            ),
          ),
          if (onRepair != null) ...[
            const SizedBox(height: 10),
            Align(
              alignment: Alignment.centerRight,
              child: TextButton.icon(
                key: const ValueKey('terminal-environment-repair-button'),
                onPressed: repairBusy ? null : () => unawaited(onRepair()),
                icon: repairBusy
                    ? SizedBox(
                        width: 14,
                        height: 14,
                        child: CircularProgressIndicator(
                          strokeWidth: 2,
                          color: colors.onErrorContainer,
                        ),
                      )
                    : Icon(
                        LucideIcons.wrench,
                        size: 16,
                        color: colors.onErrorContainer,
                      ),
                label: Text(
                  repairBusy
                      ? context.trLegacy('正在修复终端环境…')
                      : context.trLegacy('修复环境'),
                  style: TextStyle(
                    color: colors.onErrorContainer,
                    fontWeight: FontWeight.w700,
                  ),
                ),
              ),
            ),
          ],
        ],
      ),
    );
  }

  Widget _buildWorkspaceMountTile(WorkspaceMountEntry entry) {
    final stateLabel = entry.isBroken
        ? context.trLegacy('异常')
        : context.trLegacy('已挂载');
    final stateBackground = entry.isBroken
        ? const Color(0xFFFFF7ED)
        : context.omniPalette.surfaceSecondary;
    final stateForeground = entry.isBroken
        ? const Color(0xFFC2410C)
        : context.omniPalette.textSecondary;
    return Column(
      crossAxisAlignment: CrossAxisAlignment.start,
      children: [
        Row(
          crossAxisAlignment: CrossAxisAlignment.start,
          children: [
            Expanded(
              child: Column(
                crossAxisAlignment: CrossAxisAlignment.start,
                children: [
                  Text(
                    entry.shellPath,
                    style: TextStyle(
                      color: _primaryTextColor,
                      fontSize: 15,
                      fontWeight: FontWeight.w700,
                    ),
                  ),
                  const SizedBox(height: 6),
                  Text(
                    entry.sourcePath,
                    style: TextStyle(
                      color: _secondaryTextColor,
                      fontSize: 12,
                      fontWeight: FontWeight.w500,
                      height: 1.5,
                    ),
                  ),
                  if (entry.isBroken) ...[
                    const SizedBox(height: 6),
                    Text(
                      _workspaceMountBrokenMessage(entry.sourcePath),
                      style: const TextStyle(
                        color: Color(0xFFC2410C),
                        fontSize: 11,
                        fontWeight: FontWeight.w600,
                        height: 1.5,
                      ),
                    ),
                  ],
                ],
              ),
            ),
            const SizedBox(width: 10),
            Column(
              crossAxisAlignment: CrossAxisAlignment.end,
              children: [
                _buildLegendTag(
                  label: stateLabel,
                  backgroundColor: stateBackground,
                  foregroundColor: stateForeground,
                  darkBackgroundColor: context.omniPalette.surfaceSecondary,
                  darkForegroundColor: entry.isBroken
                      ? const Color(0xFFE7D2B6)
                      : context.omniPalette.textSecondary,
                ),
                const SizedBox(height: 10),
                TextButton.icon(
                  onPressed: _isMountsBusy
                      ? null
                      : () => _unmountWorkspaceDirectory(entry),
                  icon: const Icon(LucideIcons.unlink, size: 18),
                  label: Text(context.trLegacy('卸载')),
                ),
              ],
            ),
          ],
        ),
      ],
    );
  }

  Widget _buildAutoStartSection() {
    return _buildSectionCard(
      title: context.l10n.alpineBootTasks,
      child: Column(
        crossAxisAlignment: CrossAxisAlignment.start,
        children: [
          Text(
            context.l10n.alpineBootTasksDesc,
            style: TextStyle(
              color: _secondaryTextColor,
              fontSize: 13,
              fontWeight: FontWeight.w500,
              height: 1.6,
            ),
          ),
          const SizedBox(height: 14),
          Row(
            children: [
              Expanded(
                child: OutlinedButton.icon(
                  onPressed: _isAutoStartBusy
                      ? null
                      : () => _openAutoStartTaskDialog(),
                  icon: const Icon(LucideIcons.plus),
                  label: Text(context.l10n.alpineAddTask),
                ),
              ),
              const SizedBox(width: 10),
              Expanded(
                child: OutlinedButton.icon(
                  onPressed: _isAutoStartBusy
                      ? null
                      : () => openNativeTerminal(),
                  icon: const Icon(LucideIcons.squareTerminal),
                  label: Text(context.l10n.alpineOpenTerminal),
                ),
              ),
            ],
          ),
          const SizedBox(height: 14),
          if (_autoStartError != null) ...[
            _buildErrorCard(_autoStartError!),
          ] else if (_isAutoStartLoading) ...[
            const Center(
              child: Padding(
                padding: EdgeInsets.symmetric(vertical: 16),
                child: CircularProgressIndicator(strokeWidth: 2.2),
              ),
            ),
          ] else if (_autoStartTasks.isEmpty) ...[
            Padding(
              padding: const EdgeInsets.symmetric(vertical: 8),
              child: Text(
                context.l10n.alpineNoTasksDesc,
                style: TextStyle(
                  color: _tertiaryTextColor,
                  fontSize: 12,
                  height: 1.5,
                ),
              ),
            ),
          ] else ...[
            for (int index = 0; index < _autoStartTasks.length; index++) ...[
              _buildAutoStartTaskTile(_autoStartTasks[index]),
              if (index != _autoStartTasks.length - 1)
                const Divider(height: 20, thickness: 0.6),
            ],
          ],
        ],
      ),
    );
  }

  Widget _buildAutoStartTaskTile(EmbeddedTerminalAutoStartTask task) {
    final workingDirectory = task.workingDirectory?.trim();
    return Column(
      crossAxisAlignment: CrossAxisAlignment.start,
      children: [
        Row(
          crossAxisAlignment: CrossAxisAlignment.start,
          children: [
            Expanded(
              child: Column(
                crossAxisAlignment: CrossAxisAlignment.start,
                children: [
                  Text(
                    task.name,
                    style: TextStyle(
                      color: _primaryTextColor,
                      fontSize: 15,
                      fontWeight: FontWeight.w700,
                    ),
                  ),
                  const SizedBox(height: 8),
                  Wrap(
                    spacing: 8,
                    runSpacing: 8,
                    children: [
                      _buildLegendTag(
                        label: task.enabled
                            ? context.l10n.alpineBootOnAppOpen
                            : context.l10n.alpineNotEnabled,
                        backgroundColor: context.omniPalette.surfaceSecondary,
                        foregroundColor: task.enabled
                            ? context.omniPalette.textPrimary
                            : context.omniPalette.textSecondary,
                        darkBackgroundColor:
                            context.omniPalette.surfaceSecondary,
                        darkForegroundColor: task.enabled
                            ? context.omniPalette.textPrimary
                            : context.omniPalette.textSecondary,
                      ),
                      _buildLegendTag(
                        label: task.running
                            ? context.trLegacy('运行中')
                            : context.trLegacy('空闲'),
                        backgroundColor: task.running
                            ? const Color(0xFFE8F7EE)
                            : context.omniPalette.surfaceSecondary,
                        foregroundColor: task.running
                            ? const Color(0xFF17803D)
                            : context.omniPalette.textSecondary,
                        darkBackgroundColor: task.running
                            ? Color.lerp(
                                context.omniPalette.surfaceSecondary,
                                const Color(0xFF72A778),
                                0.22,
                              )
                            : context.omniPalette.surfaceSecondary,
                        darkForegroundColor: task.running
                            ? const Color(0xFFD6E7D6)
                            : context.omniPalette.textSecondary,
                      ),
                    ],
                  ),
                ],
              ),
            ),
            OmniSettingsSwitch(
              value: task.enabled,
              enabled: !_isAutoStartBusy,
              onToggle: (value) => _toggleAutoStartTask(task, value),
            ),
          ],
        ),
        const SizedBox(height: 10),
        Container(
          width: double.infinity,
          padding: const EdgeInsets.all(12),
          decoration: BoxDecoration(
            color: _mutedSurfaceColor,
            borderRadius: BorderRadius.circular(12),
            border: Border.all(color: context.omniPalette.borderSubtle),
          ),
          child: Column(
            crossAxisAlignment: CrossAxisAlignment.start,
            children: [
              Text(
                task.command,
                style: TextStyle(
                  color: _primaryTextColor,
                  fontSize: 12,
                  fontWeight: FontWeight.w600,
                  height: 1.6,
                ),
              ),
              if (workingDirectory != null && workingDirectory.isNotEmpty) ...[
                const SizedBox(height: 8),
                Text(
                  context.l10n.alpineWorkDirValue(workingDirectory),
                  style: TextStyle(
                    color: _secondaryTextColor,
                    fontSize: 11,
                    fontWeight: FontWeight.w600,
                  ),
                ),
              ],
            ],
          ),
        ),
        const SizedBox(height: 10),
        Wrap(
          spacing: 4,
          children: [
            TextButton.icon(
              onPressed: _isAutoStartBusy
                  ? null
                  : () => _runAutoStartTask(task),
              icon: const Icon(LucideIcons.play, size: 18),
              label: Text(
                task.running
                    ? context.l10n.alpineRunning
                    : context.l10n.alpineStartNow,
              ),
            ),
            TextButton.icon(
              onPressed: _isAutoStartBusy
                  ? null
                  : () => _openAutoStartTaskDialog(task: task),
              icon: const Icon(LucideIcons.pencil, size: 18),
              label: Text(context.l10n.alpineEdit),
            ),
            TextButton.icon(
              onPressed: _isAutoStartBusy
                  ? null
                  : () => _deleteAutoStartTask(task),
              icon: const Icon(LucideIcons.trash2, size: 18),
              label: Text(context.trLegacy('删除')),
            ),
          ],
        ),
      ],
    );
  }

  Widget _buildEnvironmentTile(_EnvironmentViewModel item) {
    final ready = item.ready == true;
    final unknown = item.ready == null;
    final selected = _selectedPackageIds.contains(item.definition.id);
    final canToggle = !_isDetecting && !unknown && !_isDistributionSwitching;
    final versionText = item.version?.trim().isNotEmpty == true
        ? item.version!.trim()
        : (unknown
              ? context.trLegacy('未确认')
              : ready
              ? context.l10n.alpineVersionDetected
              : context.l10n.alpineVersionNotFound);
    return InkWell(
      onTap: !ready && canToggle
          ? () => _togglePackage(item.definition.id, !selected)
          : null,
      child: Padding(
        padding: const EdgeInsets.fromLTRB(18, 14, 10, 14),
        child: Row(
          children: [
            SizedBox.square(
              dimension: 22,
              child: Icon(
                ready ? LucideIcons.circleCheck : LucideIcons.package,
                size: 20,
                color: ready ? const Color(0xFF16A34A) : _tertiaryTextColor,
              ),
            ),
            const SizedBox(width: 14),
            Expanded(
              child: Column(
                crossAxisAlignment: CrossAxisAlignment.start,
                children: [
                  Text(
                    item.definition.title,
                    style: TextStyle(
                      color: _primaryTextColor,
                      fontSize: 15,
                      fontWeight: FontWeight.w400,
                    ),
                  ),
                  const SizedBox(height: 3),
                  Text(
                    _resolveL10nKey(item.definition.descriptionKey),
                    style: TextStyle(
                      color: _secondaryTextColor,
                      fontSize: 12,
                      height: 1.4,
                    ),
                  ),
                  const SizedBox(height: 3),
                  Text(
                    versionText,
                    style: TextStyle(
                      color: _tertiaryTextColor,
                      fontSize: 11,
                      height: 1.4,
                    ),
                  ),
                ],
              ),
            ),
            const SizedBox(width: 10),
            if (!ready)
              Checkbox(
                value: selected,
                activeColor: context.omniPalette.accentPrimary,
                checkColor: Theme.of(context).colorScheme.onPrimary,
                onChanged: canToggle
                    ? (value) => _togglePackage(item.definition.id, value)
                    : null,
              )
            else
              const SizedBox(width: 8),
          ],
        ),
      ),
    );
  }

  Widget _buildLegendTag({
    required String label,
    required Color backgroundColor,
    required Color foregroundColor,
    Color? darkBackgroundColor,
    Color? darkForegroundColor,
  }) {
    final resolvedBackgroundColor = context.isDarkTheme
        ? (darkBackgroundColor ?? context.omniPalette.surfaceSecondary)
        : backgroundColor;
    final resolvedForegroundColor = context.isDarkTheme
        ? (darkForegroundColor ?? context.omniPalette.textSecondary)
        : foregroundColor;
    return Container(
      padding: const EdgeInsets.symmetric(horizontal: 10, vertical: 5),
      decoration: BoxDecoration(
        color: resolvedBackgroundColor,
        borderRadius: BorderRadius.circular(999),
        border: context.isDarkTheme
            ? Border.all(color: resolvedForegroundColor.withValues(alpha: 0.16))
            : null,
      ),
      child: Text(
        label,
        style: TextStyle(
          color: resolvedForegroundColor,
          fontSize: 11,
          fontWeight: FontWeight.w700,
        ),
      ),
    );
  }

  Widget _buildSectionCard({required String title, required Widget child}) {
    return SizedBox(
      width: double.infinity,
      child: Column(
        crossAxisAlignment: CrossAxisAlignment.start,
        children: [
          SettingsSectionTitle(label: title, bottomPadding: 12),
          OmniSettingsCard(padding: const EdgeInsets.all(18), child: child),
        ],
      ),
    );
  }
}

class _AutoStartTaskFormResult {
  const _AutoStartTaskFormResult({
    required this.name,
    required this.command,
    required this.workingDirectory,
    required this.enabled,
  });

  final String name;
  final String command;
  final String? workingDirectory;
  final bool enabled;
}

class _AutoStartTaskDialog extends StatefulWidget {
  const _AutoStartTaskDialog({this.task});

  final EmbeddedTerminalAutoStartTask? task;

  @override
  State<_AutoStartTaskDialog> createState() => _AutoStartTaskDialogState();
}

class _AutoStartTaskDialogState extends State<_AutoStartTaskDialog> {
  late final TextEditingController _nameController;
  late final TextEditingController _commandController;
  late final TextEditingController _workingDirectoryController;
  late bool _enabled;

  @override
  void initState() {
    super.initState();
    _nameController = TextEditingController(text: widget.task?.name ?? '');
    _commandController = TextEditingController(
      text: widget.task?.command ?? '',
    );
    _workingDirectoryController = TextEditingController(
      text: widget.task?.workingDirectory ?? '/workspace',
    );
    _enabled = widget.task?.enabled ?? true;
  }

  @override
  void dispose() {
    _nameController.dispose();
    _commandController.dispose();
    _workingDirectoryController.dispose();
    super.dispose();
  }

  void _submit() {
    final name = _nameController.text.trim();
    final command = _commandController.text.trim();
    final workingDirectory = _workingDirectoryController.text.trim();
    if (name.isEmpty) {
      showToast(context.l10n.alpineTaskNameHint, type: ToastType.error);
      return;
    }
    if (command.isEmpty) {
      showToast(context.l10n.alpineCommandHint, type: ToastType.error);
      return;
    }
    Navigator.of(context).pop(
      _AutoStartTaskFormResult(
        name: name,
        command: command,
        workingDirectory: workingDirectory.isEmpty ? null : workingDirectory,
        enabled: _enabled,
      ),
    );
  }

  @override
  Widget build(BuildContext context) {
    final editing = widget.task != null;
    return OmniGlassAlertDialog(
      title: Text(
        editing
            ? context.l10n.alpineEditBootTask
            : context.l10n.alpineAddBootTask,
      ),
      content: SingleChildScrollView(
        child: Column(
          mainAxisSize: MainAxisSize.min,
          crossAxisAlignment: CrossAxisAlignment.start,
          children: [
            TextField(
              controller: _nameController,
              textInputAction: TextInputAction.next,
              decoration: InputDecoration(
                labelText: context.l10n.alpineTaskName,
                hintText: context.l10n.alpineTaskNameExample,
              ),
            ),
            const SizedBox(height: 12),
            TextField(
              controller: _commandController,
              minLines: 3,
              maxLines: 5,
              decoration: InputDecoration(
                labelText: context.l10n.alpineStartCommand,
                hintText: context.l10n.alpineCommandExample,
              ),
            ),
            const SizedBox(height: 12),
            TextField(
              controller: _workingDirectoryController,
              textInputAction: TextInputAction.done,
              decoration: InputDecoration(
                labelText: context.l10n.alpineWorkDir,
                hintText: '/workspace',
              ),
            ),
            const SizedBox(height: 14),
            Row(
              children: [
                Expanded(
                  child: Text(
                    context.l10n.alpineBootAutoStart,
                    style: TextStyle(
                      fontSize: 14.5,
                      fontWeight: FontWeight.w500,
                      color: context.omniPalette.textPrimary,
                    ),
                  ),
                ),
                OmniSettingsSwitch(
                  value: _enabled,
                  onToggle: (value) {
                    setState(() {
                      _enabled = value;
                    });
                  },
                ),
              ],
            ),
          ],
        ),
      ),
      actions: [
        TextButton(
          onPressed: () => Navigator.of(context).pop(),
          child: Text(context.trLegacy('取消')),
        ),
        FilledButton(
          onPressed: _submit,
          child: Text(
            editing ? context.trLegacy('保存') : context.trLegacy('创建'),
          ),
        ),
      ],
    );
  }
}
