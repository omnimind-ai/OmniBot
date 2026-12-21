<p align="center">
  <picture>
    <img alt="OpenOmniBot" src="docs/pic/OmniBot.png" width="50%">
  </picture>
</p>

<p align="center">
  <a href="README.md"><b>English</b></a> |
  <a href="README.zh-CN.md"><b>简体中文</b></a>
</p>

<h3 align="center">
Your On-Device AI Assistant
</h3>

<div align="center">
  <img alt="GitHub Repo stars" src="https://img.shields.io/github/stars/omnimind-ai/OmniBot">
  <a href="https://github.com/omnimind-ai/OmniBot/releases/latest"><img alt="GitHub Release" src="https://badgen.net/github/release/omnimind-ai/OmniBot/stable"></a>
  <br>
  <a href="https://trendshift.io/repositories/26966?utm_source=repository-badge&amp;utm_medium=badge&amp;utm_campaign=badge-repository-26966" target="_blank" rel="noopener noreferrer"><img src="https://trendshift.io/api/badge/repositories/26966" alt="omnimind-ai%2FOmniBot | Trendshift" width="250" height="55"/></a>
</div>

<p align="center">
|
<a href="#use-cases"><b>Demo</b></a>
|
<a href="#quick-start"><b>Quick Start</b></a>
|
<a href="https://github.com/omnimind-ai/OpenOmniBot/releases"><b>Release</b></a>
|
<a href="https://github.com/omnimind-ai/OpenOmniBot/issues"><b>Issues</b></a>
|
</p>

> OmniBot runs directly on your Android device and combines chat, agent tools, local workspaces, and system integrations in one app.
> 🎉 Our iOS & macOS version: [ViaVera](https://github.com/omnimind-ai/ViaVera)

OmniBot is an on-device AI agent built with native Android Kotlin and Flutter. Instead of stopping at chat, it focuses on the full loop of **understand -> decide -> execute -> reflect**.

<h2 id="core-capabilities">Core Capabilities</h2>

- **Extensible tool ecosystem**: Skills, Alpine environment, browser access, MCP, and Android system-level tools.
- **System-level actions**: Supports scheduled tasks, alarms, calendar creation/query/update, and audio playback control.
- **Personal context**: Query authorized calendars, contacts, notifications, app usage, location, media, documents, SMS and call history without root, and manage calendar events and contacts.
- **Memory system**: Short-term and long-term memory with embedding support.
- **Productivity tools**: Read and write files, browse the workspace, use the browser, and access the terminal.

<p align="center">
  <img src="docs/tutorial/example.png" alt="Example" />
</p>


<details>
<summary id="quick-start"><strong>Quick Start</strong></summary>

### Configure the app

Open the settings page from the left sidebar:

<p align="center">
  <img src="docs/tutorial/two.png" alt="Configure AI capabilities" width="260" />
  <img src="docs/tutorial/three.png" alt="Configure AI providers" width="420" />
</p>

Then open the scenario model settings:

<p align="center">
  <img src="docs/tutorial/four.png" alt="Configure AI models" width="260" />
</p>

Note: `Memory embedding` requires an embedding model. For the best overall experience, the other scenarios should use multimodal or vision-capable models whenever possible.

<p align="center">
  <img src="docs/tutorial/five.png" alt="Alpine environment" width="260" />
</p>

The app usually initializes the Alpine environment automatically on startup, and you can also manage that environment from the same settings area.

### Native Gemini connection

Select **Gemini** in model provider settings, enter an API key, and keep the default base URL `https://generativelanguage.googleapis.com/v1`. Select a model for the built-in Agent. This connection uses the Interactions API for streamed replies, images, thinking levels, and local/MCP tools. External Agents require a Provider using their supported protocol.

Interactions use `store=false`. Original model steps and signatures are saved in local conversation history for subsequent turns and reopening a conversation. Older history without signatures is supplied as text. Context compaction preserves the active tool cycle. Google Search, Deep Research, and server-side background tasks are not enabled by this connection.

<h2 id="use-cases">Use Cases</h2>

### Personal context

Enable individual sources in **Settings → App permissions → Personal context**. AI queries shared device tools on demand; results may be sent to your configured model and are not automatically added to long-term memory. Calendar and contact read/write permissions are separate. Background location needs its own “Allow all the time” grant. Approximate location and selected-only photo access are supported.

Notification access is separate from receiving Omnibot notifications. Observed notifications are cached locally for up to 7 days and 10,000 records, excluded from system backups, and can be cleared manually. Previously dismissed notifications and system-redacted content cannot be recovered. Revocation stops recording and querying without deleting conversations.

File queries return metadata first; requested contents are imported into the existing file inbox. Files and folders can be selected and access removed through the system-picker entry. SMS and call history are read-only and depend on installer/system eligibility; Omnibot does not request default SMS, phone or assistant roles. These features require neither root, Shizuku nor accessibility and do not access other apps' private databases.

Device MCP and the built-in Agent share tool definitions and execution. `context_capabilities` reports actual access; missing permissions do not open dialogs or terminate ordinary chat. Contact mutations use `rawContactId` and `version` from queries and affect only the selected account record. Calendar queries accept an `offset`; all-day dates use UTC and an exclusive end date.

### Optional Root and device controls

Direct Root access is off by default. Enable **Root access** under **Settings → App permissions → Advanced Access** to request authorization from your device's Root manager. When available, direct Root takes priority over Shizuku; disabling it stops its commands and persistent shells. Shizuku remains independently available.

The agent can query and change supported system toggles, display and sound settings, manage app permissions, run diagnostics, and execute privileged shell commands. Mutations and shell commands require ACP client confirmation. State changes are checked against the device before being reported as successful; unsupported ROM interfaces return an explicit error. See [Android privileged actions](docs/android-privileged-actions.md) for the tool contract and compatibility details.

### Skills

You can ask OmniBot to install a skill by simply sending it the repository link. Recommended collection: https://github.com/OpenMinis/MinisSkills

Enable or disable skills from the skill repository:

<p align="center">
  <img src="docs/tutorial/six.png" alt="Skill store" width="260" />
  <img src="docs/tutorial/seven.png" alt="Skill example" width="260" />
</p>

### Scheduled tasks

<p align="center">
  <img src="docs/tutorial/ten.png" alt="Scheduled task" width="260" />
  <img src="docs/tutorial/eleven.png" alt="Timing" width="260" />
</p>

Scheduled tasks execute subagent flows. Alarms are reminder-only. A subagent can be assigned a complete task and behaves like a full agent.

### Browser

<p align="center">
  <img src="docs/tutorial/twelve.png" alt="Browser" width="260" />
</p>

### Workspace

<p align="center">
  <img src="docs/tutorial/workspace.jpg" alt="Workspace" width="260" />
</p>

### Remote Codex bridge

To use Codex mode with Codex running on a PC or Mac, start `codex-bridge` on the computer where the Codex CLI is installed and logged in:

```bash
npx @thuocean/codex-bridge
```

Choose the LAN address and token mode in the terminal setup UI, then scan the printed QR code from OpenOmniBot's Codex settings. For advanced options and troubleshooting, see the [codex-bridge README](tools/codex-bridge/README.md).

</details>

<h2 id="development-guide">Development Guide</h2>

### Requirements

- Flutter SDK `3.50.1+`
- JDK `17+`
- Node.js `20.19+` or `22.12+` and pnpm `10.28.0` (for WebUI development)

### Get the code

```bash
git clone https://github.com/omnimind-ai/OpenOmniBot.git
cd OpenOmniBot

cd ui
flutter pub get
```

If Flutter reports `Could not read script '.../ui/.android/include_flutter.groovy'`, run:

```bash
flutter clean
flutter pub get
```

### Develop the WebUI locally

The WebUI in `webchat/` is a standalone React + TypeScript + Vite project. During local development, Vite serves the frontend with hot reload and proxies `/webchat/api` requests to the Android app's local service.

1. Install and start OpenOmniBot on an Android device. Keep the computer and device on the same trusted LAN.
2. In the app, open **Settings > Local Service**, enable the service, and copy its address and Token. The default port is `8899`, but always use the address shown by the app.
3. Start the WebUI development server from the repository root, replacing the sample address with the Android local-service address (do not append `/webchat`):

```bash
cd webchat
pnpm install --frozen-lockfile

VITE_WEBCHAT_PROXY_TARGET=http://192.168.1.20:8899 pnpm dev
```

On PowerShell, set the proxy target first:

```powershell
$env:VITE_WEBCHAT_PROXY_TARGET = "http://192.168.1.20:8899"
pnpm dev
```

Open the URL printed by Vite (normally `http://localhost:5173`) and enter the Token copied from the app. Use `pnpm dev` for end-to-end API/SSE testing; the proxy keeps session cookies, realtime events, workspace access, and browser mirroring on the same local origin.

Before submitting WebUI changes, run:

```bash
cd webchat
pnpm run typecheck
pnpm run build
```

The production files are generated in `webchat/dist/`. Both `dist/` and `node_modules/` are local outputs and must not be committed.

Android builds handle the WebUI automatically: Gradle runs the locked pnpm install, executes the Vite production build, clears stale WebChat assets, and copies only `dist/` into the APK. To verify this step without building the full app, run:

```bash
./gradlew :app:syncWebChatBundle -Ptarget=lib/main_standard.dart
```

Flutter Web is not part of this workflow.

### Build and install

Android builds use `OMNIBOT_UPDATE_WORKER_URL` for the website backend's update
checks, anonymous statistics, cloud policy, and official VLM proxy configuration.
It defaults to `https://omnibot.omnimind.com.cn`; upstream proxy credentials stay
on the backend. See [the integration notes](docs/website-backend-migration.md).
Debug APK builds use the OpenAI-compatible LLM API configured by
`LLMTHU_API_BASE`, `LLMTHU_API_KEY`, and `LLMTHU_MODEL` for normal LLM requests,
context compaction, and `scene.vlm.operation.primary`.
For local acceptance testing, Release builds can explicitly enable
`-POOB_BUNDLE_LLMTHU_PROVIDER=1` to bundle the same `LLMTHU_*` configuration
for use out of the box. Regular Release and CI builds do not bundle this
configuration by default.

```bash
cd ..

./gradlew :app:installDevelopStandardDebug -Ptarget=lib/main_standard.dart
```

For acceptance testing on a physical device, use the repository's LLMTHU
installation script. It enables the LLMTHU provider by default and reads the
API key from `LLMTHU_API_KEY` in the current shell. If the key is missing, the
script fails immediately instead of producing an unusable test APK. Regular
Release and CI builds still do not automatically bundle the key.

```bash
export LLMTHU_API_KEY='your-api-key'
./scripts/install_release_llmthu_device.sh
```

<h2 id="architecture">Architecture Overview</h2>

```text
OpenOmniBot/
├── app/                        # Android host app: entry point, agent orchestration, system abilities, MCP, services
├── ui/                         # Flutter Android UI: chat, settings, tasks, and memory
├── webchat/                    # React + TypeScript WebUI; Vite builds the static bundle packaged by Android
├── baselib/                    # Shared core libraries: database, storage, networking, model config, permissions
├── assists/                    # Shared task lifecycle and chat/model coordination
├── uikit/                      # Native overlay UI: floating ball, overlay panels, half-screen surfaces
└── ReTerminal/core/            # Embedded terminal experience modules
```

<h2 id="community">More</h2>

Thanks to developers from [LINUX.DO](https://linux.do) and other communities for supporting OpenOmniBot.

Special thanks to these open-source projects:

- https://github.com/RohitKushvaha01/ReTerminal
- https://github.com/OpenMinis
- [PC2005-cloud/dsh-pet](https://github.com/PC2005-cloud/dsh-pet) provides the Dafeiyu pet animations. The [artwork is licensed separately](docs/third-party/dafeiyu.md) under CC BY-NC-SA 4.0 for noncommercial use.

<table align="center">
  <tr>
    <td align="center">
      <img src="https://omnibot.omnimind.com.cn/community/wechat-qr" alt="WeChat Group" width="220"/><br/>
      <b>WeChat Group</b><br/>
      <a href="https://discord.gg/WnBvBXgykD">Join the Discord community</a>
    </td>
  </tr>
</table>
