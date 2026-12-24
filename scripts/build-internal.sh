#!/usr/bin/env bash
# 内测包采用本机调试证书，可覆盖同一证书签名的旧版本。
set -euo pipefail
cd "$(dirname "$0")/.."
scripts/build.sh :app:assembleRelease :app:validateSigningDebug
tools="${ANDROID_HOME:-$HOME/Library/Android/sdk}/build-tools/36.0.0"
keystore="${ANDROID_USER_HOME:-$HOME/.android}/debug.keystore"
out=app/build/outputs/apk/internal
mkdir -p "$out"
file="$out/yingjian-internal.apk"
"$tools/apksigner" sign --ks "$keystore" --ks-key-alias androiddebugkey \
  --ks-pass pass:android --key-pass pass:android --v4-signing-enabled false \
  --out "$file" app/build/outputs/apk/release/app-release-unsigned.apk
"$tools/apksigner" verify "$file"
"$tools/zipalign" -c -P 16 4 "$file"
echo "$file"
