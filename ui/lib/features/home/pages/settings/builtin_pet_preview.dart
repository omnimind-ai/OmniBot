part of 'background_setting_page.dart';

class _BuiltinPetThumbnail extends StatelessWidget {
  const _BuiltinPetThumbnail();

  @override
  Widget build(BuildContext context) => TickerMode(
    enabled: false,
    child: Image.asset(
      '${BuiltinPetPreview.directory}/idle.webp',
      width: 44,
      height: 44,
      excludeFromSemantics: true,
    ),
  );
}

/// Preview bundled actions locally, even if the floating window is disabled.
class BuiltinPetPreview extends StatefulWidget {
  const BuiltinPetPreview({
    super.key,
    required this.active,
    required this.name,
    required this.description,
    required this.selected,
    required this.onSelect,
  });

  final bool active;
  final String name;
  final String description;
  final bool selected;
  final VoidCallback? onSelect;

  static const directory = OverlayService.builtinPetDirectory;
  static const clips = [
    'idle',
    'wave',
    'happy',
    'shy',
    'laugh',
    'pout',
    'drag',
    'run',
    'thinking',
    'working',
    'waiting',
    'success',
    'failure',
    'sorting',
    'bubbles',
    'cube',
    'stretch',
    'nap',
    'sing',
    'sleep',
    'doze',
    'wake',
    'collision',
    'rice',
    'dance',
    'whale',
  ];

  @override
  State<BuiltinPetPreview> createState() => _BuiltinPetPreviewState();
}

class _BuiltinPetPreviewState extends State<BuiltinPetPreview> {
  int _index = 0;

  void _step(int offset) {
    setState(() => _index = (_index + offset) % BuiltinPetPreview.clips.length);
  }

  Future<void> _credits() async {
    final text = await DefaultAssetBundle.of(context).loadString(
      '${BuiltinPetPreview.directory}/NOTICE.txt',
    );
    if (!mounted) return;
    await showDialog<void>(
      context: context,
      builder: (context) => AlertDialog(
        title: Text(context.trLegacy('形象与授权')),
        scrollable: true,
        content: SelectableText(
          text,
          style: Theme.of(context).textTheme.bodyMedium,
        ),
        actions: [
          TextButton(
            onPressed: () => Navigator.pop(context),
            child: Text(context.trLegacy('关闭')),
          ),
        ],
      ),
    );
  }

  @override
  Widget build(BuildContext context) {
    final palette = context.omniPalette;
    final clips = BuiltinPetPreview.clips;
    final next = context.trLegacy('下一个动作');
    return Padding(
      padding: const EdgeInsets.fromLTRB(16, 8, 16, 14),
      child: Column(
        children: [
          Row(
            mainAxisAlignment: MainAxisAlignment.spaceEvenly,
            children: [
              OmniCircleButton(
                icon: LucideIcons.chevronLeft,
                tooltip: context.trLegacy('上一个动作'),
                onPressed: () => _step(-1),
              ),
              Flexible(
                child: Column(
                  children: [
                    Semantics(
                      button: true,
                      label: next,
                      child: GestureDetector(
                        key: const ValueKey('builtin-pet-preview'),
                        onTap: () => _step(1),
                        child: SizedBox(
                          width: 144,
                          height: 128,
                          child: widget.active
                              ? TickerMode(
                                  enabled: !MediaQuery.disableAnimationsOf(
                                    context,
                                  ),
                                  child: Image.asset(
                                    '${BuiltinPetPreview.directory}/${clips[_index]}.webp',
                                    gaplessPlayback: true,
                                    excludeFromSemantics: true,
                                    fit: BoxFit.contain,
                                  ),
                                )
                              : null,
                        ),
                      ),
                    ),
                    Text(
                      '${_index + 1} / ${clips.length}',
                      style: TextStyle(
                        fontSize: 12,
                        color: palette.textSecondary,
                      ),
                    ),
                  ],
                ),
              ),
              OmniCircleButton(
                icon: LucideIcons.chevronRight,
                tooltip: next,
                onPressed: () => _step(1),
              ),
            ],
          ),
          const SizedBox(height: 8),
          Row(
            children: [
              Expanded(
                child: Text(
                  widget.name,
                  style: TextStyle(
                    fontSize: 15,
                    fontWeight: FontWeight.w600,
                    color: palette.textPrimary,
                  ),
                ),
              ),
              IconButton(
                tooltip: context.trLegacy('形象与授权'),
                onPressed: _credits,
                icon: Icon(
                  LucideIcons.info,
                  size: 18,
                  color: palette.textSecondary,
                ),
              ),
              FilledButton.tonal(
                onPressed: widget.selected ? null : widget.onSelect,
                child: Text(context.trLegacy(widget.selected ? '已选' : '选择')),
              ),
            ],
          ),
          Align(
            alignment: AlignmentDirectional.centerStart,
            child: Text(
              widget.description,
              style: TextStyle(fontSize: 12, color: palette.textSecondary),
            ),
          ),
        ],
      ),
    );
  }
}
