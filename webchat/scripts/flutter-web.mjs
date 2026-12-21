import { execFileSync } from 'node:child_process';
import { existsSync, mkdtempSync, readFileSync, rmSync } from 'node:fs';
import { join, resolve } from 'node:path';
import { fileURLToPath } from 'node:url';
import { bundleSources, packageWeb } from './package-web.mjs';

const webchat = fileURLToPath(new URL('../', import.meta.url));
const ui = resolve(webchat, '../ui');

function flutterCommand() {
  const env = process.env;
  if (env.FLUTTER_BIN) return env.FLUTTER_BIN;
  let sdk = env.FLUTTER_ROOT || env.FLUTTER_HOME || env.FLUTTER_SDK;
  const properties = join(ui, '.android/local.properties');
  if (!sdk && existsSync(properties)) {
    sdk = readFileSync(properties, 'utf8').match(/^flutter\.sdk=(.+)$/m)?.[1].trim();
  }
  return sdk ? join(sdk, 'bin', 'flutter') : 'flutter';
}

const executable = flutterCommand();
function flutter(...args) {
  execFileSync(executable, args, { cwd: ui, stdio: 'inherit' });
}

if (!existsSync(join(ui, '.dart_tool/package_config.json'))) {
  flutter('pub', 'get', '--enforce-lockfile');
}

switch (process.argv[2]) {
  case 'typecheck': {
    const paths = ['lib/web_main.dart', 'lib/features/home/pages/chat/web'];
    for (const test of ['test/features/home/pages/chat/web', 'test/web_main_test.dart']) {
      if (existsSync(join(ui, test))) paths.push(test);
    }
    flutter('analyze', '--no-pub', '--no-fatal-infos', ...paths);
    break;
  }
  case 'build': {
    const sources = bundleSources(resolve(webchat, '../app/build.gradle.kts'), process.env);
    // Build into a fresh directory so stale Flutter assets cannot enter a release.
    const stage = mkdtempSync(join(webchat, '.webchat-build-'));
    try {
      const output = join(stage, 'flutter');
      flutter('build', 'web', '--release', '--no-pub', '--no-web-resources-cdn',
        '--no-wasm-dry-run', '--target=lib/web_main.dart', '--output=' + output);
      const { size, sha256 } = packageWeb({ stage, webchat, ui, sources });
      console.log('WebUI: bundle/webchat.zip (' + size + ' bytes), SHA-256 ' + sha256);
    } finally {
      rmSync(stage, { recursive: true, force: true });
    }
    break;
  }
  default:
    throw new Error('Expected typecheck or build');
}
