#!/usr/bin/env bash
set -euo pipefail
HERE="$(cd "$(dirname "$0")/.." && pwd)"
[ -f "$HERE/android-app/local.properties" ] || printf 'sdk.dir=%s\n' "${ANDROID_HOME:-$HOME/Library/Android/sdk}" > "$HERE/android-app/local.properties"
"$HERE/scripts/prepare-bundles.sh"
JAVA_HOME="${JAVA_HOME:-/opt/homebrew/opt/openjdk@21}"
export JAVA_HOME PATH="$JAVA_HOME/bin:$PATH"
GRADLE="${GRADLE:-gradle}"
if [ ! -x "$(command -v "$GRADLE" 2>/dev/null || echo /nonexistent)" ]; then
  GRADLE=$(find "$HOME/.gradle/wrapper/dists" -path "*gradle-9.8.*/bin/gradle" -type f 2>/dev/null | head -1)
fi
(cd "$HERE/android-app" && "$GRADLE" --no-daemon assembleRelease)
BT="$HOME/Library/Android/sdk/build-tools/36.0.0"
RAW="$HERE/android-app/app/build/outputs/apk/release/app-release-unsigned.apk"
KS="${KS:-$HOME/.android/debug.keystore}"
OUT="$HERE/out/kimi-code-android-release.apk"
mkdir -p "$HERE/out"
"$BT/zipalign" -P 16 -f 4 "$RAW" "$HERE/out/aligned.apk"
"$BT/apksigner" sign --ks "$KS" --ks-pass "pass:${KS_PASS:-android}" --key-pass "pass:${KS_PASS:-android}" --ks-key-alias "${KS_ALIAS:-AndroidDebugKey}" --out "$OUT" "$HERE/out/aligned.apk"
echo "Signed APK: $OUT"
