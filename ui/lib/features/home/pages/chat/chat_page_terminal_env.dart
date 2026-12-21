part of 'chat_page.dart';

mixin _ChatPageTerminalEnvMixin on _ChatPageStateBase {
  @override
  Future<void> _loadTerminalEnvironmentVariables() async {
    final variables = ChatTerminalEnvironmentService.loadVariables();
    if (!mounted) {
      _terminalEnvironmentVariables = variables;
      return;
    }
    setState(() {
      _terminalEnvironmentVariables = variables;
    });
  }

  @override
  Future<void> _updateTerminalEnvironmentVariables(
    List<ChatTerminalEnvironmentVariable> variables,
  ) async {
    final normalized = ChatTerminalEnvironmentService.normalizeVariables(
      variables,
    );
    try {
      await ChatTerminalEnvironmentService.saveVariables(normalized);
      if (!mounted) {
        _terminalEnvironmentVariables = normalized;
        return;
      }
      setState(() {
        _terminalEnvironmentVariables = normalized;
      });
    } catch (error) {
      if (mounted) {
        showToast('保存环境变量失败: $error', type: ToastType.error);
      }
    }
  }

  @override
  Future<void> _openTerminalEnvironmentEditor(
    BuildContext anchorContext,
  ) async {
    if (_activeMode == ChatPageMode.openclaw) {
      return;
    }
    if (_showSlashCommandPanel ||
        _showModelMentionPanel ||
        _openClawPanelExpanded) {
      setState(() {
        _showSlashCommandPanel = false;
        _showModelMentionPanel = false;
        _openClawPanelExpanded = false;
      });
    }
    _inputFocusNode.unfocus();
    await showOmniGlassCardSheet<void>(
      context: context,
      fitsContent: true,
      builder: (context) => _TerminalEnvironmentEditorContent(
        initialVariables: _terminalEnvironmentVariables,
        onChanged: _updateTerminalEnvironmentVariables,
      ),
    );
  }

  @override
  Map<String, String>? _buildAgentTerminalEnvironmentPayload() {
    final environment = ChatTerminalEnvironmentService.buildEnvironmentMap(
      _terminalEnvironmentVariables,
    );
    return environment.isEmpty ? null : environment;
  }
}

class _TerminalEnvironmentEditorContent extends StatefulWidget {
  const _TerminalEnvironmentEditorContent({
    required this.initialVariables,
    required this.onChanged,
  });

  final List<ChatTerminalEnvironmentVariable> initialVariables;
  final Future<void> Function(List<ChatTerminalEnvironmentVariable>) onChanged;

  @override
  State<_TerminalEnvironmentEditorContent> createState() =>
      _TerminalEnvironmentEditorContentState();
}

class _TerminalEnvironmentEditorContentState
    extends State<_TerminalEnvironmentEditorContent> {
  final TextEditingController _keyController = TextEditingController();
  final TextEditingController _valueController = TextEditingController();
  late List<ChatTerminalEnvironmentVariable> _variables;
  String? _editingOriginalKey;
  String? _errorText;

  bool get _isEditing => _editingOriginalKey != null;

  @override
  void initState() {
    super.initState();
    _variables = List<ChatTerminalEnvironmentVariable>.from(
      widget.initialVariables,
    );
  }

  @override
  void dispose() {
    _keyController.dispose();
    _valueController.dispose();
    super.dispose();
  }

  void _resetInputState() {
    _editingOriginalKey = null;
    _errorText = null;
    _keyController.clear();
    _valueController.clear();
  }

  String? _validateKey(String key, {String? editingOriginalKey}) {
    if (key.isEmpty) {
      return LegacyTextLocalizer.isEnglish
          ? 'Enter a variable name'
          : '变量名不能为空';
    }
    if (!ChatTerminalEnvironmentService.isValidKey(key)) {
      return LegacyTextLocalizer.isEnglish
          ? 'Use letters, digits and underscores. Start with a letter or underscore.'
          : '变量名仅支持字母、数字和下划线，且不能以数字开头';
    }
    if (editingOriginalKey != null &&
        ChatTerminalEnvironmentService.containsKey(
          _variables,
          key,
          exceptKey: editingOriginalKey,
        )) {
      return LegacyTextLocalizer.isEnglish
          ? 'This name is already in use'
          : '变量名已存在';
    }
    return null;
  }

  void _handleAdd() {
    if (_isEditing) {
      _handleSaveEdit();
      return;
    }
    final key = _keyController.text.trim();
    final value = _valueController.text;
    final errorText = _validateKey(key);
    if (errorText != null) {
      setState(() {
        _errorText = errorText;
      });
      return;
    }
    final next = ChatTerminalEnvironmentService.normalizeVariables([
      ..._variables.where((item) => item.normalizedKey != key),
      ChatTerminalEnvironmentVariable(key: key, value: value),
    ]);
    setState(() {
      _variables = next;
      _resetInputState();
    });
    unawaited(widget.onChanged(next));
  }

  void _handleEdit(ChatTerminalEnvironmentVariable item) {
    setState(() {
      _editingOriginalKey = item.normalizedKey;
      _errorText = null;
      _keyController.text = item.normalizedKey;
      _valueController.text = item.value;
    });
  }

  void _handleCancelEdit() {
    setState(_resetInputState);
  }

  void _handleSaveEdit() {
    final originalKey = _editingOriginalKey;
    if (originalKey == null) {
      _handleAdd();
      return;
    }

    final key = _keyController.text.trim();
    final value = _valueController.text;
    final errorText = _validateKey(key, editingOriginalKey: originalKey);
    if (errorText != null) {
      setState(() {
        _errorText = errorText;
      });
      return;
    }

    final next = ChatTerminalEnvironmentService.replaceVariable(
      _variables,
      originalKey: originalKey,
      replacement: ChatTerminalEnvironmentVariable(key: key, value: value),
    );
    setState(() {
      _variables = next;
      _resetInputState();
    });
    unawaited(widget.onChanged(next));
  }

  void _handleDelete(ChatTerminalEnvironmentVariable item) {
    final next = _variables
        .where((candidate) => candidate.normalizedKey != item.normalizedKey)
        .toList(growable: false);
    setState(() {
      _variables = next;
      if (_editingOriginalKey == item.normalizedKey) {
        _resetInputState();
      } else {
        _errorText = null;
      }
    });
    unawaited(widget.onChanged(next));
  }

  Widget _buildIconAction({
    required String tooltip,
    required IconData icon,
    required VoidCallback onPressed,
    Color? foregroundColor,
  }) => OmniCircleButton(
    tooltip: LegacyTextLocalizer.localize(tooltip),
    icon: icon,
    size: 40,
    iconSize: 18,
    tapTargetSize: MaterialTapTargetSize.padded,
    foregroundColor: foregroundColor,
    onPressed: onPressed,
  );

  Widget _buildVariableRow(ChatTerminalEnvironmentVariable item) {
    final palette = context.omniPalette;
    final editing = _editingOriginalKey == item.normalizedKey;
    return Padding(
      padding: const EdgeInsets.symmetric(horizontal: 12, vertical: 8),
      child: Row(
        children: [
          Expanded(
            child: editing
                ? _buildFields()
                : Column(
                    crossAxisAlignment: CrossAxisAlignment.start,
                    mainAxisSize: MainAxisSize.min,
                    children: [
                      Text(
                        item.normalizedKey,
                        maxLines: 1,
                        overflow: TextOverflow.ellipsis,
                        style: Theme.of(context).textTheme.titleSmall,
                      ),
                      const SizedBox(height: 4),
                      Text(
                        item.value.isEmpty
                            ? (LegacyTextLocalizer.isEnglish
                                  ? '(empty)'
                                  : '(空字符串)')
                            : item.value,
                        maxLines: 2,
                        overflow: TextOverflow.ellipsis,
                        style: Theme.of(context).textTheme.bodySmall
                            ?.copyWith(color: palette.textSecondary),
                      ),
                    ],
                  ),
          ),
          const SizedBox(width: 8),
          if (editing)
            Column(
              mainAxisSize: MainAxisSize.min,
              children: [
                _buildIconAction(
                  tooltip: '保存',
                  icon: LucideIcons.check,
                  onPressed: _handleSaveEdit,
                ),
                _buildIconAction(
                  tooltip: '取消',
                  icon: LucideIcons.x,
                  onPressed: _handleCancelEdit,
                ),
              ],
            )
          else ...[
            _buildIconAction(
              tooltip: '编辑',
              icon: LucideIcons.pencil,
              onPressed: () => _handleEdit(item),
            ),
            _buildIconAction(
              tooltip: '删除',
              icon: LucideIcons.trash2,
              foregroundColor: Theme.of(context).colorScheme.error,
              onPressed: () => _handleDelete(item),
            ),
          ],
        ],
      ),
    );
  }

  Widget _buildFields() {
    final english = LegacyTextLocalizer.isEnglish;
    return Column(
      mainAxisSize: MainAxisSize.min,
      children: [
        TextField(
          controller: _keyController,
          autofocus: _isEditing,
          textInputAction: TextInputAction.next,
          onChanged: (_) {
            if (_errorText != null) setState(() => _errorText = null);
          },
          autocorrect: false,
          enableSuggestions: false,
          decoration: InputDecoration(
            hintText: english
                ? 'Name, e.g. OPENAI_API_KEY'
                : '变量名，例如 OPENAI_API_KEY',
            errorText: _errorText,
            errorMaxLines: 3,
          ),
        ),
        const SizedBox(height: 10),
        TextField(
          controller: _valueController,
          textInputAction: TextInputAction.done,
          autocorrect: false,
          enableSuggestions: false,
          decoration: InputDecoration(
            hintText: english ? 'Value (optional)' : '变量值，允许为空',
          ),
          onSubmitted: (_) => _handleAdd(),
        ),
      ],
    );
  }

  Widget _buildAddForm() {
    return Padding(
      padding: const EdgeInsets.fromLTRB(12, 8, 12, 12),
      child: Column(
        crossAxisAlignment: CrossAxisAlignment.end,
        mainAxisSize: MainAxisSize.min,
        children: [
          _buildFields(),
          const SizedBox(height: 12),
          TerminalAction(
            primary: true,
            onPressed: _handleAdd,
            icon: const Icon(LucideIcons.plus, size: 18),
            label: Text(LegacyTextLocalizer.isEnglish ? 'Add' : '添加'),
          ),
        ],
      ),
    );
  }

  @override
  Widget build(BuildContext context) {
    final palette = context.omniPalette;
    return OmniGlassCardBody(
      padding: const EdgeInsets.fromLTRB(16, 0, 16, 16),
      child: Column(
        mainAxisSize: MainAxisSize.min,
        children: [
          Padding(
            padding: const EdgeInsets.fromLTRB(12, 0, 12, 16),
            child: Row(
              children: [
                Expanded(
                  child: Text(
                    LegacyTextLocalizer.isEnglish
                        ? 'Terminal environment variables'
                        : '终端环境变量',
                    style: Theme.of(context).textTheme.titleLarge?.copyWith(
                      color: palette.textPrimary,
                      fontWeight: FontWeight.w600,
                    ),
                  ),
                ),
                Text(
                  '${_variables.length}',
                  style: TextStyle(color: palette.textTertiary),
                ),
              ],
            ),
          ),
          Flexible(
            child: SingleChildScrollView(
              keyboardDismissBehavior: ScrollViewKeyboardDismissBehavior.onDrag,
              child: Column(
                mainAxisSize: MainAxisSize.min,
                children: [
                  if (_variables.isEmpty)
                    Padding(
                      padding: const EdgeInsets.fromLTRB(12, 8, 12, 20),
                      child: Text(
                        LegacyTextLocalizer.isEnglish
                            ? 'No environment variables'
                            : '还没有环境变量',
                        style: TextStyle(color: palette.textTertiary),
                      ),
                    )
                  else
                    for (final (index, item) in _variables.indexed) ...[
                      if (index > 0)
                        Divider(height: 1, color: palette.borderSubtle),
                      _buildVariableRow(item),
                    ],
                  if (!_isEditing) ...[
                    Divider(height: 16, color: palette.borderSubtle),
                    _buildAddForm(),
                  ],
                ],
              ),
            ),
          ),
        ],
      ),
    );
  }
}
