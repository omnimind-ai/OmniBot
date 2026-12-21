import assert from 'node:assert/strict';
import { execFileSync } from 'node:child_process';
import { createHash } from 'node:crypto';
import { existsSync, mkdirSync, mkdtempSync, readFileSync, rmSync, writeFileSync } from 'node:fs';
import { tmpdir } from 'node:os';
import { dirname, join } from 'node:path';
import { test } from 'node:test';
import { fileURLToPath } from 'node:url';
import { bundleSources, packageWeb } from '../scripts/package-web.mjs';

const hash = (value) => createHash('sha256').update(value).digest('hex');
const sources = { tag: 'v9', githubUrl: 'https://github.com/example/project/releases/download/v9/webchat.zip' };

function write(path, contents) {
  mkdirSync(dirname(path), { recursive: true });
  writeFileSync(path, contents);
}

function fixture(t, download = sources) {
  const root = mkdtempSync(join(tmpdir(), 'webchat-'));
  t.after(() => rmSync(root, { recursive: true, force: true }));
  const webchat = join(root, 'webchat');
  const ui = join(root, 'ui');
  const zip = join(webchat, 'bundle/webchat.zip');
  const descriptor = join(webchat, 'bundle/webchat-bundle.json');
  const dist = join(webchat, 'dist');
  const stage = mkdtempSync(join(root, 'stage-'));
  const source = join(stage, 'flutter');
  for (const path of [
    'index.html', 'main.dart.js', 'canvaskit/canvaskit.js', 'canvaskit/canvaskit.wasm',
    'assets/AssetManifest.bin.json', 'assets/FontManifest.json', 'fonts/OmnibotWebCjk.woff2',
    'assets/shaders/liquid_glass.frag', 'assets/packages/example/icons.ttf', 'assets/NOTICES',
    'canvaskit/chromium/canvaskit.wasm', 'canvaskit/skwasm.wasm', 'canvaskit/canvaskit.js.symbols',
    'flutter.js.map', '.last_build_id',
  ]) write(join(source, path), path);
  write(join(source, 'assets/FontManifest.json'), '[]');
  write(join(source, 'flutter_bootstrap.js'), '_flutter.loader.load({config:{canvasKitVariant:"full"}})');
  return {
    root, source, ui, dist, zip, descriptor, build: () => packageWeb({ webchat, ui, stage, sources: download }),
    readZip: (path) => execFileSync('unzip', ['-p', zip, path], { encoding: 'utf8' }),
  };
}

test('standalone dist keeps images; the archive only shares exact matches from Android assets', (t) => {
  const f = fixture(t);
  const images = {
    'assets/agents/na.png': 'avatar',
    'assets/home/send.svg': 'icon',
    'assets/home/different.jpg': 'web version',
    'assets/home/data.json': 'metadata',
  };
  for (const [path, bytes] of Object.entries(images)) {
    write(join(f.source, 'assets', path), bytes);
    write(join(f.ui, path), path.endsWith('.jpg') ? 'phone version' : bytes);
  }
  write(join(f.source, 'assets/assets/only-web.webp'), 'browser only');
  write(join(f.dist, 'old-app.js'), 'old app');
  f.build();

  assert(!existsSync(join(f.dist, 'old-app.js')));
  assert(!existsSync(join(f.dist, 'shared-assets.json')));
  for (const [path, bytes] of Object.entries(images)) {
    assert.equal(readFileSync(join(f.dist, 'assets', path), 'utf8'), bytes);
  }
  const names = execFileSync('unzip', ['-Z1', f.zip], { encoding: 'utf8' }).trim().split('\n');
  assert.deepEqual(names, [
    'assets/AssetManifest.bin.json', 'assets/FontManifest.json', 'assets/NOTICES',
    'assets/assets/home/data.json', 'assets/assets/home/different.jpg', 'assets/assets/only-web.webp',
    'assets/packages/example/icons.ttf', 'assets/shaders/liquid_glass.frag',
    'canvaskit/canvaskit.js', 'canvaskit/canvaskit.wasm', 'flutter_bootstrap.js',
    'fonts/OmnibotWebCjk.woff2', 'index.html', 'main.dart.js', 'shared-assets.json',
  ]);
  assert.deepEqual(JSON.parse(f.readZip('shared-assets.json')), {
    'assets/assets/agents/na.png': hash('avatar'),
    'assets/assets/home/send.svg': hash('icon'),
  });
  const bytes = readFileSync(f.zip);
  assert.deepEqual(JSON.parse(readFileSync(f.descriptor, 'utf8')), {
    ...sources, size: bytes.length, sha256: hash(bytes),
  });
});

function lucideFixture(t) {
  const f = fixture(t);
  const font = (weight) => 'packages/lucide_icons_flutter/assets/build_font/LucideVariable-w' + weight + '.ttf';
  const manifest = [
    {family: 'packages/lucide_icons_flutter/Lucide', fonts: [{asset: 'packages/lucide_icons_flutter/assets/lucide.ttf'}]},
    ...[100, 200, 300, 400, 500, 600].map((weight) => ({
      family: 'packages/lucide_icons_flutter/Lucide' + weight,
      fonts: [{weight, asset: font(weight)}],
    })),
  ];
  for (const family of manifest) write(join(f.source, 'assets', family.fonts[0].asset), 'ttf');
  write(join(f.source, 'assets/FontManifest.json'), JSON.stringify(manifest));
  // Exercise the transition between the two-byte and one-byte count encodings.
  const entries = [...Array.from({ length: 248 }, (_, i) => 'image' + i),
    ...manifest.map((family) => family.fonts[0].asset)];
  const binary = Buffer.from('\r\xfe\xff\x00' + entries.map((key) => {
    const value = '\x07' + String.fromCharCode(key.length) + key;
    return value + '\x0c\x01\r\x01\x07\x05asset' + value;
  }).join(''), 'latin1');
  write(join(f.source, 'assets/AssetManifest.bin'), binary);
  write(join(f.source, 'assets/AssetManifest.bin.json'), JSON.stringify(binary.toString('base64')));
  return { ...f, font, manifest, binary };
}

test('prunes only unused Lucide weights and synchronizes all Flutter manifests', (t) => {
  const f = lucideFixture(t);
  write(join(f.source, 'main.dart.js'), 'new IconData(123,"Lucide200","lucide_icons_flutter")');
  write(join(f.source, 'main.dart.js_1.part.js'), 'load("LucideVariable-w400.ttf")');
  f.build();
  const expected = [f.manifest[0], f.manifest[2], f.manifest[4]];
  assert.deepEqual(JSON.parse(f.readZip('assets/FontManifest.json')), expected);
  const binary = readFileSync(join(f.dist, 'assets/AssetManifest.bin'));
  assert.equal(binary[0], 13);
  assert.equal(binary[1], 251);
  assert.deepEqual(binary, Buffer.from(JSON.parse(f.readZip('assets/AssetManifest.bin.json')), 'base64'));
  for (const family of f.manifest) {
    const name = family.fonts[0].asset;
    assert.equal(binary.includes(name), expected.includes(family));
    assert.equal(existsSync(join(f.dist, 'assets', name)), expected.includes(family));
  }
});

test('keeps weights when the font family is dynamic or the binary asset format is unfamiliar', (t) => {
  const dynamic = lucideFixture(t);
  write(join(dynamic.source, 'main.dart.js'), 'fontFamily="Lucide"+weight');
  dynamic.build();
  assert.deepEqual(JSON.parse(dynamic.readZip('assets/FontManifest.json')), dynamic.manifest);
  const unknown = lucideFixture(t);
  const bytes = Buffer.from([13, 1, 0, 0]);
  write(join(unknown.source, 'assets/AssetManifest.bin'), bytes);
  write(join(unknown.source, 'assets/AssetManifest.bin.json'), JSON.stringify(bytes.toString('base64')));
  unknown.build();
  assert.deepEqual(JSON.parse(unknown.readZip('assets/FontManifest.json')), unknown.manifest);
  assert.equal(unknown.readZip('assets/' + unknown.font(100)), 'ttf');
});

test('two builds with identical inputs produce identical downloads', (t) => {
  const a = fixture(t);
  const b = fixture(t);
  assert.deepEqual(a.build(), b.build());
  assert.deepEqual(readFileSync(a.zip), readFileSync(b.zip));
});

test('incomplete builds and incompatible loaders are never packaged', (t) => {
  const f = fixture(t);
  write(join(f.source, 'flutter_bootstrap.js'), '_flutter.loader.load({})');
  assert.throws(f.build, /canvasKitVariant/);
  rmSync(join(f.source, 'canvaskit/canvaskit.wasm'));
  assert.throws(f.build, /Missing WebUI asset/);
  assert(!existsSync(f.descriptor));
});

test('default builds use versionName; releases use the exact tag and repository', (t) => {
  const f = fixture(t);
  const gradle = join(f.ui, 'build.gradle.kts');
  write(gradle, '    versionName = "0.7.0.7"\n');
  assert.deepEqual(bundleSources(gradle, {}), {
    tag: 'v0.7.0.7',
    githubUrl: 'https://github.com/omnimind-ai/OpenOmniBot/releases/download/v0.7.0.7/webchat.zip',
  });
  const env = { WEBCHAT_RELEASE_TAG: 'v9', GITHUB_REPOSITORY: 'example/project' };
  assert.deepEqual(bundleSources(gradle, env), sources);
  const websiteUrl = 'https://example.org/releases/v9/webchat.zip';
  const custom = bundleSources(gradle, { ...env, WEBCHAT_BUNDLE_URL: websiteUrl });
  assert.deepEqual(custom, { ...sources, websiteUrl });
  assert.deepEqual(fixture(t, custom).build(), { ...f.build(), websiteUrl });
  assert.throws(() => bundleSources(gradle, { WEBCHAT_BUNDLE_URL: 'http://example.org/webchat.zip' }), /HTTPS/);
  assert.throws(() => bundleSources(gradle, { WEBCHAT_BUNDLE_URL: 'https://user:pass@example.org/webchat.zip' }), /HTTPS/);
  assert.throws(() => bundleSources(gradle, { WEBCHAT_BUNDLE_URL: 'https:///example.org/webchat.zip' }), /HTTPS/);
  assert.throws(() => bundleSources(gradle, { GITHUB_REPOSITORY: 'example/..' }), /repository/);
  assert.throws(() => bundleSources(gradle, { WEBCHAT_RELEASE_TAG: '..' }), /tag/);
});

test('release --skip-build stages only a matching APK/ZIP pair and retains the last valid manifest', (t) => {
  const f = fixture(t, bundleSources(null, { WEBCHAT_RELEASE_TAG: 'ref/v9', GITHUB_REPOSITORY: 'example/project' }));
  const image = 'assets/agents/na.png';
  write(join(f.ui, image), 'shared');
  write(join(f.source, 'assets', image), 'shared');
  const metadata = f.build();
  // Use an isolated checkout with a ZIP containing only the APK resource entries under test.
  const release = join(f.root, 'scripts/build-local-release.sh');
  write(release, readFileSync(fileURLToPath(new URL('../../scripts/build-local-release.sh', import.meta.url))));
  const files = join(f.root, 'fixtures');
  const output = dirname(f.zip);
  const apk = join(output, 'OpenOmniBot-ref-v9-standard.apk');
  const manifest = join(output, 'manifest.txt');
  write(join(files, 'assets/webchat-bundle.json'), readFileSync(f.descriptor));
  write(join(files, 'assets/flutter_assets', image), 'shared');
  execFileSync('zip', ['-qr', apk, 'assets'], { cwd: files });
  const stage = (extra = {}) => execFileSync('bash',
    [release, '--non-interactive', '--skip-build', '--tag', 'ref/v9', '--out-dir', output],
    { env: { PATH: process.env.PATH, HOME: f.root, GITHUB_REPOSITORY: 'example/project', ...extra }, stdio: 'pipe' });
  stage();
  const valid = readFileSync(manifest, 'utf8');
  assert(valid.includes('asset=webchat.zip sha256=' + metadata.sha256 + ' size=' + metadata.size));
  assert(valid.includes('asset=OpenOmniBot-ref-v9-standard.apk sha256='));
  assert(readFileSync(f.zip + '.sha256', 'utf8').includes(metadata.sha256));
  assert.throws(() => stage({ GITHUB_REPOSITORY: 'example/other' }), /does not match the APK/);
  assert.throws(() => stage({ WEBCHAT_BUNDLE_URL: 'https://example.org/mirror.zip' }), /does not match the APK/);
  write(f.zip, 'different archive');
  assert.throws(() => stage(), /does not match the APK/);
  rmSync(f.zip);
  assert.throws(() => stage(), /Expected the staged APK and webchat.zip together/);
  assert.equal(readFileSync(manifest, 'utf8'), valid);
});
