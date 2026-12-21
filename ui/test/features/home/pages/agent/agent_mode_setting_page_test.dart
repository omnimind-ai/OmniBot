import 'dart:async';

import 'package:flutter/material.dart';
import 'package:flutter/services.dart';
import 'package:flutter_test/flutter_test.dart';
import 'package:go_router/go_router.dart';
import 'package:lucide_icons_flutter/lucide_icons.dart';
import 'package:shared_preferences/shared_preferences.dart';
import 'package:ui/core/router/go_router_manager.dart';
import 'package:ui/features/home/pages/agent/agent_mode_setting_page.dart';
import 'package:ui/l10n/generated/app_localizations.dart';
import 'package:ui/services/storage_service.dart';
import 'package:ui/theme/app_theme.dart';
import 'package:ui/widgets/navigation/open_container.dart';
import 'package:ui/widgets/settings_detail_sheet.dart';
import 'package:ui/widgets/settings_ui.dart';

void main() {
  TestWidgetsFlutterBinding.ensureInitialized();

  const agentRuntimeChannel = MethodChannel('cn.com.omnimind.bot/AgentRuntime');
  const pluginPlatformChannel = MethodChannel(
    'cn.com.omnimind.bot/PluginPlatform',
  );

  Finder tagFor(String id) => find.descendant(
    of: find.byKey(Key('agent-config-$id')),
    matching: find.byType(OmniStatusTag),
  );

  void expectTag(
    WidgetTester tester,
    String id,
    String label,
    OmniStatusTone tone,
  ) {
    final tag = tester.widget<OmniStatusTag>(tagFor(id));
    expect(tag.label, label, reason: id);
    expect(tag.tone, tone, reason: id);
  }

  setUp(() async {
    SharedPreferences.setMockInitialValues(<String, Object>{});
    await StorageService.init();
    TestDefaultBinaryMessengerBinding.instance.defaultBinaryMessenger
        .setMockMethodCallHandler(agentRuntimeChannel, (call) async {
          if (call.method != 'agent/list') return null;
          return <String, dynamic>{
            'agents': <Map<String, dynamic>>[
              _agent('codex-acp', 'Codex', 'codex-acp', 'online'),
              _agent(
                'claude-code-acp',
                'Claude Code',
                'claude-agent-acp',
                'missing',
              ),
              _agent(
                'opencode-acp',
                'OpenCode',
                'opencode',
                'offline',
                arguments: const ['acp'],
              ),
              _agent(
                'kimi-code-acp',
                'Kimi Code',
                'kimi',
                'unchecked',
                managedAdapter: true,
                lastCheckError: 'Harness 未初始化，请点击“安装官方 Harness”准备运行组件。',
              ),
            ],
          };
        });
    TestDefaultBinaryMessengerBinding.instance.defaultBinaryMessenger
        .setMockMethodCallHandler(pluginPlatformChannel, (call) async {
          if (call.method == 'listActions') return <dynamic>[];
          return null;
        });
  });

  tearDown(() {
    TestDefaultBinaryMessengerBinding.instance.defaultBinaryMessenger
        .setMockMethodCallHandler(agentRuntimeChannel, null);
    TestDefaultBinaryMessengerBinding.instance.defaultBinaryMessenger
        .setMockMethodCallHandler(pluginPlatformChannel, null);
  });

  testWidgets('catalog order survives grouping, filters and search', (
    tester,
  ) async {
    tester.view.physicalSize = const Size(1100, 2400);
    tester.view.devicePixelRatio = 1;
    addTearDown(tester.view.resetPhysicalSize);
    addTearDown(tester.view.resetDevicePixelRatio);
    TestDefaultBinaryMessengerBinding.instance.defaultBinaryMessenger
        .setMockMethodCallHandler(agentRuntimeChannel, (call) async {
          if (call.method != 'agent/list') return null;
          return {
            'agents': [
              _agent('xiaowan-acp', '小万', 'xiaowan', 'online'),
              _agent('na-cloud', 'Na', 'na-cloud', 'offline'),
              _agent('claude-code-acp', 'Claude Code', 'claude', 'online'),
              _agent('codex-acp', 'Codex', 'codex', 'online'),
              _agent('opencode-acp', 'OpenCode', 'opencode', 'missing'),
              _agent('pi-acp', 'Pi', 'pi', 'online'),
              _agent('kimi-code-acp', 'Kimi Code', 'kimi', 'missing'),
              {
                ..._agent('custom-z', 'Z Agent', 'z', 'online'),
                'builtIn': false,
              },
              {
                ..._agent('custom-a', 'A Agent', 'a', 'online'),
                'builtIn': false,
              },
            ],
          };
        });
    await tester.pumpWidget(
      MaterialApp(
        theme: AppTheme.lightTheme,
        localizationsDelegates: AppLocalizations.localizationsDelegates,
        supportedLocales: AppLocalizations.supportedLocales,
        locale: const Locale('zh'),
        home: const AgentModeSettingPage(embedded: true),
      ),
    );
    await tester.pumpAndSettle();

    void expectOrder(List<String> names) {
      for (var index = 1; index < names.length; index++) {
        expect(
          tester.getTopLeft(find.text(names[index - 1])).dy,
          lessThan(tester.getTopLeft(find.text(names[index])).dy),
          reason: '${names[index - 1]} must precede ${names[index]}',
        );
      }
    }

    // Default view keeps ready/installed assistants up top and folds optional
    // uninstalled third-party agents neatly underneath.
    expect(find.text('我的助手'), findsOneWidget);
    expect(find.text('自定义 Agent'), findsOneWidget);
    expectOrder(['小万', 'Na', 'Claude Code', 'Codex', 'Pi', 'Z Agent', 'A Agent']);
    // Uninstalled optional managed agents stay collapsed until expanded.
    expect(find.byKey(const Key('agent-more-third-party-toggle')), findsNothing);
    // Search finds matching agents across the full catalog in order.
    await tester.tap(find.byKey(const Key('agent-search-button')));
    await tester.pumpAndSettle();
    await tester.enterText(
      find.byKey(const Key('agent-contact-search')),
      'code',
    );
    await tester.pumpAndSettle();
    expectOrder(['Claude Code', 'Codex', 'OpenCode', 'Kimi Code']);
    expect(tester.takeException(), isNull);
  });

  testWidgets(
    'unchecked labels distinguish installation, launch and connection checks',
    (tester) async {
      tester.view.physicalSize = const Size(390, 1800);
      tester.view.devicePixelRatio = 1;
      addTearDown(tester.view.resetPhysicalSize);
      addTearDown(tester.view.resetDevicePixelRatio);
      Map<String, dynamic> unchecked(String id) => {
        ..._agent(id, id, id, 'unchecked', managedAdapter: true),
        'installed': null,
      };
      TestDefaultBinaryMessengerBinding.instance.defaultBinaryMessenger
          .setMockMethodCallHandler(agentRuntimeChannel, (call) async {
            if (call.method != 'agent/list') return null;
            return {
              'agents': [
                _agent('xiaowan-acp', '小万', 'xiaowan', 'unchecked'),
                _agent('na-cloud', 'Na', 'na-cloud', 'unchecked'),
                unchecked('first'),
                {...unchecked('present'), 'installed': true},
                {
                  ...unchecked('version'),
                  'packageVersion': {'installedVersion': '1.2.3'},
                },
                {...unchecked('inconclusive'), 'lastCheckAt': 1000},
                {
                  ...unchecked('disabled'),
                  'enabled': false,
                  'lastCheckError': 'Agent is disabled.',
                },
                {
                  ...unchecked('custom'),
                  'builtIn': false,
                  'managedAdapter': false,
                },
                {
                  ...unchecked('absent'),
                  'installed': false,
                  'uninstallable': true,
                  'packageVersion': {
                    'installedVersion': '1.0.0',
                    'targetVersion': '2.0.0',
                    'updateAvailable': true,
                  },
                },
              ],
            };
          });
      await tester.pumpWidget(
        MaterialApp(
          theme: AppTheme.lightTheme,
          localizationsDelegates: AppLocalizations.localizationsDelegates,
          supportedLocales: AppLocalizations.supportedLocales,
          locale: const Locale('zh'),
          home: const AgentModeSettingPage(embedded: true),
        ),
      );
      await tester.pumpAndSettle();

      for (final entry in {
        'xiaowan-acp': '内置 · 待检测',
        'na-cloud': '连接待检测',
        'first': '安装状态待检测',
        'present': '已安装 · 待验证',
        'version': '已安装 · 待验证',
        'inconclusive': '检测无结果',
        'custom': '启动命令待检测',
      }.entries) {
        expectTag(tester, entry.key, entry.value, OmniStatusTone.warning);
      }
      expectTag(tester, 'disabled', '已停用', OmniStatusTone.neutral);
      expect(find.textContaining('助手未能启动'), findsNothing);
      expect(find.byKey(const Key('agent-upgrade-all')), findsNothing);
      expect(tagFor('absent'), findsNothing);
      await tester.tap(find.byKey(const Key('agent-more-third-party-toggle')));
      await tester.pumpAndSettle();
      expectTag(tester, 'absent', '未安装', OmniStatusTone.neutral);
      expect(find.text('可安装版本 2.0.0'), findsOneWidget);
      expect(find.text('安装'), findsOneWidget);
      expect(find.byKey(const Key('agent-more-absent')), findsNothing);
      expect(tester.takeException(), isNull);
    },
  );

  testWidgets(
    'uninstalled third-party agents stay collapsed without red errors and expand on demand',
    (tester) async {
      tester.view.physicalSize = const Size(390, 900);
      tester.view.devicePixelRatio = 1;
      addTearDown(tester.view.resetPhysicalSize);
      addTearDown(tester.view.resetDevicePixelRatio);
      TestDefaultBinaryMessengerBinding.instance.defaultBinaryMessenger
          .setMockMethodCallHandler(agentRuntimeChannel, (call) async {
            if (call.method != 'agent/list') return null;
            return {
              'agents': [
                _agent('xiaowan-acp', '小万', 'xiaowan', 'online'),
                _agent(
                  'codex-acp',
                  'Codex',
                  'codex-acp',
                  'missing',
                  managedAdapter: true,
                  lastCheckError: '助手尚未安装完成，请在助手设置中重新安装。',
                ),
                _agent(
                  'opencode-acp',
                  'OpenCode',
                  'opencode',
                  'missing',
                  managedAdapter: true,
                  lastCheckError: 'binary not found',
                ),
              ],
            };
          });
      await tester.pumpWidget(
        MaterialApp(
          theme: AppTheme.lightTheme,
          localizationsDelegates: AppLocalizations.localizationsDelegates,
          supportedLocales: AppLocalizations.supportedLocales,
          locale: const Locale('zh'),
          home: const AgentModeSettingPage(embedded: true),
        ),
      );
      await tester.pumpAndSettle();

      // Xiaowan-only users see a calm list with optional agents collapsed.
      expect(find.text('小万'), findsOneWidget);
      expectTag(tester, 'xiaowan-acp', '可用', OmniStatusTone.success);
      final title = tester.getRect(find.text('小万'));
      final tag = tester.getRect(tagFor('xiaowan-acp'));
      expect(tag.left - title.right, closeTo(8, 0.01));
      expect(tag.center.dy, closeTo(title.center.dy, 0.01));
      expect(find.byKey(const Key('agent-more-xiaowan-acp')), findsNothing);
      expect(find.text('Codex'), findsNothing);
      expect(find.text('OpenCode'), findsNothing);
      expect(find.textContaining('助手尚未安装完成'), findsNothing);

      // Expanding reveals clean single-line Install pills with zero red errors.
      await tester.tap(find.byKey(const Key('agent-more-third-party-toggle')));
      await tester.pumpAndSettle();
      expect(find.text('Codex'), findsOneWidget);
      expect(find.text('OpenCode'), findsOneWidget);
      expect(find.textContaining('助手尚未安装完成'), findsNothing);
      expect(find.text('安装'), findsNWidgets(2));
      expectTag(tester, 'codex-acp', '未安装', OmniStatusTone.neutral);
      expectTag(tester, 'opencode-acp', '未安装', OmniStatusTone.neutral);
      expect(find.byKey(const Key('agent-check-codex-acp')), findsOneWidget);
      expect(find.byKey(const Key('agent-more-codex-acp')), findsNothing);
      expect(tester.takeException(), isNull);
    },
  );

  for (final scenario in [
    (width: 1100.0, scale: 1.0, inline: true),
    (width: 390.0, scale: 1.0, inline: true),
    (width: 360.0, scale: 1.0, inline: false),
    (width: 320.0, scale: 1.5, inline: false),
  ]) {
    testWidgets(
      'Agent maintenance adapts at ${scenario.width}dp and ${scenario.scale}x text',
      (tester) async {
        tester.view.physicalSize = Size(scenario.width, 1000);
        tester.view.devicePixelRatio = 1;
        tester.platformDispatcher.textScaleFactorTestValue = scenario.scale;
        addTearDown(tester.view.resetPhysicalSize);
        addTearDown(tester.view.resetDevicePixelRatio);
        addTearDown(tester.platformDispatcher.clearTextScaleFactorTestValue);
        final calls = <MethodCall>[];
        TestDefaultBinaryMessengerBinding.instance.defaultBinaryMessenger
            .setMockMethodCallHandler(agentRuntimeChannel, (call) async {
              calls.add(call);
              if (call.method != 'agent/list') return null;
              return {
                'distributionId': 'pad-layout-test',
                'agents': [
                  {
                    ..._agent(
                      'kimi-code-acp',
                      'Kimi Code',
                      'kimi',
                      'offline',
                      managedAdapter: true,
                    ),
                    'installed': true,
                    'uninstallable': true,
                  },
                ],
              };
            });
        await tester.pumpWidget(
          MaterialApp(
            theme: AppTheme.lightTheme,
            localizationsDelegates: AppLocalizations.localizationsDelegates,
            supportedLocales: AppLocalizations.supportedLocales,
            locale: const Locale('zh'),
            home: const AgentModeSettingPage(embedded: true),
          ),
        );
        await tester.pumpAndSettle();
        final action = find.byKey(const Key('agent-check-kimi-code-acp'));
        final more = find.byKey(const Key('agent-more-kimi-code-acp'));
        final navigation = find.byKey(
          const Key('agent-navigation-kimi-code-acp'),
        );
        expect(action, findsOneWidget);
        expect(more, findsOneWidget);
        expect(navigation, findsOneWidget);
        final actionBounds = tester.getRect(action);
        final navigationBounds = tester.getRect(navigation);
        final statusBounds = tester.getRect(tagFor('kimi-code-acp'));
        expect(statusBounds.overlaps(actionBounds), isFalse);
        expect(statusBounds.overlaps(tester.getRect(more)), isFalse);
        expect(statusBounds.overlaps(navigationBounds), isFalse);
        if (scenario.inline) {
          expect(
            actionBounds.center.dy,
            closeTo(navigationBounds.center.dy, 2),
          );
        } else {
          expect(
            actionBounds.top,
            greaterThanOrEqualTo(navigationBounds.bottom),
          );
        }
        expect(tester.widget<IconButton>(navigation).onPressed, isNotNull);
        // Opening the overflow menu retains uninstall confirmation safely.
        await tester.tap(more);
        await tester.pumpAndSettle();
        await tester.tap(
          find.byKey(const Key('agent-uninstall-kimi-code-acp')),
        );
        await tester.pumpAndSettle();
        expect(
          find.byKey(const ValueKey('agent-uninstall-confirm-kimi-code-acp')),
          findsOneWidget,
        );
        expect(
          calls.where((call) => call.method == 'agent/uninstall'),
          isEmpty,
        );
        await tester.tap(
          find.byKey(const Key('agent-uninstall-cancel-kimi-code-acp')),
        );
        await tester.pumpAndSettle();
        expect(
          calls.where((call) => call.method == 'agent/uninstall'),
          isEmpty,
        );
        expect(tester.takeException(), isNull);
      },
    );
  }

  testWidgets('embedded contacts keep search when reactivated', (
    tester,
  ) async {
    var catalogReads = 0;
    var probeReads = 0;
    TestDefaultBinaryMessengerBinding.instance.defaultBinaryMessenger
        .setMockMethodCallHandler(agentRuntimeChannel, (call) async {
          if (call.method == 'agent/refresh') probeReads++;
          if (call.method != 'agent/list') return null;
          catalogReads++;
          return {
            'agents': [
              _agent('codex-acp', 'Codex', 'codex-acp', 'online'),
              _agent(
                'claude-code-acp',
                'Claude Code',
                'claude',
                'missing',
                managedAdapter: true,
              ),
              if (catalogReads > 1)
                _agent('custom-codex', 'Codex Custom', 'custom', 'online'),
            ],
          };
        });
    Widget page(bool active) => MaterialApp(
      theme: AppTheme.lightTheme,
      localizationsDelegates: AppLocalizations.localizationsDelegates,
      supportedLocales: AppLocalizations.supportedLocales,
      locale: const Locale('zh'),
      home: AgentModeSettingPage(embedded: true, active: active),
    );
    await tester.pumpWidget(page(true));
    await tester.pumpAndSettle();
    expect(find.text('Agents'), findsOneWidget);
    expect(find.byIcon(LucideIcons.chevronLeft), findsNothing);
    expect(
      tester.getSize(find.byKey(const ValueKey('agent-avatar-Codex'))),
      const Size(44, 44),
    );
    expect(find.text('Claude Code'), findsNothing);
    expect(find.byKey(const Key('agent-contact-search')), findsNothing);
    await tester.tap(find.byKey(const Key('agent-search-button')));
    await tester.pumpAndSettle();
    await tester.enterText(
      find.byKey(const Key('agent-contact-search')),
      'codex',
    );
    await tester.pumpAndSettle();
    final searchField = tester.widget<TextField>(
      find.byKey(const Key('agent-contact-search')),
    );
    expect(searchField.focusNode!.hasFocus, isTrue);
    expect(searchField.decoration!.suffixIcon, isNull);
    expect(find.byIcon(LucideIcons.circleX), findsNothing);
    expect(find.byKey(const Key('agent-close-search')), findsOneWidget);
    await tester.pumpWidget(page(false));
    await tester.pumpAndSettle();
    expect(catalogReads, 1);
    expect(
      ModalRoute.of(tester.element(find.byType(AgentModeSettingPage)))!
          .popDisposition,
      RoutePopDisposition.bubble,
    );
    await tester.pumpWidget(page(true));
    await tester.pumpAndSettle();
    expect(catalogReads, 2);
    expect(probeReads, 0);
    expect(find.text('Codex Custom'), findsOneWidget);
    expect(find.text('Claude Code'), findsNothing);
    expect(find.text('codex'), findsOneWidget);
    expect(
      ModalRoute.of(tester.element(find.byType(AgentModeSettingPage)))!
          .popDisposition,
      RoutePopDisposition.doNotPop,
    );
    await tester.enterText(
      find.byKey(const Key('agent-contact-search')),
      'no match',
    );
    await tester.pumpAndSettle();
    expect(find.text('没有匹配的 Agent'), findsOneWidget);
    expect(find.text('Codex'), findsNothing);
    await tester.tap(find.byKey(const Key('agent-close-search')));
    await tester.pumpAndSettle();
    expect(find.byKey(const Key('agent-contact-search')), findsNothing);
    expect(find.text('Codex'), findsOneWidget);
    expect(find.text('Codex Custom'), findsOneWidget);
    expect(
      find.text('Claude Code'),
      findsNothing,
    ); // Available filter survives.
    await tester.tap(find.byKey(const Key('agent-search-button')));
    await tester.pumpAndSettle();
    expect(
      tester
          .widget<TextField>(find.byKey(const Key('agent-contact-search')))
          .controller!
          .text,
      isEmpty,
    );
    await tester.binding.handlePopRoute();
    await tester.pumpAndSettle();
    expect(find.byKey(const Key('agent-contact-search')), findsNothing);
  });

  testWidgets(
    'Agent rows expand through GoRouter and preserve return refresh',
    (tester) async {
      tester.view.devicePixelRatio = 1;
      tester.view.physicalSize = const Size(390, 1000);
      addTearDown(tester.view.resetDevicePixelRatio);
      addTearDown(tester.view.resetPhysicalSize);
      var catalogReads = 0;
      TestDefaultBinaryMessengerBinding.instance.defaultBinaryMessenger
          .setMockMethodCallHandler(agentRuntimeChannel, (call) async {
            if (call.method != 'agent/list') return null;
            catalogReads++;
            return {
              'agents': [
                {
                  ..._agent('na-cloud', 'Na', 'na-cloud', 'online'),
                  'configurationAvailable': false,
                },
                _agent('codex-acp', 'Codex', 'codex-acp', 'online'),
              ],
            };
          });
      final admittedPaths = <String>[];
      Page<dynamic> destination(GoRouterState state) {
        admittedPaths.add(state.uri.path);
        final source = (state.extra! as Map)[omniContainerExtraKey];
        expect(source, isA<OmniContainerSource>());
        return (source as OmniContainerSource).createPage<dynamic>(
          key: state.pageKey,
          child: const Scaffold(
            key: Key('agent-row-destination'),
            body: Text('Agent destination'),
          ),
        );
      }

      final router = GoRouter(
        navigatorKey: GoRouterManager.rootNavigatorKey,
        routes: [
          GoRoute(
            path: '/',
            builder: (_, _) => const AgentModeSettingPage(embedded: true),
          ),
          GoRoute(
            path: '/home/na/personal',
            pageBuilder: (_, state) => destination(state),
          ),
          GoRoute(
            path: '/home/agent_config/:agentId',
            pageBuilder: (_, state) => destination(state),
          ),
        ],
      );
      addTearDown(router.dispose);
      await tester.pumpWidget(
        MaterialApp.router(
          routerConfig: router,
          theme: AppTheme.lightTheme,
          locale: const Locale('zh'),
          localizationsDelegates: AppLocalizations.localizationsDelegates,
          supportedLocales: AppLocalizations.supportedLocales,
        ),
      );
      await tester.pumpAndSettle();
      expect(catalogReads, 1);
      for (final scenario in [
        (
          id: 'na-cloud',
          path: '/home/na/personal',
          result: false,
          reload: true,
        ),
        (
          id: 'codex-acp',
          path: '/home/agent_config/codex-acp',
          result: false,
          reload: false,
        ),
        (
          id: 'codex-acp',
          path: '/home/agent_config/codex-acp',
          result: true,
          reload: true,
        ),
      ]) {
        final row = find.byKey(Key('agent-config-${scenario.id}'));
        final source = find.ancestor(
          of: row,
          matching: find.byType(OmniOpenContainer),
        );
        final sourceRect = tester.getRect(source);
        final readsBeforeOpen = catalogReads;
        await tester.tap(row);
        await tester.pump();
        await tester.pump(const Duration(milliseconds: 100));
        expect(admittedPaths.last, scenario.path);
        final detail = find.byKey(const Key('agent-row-destination'));
        expect(detail, findsOneWidget);
        final route = ModalRoute.of(tester.element(detail))!;
        expect(route.transitionDuration, const Duration(milliseconds: 300));
        expect(route.animation!.isAnimating, isTrue);
        final full = Offset.zero & tester.getSize(find.byType(MaterialApp));
        final opening = Rect.lerp(
          sourceRect,
          full,
          Curves.fastOutSlowIn.transform(route.animation!.value),
        )!;
        expect(tester.getTopLeft(detail).dx, closeTo(opening.left, 0.01));
        expect(tester.getTopLeft(detail).dy, closeTo(opening.top, 0.01));
        await tester.pumpAndSettle();
        expect(catalogReads, readsBeforeOpen);
        router.pop(scenario.result);
        await tester.pumpAndSettle();
        expect(detail, findsNothing);
        expect(router.canPop(), isFalse);
        expect(tester.getRect(source), sourceRect);
        expect(catalogReads, readsBeforeOpen + (scenario.reload ? 1 : 0));
        expect(tester.takeException(), isNull);
      }
      await tester.pumpWidget(const SizedBox.shrink());
    },
  );

  for (final brightness in Brightness.values) {
    for (final scale in [1.0, 1.5, 2.0]) {
      testWidgets(
        'settings groups fit 320dp with $brightness and text scale $scale',
        (tester) async {
          tester.view.physicalSize = const Size(320, 740);
          tester.view.devicePixelRatio = 1;
          tester.view.padding = const FakeViewPadding(bottom: 24);
          addTearDown(tester.view.resetPhysicalSize);
          addTearDown(tester.view.resetDevicePixelRatio);
          addTearDown(tester.view.resetPadding);
          TestDefaultBinaryMessengerBinding.instance.defaultBinaryMessenger
              .setMockMethodCallHandler(pluginPlatformChannel, (call) async {
                if (call.method != 'listActions') return null;
                return [
                  {
                    'id': 'open_opencode_web',
                    'pluginId': 'com.omnimind.agent-web',
                    'displayName': 'OpenCode Web',
                    'description':
                        'Open the local assistant workspace in your browser',
                    'presentation': {'placement': 'agent_settings'},
                  },
                ];
              });
          await tester.pumpWidget(
            MaterialApp(
              theme: brightness == Brightness.dark
                  ? AppTheme.darkTheme
                  : AppTheme.lightTheme,
              localizationsDelegates: AppLocalizations.localizationsDelegates,
              supportedLocales: AppLocalizations.supportedLocales,
              locale: const Locale('en'),
              builder: (context, child) => MediaQuery(
                data: MediaQuery.of(context)
                    .copyWith(textScaler: TextScaler.linear(scale)),
                child: child!,
              ),
              home: const AgentModeSettingPage(embedded: true),
            ),
          );
          await tester.pumpAndSettle();
          final row = find.byKey(const Key('agent-config-codex-acp'));
          expect(tester.getRect(row).left, 22);
          expect(tester.getRect(row).right, 298);
          expect(tester.widget<Text>(find.text('Codex')).style?.fontSize, 15);
          expectTag(tester, 'codex-acp', 'Available', OmniStatusTone.success);
          expectTag(
            tester,
            'claude-code-acp',
            'Command not found',
            OmniStatusTone.warning,
          );
          expectTag(
            tester,
            'kimi-code-acp',
            'Check failed',
            OmniStatusTone.warning,
          );
          final status = tester.getRect(tagFor('codex-acp'));
          expect(
            status.top,
            greaterThanOrEqualTo(tester.getRect(find.text('Codex')).bottom),
          );
          final more = tester.getRect(
            find.byKey(const Key('agent-more-codex-acp')),
          );
          expect(status.overlaps(more), isFalse);
          expect(status.right, lessThanOrEqualTo(tester.getRect(row).right));
          expect(tester.takeException(), isNull);
          await tester.scrollUntilVisible(
            find.byKey(
              const Key(
                'plugin-action-button-com.omnimind.agent-web/open_opencode_web',
              ),
            ),
            180,
          );
          await tester.pumpAndSettle();
          expect(find.text('OpenCode Web'), findsOneWidget);
          expect(tester.takeException(), isNull);
          await tester.scrollUntilVisible(
            find.byKey(const Key('agent-version-details')),
            180,
          );
          await tester.pumpAndSettle();
          expect(
            tester
                .getRect(find.byKey(const Key('agent-version-details')))
                .bottom,
            lessThanOrEqualTo(716),
          );
          expect(tester.takeException(), isNull);
          await tester.tap(find.byKey(const Key('agent-version-details')));
          await tester.pumpAndSettle();
          expect(find.byType(SettingsDetailSheet), findsOneWidget);
          expect(find.text('Version not checked'), findsOneWidget);
          expect(tester.takeException(), isNull);
          await tester.binding.handlePopRoute();
          await tester.pumpAndSettle();
          await tester.tap(find.byKey(const Key('agent-search-button')));
          await tester.pumpAndSettle();
          await tester.enterText(
            find.byKey(const Key('agent-contact-search')),
            'Kimi',
          );
          await tester.pumpAndSettle();
          expect(find.text('Kimi Code'), findsOneWidget);
          expect(find.text('Codex'), findsNothing);
          expect(find.byKey(const Key('agent-refresh')), findsNothing);
          expect(find.byKey(const Key('agent-shared-model')), findsNothing);
          await tester.tap(find.byKey(const Key('agent-close-search')));
          await tester.pumpAndSettle();
          await tester.scrollUntilVisible(
            find.byKey(const Key('agent-refresh')),
            180,
          );
          await tester.pumpAndSettle();
          await tester.scrollUntilVisible(
            find.byKey(const Key('agent-shared-model')),
            -180,
          );
          await tester.pumpAndSettle();
          expect(find.text('General'), findsOneWidget);
          expect(tester.takeException(), isNull);
        },
      );
    }
  }

  for (final configurationAvailable in [false, true]) {
    testWidgets(
      'Na personal resources remain available under native configuration policy: $configurationAvailable',
      (tester) async {
        final calls = <MethodCall>[];
        TestDefaultBinaryMessengerBinding.instance.defaultBinaryMessenger
            .setMockMethodCallHandler(agentRuntimeChannel, (call) async {
              calls.add(call);
              if (call.method == 'agent/list') {
                return {
                  'agents': [
                    {
                      ..._agent('na-cloud', 'Na', 'na-cloud', 'offline'),
                      'configurationAvailable': configurationAvailable,
                    },
                    _agent('codex-acp', 'Codex', 'codex-acp', 'online'),
                  ],
                };
              }
              if (call.method == 'agent/test') {
                return {'ok': true, 'connected': true};
              }
              return null;
            });
        await tester.pumpWidget(
          MaterialApp(
            theme: AppTheme.lightTheme,
            localizationsDelegates: AppLocalizations.localizationsDelegates,
            supportedLocales: AppLocalizations.supportedLocales,
            locale: const Locale('zh'),
            home: const AgentModeSettingPage(),
          ),
        );
        await tester.pumpAndSettle();
        final row = find.byKey(const Key('agent-config-na-cloud'));
        await tester.ensureVisible(row);
        expect(find.text('Na'), findsOneWidget);
        expect(
          find.byKey(const Key('agent-navigation-na-cloud')),
          findsOneWidget,
        );
        expect(tester.widget<InkWell>(row).onTap, isNotNull);
        expect(
          find.byKey(const Key('agent-navigation-codex-acp')),
          findsOneWidget,
        );
        await tester.tap(find.byKey(const Key('agent-check-na-cloud')));
        await tester.pump();
        await tester.pump(const Duration(milliseconds: 400));
        expect(find.text('助手检查通过'), findsOneWidget);
        expect(
          calls.where((call) => call.method == 'agent/test'),
          hasLength(1),
        );
        expect(
          calls.where((call) => call.method.startsWith('agent/config/')),
          isEmpty,
        );
        await tester.binding.handlePopRoute();
        await tester.pumpAndSettle();
      },
    );
  }

  testWidgets('installer exceptions remain in a readable result sheet', (
    tester,
  ) async {
    var calls = 0;
    TestDefaultBinaryMessengerBinding.instance.defaultBinaryMessenger
        .setMockMethodCallHandler(agentRuntimeChannel, (call) async {
          if (call.method == 'agent/list') {
            return {
              'agents': [
                _agent(
                  'codex-acp',
                  'Codex',
                  'codex-acp',
                  'online',
                  managedAdapter: true,
                ),
              ],
            };
          }
          if (call.method == 'agent/prepare') {
            calls++;
            expect((call.arguments as Map)['force'], isTrue);
            throw PlatformException(
              code: 'INSTALL_FAILED',
              message: 'DEPTH_ZERO_SELF_SIGNED_CERT',
            );
          }
          return null;
        });
    await tester.pumpWidget(
      MaterialApp(
        localizationsDelegates: AppLocalizations.localizationsDelegates,
        supportedLocales: AppLocalizations.supportedLocales,
        locale: const Locale('zh'),
        home: const AgentModeSettingPage(),
      ),
    );
    await tester.pumpAndSettle();
    await tester.tap(find.byKey(const Key('agent-more-codex-acp')));
    await tester.pumpAndSettle();
    await tester.tap(find.byKey(const Key('agent-check-codex-acp')));
    await tester.pumpAndSettle();
    await tester.pump(const Duration(seconds: 10));
    expect(find.byType(SettingsDetailSheet), findsOneWidget);
    expect(find.text('安装未完成'), findsOneWidget);
    expect(find.textContaining('网络是否需要登录'), findsOneWidget);
    expect(find.textContaining('SELF_SIGNED_CERT'), findsNothing);
    expect(calls, 1);
  });

  for (final entry in <String, String>{
    'Dispatch Model Provider is not configured.': '请先在模型设置中选择一个可用模型，再启动助手。',
    'Dispatch Model Provider has no usable credentials.':
        '模型连接验证失败，请在模型设置中检查接口地址和密钥。',
    'Claude Code requires an Anthropic-compatible Provider endpoint.':
        '当前模型连接不适用于这个助手，请更换模型连接或助手。',
    'Harness preparation is already running for codex-acp.':
        '已有助手正在安装，请等待完成后再试。',
  }.entries) {
    testWidgets(
      'assistant error offers an action without internal details: ${entry.key}',
      (tester) async {
        TestDefaultBinaryMessengerBinding.instance.defaultBinaryMessenger
            .setMockMethodCallHandler(agentRuntimeChannel, (call) async {
              if (call.method != 'agent/list') return null;
              return <String, dynamic>{
                'agents': [
                  _agent(
                    'codex-acp',
                    'Codex',
                    'codex-acp',
                    'offline',
                    lastCheckError: entry.key,
                  ),
                ],
              };
            });
        await tester.pumpWidget(
          MaterialApp(
            theme: AppTheme.lightTheme,
            localizationsDelegates: AppLocalizations.localizationsDelegates,
            supportedLocales: AppLocalizations.supportedLocales,
            locale: const Locale('zh'),
            home: const AgentModeSettingPage(),
          ),
        );
        await tester.pumpAndSettle();
        expect(find.text(entry.key), findsNothing);
        expect(find.text(entry.value), findsOneWidget);
      },
    );
  }

  testWidgets(
    'installed initialization errors are not mislabeled Dispatch waiting and retry runs again',
    (tester) async {
      var attempts = 0;
      TestDefaultBinaryMessengerBinding.instance.defaultBinaryMessenger
          .setMockMethodCallHandler(agentRuntimeChannel, (call) async {
            if (call.method == 'agent/list') {
              return <String, dynamic>{
                'agents': [
                  _agent(
                    'codex-acp',
                    'Codex',
                    'codex-acp',
                    'missing',
                    managedAdapter: true,
                  ),
                ],
              };
            }
            if (call.method == 'agent/prepare') {
              expect((call.arguments as Map)['force'], isTrue);
              attempts++;
              return <String, dynamic>{
                'ok': attempts > 1,
                'agent': {'installed': true},
                'error': 'ACP process exited unexpectedly',
                'capabilities': <String, dynamic>{},
              };
            }
            return null;
          });
      await tester.pumpWidget(
        MaterialApp(
          theme: AppTheme.lightTheme,
          localizationsDelegates: AppLocalizations.localizationsDelegates,
          supportedLocales: AppLocalizations.supportedLocales,
          locale: const Locale('zh'),
          home: const AgentModeSettingPage(),
        ),
      );
      await tester.pumpAndSettle();
      await tester.tap(find.byKey(const Key('agent-more-third-party-toggle')));
      await tester.pumpAndSettle();
      await tester.tap(find.byKey(const Key('agent-check-codex-acp')));
      await tester.pumpAndSettle();
      expect(find.text('安装已完成，但助手未能启动'), findsOneWidget);
      expect(find.textContaining('等待 Dispatch'), findsNothing);
      expect(find.text('ACP process exited unexpectedly'), findsNothing);
      expect(find.text('助手未能启动，请重试；若仍失败，可重新安装。'), findsOneWidget);
      await tester.binding.handlePopRoute();
      await tester.pumpAndSettle();
      await tester.tap(find.byKey(const Key('agent-check-codex-acp')));
      await tester.pumpAndSettle();
      expect(attempts, 2);
      expect(find.text('助手安装成功'), findsOneWidget);
    },
  );

  testWidgets('shows the managed ACP Agent catalog without retired agents', (
    tester,
  ) async {
    tester.view.physicalSize = const Size(1080, 2200);
    tester.view.devicePixelRatio = 1;
    addTearDown(tester.view.resetPhysicalSize);
    addTearDown(tester.view.resetDevicePixelRatio);

    await tester.pumpWidget(
      MaterialApp(
        theme: AppTheme.lightTheme,
        localizationsDelegates: AppLocalizations.localizationsDelegates,
        supportedLocales: AppLocalizations.supportedLocales,
        locale: const Locale('zh'),
        home: const AgentModeSettingPage(),
      ),
    );
    await tester.pumpAndSettle();

    expect(find.text('Codex'), findsOneWidget);
    expect(find.text('Claude Code'), findsOneWidget);
    expect(find.text('Gemini CLI'), findsNothing);
    expect(find.text('DeepSeek Harness'), findsNothing);
    expect(find.text('OpenCode'), findsOneWidget);
    expect(find.text('Kimi Code'), findsOneWidget);
    expect(find.textContaining('Kimi Code ACP Agent'), findsNothing);
    expect(find.textContaining('ACP initialize'), findsNothing);
    expectTag(tester, 'codex-acp', '可用', OmniStatusTone.success);
    expectTag(tester, 'claude-code-acp', '未找到启动命令', OmniStatusTone.warning);
    expectTag(tester, 'opencode-acp', '启动失败', OmniStatusTone.error);
    expectTag(tester, 'kimi-code-acp', '检测失败', OmniStatusTone.warning);
    expect(find.text('我的助手'), findsOneWidget);
    expect(find.text('官方 Agent'), findsNothing);
    expect(find.text('官方'), findsNothing);
    expect(find.textContaining('统一 API'), findsNothing);
    expect(find.byType(PopupMenuButton<String>), findsNothing);
    expect(find.text('初始化检测'), findsNothing);
    expect(find.text('重新检测'), findsOneWidget);
    expect(find.text('配置'), findsNothing);
    expect(find.byKey(const Key('agent-navigation-codex-acp')), findsOneWidget);
    expect(find.text('安装'), findsNothing);
    expect(find.byType(OmniSettingsGroup), findsNWidgets(3));
    expect(find.text('4 位 Agent'), findsNothing);
    expect(find.text('版本未检测'), findsNothing);
    expect(
      find.text('Na · 云端个人助手'),
      findsNothing,
    ); // No separate Na route tile.
    expect(find.text('远程 PC Bridge'), findsOneWidget);
    expect(find.text('通用配置'), findsOneWidget);
    expect(find.text('维护'), findsOneWidget);
    expect(find.text('使用'), findsNothing);
    expect(find.text('当前使用'), findsNothing);
    expect(find.text('Use Agent'), findsNothing);
    expect(find.text('Selected'), findsNothing);
  });

  testWidgets('shows Agent check results in the shared settings detail card', (
    tester,
  ) async {
    final check = Completer<void>();
    TestDefaultBinaryMessengerBinding.instance.defaultBinaryMessenger
        .setMockMethodCallHandler(agentRuntimeChannel, (call) async {
          switch (call.method) {
            case 'agent/list':
              return <String, dynamic>{
                'agents': <Map<String, dynamic>>[
                  _agent(
                    'codex-acp',
                    'Codex',
                    'codex-acp',
                    check.isCompleted ? 'online' : 'unchecked',
                  ),
                ],
              };
            case 'agent/test':
              expect(call.arguments, <String, Object?>{'agentId': 'codex-acp'});
              await check.future;
              return <String, dynamic>{
                'ok': true,
                'capabilities': <String, dynamic>{
                  'prompt': true,
                  'tools': <String>['read', 'edit'],
                },
              };
          }
          return null;
        });
    tester.view.physicalSize = const Size(1080, 2200);
    tester.view.devicePixelRatio = 1;
    addTearDown(tester.view.resetPhysicalSize);
    addTearDown(tester.view.resetDevicePixelRatio);

    await tester.pumpWidget(
      MaterialApp(
        theme: AppTheme.lightTheme,
        localizationsDelegates: AppLocalizations.localizationsDelegates,
        supportedLocales: AppLocalizations.supportedLocales,
        locale: const Locale('zh'),
        home: const AgentModeSettingPage(),
      ),
    );
    await tester.pumpAndSettle();
    expectTag(tester, 'codex-acp', '已安装 · 待验证', OmniStatusTone.warning);
    await tester.tap(find.byKey(const Key('agent-more-codex-acp')));
    await tester.pumpAndSettle();
    await tester.tap(find.byKey(const Key('agent-check-codex-acp')));
    await tester.pump();
    await tester.pump(const Duration(milliseconds: 400));
    expectTag(tester, 'codex-acp', '检测中', OmniStatusTone.info);
    check.complete();
    await tester.pumpAndSettle();
    expectTag(tester, 'codex-acp', '可用', OmniStatusTone.success);

    final resultSheet = find.byKey(
      const ValueKey('agent-check-result-codex-acp'),
    );
    expect(resultSheet, findsOneWidget);
    expect(find.byType(SettingsDetailSheet), findsOneWidget);
    expect(
      find.byWidgetPredicate((widget) => widget is AlertDialog),
      findsNothing,
    );
    expect(find.text('助手检查通过'), findsOneWidget);
    expect(find.textContaining('prompt: true'), findsNothing);
    expect(find.text('助手已准备好，可以开始对话。'), findsOneWidget);
    expect(find.text('完成'), findsNothing);
    expect(tester.getSize(resultSheet).width, 640);

    await tester.tapAt(const Offset(20, 20));
    await tester.pumpAndSettle();
    expect(resultSheet, findsNothing);
  });

  testWidgets(
    'focused custom Agent fields can be cancelled or dismissed without errors',
    (tester) async {
      tester.view.physicalSize = const Size(1080, 2200);
      tester.view.devicePixelRatio = 1;
      addTearDown(tester.view.resetPhysicalSize);
      addTearDown(tester.view.resetDevicePixelRatio);

      await tester.pumpWidget(
        MaterialApp(
          theme: AppTheme.lightTheme,
          localizationsDelegates: AppLocalizations.localizationsDelegates,
          supportedLocales: AppLocalizations.supportedLocales,
          locale: const Locale('zh'),
          home: const AgentModeSettingPage(),
        ),
      );
      await tester.pumpAndSettle();

      final addButton = find.byTooltip('添加自定义 ACP Agent');
      await tester.tap(addButton);
      await tester.pumpAndSettle();
      final dialog = find.byWidgetPredicate((widget) => widget is AlertDialog);
      final dialogFields = find.descendant(
        of: dialog,
        matching: find.byType(TextField),
      );
      await tester.tap(dialogFields.first);
      await tester.enterText(dialogFields.first, 'Custom Agent');
      await tester.tap(find.widgetWithText(TextButton, '取消'));
      await tester.pumpAndSettle();

      expect(find.text('添加自定义 ACP Agent'), findsNothing);
      expect(tester.takeException(), isNull);

      await tester.tap(addButton);
      await tester.pumpAndSettle();
      final reopenedDialogFields = find.descendant(
        of: find.byWidgetPredicate((widget) => widget is AlertDialog),
        matching: find.byType(TextField),
      );
      await tester.tap(reopenedDialogFields.at(1));
      await tester.enterText(reopenedDialogFields.at(1), '/bin/agent');
      await tester.binding.handlePopRoute();
      await tester.pumpAndSettle();

      expect(find.text('添加自定义 ACP Agent'), findsNothing);
      expect(tester.takeException(), isNull);
    },
  );

  testWidgets(
    'managed Harness installation keeps unrelated settings interactive',
    (tester) async {
      final preparation = Completer<Map<String, dynamic>>();
      var preparationCalls = 0;
      addTearDown(() {
        if (!preparation.isCompleted) {
          preparation.complete(<String, dynamic>{
            'ok': false,
            'error': 'test cleanup',
          });
        }
      });
      TestDefaultBinaryMessengerBinding.instance.defaultBinaryMessenger
          .setMockMethodCallHandler(agentRuntimeChannel, (call) async {
            switch (call.method) {
              case 'agent/list':
                return <String, dynamic>{
                  'agents': <Map<String, dynamic>>[
                    _agent('codex-acp', 'Codex', 'codex-acp', 'online'),
                    _agent(
                      'kimi-code-acp',
                      'Kimi Code',
                      'kimi',
                      'missing',
                      managedAdapter: true,
                    ),
                  ],
                };
              case 'agent/prepare':
                preparationCalls += 1;
                expect(call.arguments, <String, Object?>{
                  'agentId': 'kimi-code-acp',
                  'force': true,
                });
                return preparation.future;
            }
            return null;
          });
      tester.view.physicalSize = const Size(1080, 2200);
      tester.view.devicePixelRatio = 1;
      addTearDown(tester.view.resetPhysicalSize);
      addTearDown(tester.view.resetDevicePixelRatio);

      Widget buildPage() => MaterialApp(
        theme: AppTheme.lightTheme,
        localizationsDelegates: AppLocalizations.localizationsDelegates,
        supportedLocales: AppLocalizations.supportedLocales,
        locale: const Locale('zh'),
        home: const AgentModeSettingPage(),
      );

      await tester.pumpWidget(buildPage());
      await tester.pumpAndSettle();
      await tester.tap(find.byKey(const Key('agent-more-third-party-toggle')));
      await tester.pumpAndSettle();

      await tester.tap(find.byKey(const Key('agent-check-kimi-code-acp')));
      await tester.pump();
      // The page-ready gate publishes the preparation stream after the frame.
      await tester.pump();

      expectTag(tester, 'kimi-code-acp', '安装中', OmniStatusTone.info);
      await tester.tap(find.byTooltip('添加自定义 ACP Agent'));
      await tester.pump(const Duration(milliseconds: 400));
      expect(find.text('添加自定义 ACP Agent'), findsOneWidget);

      await tester.pumpWidget(const SizedBox.shrink());
      await tester.pump();
      await tester.pumpWidget(buildPage());
      await tester.pump(const Duration(milliseconds: 500));
      await tester.pump();
      // Active installation surfaces automatically in the primary section.
      expectTag(tester, 'kimi-code-acp', '安装中', OmniStatusTone.info);

      expect(preparationCalls, 1);

      preparation.complete(<String, dynamic>{
        'ok': false,
        'error': 'expected test completion',
      });
      await tester.pump(const Duration(milliseconds: 500));
      expect(find.text('安装中'), findsNothing);
    },
  );

  testWidgets(
    'custom unmanaged Agent capabilities remain available in details',
    (tester) async {
      TestDefaultBinaryMessengerBinding.instance.defaultBinaryMessenger
          .setMockMethodCallHandler(agentRuntimeChannel, (call) async {
            if (call.method != 'agent/list') return null;
            return {
              'agents': [
                {
                  ..._agent(
                    'custom-acp',
                    'Custom Agent',
                    'custom-agent',
                    'online',
                  ),
                  'builtIn': false,
                  'capabilities': {
                    'plugin': {
                      'supported': true,
                      'authoring': true,
                      'installViaHarness': true,
                    },
                  },
                },
              ],
            };
          });
      await tester.pumpWidget(
        MaterialApp(
          theme: AppTheme.lightTheme,
          localizationsDelegates: AppLocalizations.localizationsDelegates,
          supportedLocales: AppLocalizations.supportedLocales,
          locale: const Locale('zh'),
          home: const AgentModeSettingPage(embedded: true),
        ),
      );
      await tester.pumpAndSettle();
      expect(find.text('自定义 Agent'), findsOneWidget);
      expect(find.text('预置 Agent'), findsNothing);
      expect(find.text('插件：可通过助手创建和安装'), findsNothing);
      await tester.scrollUntilVisible(
        find.byKey(const Key('agent-version-details')),
        160,
      );
      await tester.pumpAndSettle();
      await tester.tap(find.byKey(const Key('agent-version-details')));
      await tester.pumpAndSettle();
      expect(find.text('插件：可通过助手创建和安装'), findsOneWidget);
      expect(
        find.descendant(
          of: find.byType(SettingsDetailSheet),
          matching: find.text('Custom Agent'),
        ),
        findsOneWidget,
      );
      expect(tester.takeException(), isNull);
    },
  );

  testWidgets('renders and invokes Agent Web actions from the plugin catalog', (
    tester,
  ) async {
    final calls = <MethodCall>[];
    TestDefaultBinaryMessengerBinding.instance.defaultBinaryMessenger
        .setMockMethodCallHandler(pluginPlatformChannel, (call) async {
          calls.add(call);
          if (call.method == 'listActions') {
            return <Map<String, dynamic>>[
              <String, dynamic>{
                'id': 'open_opencode_web',
                'pluginId': 'com.omnimind.agent-web',
                'displayName': 'OpenCode Web',
                'description': 'Open OpenCode Web',
                'presentation': <String, dynamic>{
                  'placement': 'agent_settings',
                  'packageId': 'opencode',
                  'label': <String, String>{
                    'zh': 'OpenCode Web',
                    'en': 'OpenCode Web',
                  },
                  'description': <String, String>{
                    'zh': '在系统浏览器中打开本机 Web 界面',
                    'en': 'Open the local Web UI',
                  },
                },
              },
            ];
          }
          if (call.method == 'invokeAction') {
            return <String, dynamic>{
              'success': true,
              'code': 'OPENED',
              'serviceId': 'opencode',
              'packageId': 'opencode',
              'running': true,
            };
          }
          return null;
        });
    tester.view.physicalSize = const Size(1080, 2200);
    tester.view.devicePixelRatio = 1;
    addTearDown(tester.view.resetPhysicalSize);
    addTearDown(tester.view.resetDevicePixelRatio);

    await tester.pumpWidget(
      MaterialApp(
        theme: AppTheme.lightTheme,
        localizationsDelegates: AppLocalizations.localizationsDelegates,
        supportedLocales: AppLocalizations.supportedLocales,
        locale: const Locale('zh'),
        home: const AgentModeSettingPage(),
      ),
    );
    await tester.pumpAndSettle();

    expect(find.text('Agent WebUI'), findsOneWidget);
    expect(find.text('OpenCode Web'), findsOneWidget);
    expect(find.text('在系统浏览器中打开本机 Web 界面'), findsOneWidget);
    await tester.tap(
      find.byKey(
        const Key(
          'plugin-action-button-com.omnimind.agent-web/open_opencode_web',
        ),
      ),
    );
    await tester.pump();

    final invocation = calls.lastWhere((call) => call.method == 'invokeAction');
    expect(invocation.arguments, <String, Object?>{
      'pluginId': 'com.omnimind.agent-web',
      'actionId': 'open_opencode_web',
      'arguments': <String, dynamic>{},
    });
    expect(tester.takeException(), isNull);
  });

  testWidgets('running Agent Web action shows status and stops in place', (
    tester,
  ) async {
    var statusCode = 'RUNNING';
    final calls = <MethodCall>[];
    TestDefaultBinaryMessengerBinding.instance.defaultBinaryMessenger
        .setMockMethodCallHandler(pluginPlatformChannel, (call) async {
          calls.add(call);
          if (call.method == 'listActions') {
            return <Map<String, dynamic>>[
              <String, dynamic>{
                'id': 'open_kimi_web',
                'pluginId': 'com.omnimind.agent-web',
                'displayName': 'Kimi Code Web',
                'description': 'Open Kimi Code Web',
                'presentation': <String, dynamic>{
                  'placement': 'agent_settings',
                  'packageId': 'kimi',
                  'statusAction': 'get_kimi_web_status',
                  'stopAction': 'stop_kimi_web',
                  'label': <String, String>{
                    'zh': 'Kimi Code Web',
                    'en': 'Kimi Code Web',
                  },
                  'description': <String, String>{
                    'zh': '在系统浏览器中打开本机 Web 界面',
                    'en': 'Open the local Web UI',
                  },
                },
              },
            ];
          }
          if (call.method == 'invokeAction') {
            final actionId = (call.arguments as Map)['actionId'] as String;
            if (actionId == 'get_kimi_web_status') {
              return <String, dynamic>{
                'success': true,
                'code': statusCode,
                'serviceId': 'kimi',
                'packageId': 'kimi',
                'running': statusCode != 'NOT_RUNNING',
              };
            }
            if (actionId == 'stop_kimi_web') {
              statusCode = 'NOT_RUNNING';
              return <String, dynamic>{
                'success': true,
                'code': 'STOPPED',
                'serviceId': 'kimi',
                'packageId': 'kimi',
                'running': false,
              };
            }
          }
          return null;
        });
    tester.view.physicalSize = const Size(1080, 2200);
    tester.view.devicePixelRatio = 1;
    addTearDown(tester.view.resetPhysicalSize);
    addTearDown(tester.view.resetDevicePixelRatio);

    await tester.pumpWidget(
      MaterialApp(
        theme: AppTheme.lightTheme,
        localizationsDelegates: AppLocalizations.localizationsDelegates,
        supportedLocales: AppLocalizations.supportedLocales,
        locale: const Locale('zh'),
        home: const AgentModeSettingPage(),
      ),
    );
    await tester.pumpAndSettle();

    expect(find.text('运行中'), findsOneWidget);
    expect(
      find.byKey(
        const Key('plugin-action-stop-com.omnimind.agent-web/open_kimi_web'),
      ),
      findsOneWidget,
    );
    await tester.tap(
      find.byKey(
        const Key('plugin-action-stop-com.omnimind.agent-web/open_kimi_web'),
      ),
    );
    await tester.pump();
    await tester.pump(const Duration(milliseconds: 500));

    final stopInvocation = calls.lastWhere(
      (call) =>
          call.method == 'invokeAction' &&
          (call.arguments as Map)['actionId'] == 'stop_kimi_web',
    );
    expect(stopInvocation.arguments, <String, Object?>{
      'pluginId': 'com.omnimind.agent-web',
      'actionId': 'stop_kimi_web',
      'arguments': <String, dynamic>{},
    });
    expect(find.text('运行中'), findsNothing);
    expect(
      find.byKey(
        const Key('plugin-action-button-com.omnimind.agent-web/open_kimi_web'),
      ),
      findsOneWidget,
    );
    expect(tester.takeException(), isNull);
  });
}

Map<String, dynamic> _agent(
  String id,
  String name,
  String command,
  String status, {
  List<String> arguments = const [],
  bool managedAdapter = false,
  String? lastCheckError,
}) {
  return <String, dynamic>{
    'id': id,
    'name': name,
    'description': '$name ACP Agent',
    'command': command,
    'arguments': arguments,
    'enabled': true,
    'builtIn': true,
    'source': 'official',
    'selected': id == 'codex-acp',
    'installed': status != 'missing',
    'status': status,
    'managedAdapter': managedAdapter,
    'lastCheckError': ?lastCheckError,
  };
}
