#!/usr/bin/env bash
# Re-download arm64-v8a mihomo binary, hev-socks5-tunnel.aar, and geo assets.
set -euo pipefail
ANDROID_DIR="$(cd "$(dirname "$0")/.." && pwd)"
mkdir -p "$ANDROID_DIR/app/libs" \
         "$ANDROID_DIR/app/src/main/jniLibs/arm64-v8a" \
         "$ANDROID_DIR/app/src/main/assets"

MIHOMO_URL=$(curl -fsSL https://api.github.com/repos/MetaCubeX/mihomo/releases/latest \
  | jq -r '.assets[] | select(.name | test("^mihomo-android-arm64-v8-v[0-9.]+\\.gz$")) | .browser_download_url' | head -n 1)
echo "[fetch] $MIHOMO_URL"
curl -fsSL "$MIHOMO_URL" | gunzip -c > "$ANDROID_DIR/app/src/main/jniLibs/arm64-v8a/libmihomo.so"
chmod 755 "$ANDROID_DIR/app/src/main/jniLibs/arm64-v8a/libmihomo.so"

TUN_URL=$(curl -fsSL https://api.github.com/repos/heiher/hev-socks5-tunnel/releases/latest \
  | jq -r '.assets[] | select(.name == "hev-socks5-tunnel.aar") | .browser_download_url' | head -n 1)
echo "[fetch] $TUN_URL"
curl -fsSL "$TUN_URL" -o "$ANDROID_DIR/app/libs/hev-socks5-tunnel.aar"

GEO_BASE="https://github.com/MetaCubeX/meta-rules-dat/releases/download/latest"
echo "[fetch] geosite.dat + country.mmdb"
curl -fsSL "$GEO_BASE/geosite.dat" -o "$ANDROID_DIR/app/src/main/assets/geosite.dat"
curl -fsSL "$GEO_BASE/country.mmdb" -o "$ANDROID_DIR/app/src/main/assets/country.mmdb"
echo "[fetch] done"
