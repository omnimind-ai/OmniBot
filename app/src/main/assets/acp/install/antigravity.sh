# Shared by terminal setup and explicit assistant installation.
# Downloads the official Google Antigravity CLI (agy) binary for this Linux rootfs,
# verifies its SHA-512 digest, and stages it atomically under /root/.local/share/omnibot/antigravity.
set -eu

ANTIGRAVITY_MANIFEST_BASE="https://antigravity-cli-auto-updater-974169037036.us-central1.run.app/manifests"
ANTIGRAVITY_INSTALL_ROOT="/root/.local/share/omnibot/antigravity"
ANTIGRAVITY_BIN_DIR="$ANTIGRAVITY_INSTALL_ROOT/bin"

case "$(uname -m)" in
    aarch64|arm64) omnibot_agy_arch="arm64" ;;
    x86_64|amd64) omnibot_agy_arch="amd64" ;;
    *)
        echo "Unsupported CPU architecture for Antigravity CLI: $(uname -m)" >&2
        exit 1
        ;;
esac

omnibot_agy_musl=""
if [ -f /etc/alpine-release ] || [ -f /lib/libc.musl-aarch64.so.1 ] || [ -f /lib/libc.musl-x86_64.so.1 ]; then
    omnibot_agy_musl="_musl"
elif command -v ldd >/dev/null 2>&1 && ldd /bin/ls 2>&1 | grep -qi musl; then
    omnibot_agy_musl="_musl"
fi

omnibot_agy_platform="linux_${omnibot_agy_arch}${omnibot_agy_musl}"
omnibot_agy_manifest_url="${ANTIGRAVITY_MANIFEST_BASE}/${omnibot_agy_platform}.json"

mkdir -p "$ANTIGRAVITY_INSTALL_ROOT" /root/.npm-global/bin /root/.local/bin
omnibot_agy_stage=$(mktemp -d "$ANTIGRAVITY_INSTALL_ROOT/.install.XXXXXX")
trap 'rm -rf "$omnibot_agy_stage"' EXIT

if command -v curl >/dev/null 2>&1; then
    curl -fsSL "$omnibot_agy_manifest_url" -o "$omnibot_agy_stage/manifest.json"
elif command -v wget >/dev/null 2>&1; then
    wget -q -O "$omnibot_agy_stage/manifest.json" "$omnibot_agy_manifest_url"
else
    echo "Neither curl nor wget is available to install Antigravity CLI." >&2
    exit 1
fi

omnibot_agy_meta=$(node -e '
const fs = require("node:fs");
const manifest = JSON.parse(fs.readFileSync(process.argv[1], "utf8"));
const version = String(manifest.version || "").trim();
const url = String(manifest.url || "").trim();
const sha512 = String(manifest.sha512 || "").trim().toLowerCase();
if (!/^\d+\.\d+\.\d+$/.test(version)) {
  throw new Error("Invalid Antigravity manifest version.");
}
if (!url.startsWith("https://storage.googleapis.com/antigravity-public/antigravity-cli/")) {
  throw new Error("Unexpected Antigravity download URL.");
}
if (!/^[a-f0-9]{128}$/.test(sha512)) {
  throw new Error("Invalid Antigravity manifest sha512.");
}
process.stdout.write(`${version}\t${url}\t${sha512}\n`);
' "$omnibot_agy_stage/manifest.json")

omnibot_agy_version=$(printf '%s' "$omnibot_agy_meta" | cut -f1)
omnibot_agy_url=$(printf '%s' "$omnibot_agy_meta" | cut -f2)
omnibot_agy_sha512=$(printf '%s' "$omnibot_agy_meta" | cut -f3)
omnibot_agy_archive="$omnibot_agy_stage/antigravity.tar.gz"

if command -v curl >/dev/null 2>&1; then
    curl -fsSL "$omnibot_agy_url" -o "$omnibot_agy_archive"
else
    wget -q -O "$omnibot_agy_archive" "$omnibot_agy_url"
fi

node -e '
const fs = require("node:fs");
const crypto = require("node:crypto");
const actual = crypto.createHash("sha512").update(fs.readFileSync(process.argv[1])).digest("hex");
if (actual !== process.argv[2]) {
  throw new Error(`Antigravity archive SHA-512 mismatch: expected ${process.argv[2]}, got ${actual}`);
}
' "$omnibot_agy_archive" "$omnibot_agy_sha512"

mkdir -p "$omnibot_agy_stage/extract"
tar -xzf "$omnibot_agy_archive" -C "$omnibot_agy_stage/extract"

omnibot_agy_binary=$(find "$omnibot_agy_stage/extract" -type f \( -name antigravity -o -name agy \) | head -n 1)
if [ -z "$omnibot_agy_binary" ] || [ ! -f "$omnibot_agy_binary" ]; then
    echo "Antigravity archive did not contain the expected CLI binary." >&2
    exit 1
fi

chmod 755 "$omnibot_agy_binary"
AGY_CLI_DISABLE_AUTO_UPDATE=true "$omnibot_agy_binary" --version >/dev/null

mkdir -p "$ANTIGRAVITY_BIN_DIR"
cp "$omnibot_agy_binary" "$ANTIGRAVITY_BIN_DIR/agy.next"
chmod 755 "$ANTIGRAVITY_BIN_DIR/agy.next"
mv "$ANTIGRAVITY_BIN_DIR/agy.next" "$ANTIGRAVITY_BIN_DIR/agy"

ln -sf "$ANTIGRAVITY_BIN_DIR/agy" /root/.npm-global/bin/agy
ln -sf "$ANTIGRAVITY_BIN_DIR/agy" /root/.local/bin/agy

AGY_CLI_DISABLE_AUTO_UPDATE=true /root/.npm-global/bin/agy --version
