import 'dart:async';
import 'dart:convert';
import 'dart:io';
import 'dart:math' as math;
import 'dart:ui' as ui;

import 'package:file_picker/file_picker.dart';
import 'package:flutter/material.dart';
import 'package:ui/widgets/omni_adaptive_layout.dart';
import 'package:ui/widgets/omni_circle_button.dart';
import 'package:flutter/rendering.dart' show ScrollCacheExtent;
import 'package:flutter_riverpod/flutter_riverpod.dart';
import 'package:flutter_svg/flutter_svg.dart';
import 'package:lucide_icons_flutter/lucide_icons.dart';
import 'package:ui/l10n/app_language_mode.dart';
import 'package:ui/l10n/app_locale_controller.dart';
import 'package:ui/l10n/l10n.dart';
import 'package:ui/services/app_background_service.dart';
import 'package:ui/services/overlay_service.dart';
import 'package:ui/services/pet_package_service.dart';
import 'package:ui/services/storage_service.dart';
import 'package:ui/theme/theme_context.dart';
import 'package:ui/utils/ui.dart';
import 'package:ui/widgets/app_background_widgets.dart';
import 'package:ui/widgets/common_app_bar.dart';
import 'package:ui/widgets/flclash/page_activity.dart';
import 'package:ui/widgets/flclash/liquid_glass.dart';
import 'package:ui/theme/liquid_glass_controller.dart';
import 'package:ui/widgets/omni_segmented_slider.dart';
import 'package:ui/widgets/omni_slider.dart';
import 'package:ui/widgets/settings_ui.dart';
import 'package:ui/theme/app_theme_controller.dart';
import 'package:ui/theme/app_theme_mode.dart';

import 'app_icon_setting.dart';

part 'builtin_pet_preview.dart';

const bool _showPetAppearanceSettings = true;
const _builtinPet = _OverlayPetOption(
  id: StorageService.builtinPetId,
  name: '大肥鱼',
  description: '点按互动，长按睡觉，轻点唤醒。拖动后松手可以甩出。',
  imagePath: '',
  isBuiltin: true,
);

class _AppearanceTextColorPreset {
  final String label;
  final String hex;
  final Color color;

  const _AppearanceTextColorPreset({
    required this.label,
    required this.hex,
    required this.color,
  });
}

class _OverlayPetOption {
  final String id;
  final String name;
  final String description;
  final String imagePath;
  final bool isBuiltin;
  final String animationLabel;

  const _OverlayPetOption({
    required this.id,
    required this.name,
    required this.description,
    required this.imagePath,
    required this.isBuiltin,
    this.animationLabel = '',
  });
}

const List<_AppearanceTextColorPreset> _kAppearanceTextColorPresets =
    <_AppearanceTextColorPreset>[
      _AppearanceTextColorPreset(
        label: '白',
        hex: '#FFFFFF',
        color: Color(0xFFFFFFFF),
      ),
      _AppearanceTextColorPreset(
        label: '深灰',
        hex: '#353E53',
        color: Color(0xFF353E53),
      ),
      _AppearanceTextColorPreset(
        label: '浅蓝',
        hex: '#DCEBFF',
        color: Color(0xFFDCEBFF),
      ),
      _AppearanceTextColorPreset(
        label: '藏蓝',
        hex: '#1D3E7B',
        color: Color(0xFF1D3E7B),
      ),
      _AppearanceTextColorPreset(
        label: '青绿',
        hex: '#2F7A4A',
        color: Color(0xFF2F7A4A),
      ),
      _AppearanceTextColorPreset(
        label: '暖黄',
        hex: '#F59E0B',
        color: Color(0xFFF59E0B),
      ),
    ];

class BackgroundSettingPage extends StatefulWidget {
  const BackgroundSettingPage({super.key});

  @override
  State<BackgroundSettingPage> createState() => _BackgroundSettingPageState();
}

class _BackgroundSettingPageState extends State<BackgroundSettingPage>
    with FlClashPageLoadMixin {
  final TextEditingController _remoteUrlController = TextEditingController();
  final TextEditingController _textColorController = TextEditingController();

  late AppBackgroundConfig _savedConfig;
  late AppBackgroundConfig _draftConfig;
  AppBackgroundVisualProfile _draftVisualProfile =
      AppBackgroundVisualProfile.defaultProfile;
  BackgroundPreviewKind _previewKind = BackgroundPreviewKind.chat;
  bool _saving = false;
  String? _sessionImportedLocalPath;
  Timer? _previewProfileDebounceTimer;
  Timer? _autoSaveDebounceTimer;
  Timer? _petRefreshTimer;
  int _previewProfileToken = 0;
  int _autoSaveRequestId = 0;
  bool _petExpanded = false;
  bool _petBusy = false;
  String _petsDirectoryPath = '';
  String _selectedPetId = _builtinPet.id;
  List<_OverlayPetOption> _petOptions = const [_builtinPet];

  AppBackgroundConfig get _previewConfig {
    return _draftConfig;
  }

  bool _sameConfig(AppBackgroundConfig left, AppBackgroundConfig right) {
    return left.toJson().toString() == right.toJson().toString();
  }

  bool _hasUnsavedImportedLocalImage(AppBackgroundConfig snapshot) {
    final importedPath = _sessionImportedLocalPath;
    return importedPath != null && importedPath != snapshot.localImagePath;
  }

  String get _autoSaveHint => _saving
      ? context.l10n.appearanceAutoSaving
      : context.l10n.appearanceAutosaveHint;

  String? get _remoteUrlErrorText {
    if (_draftConfig.sourceType != AppBackgroundSourceType.remote) {
      return null;
    }
    final raw = _remoteUrlController.text.trim();
    if (raw.isEmpty) {
      return _draftConfig.enabled
          ? context.l10n.appearanceInvalidHttpUrl
          : null;
    }
    final uri = Uri.tryParse(raw);
    if (uri == null ||
        !(uri.scheme == 'http' || uri.scheme == 'https') ||
        uri.host.isEmpty) {
      return context.l10n.appearanceInvalidHttpUrl;
    }
    return null;
  }

  String? get _textColorErrorText {
    final raw = _textColorController.text.trim();
    if (_draftConfig.chatTextColorMode != AppBackgroundTextColorMode.custom &&
        raw.isEmpty) {
      return null;
    }
    if (raw.isEmpty) {
      return context.l10n.appearanceInvalidHexColor;
    }
    return normalizeAppBackgroundHexColor(raw) == null
        ? context.l10n.appearanceInvalidHexColorFormat
        : null;
  }

  @override
  void initState() {
    super.initState();
    _savedConfig = AppBackgroundService.current;
    _draftConfig = _savedConfig;
    _draftVisualProfile = AppBackgroundService.currentVisualProfile;
    _remoteUrlController.text = _draftConfig.remoteImageUrl;
    _textColorController.text = _draftConfig.chatTextHexColor;
    _remoteUrlController.addListener(_handleRemoteUrlChanged);
    _textColorController.addListener(_handleTextColorChanged);
    _scheduleDraftVisualProfileRefresh();
    if (_showPetAppearanceSettings) {
      unawaited(_loadPetSettings());
      _petRefreshTimer = Timer.periodic(const Duration(seconds: 4), (_) {
        if (!mounted || !_petExpanded || _petBusy) return;
        unawaited(_loadPetSettings());
      });
    }
  }

  @override
  void dispose() {
    final pendingSnapshot = _normalizedDraft();
    final shouldFlushPendingDraft =
        !_sameConfig(_savedConfig, pendingSnapshot) ||
        _hasUnsavedImportedLocalImage(pendingSnapshot);
    _previewProfileDebounceTimer?.cancel();
    _autoSaveDebounceTimer?.cancel();
    _petRefreshTimer?.cancel();
    if (shouldFlushPendingDraft) {
      unawaited(_flushPendingDraftOnDispose(pendingSnapshot));
    }
    _remoteUrlController
      ..removeListener(_handleRemoteUrlChanged)
      ..dispose();
    _textColorController
      ..removeListener(_handleTextColorChanged)
      ..dispose();
    super.dispose();
  }

  void _handleRemoteUrlChanged() {
    final nextUrl = _remoteUrlController.text.trim();
    if (_draftConfig.sourceType != AppBackgroundSourceType.remote ||
        nextUrl == _draftConfig.remoteImageUrl) {
      return;
    }
    _applyDraftConfig(_draftConfig.copyWith(remoteImageUrl: nextUrl));
  }

  void _handleTextColorChanged() {
    final normalized = normalizeAppBackgroundHexColor(
      _textColorController.text.trim(),
    );
    if (normalized == null ||
        (_draftConfig.chatTextColorMode == AppBackgroundTextColorMode.custom &&
            normalized == _draftConfig.chatTextHexColor)) {
      if (mounted) {
        setState(() {});
      }
      return;
    }
    _applyDraftConfig(
      _draftConfig.copyWith(
        chatTextColorMode: AppBackgroundTextColorMode.custom,
        chatTextHexColor: normalized,
      ),
    );
  }

  void _applyDraftConfig(AppBackgroundConfig nextConfig) {
    if (_sameConfig(_draftConfig, nextConfig)) {
      return;
    }
    setState(() {
      _draftConfig = nextConfig;
    });
    _scheduleDraftVisualProfileRefresh();
    _scheduleAutoSave();
  }

  Future<void> _pickLocalImage() async {
    try {
      final file = await FilePicker.pickFile(type: FileType.image);
      if (file == null) {
        return;
      }
      final path = file.path;
      if (path == null || path.isEmpty) {
        showToast('选择图片失败：无法读取图片路径', type: ToastType.error);
        return;
      }
      final importedPath = await AppBackgroundService.importLocalImage(path);
      final previousImported = _sessionImportedLocalPath;
      if (previousImported != null &&
          previousImported != _savedConfig.localImagePath &&
          previousImported != importedPath) {
        await AppBackgroundService.deleteManagedLocalImage(previousImported);
      }
      if (!mounted) {
        if (importedPath != _savedConfig.localImagePath) {
          await AppBackgroundService.deleteManagedLocalImage(importedPath);
        }
        return;
      }
      setState(() {
        _sessionImportedLocalPath = importedPath == _savedConfig.localImagePath
            ? null
            : importedPath;
        _draftConfig = _draftConfig.copyWith(
          enabled: true,
          sourceType: AppBackgroundSourceType.local,
          localImagePath: importedPath,
          remoteImageUrl: '',
        );
        _remoteUrlController.text = '';
      });
      _scheduleDraftVisualProfileRefresh();
      _scheduleAutoSave();
    } catch (error) {
      showToast('选择图片失败：$error', type: ToastType.error);
    }
  }

  void _setSourceType(AppBackgroundSourceType sourceType) {
    _applyDraftConfig(
      _draftConfig.copyWith(
        enabled: true,
        sourceType: sourceType,
        localImagePath: sourceType == AppBackgroundSourceType.local
            ? _draftConfig.localImagePath
            : '',
        remoteImageUrl: sourceType == AppBackgroundSourceType.remote
            ? _remoteUrlController.text.trim()
            : '',
      ),
    );
  }

  AppBackgroundConfig _normalizedDraft() {
    final remoteUrl = _remoteUrlController.text.trim();
    final sourceType = _draftConfig.sourceType;
    return _draftConfig.copyWith(
      remoteImageUrl: sourceType == AppBackgroundSourceType.remote
          ? remoteUrl
          : '',
      localImagePath: sourceType == AppBackgroundSourceType.local
          ? _draftConfig.localImagePath.trim()
          : '',
      enabled:
          _draftConfig.enabled &&
          (sourceType == AppBackgroundSourceType.local
              ? _draftConfig.localImagePath.trim().isNotEmpty
              : sourceType == AppBackgroundSourceType.remote
              ? remoteUrl.isNotEmpty
              : false),
    );
  }

  Future<String?> _validateConfig(AppBackgroundConfig config) async {
    if (config.sourceType == AppBackgroundSourceType.local &&
        config.localImagePath.trim().isEmpty) {
      return context.l10n.appearancePickLocalImageFirst;
    }
    if (config.sourceType == AppBackgroundSourceType.local &&
        config.localImagePath.trim().isNotEmpty &&
        !await File(config.localImagePath).exists()) {
      return context.l10n.appearanceLocalImageMissing;
    }
    if (config.sourceType == AppBackgroundSourceType.remote) {
      final uri = Uri.tryParse(config.remoteImageUrl.trim());
      if (uri == null ||
          !(uri.scheme == 'http' || uri.scheme == 'https') ||
          (uri.host.isEmpty)) {
        return context.l10n.appearanceInvalidHttpUrl;
      }
    }
    return null;
  }

  void _scheduleAutoSave() {
    _autoSaveDebounceTimer?.cancel();
    final snapshot = _normalizedDraft();
    final requestId = ++_autoSaveRequestId;
    _autoSaveDebounceTimer = Timer(const Duration(milliseconds: 220), () {
      unawaited(_persistAutoSave(requestId, snapshot));
    });
  }

  Future<void> _persistAutoSave(
    int requestId,
    AppBackgroundConfig snapshot,
  ) async {
    final importedPath = _sessionImportedLocalPath;
    final validationError = await _validateConfig(snapshot);
    if (validationError != null || _sameConfig(_savedConfig, snapshot)) {
      if (validationError == null) {
        await _cleanupUnsavedImportedImageIfNeeded(
          importedPath: importedPath,
          snapshot: snapshot,
        );
      }
      if (requestId == _autoSaveRequestId) {
        if (mounted) {
          setState(() => _saving = false);
        } else {
          _saving = false;
        }
      }
      return;
    }

    if (mounted && requestId == _autoSaveRequestId) {
      setState(() => _saving = true);
    } else if (!mounted) {
      _saving = true;
    }

    final previousSaved = _savedConfig;
    try {
      await AppBackgroundService.save(snapshot);
      if (requestId != _autoSaveRequestId) {
        return;
      }

      await _cleanupObsoleteLocalImages(
        previousSaved: previousSaved,
        snapshot: snapshot,
        importedPath: importedPath,
      );

      if (!mounted) {
        _savedConfig = snapshot;
        _draftConfig = snapshot;
        _sessionImportedLocalPath = null;
        return;
      }
      setState(() {
        _savedConfig = snapshot;
        _draftConfig = snapshot;
        _sessionImportedLocalPath = null;
      });
    } catch (error) {
      if (mounted && requestId == _autoSaveRequestId) {
        showToast('自动保存失败：$error', type: ToastType.error);
      }
    } finally {
      if (mounted && requestId == _autoSaveRequestId) {
        setState(() => _saving = false);
      } else if (!mounted) {
        _saving = false;
      }
    }
  }

  Future<void> _flushPendingDraftOnDispose(AppBackgroundConfig snapshot) async {
    final importedPath = _sessionImportedLocalPath;
    final validationError = await _validateConfig(snapshot);
    if (validationError != null) {
      return;
    }
    if (_sameConfig(_savedConfig, snapshot)) {
      await _cleanupUnsavedImportedImageIfNeeded(
        importedPath: importedPath,
        snapshot: snapshot,
      );
      return;
    }

    final previousSaved = _savedConfig;
    try {
      await AppBackgroundService.save(snapshot);
      await _cleanupObsoleteLocalImages(
        previousSaved: previousSaved,
        snapshot: snapshot,
        importedPath: importedPath,
      );
      _savedConfig = snapshot;
      _draftConfig = snapshot;
      _sessionImportedLocalPath = null;
    } catch (_) {
      // Silently skip persistence failures while the page is disposing.
    }
  }

  Future<void> _cleanupObsoleteLocalImages({
    required AppBackgroundConfig previousSaved,
    required AppBackgroundConfig snapshot,
    required String? importedPath,
  }) async {
    if (previousSaved.sourceType == AppBackgroundSourceType.local &&
        previousSaved.localImagePath.isNotEmpty &&
        previousSaved.localImagePath != snapshot.localImagePath) {
      await AppBackgroundService.deleteManagedLocalImage(
        previousSaved.localImagePath,
      );
    }
    await _cleanupUnsavedImportedImageIfNeeded(
      importedPath: importedPath,
      snapshot: snapshot,
    );
    _sessionImportedLocalPath = null;
  }

  Future<void> _cleanupUnsavedImportedImageIfNeeded({
    required String? importedPath,
    required AppBackgroundConfig snapshot,
  }) async {
    if (importedPath == null || importedPath == snapshot.localImagePath) {
      return;
    }
    await AppBackgroundService.deleteManagedLocalImage(importedPath);
    _sessionImportedLocalPath = null;
  }

  @override
  Widget build(BuildContext context) {
    final palette = context.omniPalette;
    return Scaffold(
      extendBodyBehindAppBar: true,
      backgroundColor: palette.pageBackground,
      appBar: CommonAppBar(
        title: context.l10n.appearanceTitle,
        primary: true,
        frostedBackdrop: true,
      ),
      body: Builder(
        builder: (bodyContext) => OmniContentWidth(
          child: SafeArea(
            top: false,
            bottom: false,
            child: ListView.builder(
              scrollCacheExtent: const ScrollCacheExtent.pixels(0),
              padding: edgeToEdgeScrollPadding(
                bodyContext,
                const EdgeInsets.fromLTRB(16, 16, 16, 24),
                includeTop: true,
              ),
            itemCount: _showPetAppearanceSettings ? 6 : 5,
            itemBuilder: (context, index) => switch (index) {
              0 => _buildInterfaceSettings(),
              1 => Column(
                crossAxisAlignment: CrossAxisAlignment.start,
                children: [
                  Padding(
                    padding: const EdgeInsets.fromLTRB(18, 28, 18, 16),
                    child: Text(
                      context.l10n.appearanceBackgroundSource,
                      style: TextStyle(
                        fontSize: 14,
                        fontWeight: FontWeight.w400,
                        color: palette.textTertiary,
                        height: 1.35,
                      ),
                    ),
                  ),
                  _buildBackgroundSection(
                    child: _buildSourceCard(),
                    first: true,
                  ),
                ],
              ),
              2 => _buildBackgroundSection(child: _buildPreviewCard()),
              3 => _buildBackgroundSection(
                child: _buildAdjustCard(),
                last: true,
              ),
              4 => Padding(
                padding: const EdgeInsets.fromLTRB(6, 8, 6, 0),
                child: Text(
                  context.trLegacy(_autoSaveHint),
                  style: TextStyle(
                    fontSize: 12,
                    color: palette.textTertiary,
                    height: 1.45,
                  ),
                ),
              ),
              _ => Padding(
                padding: const EdgeInsets.only(top: 28),
                child: _buildPetCard(),
              ),
            },
          ),
        ),
      ),
    ),
    );
  }

  // Build the long background form in visible sections while retaining one
  // continuous grouped surface and the page's existing state owner.
  Widget _buildBackgroundSection({
    required Widget child,
    bool first = false,
    bool last = false,
  }) {
    final palette = context.omniPalette;
    return Material(
      color: palette.surfacePrimary,
      borderRadius: BorderRadius.vertical(
        top: first ? const Radius.circular(22) : Radius.zero,
        bottom: last ? const Radius.circular(22) : Radius.zero,
      ),
      clipBehavior: Clip.antiAlias,
      child: Column(
        children: [
          if (!first)
            Divider(
              height: 1,
              thickness: 0.65,
              indent: 18,
              endIndent: 18,
              color: palette.borderSubtle.withValues(
                alpha: context.isDarkTheme ? 0.55 : 0.75,
              ),
            ),
          child,
        ],
      ),
    );
  }

  Widget _buildInterfaceSettings() {
    final english = Localizations.localeOf(context).languageCode != 'zh';
    return Consumer(
      builder: (context, ref, _) {
        final glass = ref.watch(liquidGlassSettingsProvider);
        final notifier = ref.read(liquidGlassSettingsProvider.notifier);
        return OmniSettingsGroup(
          title: english ? 'Interface' : '界面',
          children: [
            _buildThemeSettingCard(),
            _buildLanguageSettingCard(),
            OmniSettingsTile(
              icon: LucideIcons.droplets,
              title: english ? 'Liquid glass' : '液态玻璃',
              subtitle: english
                  ? 'Translucent surfaces with flowing light'
                  : '通透的表面与流动的光影',
              translateText: false,
              onTap: () => notifier.setEnabled(!glass.enabled),
              trailing: OmniSettingsSwitch(
                key: const ValueKey('appearance-liquid-glass-switch'),
                value: glass.enabled,
                onToggle: notifier.setEnabled,
              ),
            ),
            OmniSettingsTile(
              icon: LucideIcons.sparkles,
              title: english ? 'Effect quality' : '效果质量',
              translateText: false,
              trailing: OmniSettingsDropdown<LiquidGlassQuality>(
                dropdownKey: const ValueKey('appearance-liquid-glass-quality'),
                value: glass.quality,
                options: [
                  OmniSettingsOption(
                    value: LiquidGlassQuality.standard,
                    label: english ? 'Standard' : '标准',
                  ),
                  OmniSettingsOption(
                    value: LiquidGlassQuality.ultra,
                    label: english ? 'Ultra' : '极致',
                  ),
                ],
                onChanged: glass.enabled
                    ? (value) {
                        if (value != null) notifier.setQuality(value);
                      }
                    : null,
              ),
            ),
            const AppIconSetting(),
          ],
        );
      },
    );
  }

  Widget _buildThemeSettingCard() => Consumer(
    builder: (context, ref, _) {
      final mode = ref.watch(appThemeModeProvider);
      return Column(
        crossAxisAlignment: CrossAxisAlignment.start,
        children: [
          OmniSettingsTile(
            icon: LucideIcons.sunMoon,
            title: context.l10n.themeModeTitle,
            subtitle: context.l10n.themeModeSubtitle,
          ),
          Padding(
            padding: const EdgeInsets.fromLTRB(18, 0, 18, 16),
            child: LayoutBuilder(
              builder: (context, constraints) {
                if (constraints.maxWidth <
                    290 * MediaQuery.textScalerOf(context).scale(1)) {
                  return Align(
                    alignment: Alignment.centerLeft,
                    child: OmniSettingsDropdown<AppThemeMode>(
                      dropdownKey: const ValueKey('appearance-theme-dropdown'),
                      value: mode,
                      options: [
                        OmniSettingsOption(
                          value: AppThemeMode.system,
                          label: context.l10n.themeModeSystem,
                        ),
                        OmniSettingsOption(
                          value: AppThemeMode.light,
                          label: context.l10n.themeModeLight,
                        ),
                        OmniSettingsOption(
                          value: AppThemeMode.dark,
                          label: context.l10n.themeModeDark,
                        ),
                      ],
                      onChanged: (value) {
                        if (value != null) {
                          ref
                              .read(appThemeModeProvider.notifier)
                              .setThemeMode(value);
                        }
                      },
                    ),
                  );
                }
                return OmniSegmentedSlider<AppThemeMode>(
                  key: const ValueKey('theme-mode-slider'),
                  value: mode,
                  keyPrefix: 'theme-mode-option',
                  options: [
                    OmniSegmentedOption(
                      value: AppThemeMode.system,
                      label: context.l10n.themeModeSystem,
                      icon: LucideIcons.sunMoon,
                      id: 'system',
                    ),
                    OmniSegmentedOption(
                      value: AppThemeMode.light,
                      label: context.l10n.themeModeLight,
                      icon: LucideIcons.sun,
                      id: 'light',
                    ),
                    OmniSegmentedOption(
                      value: AppThemeMode.dark,
                      label: context.l10n.themeModeDark,
                      icon: LucideIcons.moon,
                      id: 'dark',
                    ),
                  ],
                  onChanged: (value) => ref
                      .read(appThemeModeProvider.notifier)
                      .setThemeMode(value),
                );
              },
            ),
          ),
        ],
      );
    },
  );

  Widget _buildChoicePill({
    required Key key,
    required String label,
    required bool selected,
    required VoidCallback onSelected,
  }) {
    final palette = context.omniPalette;
    return ChoiceChip(
      key: key,
      label: Text(label),
      selected: selected,
      showCheckmark: false,
      backgroundColor: palette.surfaceSecondary,
      selectedColor: palette.accentPrimary.withValues(
        alpha: context.isDarkTheme ? 0.22 : 0.12,
      ),
      side: BorderSide(
        color: selected
            ? palette.accentPrimary.withValues(alpha: 0.6)
            : palette.borderSubtle.withValues(alpha: 0.7),
        width: 0.75,
      ),
      shape: RoundedRectangleBorder(borderRadius: BorderRadius.circular(10)),
      labelStyle: TextStyle(
        fontSize: 12.5,
        fontWeight: selected ? FontWeight.w600 : FontWeight.w500,
        color: selected ? palette.accentPrimary : palette.textSecondary,
      ),
      onSelected: (_) => onSelected(),
    );
  }

  Widget _buildPreviewCard() {
    return _buildCard(
      child: Column(
        crossAxisAlignment: CrossAxisAlignment.start,
        children: [
          Wrap(
            spacing: 8,
            children: BackgroundPreviewKind.values.map((kind) {
              final selected = _previewKind == kind;
              final label = kind == BackgroundPreviewKind.chat
                  ? context.l10n.appearancePreviewChat
                  : context.l10n.appearancePreviewWorkspace;
              return _buildChoicePill(
                key: ValueKey('background-preview-kind-${kind.name}'),
                label: label,
                selected: selected,
                onSelected: () {
                  setState(() => _previewKind = kind);
                },
              );
            }).toList(),
          ),
          const SizedBox(height: 12),
          // The miniature is a fixed-scale canvas; its own chat-size control
          // scales the preview without enlarging its fixed-height bubbles.
          MediaQuery(
            data: MediaQuery.of(context)
                .copyWith(textScaler: TextScaler.noScaling),
            child: AppBackgroundPreview(
              config: _previewConfig,
              kind: _previewKind,
              visualProfile: _draftVisualProfile,
              showDragHint: true,
              onViewportChanged: (offset, imageScale) {
                _applyDraftConfig(
                  _draftConfig.copyWith(
                    focalX: offset.dx,
                    focalY: offset.dy,
                    imageScale: imageScale,
                  ),
                );
              },
            ),
          ),
        ],
      ),
    );
  }

  Widget _buildLanguageSettingCard() {
    return Consumer(
      builder: (context, ref, child) {
        final mode = ref.watch(appLanguageModeProvider);
        return Column(
          crossAxisAlignment: CrossAxisAlignment.start,
          children: [
            OmniSettingsTile(
              icon: LucideIcons.languages,
              title: context.l10n.languageTitle,
              subtitle: context.l10n.languageSubtitle,
            ),
            Padding(
              padding: const EdgeInsets.fromLTRB(18, 0, 18, 16),
              child: LayoutBuilder(
                builder: (context, constraints) {
                  if (constraints.maxWidth <
                      440 * MediaQuery.textScalerOf(context).scale(1)) {
                    return Align(
                      alignment: AlignmentDirectional.centerStart,
                      child: OmniSettingsDropdown<AppLanguageMode>(
                        dropdownKey: const ValueKey(
                          'appearance-language-dropdown',
                        ),
                        value: mode,
                        options: [
                          OmniSettingsOption(
                            value: AppLanguageMode.system,
                            label: context.l10n.languageFollowSystem,
                          ),
                          OmniSettingsOption(
                            value: AppLanguageMode.zhHans,
                            label: context.l10n.languageZhHans,
                          ),
                          OmniSettingsOption(
                            value: AppLanguageMode.en,
                            label: context.l10n.languageEnglish,
                          ),
                          OmniSettingsOption(
                            value: AppLanguageMode.ptBr,
                            label: context.l10n.languagePortugueseBr,
                          ),
                          OmniSettingsOption(
                            value: AppLanguageMode.ar,
                            label: context.l10n.languageArabic,
                          ),
                        ],
                        onChanged: (value) {
                          if (value != null) {
                            ref
                                .read(appLanguageModeProvider.notifier)
                                .setLanguageMode(value);
                          }
                        },
                      ),
                    );
                  }
                  return OmniSegmentedSlider<AppLanguageMode>(
                    key: const ValueKey('language-mode-slider'),
                    value: mode,
                    keyPrefix: 'language-mode-option',
                    options: [
                      OmniSegmentedOption<AppLanguageMode>(
                        value: AppLanguageMode.system,
                        label: context.l10n.languageFollowSystem,
                        id: 'system',
                      ),
                      OmniSegmentedOption<AppLanguageMode>(
                        value: AppLanguageMode.zhHans,
                        label: context.l10n.languageZhHans,
                        id: 'zhHans',
                      ),
                      OmniSegmentedOption<AppLanguageMode>(
                        value: AppLanguageMode.en,
                        label: context.l10n.languageEnglish,
                        id: 'en',
                      ),
                      OmniSegmentedOption<AppLanguageMode>(
                        value: AppLanguageMode.ptBr,
                        label: context.l10n.languagePortugueseBr,
                        id: 'ptBr',
                      ),
                      OmniSegmentedOption<AppLanguageMode>(
                        value: AppLanguageMode.ar,
                        label: context.l10n.languageArabic,
                        id: 'ar',
                      ),
                    ],
                    onChanged: (nextMode) {
                      ref
                          .read(appLanguageModeProvider.notifier)
                          .setLanguageMode(nextMode);
                    },
                  );
                },
              ),
            ),
          ],
        );
      },
    );
  }

  Widget _buildSourceCard() {
    final palette = context.omniPalette;
    final localPath = _draftConfig.localImagePath.trim();
    final sourceType = _draftConfig.sourceType;
    return _buildCard(
      child: Column(
        crossAxisAlignment: CrossAxisAlignment.start,
        children: [
          InkWell(
            key: const ValueKey('appearance-background-enable-switch'),
            borderRadius: BorderRadius.circular(10),
            onTap: () {
              _applyDraftConfig(
                _draftConfig.copyWith(enabled: !_draftConfig.enabled),
              );
            },
            child: Padding(
              padding: const EdgeInsets.symmetric(vertical: 2),
              child: Row(
                children: [
                  _buildGlobalSettingLeadingIcon(icon: LucideIcons.image),
                  const SizedBox(width: 12),
                  Expanded(
                    child: Column(
                      crossAxisAlignment: CrossAxisAlignment.start,
                      children: [
                        Text(
                          context.l10n.appearanceEnableBackground,
                          style: TextStyle(
                            fontSize: 15,
                            fontWeight: FontWeight.w600,
                            color: palette.textPrimary,
                          ),
                        ),
                        const SizedBox(height: 2),
                        Text(
                          context.l10n.appearanceEnableBackgroundSubtitle,
                          style: TextStyle(
                            fontSize: 12,
                            color: palette.textSecondary,
                          ),
                        ),
                      ],
                    ),
                  ),
                  const SizedBox(width: 12),
                  OmniSettingsSwitch(
                    value: _draftConfig.enabled,
                    onToggle: (value) {
                      _applyDraftConfig(_draftConfig.copyWith(enabled: value));
                    },
                  ),
                ],
              ),
            ),
          ),
          const SizedBox(height: 12),
          Wrap(
            spacing: 8,
            runSpacing: 8,
            children: [
              _buildChoicePill(
                key: const ValueKey('background-source-local'),
                label: context.l10n.appearanceSourceLocal,
                selected: sourceType == AppBackgroundSourceType.local,
                onSelected: () => _setSourceType(AppBackgroundSourceType.local),
              ),
              _buildChoicePill(
                key: const ValueKey('background-source-remote'),
                label: context.l10n.appearanceSourceRemote,
                selected: sourceType == AppBackgroundSourceType.remote,
                onSelected: () =>
                    _setSourceType(AppBackgroundSourceType.remote),
              ),
            ],
          ),
          if (sourceType == AppBackgroundSourceType.local) ...[
            const SizedBox(height: 12),
            Text(
              localPath.isEmpty
                  ? context.l10n.appearanceNoLocalImage
                  : localPath,
              maxLines: 2,
              overflow: TextOverflow.ellipsis,
              style: TextStyle(fontSize: 12, color: palette.textSecondary),
            ),
            const SizedBox(height: 10),
            OutlinedButton.icon(
              key: const ValueKey('background-pick-local-image'),
              onPressed: _pickLocalImage,
              style: OutlinedButton.styleFrom(
                foregroundColor: palette.accentPrimary,
                side: BorderSide(
                  color: palette.accentPrimary.withValues(alpha: 0.45),
                ),
                shape: RoundedRectangleBorder(
                  borderRadius: BorderRadius.circular(10),
                ),
              ),
              icon: const Icon(LucideIcons.images, size: 17),
              label: Text(
                localPath.isEmpty
                    ? context.l10n.appearancePickImage
                    : context.l10n.appearanceRepickImage,
              ),
            ),
          ],
          if (sourceType == AppBackgroundSourceType.remote) ...[
            const SizedBox(height: 12),
            TextField(
              key: const ValueKey('background-remote-url-field'),
              controller: _remoteUrlController,
              style: TextStyle(fontSize: 13.5, color: palette.textPrimary),
              decoration: omniSettingsInputDecoration(
                context,
                labelText: context.l10n.appearanceRemoteImageUrl,
                hintText: context.l10n.appearanceRemoteImageUrlHint,
                errorText: _remoteUrlErrorText,
              ),
            ),
          ],
        ],
      ),
    );
  }

  Widget _buildAdjustCard() {
    final palette = context.omniPalette;
    return _buildCard(
      child: Column(
        crossAxisAlignment: CrossAxisAlignment.start,
        children: [
          _buildSliderRow(
            sliderKey: const ValueKey('appearance-background-blur-slider'),
            label: context.l10n.appearanceBackgroundBlur,
            subtitle: context.l10n.appearanceBackgroundBlurSubtitle,
            value: _draftConfig.blurSigma,
            min: 0,
            max: 24,
            onChanged: (value) {
              _applyDraftConfig(_draftConfig.copyWith(blurSigma: value));
            },
          ),
          _buildSliderRow(
            sliderKey: const ValueKey('appearance-overlay-intensity-slider'),
            label: context.l10n.appearanceOverlayIntensity,
            subtitle: context.l10n.appearanceOverlayIntensitySubtitle,
            value: _draftConfig.frostOpacity,
            min: 0,
            max: 0.55,
            onChanged: (value) {
              _applyDraftConfig(_draftConfig.copyWith(frostOpacity: value));
            },
          ),
          _buildSliderRow(
            sliderKey: const ValueKey('appearance-overlay-brightness-slider'),
            label: context.l10n.appearanceOverlayBrightness,
            subtitle: context.l10n.appearanceOverlayBrightnessSubtitle,
            value: _draftConfig.brightness,
            min: 0.5,
            max: 1.5,
            onChanged: (value) {
              _applyDraftConfig(_draftConfig.copyWith(brightness: value));
            },
          ),
          _buildSliderRow(
            sliderKey: const ValueKey('appearance-chat-text-size-slider'),
            label: context.l10n.appearanceChatTextSize,
            subtitle: context.l10n.appearanceChatTextSizeSubtitle,
            value: _draftConfig.chatTextSize,
            min: 12,
            max: 22,
            valueFormatter: (value) => '${value.toStringAsFixed(1)}sp',
            onChanged: (value) {
              _applyDraftConfig(_draftConfig.copyWith(chatTextSize: value));
            },
          ),
          const SizedBox(height: 8),
          _buildTextColorSection(),
          const SizedBox(height: 6),
          Text(
            context.l10n.appearancePreviewTip,
            style: TextStyle(fontSize: 12, color: palette.textSecondary),
          ),
        ],
      ),
    );
  }

  Widget _buildGlobalSettingLeadingIcon({IconData? icon, Widget? child}) {
    final palette = context.omniPalette;
    return SizedBox(
      width: 18,
      height: 18,
      child:
          child ??
          (icon != null
              ? Icon(icon, size: 18, color: palette.textPrimary)
              : const SizedBox.shrink()),
    );
  }

  Future<void> _loadPetSettings({bool revalidate = false}) =>
      runPageLoad(#appearancePets, _readPetSettings, revalidate: revalidate);

  Future<void> _readPetSettings() async {
    final nativeState = await OverlayService.getPetOverlayState();
    final workspaceRoot =
        nativeState['workspaceRootPath']?.toString().trim() ?? '';
    final petsDirectoryPath =
        nativeState['petsDirectoryPath']?.toString().trim().isNotEmpty == true
        ? nativeState['petsDirectoryPath'].toString().trim()
        : workspaceRoot.isEmpty
        ? ''
        : '$workspaceRoot/.omnibot/pets';
    // A native empty path explicitly selects the bundled pet.
    final selectedPath =
        nativeState['selectedPath']?.toString().trim() ??
        StorageService.getPetOverlayImagePath();
    final selectedId =
        nativeState['selectedId']?.toString().trim().isNotEmpty == true
        ? nativeState['selectedId'].toString()
        : StorageService.getPetOverlaySelectedId();
    final options = await _scanPetOptions(
      workspaceRoot: workspaceRoot,
      selectedPath: selectedPath,
    );
    if (!await waitForPageReady() || !pageLoadIsCurrent(#appearancePets)) {
      return;
    }
    setState(() {
      _petsDirectoryPath = petsDirectoryPath;
      _selectedPetId = _resolveSelectedPetId(
        selectedId: selectedId,
        selectedPath: selectedPath,
        options: options,
      );
      _petOptions = options;
    });
  }

  Future<List<_OverlayPetOption>> _scanPetOptions({
    required String workspaceRoot,
    required String selectedPath,
  }) async {
    final options = <_OverlayPetOption>[_builtinPet];
    final root = workspaceRoot.trim();
    if (root.isEmpty) {
      return options;
    }
    final petDirs = [Directory('$root/.omnibot/pets'), Directory('$root/pets')];
    final existingPetDirs = <Directory>[];
    for (final dir in petDirs) {
      if (await dir.exists()) {
        existingPetDirs.add(dir);
      }
    }
    final discovered = <String, File>{};
    for (final petsDir in existingPetDirs) {
      final topLevelCurrent =
          await _firstPetImageFromMetadata(petsDir, root) ??
          await _preferredCurrentPetImageIn(petsDir);
      if (topLevelCurrent != null) {
        _putPreferredDiscoveredPet(discovered, 'current', topLevelCurrent);
      }
      final topLevel = await petsDir.list(followLinks: false).toList();
      for (final entity in topLevel) {
        if (entity is File && _isGeneratedPetPreviewFile(entity.path)) {
          continue;
        }
        if (entity is File && await _isUsablePetImage(entity)) {
          if (_isPreferredPetFileName(entity.path)) {
            continue;
          }
          if (_looksLikePetAtlas(entity.path) ||
              _isAnimationStatePetFile(entity.path)) {
            continue;
          }
          _putPreferredDiscoveredPet(
            discovered,
            _loosePetIdForPath(entity.path, root),
            entity,
          );
        } else if (entity is File &&
            !_isActivePetAlias(entity.path) &&
            !_isAnimationStatePetFile(entity.path) &&
            await _isUsablePetSvg(entity)) {
          final preview = await _materializeSvgPetImage(entity);
          if (preview != null) {
            _putPreferredDiscoveredPet(
              discovered,
              _loosePetIdForPath(entity.path, root),
              preview,
            );
          }
        } else if (entity is Directory) {
          if (_pathBaseName(entity.path).startsWith('.')) {
            continue;
          }
          final preview = await _firstSupportedPetImageIn(entity, root);
          if (preview != null) {
            _putPreferredDiscoveredPet(
              discovered,
              _petDiscoveryKeyForDirectory(entity, root),
              preview,
            );
          }
        }
      }
    }
    if (selectedPath.isNotEmpty) {
      final selectedFile = File(
        _resolveWorkspaceDisplayPath(selectedPath, root),
      );
      if (await _isUsablePetImage(selectedFile)) {
        discovered[_petIdForPath(selectedFile.path, root)] = selectedFile;
      }
    }

    final dedupedDiscovered = <String, File>{};
    for (final file in discovered.values) {
      _putPreferredDiscoveredPet(
        dedupedDiscovered,
        _petDiscoveryKeyForFile(file, root),
        file,
      );
    }
    final customOptions = dedupedDiscovered.values.toList()
      ..sort((left, right) {
        final timeCompare = _petSortTimestamp(left)
            .compareTo(_petSortTimestamp(right));
        if (timeCompare != 0) {
          return timeCompare;
        }
        return _petNameForFile(
          left,
          root,
        ).toLowerCase().compareTo(_petNameForFile(right, root).toLowerCase());
      });
    for (final file in customOptions) {
      options.add(await _customPetOptionForFile(file, root));
    }
    return options;
  }

  void _putPreferredDiscoveredPet(
    Map<String, File> discovered,
    String key,
    File file,
  ) {
    final existing = discovered[key];
    if (existing == null ||
        _petCandidateRank(file) < _petCandidateRank(existing)) {
      discovered[key] = file;
    }
  }

  String _petDiscoveryKeyForDirectory(
    Directory directory,
    String workspaceRoot,
  ) {
    final parentPath = _normalizePath(directory.parent.path);
    final normalizedRoot = _normalizePath(workspaceRoot);
    if (parentPath == _normalizePath('$normalizedRoot/.omnibot/pets') ||
        parentPath == _normalizePath('$normalizedRoot/pets')) {
      final directoryName = _pathBaseName(directory.path).toLowerCase();
      if (directoryName.isNotEmpty) {
        return 'custom:$directoryName';
      }
    }
    return 'custom:${_normalizePath(directory.path).toLowerCase()}';
  }

  String _petDiscoveryKeyForFile(File file, String workspaceRoot) {
    final source = _sourceFileForGeneratedPetPreview(file);
    final normalizedRoot = _normalizePath(workspaceRoot);
    final petRootDirs = {
      _normalizePath('$normalizedRoot/.omnibot/pets'),
      _normalizePath('$normalizedRoot/pets'),
    };
    final parentParentPath = _normalizePath(source.parent.parent.path);
    if (petRootDirs.contains(parentParentPath)) {
      final directoryName = _pathBaseName(source.parent.path).toLowerCase();
      if (directoryName.isNotEmpty) {
        return 'custom:$directoryName';
      }
    }
    return 'custom:${_petIdentityBaseName(source).toLowerCase()}';
  }

  Future<_OverlayPetOption> _customPetOptionForFile(
    File file,
    String workspaceRoot,
  ) async {
    final metadata = await _readPetMetadataFor(file);
    final metadataName =
        metadata['displayName'] ?? metadata['display_name'] ?? metadata['name'];
    final metadataDescription = _petDescriptionFromMetadata(metadata);
    final name = metadataName == null || metadataName.trim().isEmpty
        ? _petNameForFile(file, workspaceRoot)
        : metadataName.trim();
    final description =
        metadataDescription == null || metadataDescription.trim().isEmpty
        ? _petDescriptionForFile(file, workspaceRoot)
        : metadataDescription.trim();
    return _OverlayPetOption(
      id: _petIdForPath(file.path, workspaceRoot),
      name: name,
      description: description,
      imagePath: file.path,
      isBuiltin: false,
      animationLabel:
          _looksLikePetAtlas(_sourceFileForGeneratedPetPreview(file).path)
          ? 'Codex 动态宠物 · 7 类动作'
          : '',
    );
  }

  Future<Map<String, String>> _readPetMetadataFor(File file) async {
    final sourceFile = _sourceFileForGeneratedPetPreview(file);
    final candidates = <File>[
      File('${file.parent.path}${Platform.pathSeparator}pet.json'),
      File(
        '${sourceFile.parent.path}${Platform.pathSeparator}${_baseNameWithoutExtension(sourceFile)}.json',
      ),
    ];
    for (final candidate in candidates) {
      if (!await candidate.exists()) continue;
      try {
        final decoded = jsonDecode(await candidate.readAsString());
        if (decoded is! Map) continue;
        return decoded.map(
          (key, value) => MapEntry(key.toString(), value?.toString() ?? ''),
        );
      } catch (_) {
        return const {};
      }
    }
    return _readPetMarkdownMetadataFor(sourceFile);
  }

  String? _petDescriptionFromMetadata(Map<String, String> metadata) {
    final petType = _firstMetadataValue(metadata, [
      'petType',
      'pet_type',
      'type',
      '宠物类型',
      '类型',
    ]);
    final visualStyle = _firstMetadataValue(metadata, [
      'visualStyle',
      'visual_style',
      'style',
      '视觉风格',
      '风格',
    ]);
    final personality = _firstMetadataValue(metadata, [
      'personality',
      'personalitySetting',
      'personality_setting',
      '性格设定',
      '性格',
    ]);
    final summaryParts = <String>[
      if (petType != null) petType,
      if (visualStyle != null) visualStyle,
      if (personality != null) personality,
    ];
    if (summaryParts.isNotEmpty) {
      return _summarizePetMetadata(
        petType: petType,
        visualStyle: visualStyle,
        personality: personality,
      );
    }
    final description = _firstMetadataValue(metadata, [
      'description',
      'summary',
      '简介',
      '描述',
    ]);
    if (description != null && !_looksLikePathDescription(description)) {
      return _compactPetListDescription(description);
    }
    return null;
  }

  String _summarizePetMetadata({
    required String? petType,
    required String? visualStyle,
    required String? personality,
  }) {
    final parts = <String>[
      if (petType != null) petType,
      if (visualStyle != null)
        _compactPetMetadataPart(
          visualStyle,
          dropContains: const ['适合桌面悬浮', '轮廓清晰', '无背景', '缩小后'],
          maxSegments: 2,
        ),
      if (personality != null)
        _compactPetMetadataPart(personality, maxSegments: 1),
    ].where((part) => part.trim().isNotEmpty).toList();
    if (parts.isEmpty) {
      return '';
    }
    final sentence = parts.join('，');
    return sentence.endsWith('。') ? sentence : '$sentence。';
  }

  String _compactPetMetadataPart(
    String value, {
    List<String> dropContains = const [],
    int maxSegments = 2,
  }) {
    final segments = value
        .split(RegExp(r'[，,；;。.]'))
        .map((segment) => segment.trim())
        .where((segment) {
          if (segment.isEmpty) return false;
          return !dropContains.any(segment.contains);
        })
        .take(maxSegments)
        .toList();
    return segments.join('，');
  }

  String _compactPetListDescription(String value) {
    final sentence = _compactPetMetadataPart(
      value.replaceAll('\n', ' '),
      dropContains: const ['适合桌面悬浮', '轮廓清晰', '无背景', '缩小后'],
      maxSegments: 3,
    );
    final compact = sentence.isEmpty ? value.trim() : sentence;
    final withoutTrailing = compact.replaceFirst(RegExp(r'[，,；;。.\s]+$'), '');
    final limited = withoutTrailing.length <= 28
        ? withoutTrailing
        : withoutTrailing
              .substring(0, 28)
              .replaceFirst(RegExp(r'[，,；;。.\s]+$'), '');
    return limited.endsWith('。') ? limited : '$limited。';
  }

  String? _firstMetadataValue(Map<String, String> metadata, List<String> keys) {
    for (final key in keys) {
      final value = metadata[key]?.trim();
      if (value != null && value.isNotEmpty) {
        return value;
      }
    }
    return null;
  }

  bool _looksLikePathDescription(String value) {
    final trimmed = value.trim();
    return trimmed.startsWith('/workspace/') ||
        trimmed.startsWith(r'C:\') ||
        trimmed.startsWith('custom:') ||
        trimmed.contains('/.omnibot/pets/') ||
        trimmed.contains('/pets/');
  }

  Future<Map<String, String>> _readPetMarkdownMetadataFor(File file) async {
    final baseName = _baseNameWithoutExtension(file);
    final identityBaseName = _petIdentityBaseName(file);
    final candidates = <File>[
      File('${file.parent.path}${Platform.pathSeparator}${baseName}_readme.md'),
      File('${file.parent.path}${Platform.pathSeparator}${baseName}.md'),
      if (identityBaseName != baseName)
        File(
          '${file.parent.path}${Platform.pathSeparator}${identityBaseName}_readme.md',
        ),
      if (identityBaseName != baseName)
        File(
          '${file.parent.path}${Platform.pathSeparator}${identityBaseName}.md',
        ),
      File('${file.parent.path}${Platform.pathSeparator}README.md'),
    ];
    final workspaceRoot = _workspaceRootForPetFile(file);
    if (workspaceRoot != null) {
      candidates.addAll([
        File(
          '$workspaceRoot${Platform.pathSeparator}pets${Platform.pathSeparator}${baseName}_readme.md',
        ),
        File(
          '$workspaceRoot${Platform.pathSeparator}pets${Platform.pathSeparator}${baseName}.md',
        ),
        if (identityBaseName != baseName)
          File(
            '$workspaceRoot${Platform.pathSeparator}pets${Platform.pathSeparator}${identityBaseName}_readme.md',
          ),
        if (identityBaseName != baseName)
          File(
            '$workspaceRoot${Platform.pathSeparator}pets${Platform.pathSeparator}${identityBaseName}.md',
          ),
      ]);
    }
    for (final candidate in candidates) {
      if (!await candidate.exists()) continue;
      try {
        final text = await candidate.readAsString();
        final displayName =
            _firstMarkdownValue(text, ['名称', '名字', 'name']) ??
            _petNameForFile(file, workspaceRoot ?? file.parent.path);
        final description =
            _firstMarkdownValue(text, [
              '简介',
              '描述',
              'description',
              '视觉风格',
              '类型',
            ]) ??
            _petDescriptionForFile(file, workspaceRoot ?? file.parent.path);
        return {'displayName': displayName, 'description': description};
      } catch (_) {
        return const {};
      }
    }
    return const {};
  }

  Future<bool> _hasPetMetadata(Directory directory) {
    return File('${directory.path}${Platform.pathSeparator}pet.json').exists();
  }

  Future<File?> _preferredCurrentPetImageIn(Directory directory) async {
    for (final name in _preferredPetFileNames) {
      final file = File('${directory.path}${Platform.pathSeparator}$name');
      if (await _isUsablePetImage(file)) {
        return file;
      }
      if (await _isUsablePetSvg(file)) {
        final preview = await _materializeSvgPetImage(file);
        if (preview != null) {
          return preview;
        }
      }
    }
    return null;
  }

  Future<File?> _firstSupportedPetImageIn(
    Directory directory,
    String workspaceRoot,
  ) async {
    final metadataImage = await _firstPetImageFromMetadata(
      directory,
      workspaceRoot,
    );
    if (metadataImage != null) {
      return metadataImage;
    }
    final preferred = await _preferredCurrentPetImageIn(directory);
    if (preferred != null) {
      return preferred;
    }
    final hasMetadata = await _hasPetMetadata(directory);
    final images = await directory
        .list(followLinks: false)
        .where((entity) => entity is File)
        .cast<File>()
        .toList();
    final usableImages = <File>[];
    for (final image in images) {
      if (_isGeneratedPetPreviewFile(image.path) ||
          _looksLikePetAtlas(image.path) ||
          _isAnimationStatePetFile(image.path)) {
        continue;
      }
      if (await _isUsablePetImage(image)) {
        usableImages.add(image);
      } else if (await _isUsablePetSvg(image)) {
        final preview = await _materializeSvgPetImage(image);
        usableImages.add(preview ?? image);
      }
    }
    usableImages.sort((left, right) => left.path.compareTo(right.path));
    if (usableImages.isNotEmpty) {
      return usableImages.first;
    }
    if (hasMetadata) {
      final generatedPreviews =
          images
              .where((image) => _isGeneratedPetPreviewFile(image.path))
              .toList()
            ..sort((left, right) => left.path.compareTo(right.path));
      for (final preview in generatedPreviews) {
        if (await _isUsablePetImage(preview)) {
          return preview;
        }
      }
    }
    return hasMetadata ? _firstPetPreviewFromHtml(directory) : null;
  }

  Future<File?> _firstPetImageFromMetadata(
    Directory directory,
    String workspaceRoot,
  ) async {
    final metadataFile = File(
      '${directory.path}${Platform.pathSeparator}pet.json',
    );
    if (!await metadataFile.exists()) {
      return null;
    }
    Map<String, dynamic> metadata;
    try {
      final decoded = jsonDecode(await metadataFile.readAsString());
      if (decoded is! Map) {
        return null;
      }
      metadata = decoded.map((key, value) => MapEntry(key.toString(), value));
    } catch (_) {
      return null;
    }

    final directImageKeys = [
      'imagePath',
      'image_path',
      'previewPath',
      'preview_path',
      'preview',
      'iconPath',
      'icon_path',
    ];
    for (final key in directImageKeys) {
      final file = await _resolveMetadataPetFile(
        metadata[key],
        directory,
        workspaceRoot,
      );
      if (file == null) {
        continue;
      }
      if (await _isUsablePetImage(file)) {
        if (_looksLikePetAtlas(file.path)) {
          final preview = await _materializeAtlasPetImage(file);
          if (preview != null) {
            return preview;
          }
        }
        return file;
      }
      if (await _isUsablePetSvg(file)) {
        final preview = await _materializeSvgPetImage(file);
        if (preview != null) {
          return preview;
        }
        return file;
      }
      final existingPreview = await _existingGeneratedPetPreviewFor(file);
      if (existingPreview != null) {
        return existingPreview;
      }
      if (file.path.toLowerCase().endsWith('.html')) {
        final preview = await _materializeHtmlPetImage(file);
        if (preview != null) {
          return preview;
        }
      }
    }

    final atlasKeys = [
      'spritesheetPath',
      'spritesheet_path',
      'atlasPath',
      'atlas_path',
    ];
    for (final key in atlasKeys) {
      final file = await _resolveMetadataPetFile(
        metadata[key],
        directory,
        workspaceRoot,
      );
      if (file == null) {
        continue;
      }
      if (!await _isUsablePetImage(file)) {
        final existingPreview = await _existingGeneratedPetPreviewFor(file);
        if (existingPreview != null) {
          return existingPreview;
        }
        continue;
      }
      final preview = await _materializeAtlasPetImage(file);
      if (preview != null) {
        return preview;
      }
      final existingPreview = await _existingGeneratedPetPreviewFor(file);
      if (existingPreview != null) {
        return existingPreview;
      }
    }
    return null;
  }

  Future<File?> _existingGeneratedPetPreviewFor(File sourceFile) async {
    final preview = File('${sourceFile.path}$_generatedPetPreviewSuffix');
    if (await _isUsablePetImage(preview)) {
      return preview;
    }
    return null;
  }

  Future<File?> _resolveMetadataPetFile(
    Object? rawValue,
    Directory directory,
    String workspaceRoot,
  ) async {
    if (rawValue == null) {
      return null;
    }
    final value = rawValue.toString().trim();
    if (value.isEmpty ||
        value.startsWith('http://') ||
        value.startsWith('https://') ||
        value.startsWith('data:')) {
      return null;
    }
    final cleanPath = Uri.decodeComponent(
      value.split('#').first.split('?').first,
    );
    if (cleanPath == '/workspace' || cleanPath.startsWith('/workspace/')) {
      return File(_resolveWorkspaceDisplayPath(cleanPath, workspaceRoot));
    }
    final uri = Uri.tryParse(cleanPath);
    if (uri != null && uri.scheme == 'file') {
      return File.fromUri(uri);
    }
    final asFile = File(cleanPath);
    if (asFile.isAbsolute) {
      return asFile;
    }
    return File('${directory.path}${Platform.pathSeparator}$cleanPath');
  }

  Future<File?> _materializeAtlasPetImage(File atlasFile) async {
    final outputFile = File('${atlasFile.path}$_generatedPetPreviewSuffix');
    try {
      final atlasModified = await atlasFile.lastModified();
      final outputExists = await outputFile.exists();
      final outputFresh =
          outputExists &&
          (await outputFile.length()) >= 12 &&
          (await outputFile.lastModified()).millisecondsSinceEpoch >=
              atlasModified.millisecondsSinceEpoch;
      if (outputFresh && await _isUsablePetImage(outputFile)) {
        return outputFile;
      }

      final bytes = await atlasFile.readAsBytes();
      final codec = await ui.instantiateImageCodec(bytes);
      final frame = await codec.getNextFrame();
      final image = frame.image;
      const atlasColumns = 8;
      final atlasRows = switch (image.height) {
        1872 => 9,
        2288 => 11,
        _ => 0,
      };
      if (image.width != 1536 || atlasRows == 0) {
        image.dispose();
        codec.dispose();
        return null;
      }
      final cellWidth = (image.width / atlasColumns).floor();
      final cellHeight = (image.height / atlasRows).floor();
      if (cellWidth != 192 || cellHeight != 208) {
        image.dispose();
        codec.dispose();
        return null;
      }

      const outputSize = 512;
      final recorder = ui.PictureRecorder();
      final canvas = ui.Canvas(recorder);
      final source = ui.Rect.fromLTWH(
        0,
        0,
        cellWidth.toDouble(),
        cellHeight.toDouble(),
      );
      final scale = math.min(outputSize / cellWidth, outputSize / cellHeight);
      final target = ui.Rect.fromLTWH(
        (outputSize - cellWidth * scale) / 2,
        (outputSize - cellHeight * scale) / 2,
        cellWidth * scale,
        cellHeight * scale,
      );
      canvas.drawImageRect(image, source, target, Paint());
      final picture = recorder.endRecording();
      final preview = await picture.toImage(outputSize, outputSize);
      final byteData = await preview.toByteData(format: ui.ImageByteFormat.png);
      image.dispose();
      codec.dispose();
      picture.dispose();
      preview.dispose();
      final previewBytes = byteData?.buffer.asUint8List();
      if (previewBytes == null || previewBytes.isEmpty) {
        return null;
      }
      await outputFile.writeAsBytes(previewBytes, flush: true);
      await outputFile.setLastModified(atlasModified);
      return outputFile;
    } catch (_) {
      return null;
    }
  }

  static const List<String> _preferredPetFileNames = [
    'current.webp',
    'current.png',
    'current.jpg',
    'current.gif',
    'current.svg',
    'pet.webp',
    'pet.png',
    'pet.jpg',
    'pet.gif',
    'pet.svg',
  ];
  static const String _generatedPetPreviewSuffix = '.omnibot-preview.png';

  bool _isPreferredPetFileName(String path) {
    final fileName = File(path).uri.pathSegments.last.toLowerCase();
    return _preferredPetFileNames.contains(fileName);
  }

  bool _isSupportedPetImage(String path) {
    final lower = path.toLowerCase();
    return lower.endsWith('.webp') ||
        lower.endsWith('.png') ||
        lower.endsWith('.jpg') ||
        lower.endsWith('.jpeg') ||
        lower.endsWith('.gif');
  }

  bool _isSupportedPetSvg(String path) {
    return path.toLowerCase().endsWith('.svg');
  }

  bool _isGeneratedPetPreviewFile(String path) {
    final lower = path.toLowerCase();
    return lower.endsWith(_generatedPetPreviewSuffix) ||
        lower.endsWith('.omnibot-preview.svg');
  }

  bool _isActivePetAlias(String path) {
    final name = File(path).uri.pathSegments.last.toLowerCase();
    return name == 'current.svg' ||
        name == 'current.webp' ||
        name == 'current.png' ||
        name == 'current.jpg' ||
        name == 'current.gif';
  }

  bool _isAnimationStatePetFile(String path) {
    final baseName = _baseNameWithoutExtension(File(path)).toLowerCase();
    final stateSuffixes = [
      '_idle',
      '_working',
      '_thinking',
      '_waiting',
      '_done',
      '_sleeping',
      '-idle',
      '-working',
      '-thinking',
      '-waiting',
      '-done',
      '-sleeping',
    ];
    return stateSuffixes.any(baseName.endsWith);
  }

  int _petCandidateRank(File file) {
    final source = _sourceFileForGeneratedPetPreview(file);
    final normalizedPath = _normalizePath(source.path);
    final baseName = _baseNameWithoutExtension(source).toLowerCase();
    if (baseName == 'current' && normalizedPath.contains('/.omnibot/pets/')) {
      return 0;
    }
    if (baseName.endsWith('_full') || baseName.endsWith('-full')) {
      return 1;
    }
    if (baseName == 'current') {
      return 2;
    }
    return 3;
  }

  bool _looksLikePetAtlas(String path) {
    final name = File(path).uri.pathSegments.last.toLowerCase();
    return name == 'spritesheet.webp' ||
        name == 'spritesheet.png' ||
        name == 'atlas.webp' ||
        name == 'atlas.png';
  }

  Future<bool> _isUsablePetImage(File file) async {
    if (!_isSupportedPetImage(file.path)) {
      return false;
    }
    try {
      if (!await file.exists() || await file.length() < 12) {
        return false;
      }
      final bytes = await file.openRead(0, 12).first;
      return _hasSupportedPetImageHeader(file.path, bytes);
    } catch (_) {
      return false;
    }
  }

  Future<bool> _isUsablePetSvg(File file) async {
    if (!_isSupportedPetSvg(file.path)) {
      return false;
    }
    try {
      if (!await file.exists() || await file.length() < 12) {
        return false;
      }
      final head = await file.openRead(0, 512).transform(utf8.decoder).join();
      return head.toLowerCase().contains('<svg');
    } catch (_) {
      return false;
    }
  }

  Future<File?> _materializeSvgPetImage(File svgFile) async {
    final outputFile = File('${svgFile.path}$_generatedPetPreviewSuffix');
    try {
      final svgModified = await svgFile.lastModified();
      final outputExists = await outputFile.exists();
      final existingUsable =
          outputExists && await _isUsablePetImage(outputFile);
      final pictureInfo = await vg.loadPicture(SvgFileLoader(svgFile), null);
      final sourceSize = pictureInfo.size;
      if (sourceSize.width <= 0 || sourceSize.height <= 0) {
        pictureInfo.picture.dispose();
        return existingUsable ? outputFile : null;
      }
      const outputSize = 512;
      final recorder = ui.PictureRecorder();
      final canvas = ui.Canvas(recorder);
      final scale = math.min(
        outputSize / sourceSize.width,
        outputSize / sourceSize.height,
      );
      canvas.translate(
        (outputSize - sourceSize.width * scale) / 2,
        (outputSize - sourceSize.height * scale) / 2,
      );
      canvas.scale(scale);
      canvas.drawPicture(pictureInfo.picture);
      final rasterPicture = recorder.endRecording();
      final image = await rasterPicture.toImage(outputSize, outputSize);
      final byteData = await image.toByteData(format: ui.ImageByteFormat.png);
      pictureInfo.picture.dispose();
      rasterPicture.dispose();
      image.dispose();
      final bytes = byteData?.buffer.asUint8List();
      if (bytes == null || bytes.isEmpty) {
        return existingUsable ? outputFile : null;
      }
      await outputFile.writeAsBytes(bytes, flush: true);
      await outputFile.setLastModified(svgModified);
      return outputFile;
    } catch (_) {
      if (await _isUsablePetImage(outputFile)) {
        return outputFile;
      }
      return null;
    }
  }

  Future<File?> _firstPetPreviewFromHtml(Directory directory) async {
    final preferredNames = ['index.html', 'preview.html'];
    final htmlFiles = <File>[];
    for (final name in preferredNames) {
      final file = File('${directory.path}${Platform.pathSeparator}$name');
      if (await file.exists()) {
        htmlFiles.add(file);
      }
    }
    if (htmlFiles.isEmpty) {
      final allFiles = await directory
          .list(followLinks: false)
          .where((entity) => entity is File)
          .cast<File>()
          .toList();
      htmlFiles.addAll(
        allFiles.where((file) => file.path.toLowerCase().endsWith('.html')),
      );
    }
    for (final htmlFile in htmlFiles) {
      final image = await _materializeHtmlPetImage(htmlFile);
      if (image != null) {
        return image;
      }
    }
    return null;
  }

  Future<File?> _materializeHtmlPetImage(File htmlFile) async {
    try {
      final html = await htmlFile.readAsString();
      final referenced = await _firstReferencedPetImage(htmlFile, html);
      if (referenced != null) {
        return referenced;
      }
      final svgMatch = RegExp(
        r'<svg[\s\S]*?</svg>',
        caseSensitive: false,
      ).firstMatch(html);
      final svgText = svgMatch?.group(0);
      if (svgText == null || svgText.trim().isEmpty) {
        return null;
      }
      final svgFile = File('${htmlFile.path}.omnibot-preview.svg');
      final htmlModified = await htmlFile.lastModified();
      final svgExists = await svgFile.exists();
      final svgFresh =
          svgExists &&
          (await svgFile.lastModified()).millisecondsSinceEpoch >=
              htmlModified.millisecondsSinceEpoch;
      if (!svgFresh || await svgFile.readAsString() != svgText) {
        await svgFile.writeAsString(svgText, flush: true);
        await svgFile.setLastModified(htmlModified);
      }
      return _materializeSvgPetImage(svgFile);
    } catch (_) {
      return null;
    }
  }

  Future<File?> _firstReferencedPetImage(File htmlFile, String html) async {
    final srcMatches = RegExp(
      r'''(?:src|href)=["']([^"']+)["']''',
      caseSensitive: false,
    ).allMatches(html);
    for (final match in srcMatches) {
      final value = match.group(1)?.trim();
      if (value == null ||
          value.isEmpty ||
          value.startsWith('http://') ||
          value.startsWith('https://') ||
          value.startsWith('data:')) {
        continue;
      }
      final relative = Uri.decodeComponent(
        value.split('#').first.split('?').first,
      );
      final file = File(
        '${htmlFile.parent.path}${Platform.pathSeparator}$relative',
      );
      if (await _isUsablePetImage(file)) {
        return file;
      }
      if (await _isUsablePetSvg(file)) {
        final preview = await _materializeSvgPetImage(file);
        if (preview != null) {
          return preview;
        }
      }
    }
    return null;
  }

  bool _hasSupportedPetImageHeader(String path, List<int> bytes) {
    final lower = path.toLowerCase();
    if (lower.endsWith('.png')) {
      return bytes.length >= 8 &&
          bytes[0] == 0x89 &&
          bytes[1] == 0x50 &&
          bytes[2] == 0x4E &&
          bytes[3] == 0x47;
    }
    if (lower.endsWith('.jpg') || lower.endsWith('.jpeg')) {
      return bytes.length >= 3 &&
          bytes[0] == 0xFF &&
          bytes[1] == 0xD8 &&
          bytes[2] == 0xFF;
    }
    if (lower.endsWith('.gif')) {
      return bytes.length >= 6 &&
          bytes[0] == 0x47 &&
          bytes[1] == 0x49 &&
          bytes[2] == 0x46;
    }
    if (lower.endsWith('.webp')) {
      return bytes.length >= 12 &&
          bytes[0] == 0x52 &&
          bytes[1] == 0x49 &&
          bytes[2] == 0x46 &&
          bytes[3] == 0x46 &&
          bytes[8] == 0x57 &&
          bytes[9] == 0x45 &&
          bytes[10] == 0x42 &&
          bytes[11] == 0x50;
    }
    return false;
  }

  String _resolveSelectedPetId({
    required String selectedId,
    required String selectedPath,
    required List<_OverlayPetOption> options,
  }) {
    if (selectedPath.isEmpty ||
        selectedPath == '__builtin_xiaowan__' ||
        selectedId == 'builtin:xiaowan') {
      return _builtinPet.id;
    }
    final byId = options.any(
      (option) => !option.isBuiltin && option.id == selectedId,
    );
    if (byId) return selectedId;
    final normalizedSelected = _normalizePath(selectedPath);
    return options
        .firstWhere(
          (option) =>
              _normalizePath(option.imagePath) == normalizedSelected ||
              _normalizePath(_playbackPathForPetOption(option)) ==
                  normalizedSelected,
          orElse: () => options.first,
        )
        .id;
  }

  String _petIdForPath(String path, String workspaceRoot) {
    final normalized = _normalizePath(path);
    final normalizedRoot = _normalizePath(workspaceRoot);
    if (normalizedRoot.isNotEmpty &&
        (normalized == normalizedRoot ||
            normalized.startsWith('$normalizedRoot/'))) {
      return 'custom:${normalized.substring(normalizedRoot.length).replaceFirst(RegExp(r'^/'), '')}';
    }
    return 'custom:$normalized';
  }

  String _loosePetIdForPath(String path, String workspaceRoot) {
    final source = _sourceFileForGeneratedPetPreview(File(path));
    final baseName = _petIdentityBaseName(source).toLowerCase();
    final parent = _normalizePath(source.parent.path);
    final normalizedRoot = _normalizePath(workspaceRoot);
    final relativeParent =
        normalizedRoot.isNotEmpty && parent.startsWith('$normalizedRoot/')
        ? parent.substring(normalizedRoot.length + 1)
        : parent;
    return 'custom:$relativeParent/$baseName';
  }

  String _petIdentityBaseName(File file) {
    return _baseNameWithoutExtension(_sourceFileForGeneratedPetPreview(file))
        .replaceFirst(RegExp(r'[-_]full$', caseSensitive: false), '')
        .replaceFirst(RegExp(r'[-_]preview$', caseSensitive: false), '')
        .replaceFirst(RegExp(r'[-_]current$', caseSensitive: false), '');
  }

  String _petNameForFile(File file, String workspaceRoot) {
    final displayFile = _sourceFileForGeneratedPetPreview(file);
    final normalizedRoot = _normalizePath(workspaceRoot);
    final topLevelPetDirs = {
      _normalizePath('$workspaceRoot/.omnibot/pets'),
      _normalizePath('$workspaceRoot/pets'),
      normalizedRoot,
    };
    final parentPath = _normalizePath(displayFile.parent.path);
    final parentSegments = displayFile.parent.uri.pathSegments
        .where((segment) => segment.isNotEmpty)
        .toList();
    final parentName =
        topLevelPetDirs.contains(parentPath) || parentSegments.isEmpty
        ? ''
        : parentSegments.last;
    final fileBaseName = _petIdentityBaseName(displayFile);
    final rawName = parentName.isEmpty
        ? (fileBaseName == 'current' ? '自定义宠物' : fileBaseName)
        : parentName;
    return rawName
        .replaceAll(RegExp(r'[-_]+'), ' ')
        .trim()
        .split(' ')
        .where((part) => part.isNotEmpty)
        .map((part) => part[0].toUpperCase() + part.substring(1))
        .join(' ');
  }

  String _petDescriptionForFile(File file, String workspaceRoot) {
    final name = _petNameForFile(file, workspaceRoot);
    return name.isEmpty ? '自定义桌面悬浮窗宠物' : '$name，适合桌面悬浮的自定义电子宠物';
  }

  int _petSortTimestamp(File file) {
    final source = _sourceFileForGeneratedPetPreview(file);
    final candidates = <FileSystemEntity>[
      source,
      file,
      File('${source.parent.path}${Platform.pathSeparator}pet.json'),
      source.parent,
    ];
    var newest = 0;
    for (final candidate in candidates) {
      try {
        if (!candidate.existsSync()) {
          continue;
        }
        final modified = switch (candidate) {
          File() => candidate.lastModifiedSync().millisecondsSinceEpoch,
          Directory() => candidate.statSync().modified.millisecondsSinceEpoch,
          _ => candidate.statSync().modified.millisecondsSinceEpoch,
        };
        if (modified > newest) {
          newest = modified;
        }
      } catch (_) {
        continue;
      }
    }
    return newest;
  }

  String _displayFileNameForPetImage(File file) {
    final name = file.uri.pathSegments.last;
    if (name.toLowerCase().endsWith(_generatedPetPreviewSuffix)) {
      return name.substring(0, name.length - _generatedPetPreviewSuffix.length);
    }
    return name;
  }

  String _displayPathForPetImage(File file) {
    final path = file.path;
    if (path.toLowerCase().endsWith(_generatedPetPreviewSuffix)) {
      return path.substring(0, path.length - _generatedPetPreviewSuffix.length);
    }
    return path;
  }

  File _sourceFileForGeneratedPetPreview(File file) {
    final path = _displayPathForPetImage(file);
    if (path == file.path) {
      return file;
    }
    return File(path);
  }

  String _baseNameWithoutExtension(File file) {
    return _displayFileNameForPetImage(file)
        .replaceAll(RegExp(r'\.[^.]+$'), '')
        .trim();
  }

  String _pathBaseName(String path) {
    final segments = _normalizePath(path)
        .split('/')
        .where((segment) => segment.isNotEmpty)
        .toList();
    return segments.isEmpty ? '' : segments.last;
  }

  String? _workspaceRootForPetFile(File file) {
    final normalized = _normalizePath(file.path);
    for (final marker in ['/.omnibot/pets/', '/pets/']) {
      final markerIndex = normalized.indexOf(marker);
      if (markerIndex > 0) {
        return normalized.substring(0, markerIndex);
      }
    }
    return null;
  }

  String? _firstMarkdownValue(String text, List<String> labels) {
    final lines = const LineSplitter().convert(text);
    for (final rawLine in lines) {
      final line = rawLine
          .replaceFirst(RegExp(r'^\s*[-*]\s*'), '')
          .replaceFirst(RegExp(r'^\s*#+\s*'), '')
          .trim();
      for (final label in labels) {
        final match = RegExp(
          '^${RegExp.escape(label)}\\s*[:：]\\s*(.+)\$',
          caseSensitive: false,
        ).firstMatch(line);
        final value = match?.group(1)?.trim();
        if (value != null && value.isNotEmpty) {
          return value;
        }
      }
    }
    return null;
  }

  String _resolveWorkspaceDisplayPath(String path, String workspaceRoot) {
    final trimmed = path.trim();
    if (trimmed == '/workspace') return workspaceRoot;
    if (trimmed.startsWith('/workspace/')) {
      return '$workspaceRoot/${trimmed.substring('/workspace/'.length)}';
    }
    return trimmed;
  }

  String _normalizePath(String path) {
    return path.trim().replaceAll('\\', '/').replaceAll(RegExp(r'/+$'), '');
  }

  Future<void> _importPetPackage() async {
    if (_petBusy) return;
    setState(() => _petBusy = true);
    try {
      final selectedFile = await FilePicker.pickFile(
        type: FileType.custom,
        allowedExtensions: const ['zip'],
      );
      if (selectedFile == null) {
        return;
      }
      final bytes = await selectedFile.readAsBytes();
      if (bytes.isEmpty) {
        throw const PetPackageException('无法读取宠物压缩包');
      }
      final installed = await const PetPackageInstaller().installArchiveBytes(
        archiveBytes: bytes,
        petsRootPath: _petsDirectoryPath,
      );
      await _loadPetSettings(revalidate: true);
      if (!await waitForPageReady() || !mounted) return;
      final installedPath = _normalizePath(installed.spritesheetFile.path);
      _OverlayPetOption? installedOption;
      for (final option in _petOptions) {
        if (!option.isBuiltin &&
            _normalizePath(_playbackPathForPetOption(option)) ==
                installedPath) {
          installedOption = option;
          break;
        }
      }
      if (installedOption == null) {
        throw const PetPackageException('宠物已写入，但未能加入外观列表');
      }
      await _applyPetSelection(installedOption);
      if (!mounted) return;
      showToast(context.trLegacy('宠物已导入并选中'), type: ToastType.success);
    } catch (error) {
      if (!mounted) return;
      final message = error is PetPackageException
          ? error.message
          : error.toString();
      showToast(
        '${context.trLegacy('导入宠物失败')}：$message',
        type: ToastType.error,
      );
    } finally {
      if (mounted) setState(() => _petBusy = false);
    }
  }

  Future<void> _refreshPetOptions() async {
    await _loadPetSettings(revalidate: true);
    if (!await waitForPageReady() || !mounted) return;
    final selectedOption = _petOptions.firstWhere(
      (option) => option.id == _selectedPetId,
      orElse: () => _petOptions.first,
    );
    await OverlayService.setPetOverlayImagePath(
      selectedOption.isBuiltin ? '' : _playbackPathForPetOption(selectedOption),
      selectedId: selectedOption.id,
    );
    if (!mounted) return;
    showToast(context.trLegacy('宠物列表已刷新'), type: ToastType.success);
  }

  Future<void> _selectPet(_OverlayPetOption option) async {
    if (_petBusy) return;
    setState(() => _petBusy = true);
    try {
      await _applyPetSelection(option);
    } catch (error) {
      if (!mounted) return;
      showToast(context.trLegacy('选择宠物失败'), type: ToastType.error);
    } finally {
      if (mounted) setState(() => _petBusy = false);
    }
  }

  Future<void> _applyPetSelection(_OverlayPetOption option) async {
    final imagePath = option.isBuiltin ? '' : _playbackPathForPetOption(option);
    final synced = await OverlayService.setPetOverlayImagePath(
      imagePath,
      selectedId: option.id,
    );
    if (!synced) {
      throw Exception('native_sync_failed');
    }
    await StorageService.setPetOverlaySelectedId(option.id);
    await StorageService.setPetOverlayImagePath(imagePath);
    if (!mounted) return;
    setState(() {
      _selectedPetId = option.id;
    });
  }

  String _playbackPathForPetOption(_OverlayPetOption option) {
    if (option.isBuiltin || option.imagePath.isEmpty) {
      return '';
    }
    return _displayPathForPetImage(File(option.imagePath));
  }

  Widget _buildPetCard() {
    final palette = context.omniPalette;
    final selectedOption = _petOptions.firstWhere(
      (option) => option.id == _selectedPetId,
      orElse: () => _petOptions.first,
    );
    final selectedName = selectedOption.isBuiltin
        ? context.trLegacy(selectedOption.name)
        : selectedOption.name;
    return DecoratedBox(
      key: const ValueKey('appearance-pet-card'),
      decoration: omniSettingsSurfaceDecoration(context),
      child: ClipRRect(
        borderRadius: BorderRadius.circular(16),
        child: Column(
          children: [
            InkWell(
              onTap: () {
                final willExpand = !_petExpanded;
                setState(() => _petExpanded = willExpand);
                if (willExpand) {
                  unawaited(_loadPetSettings());
                }
              },
              child: Padding(
                padding: const EdgeInsets.fromLTRB(16, 14, 14, 14),
                child: Row(
                  children: [
                    if (!_petExpanded && selectedOption.isBuiltin) ...[
                      const _BuiltinPetThumbnail(),
                      const SizedBox(width: 8),
                    ],
                    Expanded(
                      child: Column(
                        crossAxisAlignment: CrossAxisAlignment.start,
                        children: [
                          Text(
                            context.trLegacy('宠物'),
                            style: TextStyle(
                              fontSize: 15,
                              fontWeight: FontWeight.w600,
                              color: palette.textPrimary,
                            ),
                          ),
                          const SizedBox(height: 3),
                          Text(
                            '${context.trLegacy('已选')}：$selectedName',
                            maxLines: 1,
                            overflow: TextOverflow.ellipsis,
                            style: TextStyle(
                              fontSize: 12.5,
                              color: palette.textSecondary,
                            ),
                          ),
                        ],
                      ),
                    ),
                    const SizedBox(width: 8),
                    OmniCircleButton(
                      tooltip: context.trLegacy('刷新'),
                      onPressed: _petBusy ? null : _refreshPetOptions,
                      icon: LucideIcons.refreshCw,
                      foregroundColor: palette.textSecondary,
                    ),
                    const SizedBox(width: 2),
                    Icon(
                      _petExpanded
                          ? LucideIcons.chevronUp
                          : LucideIcons.chevronDown,
                      size: 18,
                      color: palette.textTertiary,
                    ),
                  ],
                ),
              ),
            ),
            AnimatedCrossFade(
              firstChild: const SizedBox.shrink(),
              secondChild: Column(
                children: [
                  Divider(height: 1, color: palette.borderSubtle),
                  BuiltinPetPreview(
                    active: _petExpanded,
                    name: context.trLegacy(_builtinPet.name),
                    description: context.trLegacy(_builtinPet.description),
                    selected: selectedOption.isBuiltin,
                    onSelect: _petBusy ? null : () => _selectPet(_builtinPet),
                  ),
                  _buildPetImportTile(),
                  ..._petOptions
                      .where((option) => !option.isBuiltin)
                      .map(_buildPetOptionTile),
                ],
              ),
              crossFadeState: _petExpanded
                  ? CrossFadeState.showSecond
                  : CrossFadeState.showFirst,
              duration: const Duration(milliseconds: 180),
            ),
          ],
        ),
      ),
    );
  }

  Widget _buildPetImportTile() {
    final palette = context.omniPalette;
    return Padding(
      padding: const EdgeInsets.fromLTRB(16, 14, 16, 14),
      child: Row(
        children: [
          Icon(LucideIcons.fileArchive, size: 22, color: palette.textSecondary),
          const SizedBox(width: 12),
          Expanded(
            child: Column(
              crossAxisAlignment: CrossAxisAlignment.start,
              children: [
                Text(
                  context.trLegacy('导入 Codex 宠物包'),
                  style: TextStyle(
                    fontSize: 14,
                    fontWeight: FontWeight.w600,
                    color: palette.textPrimary,
                  ),
                ),
                const SizedBox(height: 3),
                Text(
                  context.trLegacy(
                    '支持 .codex-pet.zip（pet.json + spritesheet.webp）',
                  ),
                  style: TextStyle(fontSize: 12, color: palette.textSecondary),
                ),
              ],
            ),
          ),
          const SizedBox(width: 12),
          OutlinedButton.icon(
            key: const ValueKey('pet-package-import-button'),
            onPressed: _petBusy ? null : _importPetPackage,
            icon: const Icon(LucideIcons.fileUp, size: 18),
            label: Text(context.trLegacy('上传压缩包')),
          ),
        ],
      ),
    );
  }

  Widget _buildPetOptionTile(_OverlayPetOption option) {
    final palette = context.omniPalette;
    final selected = option.id == _selectedPetId;
    return DecoratedBox(
      decoration: BoxDecoration(
        border: Border(top: BorderSide(color: palette.borderSubtle)),
      ),
      child: Padding(
        padding: const EdgeInsets.fromLTRB(16, 14, 16, 14),
        child: Row(
          children: [
            _buildPetPreview(option),
            const SizedBox(width: 14),
            Expanded(
              child: Column(
                crossAxisAlignment: CrossAxisAlignment.start,
                children: [
                  Text(
                    option.name,
                    style: TextStyle(
                      fontSize: 15,
                      fontWeight: FontWeight.w600,
                      color: palette.textPrimary,
                    ),
                  ),
                  const SizedBox(height: 4),
                  Text(
                    context.trLegacy(option.description),
                    maxLines: 2,
                    overflow: TextOverflow.ellipsis,
                    style: TextStyle(
                      fontSize: 12,
                      color: palette.textSecondary,
                    ),
                  ),
                  if (option.animationLabel.isNotEmpty) ...[
                    const SizedBox(height: 5),
                    Text(
                      context.trLegacy(option.animationLabel),
                      style: TextStyle(
                        fontSize: 11,
                        fontWeight: FontWeight.w600,
                        color: palette.accentPrimary,
                      ),
                    ),
                  ],
                ],
              ),
            ),
            const SizedBox(width: 12),
            FilledButton.tonal(
              onPressed: selected || _petBusy ? null : () => _selectPet(option),
              child: Text(context.trLegacy(selected ? '已选' : '选择')),
            ),
          ],
        ),
      ),
    );
  }

  Widget _buildPetPreview(_OverlayPetOption option) {
    final palette = context.omniPalette;
    final imageFile = File(option.imagePath);
    final imageStamp = imageFile.existsSync()
        ? imageFile.lastModifiedSync().millisecondsSinceEpoch
        : 0;
    final isSvg = option.imagePath.toLowerCase().endsWith('.svg');
    return Container(
      width: 58,
      height: 58,
      decoration: BoxDecoration(
        color: palette.surfaceSecondary,
        borderRadius: BorderRadius.circular(8),
        border: Border.all(color: palette.borderSubtle),
      ),
      clipBehavior: Clip.antiAlias,
      child: Padding(
        padding: const EdgeInsets.all(6),
        child: isSvg
            ? SvgPicture.file(
                imageFile,
                key: ValueKey('${option.imagePath}:$imageStamp'),
                fit: BoxFit.contain,
                placeholderBuilder: (_) =>
                    Icon(LucideIcons.pawPrint, color: palette.textSecondary),
              )
            : Image.file(
                imageFile,
                key: ValueKey('${option.imagePath}:$imageStamp'),
                fit: BoxFit.contain,
                errorBuilder: (_, __, ___) =>
                    Icon(LucideIcons.imageOff, color: palette.textSecondary),
              ),
      ),
    );
  }

  Widget _buildSliderRow({
    required Key sliderKey,
    required String label,
    required String subtitle,
    required double value,
    required double min,
    required double max,
    required ValueChanged<double> onChanged,
    String Function(double value)? valueFormatter,
  }) {
    final palette = context.omniPalette;
    String formatValue(double value) =>
        valueFormatter?.call(value) ?? value.toStringAsFixed(2);
    return Padding(
      padding: const EdgeInsets.only(bottom: 8),
      child: Column(
        crossAxisAlignment: CrossAxisAlignment.start,
        children: [
          Row(
            children: [
              Expanded(
                child: Text(
                  context.trLegacy(label),
                  style: TextStyle(
                    fontSize: 14,
                    fontWeight: FontWeight.w500,
                    color: palette.textPrimary,
                  ),
                ),
              ),
              const SizedBox(width: 12),
              Container(
                padding: const EdgeInsets.symmetric(
                  horizontal: 10,
                  vertical: 4,
                ),
                decoration: BoxDecoration(
                  color: palette.surfaceSecondary,
                  borderRadius: BorderRadius.circular(1000),
                ),
                child: Text(
                  formatValue(value),
                  style: TextStyle(
                    fontSize: 13,
                    fontWeight: FontWeight.w500,
                    color: palette.textSecondary,
                    fontFeatures: const [ui.FontFeature.tabularFigures()],
                  ),
                ),
              ),
            ],
          ),
          const SizedBox(height: 2),
          Text(
            context.trLegacy(subtitle),
            style: TextStyle(fontSize: 12, color: palette.textSecondary),
          ),
          const SizedBox(height: 8),
          OmniSlider(
            key: sliderKey,
            value: value,
            min: min,
            max: max,
            onChanged: onChanged,
            semanticLabel: context.trLegacy(label),
            semanticFormatterCallback: formatValue,
          ),
        ],
      ),
    );
  }

  Widget _buildTextColorSection() {
    final palette = context.omniPalette;
    final selectedHex = normalizeAppBackgroundHexColor(
      _draftConfig.chatTextHexColor,
    );
    return Column(
      crossAxisAlignment: CrossAxisAlignment.start,
      children: [
        Text(
          context.l10n.appearanceTextColorTitle,
          style: TextStyle(
            fontSize: 14,
            fontWeight: FontWeight.w500,
            color: palette.textPrimary,
          ),
        ),
        const SizedBox(height: 2),
        Text(
          context.l10n.appearanceTextColorSubtitle,
          style: TextStyle(fontSize: 12, color: palette.textSecondary),
        ),
        const SizedBox(height: 10),
        Wrap(
          spacing: 10,
          runSpacing: 10,
          crossAxisAlignment: WrapCrossAlignment.center,
          children: [
            _buildChoicePill(
              key: const ValueKey('appearance-text-color-auto'),
              label: context.l10n.appearanceTextColorAuto,
              selected:
                  _draftConfig.chatTextColorMode ==
                  AppBackgroundTextColorMode.auto,
              onSelected: () {
                _textColorController.text = '';
                _applyDraftConfig(
                  _draftConfig.copyWith(
                    chatTextColorMode: AppBackgroundTextColorMode.auto,
                    chatTextHexColor: '',
                  ),
                );
              },
            ),
            ..._kAppearanceTextColorPresets.map((preset) {
              final selected =
                  _draftConfig.chatTextColorMode ==
                      AppBackgroundTextColorMode.custom &&
                  selectedHex == preset.hex;
              return InkWell(
                key: ValueKey('appearance-text-color-${preset.hex}'),
                onTap: () {
                  _textColorController.text = preset.hex;
                  _applyDraftConfig(
                    _draftConfig.copyWith(
                      chatTextColorMode: AppBackgroundTextColorMode.custom,
                      chatTextHexColor: preset.hex,
                    ),
                  );
                },
                borderRadius: BorderRadius.circular(999),
                child: AnimatedContainer(
                  duration: const Duration(milliseconds: 160),
                  width: 30,
                  height: 30,
                  decoration: BoxDecoration(
                    color: preset.color,
                    shape: BoxShape.circle,
                    border: Border.all(
                      color: selected
                          ? palette.accentPrimary
                          : palette.borderStrong,
                      width: selected ? 2.5 : 1.2,
                    ),
                  ),
                ),
              );
            }),
          ],
        ),
        const SizedBox(height: 12),
        TextField(
          key: const ValueKey('appearance-text-color-field'),
          controller: _textColorController,
          style: TextStyle(fontSize: 13.5, color: palette.textPrimary),
          decoration: omniSettingsInputDecoration(
            context,
            labelText: context.l10n.appearanceCustomColorLabel,
            hintText: context.l10n.appearanceCustomColorHint,
            errorText: _textColorErrorText,
          ),
        ),
      ],
    );
  }

  Widget _buildCard({required Widget child}) {
    return Padding(padding: const EdgeInsets.all(18), child: child);
  }

  void _scheduleDraftVisualProfileRefresh() {
    final previewConfig = _previewConfig;
    _previewProfileDebounceTimer?.cancel();
    final fallbackProfile = AppBackgroundVisualProfile.derive(
      config: previewConfig,
    );
    if (mounted) {
      setState(() {
        _draftVisualProfile = fallbackProfile;
      });
    } else {
      _draftVisualProfile = fallbackProfile;
    }
    final token = ++_previewProfileToken;
    _previewProfileDebounceTimer = Timer(const Duration(milliseconds: 140), () {
      unawaited(_refreshDraftVisualProfile(token, previewConfig));
    });
  }

  Future<void> _refreshDraftVisualProfile(
    int token,
    AppBackgroundConfig previewConfig,
  ) async {
    if (!await waitForPageReady() || token != _previewProfileToken) return;
    final analyzed = await AppBackgroundService.analyzeVisualProfile(
      previewConfig,
    );
    if (!await waitForPageReady() || token != _previewProfileToken) {
      return;
    }
    setState(() {
      _draftVisualProfile = analyzed;
    });
  }
}
