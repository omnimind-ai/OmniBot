import 'package:flutter/material.dart';
import 'package:flutter_svg/flutter_svg.dart';
import 'package:ui/theme/theme_context.dart';

/// The same breadcrumb path can refer to a device directory or an HTTP listing.
class WorkspaceBreadcrumbs extends StatelessWidget {
  const WorkspaceBreadcrumbs({
    super.key,
    required this.rootPath,
    required this.targetPath,
    required this.onNavigate,
    this.rootLabel,
    this.fallbackLabel,
  });

  final String rootPath;
  final String targetPath;
  final String? rootLabel;
  final String? fallbackLabel;
  final ValueChanged<String> onNavigate;

  @override
  Widget build(BuildContext context) {
    final palette = context.omniPalette;
    if (targetPath != rootPath && !targetPath.startsWith('$rootPath/')) {
      return _chip(context, fallbackLabel ?? targetPath, targetPath);
    }
    final label = rootLabel?.trim() ?? '';
    final segments = targetPath
        .substring(rootPath.length)
        .split('/')
        .where((s) => s.isNotEmpty);
    var path = rootPath;
    final children = [_chip(context, label.isEmpty ? rootPath : label, path)];
    for (final segment in segments) {
      path = '$path/$segment';
      children.add(
        Padding(
          padding: const EdgeInsets.symmetric(horizontal: 2),
          child: Icon(
            Icons.chevron_right_rounded,
            size: 16,
            color: palette.textTertiary,
          ),
        ),
      );
      children.add(_chip(context, segment, path));
    }
    return Wrap(
      crossAxisAlignment: WrapCrossAlignment.center,
      spacing: 2,
      runSpacing: 4,
      children: children,
    );
  }

  Widget _chip(BuildContext context, String label, String path) {
    final palette = context.omniPalette;
    final current = path == targetPath;
    return Material(
      color: Colors.transparent,
      borderRadius: BorderRadius.circular(10),
      child: InkWell(
        borderRadius: BorderRadius.circular(10),
        onTap: current ? null : () => onNavigate(path),
        child: Padding(
          padding: const EdgeInsets.symmetric(horizontal: 8, vertical: 4),
          child: ConstrainedBox(
            constraints: const BoxConstraints(maxWidth: 180),
            child: Text(
              label,
              maxLines: 1,
              overflow: TextOverflow.ellipsis,
              style: TextStyle(
                fontSize: 12,
                fontWeight: current ? FontWeight.w600 : FontWeight.w500,
                color: current ? palette.textPrimary : palette.textSecondary,
              ),
            ),
          ),
        ),
      ),
    );
  }
}

class WorkspaceEntryIcon extends StatelessWidget {
  const WorkspaceEntryIcon({
    super.key,
    required this.path,
    required this.isDirectory,
    this.expanded = false,
    this.size = 20,
  });

  final String path;
  final bool isDirectory;
  final bool expanded;
  final double size;

  static const String _folderIconAsset =
      'assets/home/workspace_folder_icon.svg';
  static const String _folderOpenIconAsset =
      'assets/home/workspace_folder_open_icon.svg';
  static const String _audioIconAsset = 'assets/home/workspace_audio_icon.svg';
  static const String _videoIconAsset = 'assets/home/workspace_video_icon.svg';
  static const String _fileIconAsset = 'assets/home/workspace_file_icon.svg';
  static const Set<String> _audioExtensions = <String>{
    '.mp3',
    '.m4a',
    '.wav',
    '.aac',
    '.ogg',
    '.flac',
  };
  static const Set<String> _videoExtensions = <String>{
    '.mp4',
    '.mov',
    '.m4v',
    '.avi',
    '.mkv',
    '.webm',
  };

  String get _asset {
    if (isDirectory) return expanded ? _folderOpenIconAsset : _folderIconAsset;
    final name = path.split('/').last.toLowerCase();
    final dot = name.lastIndexOf('.');
    final extension = dot >= 0 ? name.substring(dot) : '';
    if (_audioExtensions.contains(extension)) return _audioIconAsset;
    if (_videoExtensions.contains(extension)) return _videoIconAsset;
    return _fileIconAsset;
  }

  @override
  Widget build(BuildContext context) {
    return SvgPicture.asset(
      _asset,
      width: size,
      height: size,
      colorFilter: ColorFilter.mode(
        context.omniPalette.textPrimary,
        BlendMode.srcIn,
      ),
    );
  }
}

class WorkspaceEntryTile extends StatelessWidget {
  const WorkspaceEntryTile({
    super.key,
    required this.title,
    required this.leading,
    required this.borderRadius,
    required this.onTap,
    this.surfaceColor,
    this.depth = 0,
    this.onLongPress,
    this.trailing,
  });

  static const double itemHeight = 40;
  static const double indentStep = 16;
  final String title;
  final Widget leading;
  final BorderRadius borderRadius;
  final VoidCallback onTap;
  final Color? surfaceColor;
  final int depth;
  final VoidCallback? onLongPress;
  final Widget? trailing;

  @override
  Widget build(BuildContext context) {
    final palette = context.omniPalette;
    return DecoratedBox(
      decoration: BoxDecoration(
        color: surfaceColor ?? palette.surfacePrimary,
        borderRadius: borderRadius,
      ),
      child: Material(
        color: Colors.transparent,
        borderRadius: borderRadius,
        child: InkWell(
          onTap: onTap,
          onLongPress: onLongPress,
          borderRadius: borderRadius,
          child: SizedBox(
            height: itemHeight,
            child: Padding(
              // 背景整宽拉通,层级只靠内容左缩进体现,展开父子间不再出现背景缺口。
              padding: EdgeInsets.only(
                left: 12 + depth * indentStep,
                right: 12,
              ),
              child: Row(
                children: [
                  leading,
                  const SizedBox(width: 8),
                  Expanded(
                    child: Text(
                      title,
                      maxLines: 1,
                      overflow: TextOverflow.ellipsis,
                      style: TextStyle(
                        fontSize: 14,
                        fontWeight: FontWeight.w500,
                        color: palette.textPrimary,
                        fontFamily: 'PingFang SC',
                      ),
                    ),
                  ),
                  if (trailing != null) ...[
                    const SizedBox(width: 8),
                    trailing!,
                  ],
                ],
              ),
            ),
          ),
        ),
      ),
    );
  }
}
