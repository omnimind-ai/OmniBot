# 内嵌终端

主工程通过 `:core:main` 打开终端。宿主和通知共用一个原生 Activity，界面销毁后，仍在运行的会话由 `SessionService` 管理。

## 模块与状态

| 模块 | 职责 |
| --- | --- |
| `app` | `EmbeddedTerminalLaunchHelper` 传递终端类型和安装请求。`TerminalHost` 提供应用语言及明暗主题。`ReTerminalSessionBridge` 负责后台命令访问。 |
| `:core:main` | 安装运行环境，准备进程，管理前台服务、会话列表和原生页面。 |
| `:core:terminal-emulator` | PTY、字符解析、滚动缓冲区和输出。宿主的命令工具仍使用这里的会话类型。 |
| `:core:terminal-view` | 文本绘制、选区、系统输入法和硬件按键。只由终端模块创建视图。 |
| `:core:components`、`:core:resources` | Compose 顶栏、设置行、开关、图标及中英葡阿四套文案。 |

- 普通入口优先复用当前默认终端的主会话。新建会话使用空闲编号，切换时复用当前视图。安装会话使用独立的进程句柄，配置变化后重新连接，避免重复执行安装脚本。
- `SessionService.SessionState` 一次发布会话列表和选中项。首次创建会话时启动前台通知，关闭最后一个会话后移除。后台查询或停止不存在的会话不会拉起服务。
- 页面停止时解除绑定，当前 PTY 切换到无界面客户端。新视图接管后，旧视图的释放回调不能覆盖它。后台命令通过输出变化和退出通知唤醒读取，静默期间无需定时扫描缓冲区。
- `TerminalProcessEnvironment` 为交互会话和后台进程准备工作区、变量、软件源与原生库路径。Android shell 跳过 Linux 安装和 PRoot 配置。
- 主题颜色对照 `ui/lib/theme/omni_theme_palette.dart`，设置组对照 `ui/lib/widgets/settings_ui.dart`。页面使用 Navigation Compose 默认转场，返回时优先关闭弹层和抽屉。壁纸按需解码，采样目标为不超过 300 万像素、长边不超过 4096 像素。

## 回归

在仓库根目录执行以下命令。安装脚本组合测试会为两个发行版分别执行 shell 语法检查。

```sh
./gradlew :core:main:testDebugUnitTest :core:terminal-emulator:testDebugUnitTest \
  :app:processDevelopStandardDebugMainManifest \
  :app:testDevelopStandardDebugUnitTest \
  --tests 'cn.com.omnimind.bot.terminal.*' \
  --tests 'com.rk.*' \
  --tests 'com.ai.assistance.operit.terminal.*' \
  --tests 'cn.com.omnimind.bot.agent.AgentTerminalToolDefinitionTest'
```

界面测试在 Robolectric 中使用真实的终端视图和模拟器，用测试替身代替原生 PTY。设备验收应覆盖以下操作。

1. 分别打开 Android、Alpine 和 Ubuntu，运行命令后切换会话，从通知返回并确认输出仍在。
2. 在命令持续输出时切到设置、更改字号并返回，检查输入法焦点、光标和滚动位置。横屏且隐藏标题栏时仍可打开会话列表。
3. 点按和长按 Ctrl 或 Alt，长按方向键，向上滑动斜杠键。横滑到编辑框后插入文本，再用空输入框回车执行。
4. 关闭最后一个会话，检查前台通知和进程是否退出。比较资源占用时使用同一机型、相同会话数、相同输出量和相同壁纸。
