import 'package:flutter/material.dart';
import 'package:flutter_svg/flutter_svg.dart';
import 'package:ui/services/agent_avatar_service.dart';
import 'package:ui/theme/theme_context.dart';
import 'package:ui/widgets/agent_avatar.dart';

/// ACP Agent 品牌图标。
///
/// 已知 Agent（包括历史会话中的已停用 Agent）使用各自的品牌图标。
/// Na 使用固定的角色头像。小万沿用可编辑的 AgentAvatarService，
/// 让头像选择器同时影响 ACP 顶部、运行头和旧兼容卡片；未识别的自定义 Agent
/// 回退到默认机器人图标 [Icons.smart_toy_outlined]。
class AgentBrandIcon extends StatelessWidget {
  const AgentBrandIcon({
    super.key,
    required this.agentId,
    this.size = 20,
    this.fallbackColor,
    this.tint,
    this.avatarBackgroundColor,
  });

  /// [AcpAgentProfile.id]（例如 `codex-acp`、`kimi-code-acp`）。
  final String agentId;

  /// 图标绘制尺寸。
  final double size;

  /// 回退图标（自定义 Agent）的着色；默认取主题主色。
  final Color? fallbackColor;

  /// 可选的统一着色。菜单等需要表达选中态时使用；未提供时保留品牌色。
  final Color? tint;

  /// Optional solid backing for the default Xiaowan artwork, e.g. home rows.
  /// Custom images retain their original colors.
  final Color? avatarBackgroundColor;

  static const Map<String, _AgentBrand> _brands = {
    'xiaowan-acp': _AgentBrand(
      AgentAvatarService.defaultAvatarAsset,
      presentation: _AgentBrandPresentation.avatar,
    ),
    'codex-acp': _AgentBrand('assets/agents/codex.svg'),
    'codex-remote': _AgentBrand('assets/agents/codex.svg'),
    'kimi-code-acp': _AgentBrand(
      'assets/provider_icons/moonshot.svg',
      brandColor: Color(0xFF1783FF),
    ),
    'claude-code-acp': _AgentBrand(
      'assets/agents/claude_code.svg',
      brandColor: Color(0xFFD97757),
    ),
    'opencode-acp': _AgentBrand('assets/agents/opencode.svg'),
    'antigravity-acp': _AgentBrand('assets/provider_icons/google.svg'),
    // Historical conversations retain the retired Agent's visual identity.
    'deepseek-harness-acp': _AgentBrand(
      'assets/provider_icons/deepseek.svg',
      brandColor: Color(0xFF4D6BFE),
    ),
  };

  /// Keep persisted/remote aliases on the same visual identity. An empty id
  /// intentionally remains unknown here; callers that have domain
  /// knowledge (for example, legacy drawer conversations) must resolve that
  /// explicitly.
  static String normalizeAgentId(String agentId) {
    final normalized = agentId.trim().toLowerCase();
    return switch (normalized) {
      'xiaowan' || 'xiaowan-acp' => 'xiaowan-acp',
      'codex' || 'codex-acp' || 'codex-remote' => 'codex-acp',
      'kimi' || 'kimi-code' || 'kimi-code-acp' => 'kimi-code-acp',
      'claude' || 'claude-code' || 'claude-code-acp' => 'claude-code-acp',
      'opencode' || 'open-code' || 'opencode-acp' => 'opencode-acp',
      'na' || 'na-cloud' => 'na-cloud',
      'pi' || 'pi-acp' || 'omnibot-pi-acp' => 'pi-acp',
      'antigravity' || 'antigravity-acp' || 'agy' => 'antigravity-acp',
      'deepseek' ||
      'deepseek-acp' ||
      'deepseek-harness' ||
      'deepseek_harness' ||
      'deepseek-harness-acp' => 'deepseek-harness-acp',
      _ => normalized,
    };
  }

  /// Whether [agentId] has an explicit visual identity supplied by the app.
  ///
  /// Known Harness artwork is already a complete mark. Presentation layers
  /// should render it directly instead of shrinking it into another circular
  /// badge, which produces the visible "circle inside a circle" for marks
  /// such as Codex. Unknown custom Harnesses still use the generic host badge.
  static bool hasKnownBrand(String agentId) {
    return normalizeAgentId(agentId) == 'na-cloud' ||
        normalizeAgentId(agentId) == 'pi-acp' ||
        _brands.containsKey(normalizeAgentId(agentId));
  }

  @override
  Widget build(BuildContext context) {
    final palette = context.omniPalette;
    final normalizedAgentId = normalizeAgentId(agentId);
    final brand = _brands[normalizedAgentId];
    if (normalizedAgentId == 'na-cloud') {
      return Semantics(
        label: 'Na',
        excludeSemantics: true,
        child: ClipOval(
          child: Image.asset(
            'assets/agents/na.png',
            width: size,
            height: size,
            fit: BoxFit.cover,
          ),
        ),
      );
    }
    if (normalizedAgentId == 'pi-acp') {
      return Semantics(
        label: 'Pi',
        excludeSemantics: true,
        child: Text(
          'π',
          style: TextStyle(
            fontSize: size,
            height: 1,
            fontWeight: FontWeight.w600,
            color: tint ?? fallbackColor ?? palette.accentPrimary,
          ),
        ),
      );
    }
    if (brand?.presentation == _AgentBrandPresentation.avatar) {
      return _XiaowanAgentAvatar(
        size: size,
        backgroundColor: avatarBackgroundColor,
      );
    }
    if (brand == null) {
      return Icon(
        Icons.smart_toy_outlined,
        size: size,
        color: tint ?? fallbackColor ?? palette.accentPrimary,
      );
    }
    // 单色品牌图标使用 currentColor，这里按品牌色或主题文字色着色，
    // 使其在深浅色主题下都清晰可见。
    final effectiveTint = tint ?? brand.brandColor ?? palette.textPrimary;
    return SvgPicture.asset(
      brand.asset,
      width: size,
      height: size,
      colorFilter: ColorFilter.mode(effectiveTint, BlendMode.srcIn),
    );
  }
}

/// The Xiaowan ACP identity is user-customizable, unlike other managed Agent
/// brands. Keep the same state source as the existing picker so every
/// presentation layer updates through the notifier without a second setting.
class _XiaowanAgentAvatar extends StatefulWidget {
  const _XiaowanAgentAvatar({required this.size, this.backgroundColor});

  final double size;
  final Color? backgroundColor;

  @override
  State<_XiaowanAgentAvatar> createState() => _XiaowanAgentAvatarState();
}

class _XiaowanAgentAvatarState extends State<_XiaowanAgentAvatar> {
  @override
  void initState() {
    super.initState();
    AgentAvatarService.ensureLoaded();
  }

  @override
  Widget build(BuildContext context) {
    return ValueListenableBuilder<AgentAvatarState>(
      valueListenable: AgentAvatarService.avatarStateNotifier,
      builder: (context, state, _) {
        return AgentAvatarCircle(
          state: state,
          size: widget.size,
          showBorder: false,
          backgroundColor: widget.backgroundColor,
        );
      },
    );
  }
}

class _AgentBrand {
  const _AgentBrand(
    this.asset, {
    this.brandColor,
    this.presentation = _AgentBrandPresentation.glyph,
  });

  final String asset;
  final _AgentBrandPresentation presentation;

  /// 固定品牌色（如 Claude 的珊瑚橘）；为 null 时跟随主题文字色。
  final Color? brandColor;
}

enum _AgentBrandPresentation { glyph, avatar }
