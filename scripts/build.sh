#!/usr/bin/env bash
set -euo pipefail
cd "$(dirname "$0")/.."
export ANDROID_HOME="${ANDROID_HOME:-$HOME/Library/Android/sdk}"
if [[ ! -f ../yingjian-core/dist/android/yingjian-core.aar ]]; then
    (cd ../yingjian-core && scripts/build-android.sh)
fi
if [[ $# -eq 0 ]]; then
    set -- :app:assembleDebug
fi
exec ./gradlew --console=plain "$@"
