#!/usr/bin/env bash
# Google Play 使用上传密钥。其他渠道直接分发的 APK 使用应用签名密钥。
set -euo pipefail
cd "$(dirname "$0")/.."
keys="$HOME/.android/yingjian-play"
out=app/build/outputs/play
tools="${ANDROID_HOME:-$HOME/Library/Android/sdk}/build-tools/36.0.0"

yingjian_password() {
    security find-generic-password -s "app.yingjian.android.play.$1" -a "yingjian-$1" -w
}

scripts/build.sh :app:bundleRelease :app:assembleRelease "$@"
mkdir -p "$out"
for role in signing upload; do
    yingjian_password "$role" | keytool -exportcert -rfc -keystore "$keys/$role.p12" \
        -alias "yingjian-$role" -storepass:file /dev/stdin -file "$out/$role-cert.pem"
done

bundle="$out/yingjian-play.aab"
yingjian_password upload | jarsigner -keystore "$keys/upload.p12" -storepass:file /dev/stdin \
    -signedjar "$bundle" app/build/outputs/bundle/release/app-release.aab yingjian-upload
yingjian_password upload | jarsigner -verify -strict -keystore "$keys/upload.p12" \
    -storepass:file /dev/stdin "$bundle" yingjian-upload

apk="$out/yingjian-direct.apk"
yingjian_password signing | "$tools/apksigner" sign --ks "$keys/signing.p12" --ks-key-alias yingjian-signing \
    --ks-pass stdin --v4-signing-enabled false --out "$apk" app/build/outputs/apk/release/app-release-unsigned.apk
"$tools/apksigner" verify "$apk"
"$tools/zipalign" -c -P 16 4 "$apk"
printf 'Google Play  %s\n独立分发     %s\n' "$bundle" "$apk"
