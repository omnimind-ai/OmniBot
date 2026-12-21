import { execFileSync } from 'node:child_process';
import { createHash } from 'node:crypto';
import {
  existsSync, mkdirSync, readFileSync, readdirSync, renameSync, rmSync, utimesSync, writeFileSync,
} from 'node:fs';
import { dirname, join } from 'node:path';

const sha256 = (bytes) => createHash('sha256').update(bytes).digest('hex');
const canvasKit = ['canvaskit/canvaskit.js', 'canvaskit/canvaskit.wasm'];
const required = [
  'index.html', 'flutter_bootstrap.js', 'main.dart.js', ...canvasKit,
  'assets/AssetManifest.bin.json', 'assets/FontManifest.json', 'fonts/OmnibotWebCjk.woff2',
];
const mib = 1024 * 1024;

export function bundleSources(gradleFile, env) {
  const repo = env.GITHUB_REPOSITORY || 'omnimind-ai/OpenOmniBot';
  if (!/^[\w-]+\/[\w.-]+$/.test(repo) || ['.', '..'].includes(repo.split('/')[1])) {
    throw new Error('Invalid GitHub repository for WebUI release');
  }
  let tag = env.WEBCHAT_RELEASE_TAG;
  if (!tag) {
    const version = readFileSync(gradleFile, 'utf8').match(/^\s*versionName\s*=\s*"([\w.-]+)"/m)?.[1];
    if (!version) throw new Error('Set WEBCHAT_RELEASE_TAG or declare the Android versionName');
    tag = 'v' + version;
  }
  if (tag === '.' || tag === '..' || /[\s\p{Cc}]/u.test(tag)) throw new Error('Invalid WebUI release tag');
  const encoded = encodeURIComponent(tag).replace(/[!'()*]/g, c => '%' + c.charCodeAt(0).toString(16).toUpperCase());
  const githubUrl = 'https://github.com/' + repo + '/releases/download/' + encoded + '/webchat.zip';
  const websiteUrl = env.WEBCHAT_BUNDLE_URL;
  if (!websiteUrl) return { tag, githubUrl };
  const url = new URL(websiteUrl);
  if (!/^https:\/\/[^/?#@]+(?:[/?]|$)/.test(websiteUrl) || url.username || url.password
    || /[\s#\\\p{Cc}]|%(?![0-9a-f]{2})/iu.test(websiteUrl)) {
    throw new Error('WEBCHAT_BUNDLE_URL must be an HTTPS URL without credentials or a fragment');
  }
  return { tag, githubUrl, websiteUrl };
}

function* staticFiles(root, prefix = '') {
  for (const item of readdirSync(join(root, prefix), { withFileTypes: true })) {
    if (item.name.startsWith('.')) continue;
    const path = prefix + item.name;
    if (item.isDirectory()) {
      yield* staticFiles(root, path + '/');
      continue;
    }
    if (path.startsWith('canvaskit/') && !canvasKit.includes(path)) continue;
    if (/\.(map|symbols)$/.test(path)) continue;
    if (!item.isFile() || path.length > 512 || /[\\%:?#\p{Cc}]/u.test(path)
      || path.split('/').some((segment) => !segment.trim()) || path === 'shared-assets.json') {
      throw new Error('Invalid WebUI asset path: ' + path);
    }
    yield path;
  }
}

function isSharedImage(ui, path, bytes) {
  if (!/^assets\/assets\/.+\.(png|jpe?g|svg|webp|gif|avif)$/i.test(path)) return false;
  const source = join(ui, path.slice('assets/'.length));
  return existsSync(source) && bytes.equals(readFileSync(source));
}

// Flutter uses StandardMessageCodec for AssetManifest.bin and wraps those same
// bytes in base64 JSON on web. Only rewrite a flat {path: [{asset: path}]} map.
// If the SDK changes the layout or adds DPR variants, leave all fonts intact.
function filterFlatManifest(bytes, unused) {
  if (bytes[0] !== 13 || bytes[1] === 255) return null;
  const count = bytes[1] === 254 ? bytes.readUInt16LE(2) : bytes[1];
  let offset = count < 254 ? 2 : 4;
  const entries = [];
  // One list entry, one map key, "asset" (UTF-8 string of length 5).
  const variant = Buffer.from([12, 1, 13, 1, 7, 5, ...Buffer.from('asset')]);
  for (let i = 0; i < count; i++) {
    if (bytes[offset] !== 7 || bytes[offset + 1] >= 254) return null;
    const path = bytes.subarray(offset, offset + 2 + bytes[offset + 1]);
    const entry = Buffer.concat([path, variant, path]);
    if (!bytes.subarray(offset, offset + entry.length).equals(entry)) return null;
    if (!unused.has(path.toString('utf8', 2))) entries.push(entry);
    offset += entry.length;
  }
  if (offset !== bytes.length) return null;
  const n = entries.length;
  const header = Buffer.from(n < 254 ? [13, n] : [13, 254, n & 255, n >> 8]);
  return Buffer.concat([header, ...entries]);
}

function pruneLucideFonts(source, files) {
  const fontPath = 'assets/FontManifest.json';
  const binary = 'assets/AssetManifest.bin';
  const json = binary + '.json';
  const fonts = JSON.parse(readFileSync(join(source, fontPath), 'utf8'));
  const code = files.filter((file) => /\.m?js$/.test(file))
    .map((file) => readFileSync(join(source, file), 'utf8')).join('\n');
  const changes = new Map();
  if (/Lucide(?:Variable-w)?["']\s*\+/.test(code)) return changes;

  // The package declares six separate families in addition to the ordinary
  // Lucide icon font. Compiled IconData retains the family string in JS.
  const unused = new Set();
  const kept = fonts.filter(({ family, fonts }) => {
    const weight = /^packages\/lucide_icons_flutter\/Lucide([1-6]00)$/.exec(family)?.[1];
    if (!weight || code.includes('Lucide' + weight) || code.includes('LucideVariable-w' + weight)) return true;
    const path = 'packages/lucide_icons_flutter/assets/build_font/LucideVariable-w' + weight + '.ttf';
    if (fonts.length !== 1 || fonts[0].asset !== path) return true;
    unused.add(path);
    return false;
  });
  if (!unused.size) return changes;
  for (const family of kept) {
    for (const font of family.fonts) unused.delete(font.asset);
  }

  const original = Buffer.from(JSON.parse(readFileSync(join(source, json), 'utf8')), 'base64');
  if (files.includes(binary) && !readFileSync(join(source, binary)).equals(original)) return changes;
  const filtered = filterFlatManifest(original, unused);
  if (!filtered) return changes;
  for (const asset of unused) changes.set('assets/' + asset, null);
  changes.set(fontPath, Buffer.from(JSON.stringify(kept)));
  changes.set(binary, filtered);
  changes.set(json, Buffer.from(JSON.stringify(filtered.toString('base64'))));
  return changes;
}

// Stage both outputs. dist can be served directly. The smaller ZIP resolves
// byte-identical application images through Android's flutter_assets.
export function packageWeb({ stage, webchat, ui, sources }) {
  const source = join(stage, 'flutter');
  const dist = join(stage, 'dist');
  const files = [...staticFiles(source)].sort();
  for (const path of required) {
    if (!files.includes(path)) throw new Error('Missing WebUI asset: ' + path);
  }
  const bootstrap = readFileSync(join(source, 'flutter_bootstrap.js'), 'utf8');
  if (!/["']?canvasKitVariant["']?\s*:\s*["']full["']/.test(bootstrap)) {
    throw new Error('Set canvasKitVariant to full before pruning alternate renderers');
  }

  // Keep the archive within the limits of the Android installer.
  const shared = {};
  const archive = [];
  let total = 0;
  function add(path, bytes) {
    total += bytes.length;
    if (bytes.length > 32 * mib || total > 128 * mib) throw new Error('WebUI asset too large: ' + path);
    if (!bytes.length && required.includes(path)) throw new Error('Empty WebUI asset: ' + path);
    const file = join(dist, path);
    mkdirSync(dirname(file), { recursive: true });
    writeFileSync(file, bytes, { mode: 0o644 });
    if (isSharedImage(ui, path, bytes)) {
      shared[path] = sha256(bytes);
      return;
    }
    // ZIP stores modification times in local time. Fix both the time and timezone.
    utimesSync(file, 946684800, 946684800);
    archive.push(path);
  }

  if (files.length + 1 > 2048) throw new Error('Too many WebUI files');
  const fonts = pruneLucideFonts(source, files);
  for (const path of files) {
    const replacement = fonts.get(path);
    if (replacement !== null) add(path, replacement ?? readFileSync(join(source, path)));
  }
  const manifest = Buffer.from(JSON.stringify(shared));
  if (manifest.length > 256 * 1024) throw new Error('WebUI shared asset manifest too large');
  add('shared-assets.json', manifest);

  const zip = join(stage, 'webchat.zip');
  execFileSync('zip', ['-X', '-9', '-q', zip, '-@'], {
    cwd: dist,
    input: archive.sort().join('\n') + '\n',
    env: { ...process.env, TZ: 'UTC', ZIPOPT: '', ZIP: '' },
  });
  rmSync(join(dist, 'shared-assets.json'));
  const bytes = readFileSync(zip);
  if (bytes.length > 64 * mib) throw new Error('WebUI ZIP too large');
  const metadata = { ...sources, sha256: sha256(bytes), size: bytes.length };
  const descriptor = 'webchat-bundle.json';
  writeFileSync(join(stage, descriptor), JSON.stringify(metadata) + '\n');

  const bundle = join(webchat, 'bundle');
  mkdirSync(bundle, { recursive: true });
  rmSync(join(webchat, 'dist'), { recursive: true, force: true });
  renameSync(dist, join(webchat, 'dist'));
  renameSync(zip, join(bundle, 'webchat.zip'));
  renameSync(join(stage, descriptor), join(bundle, descriptor));
  return metadata;
}
