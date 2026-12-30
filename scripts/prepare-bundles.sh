#!/usr/bin/env bash
# Prepare non-source binary bundles for building the Kimi Code Android APK.
# Sources:
#  1) Official public npm package @moonshot-ai/kimi-code (version configurable, default 2.11.1)
#  2) Public DSH Android APK for the Android bionic Node v26 runtime, ripgrep and bash shim
#     (download from https://github.com/tzhazuma/dsh-android/releases or pass DSH_APK=/path/to/dsh.apk)
set -euo pipefail
HERE="$(cd "$(dirname "$0")/.." && pwd)"
VER="${KIMI_VERSION:-2.11.1}"
WORK="${WORK:-/tmp/kimi-android-prepare}"
ANDROID="$HERE/android-app/app/src/main"

rm -rf "$WORK" && mkdir -p "$WORK/npm" "$ANDROID/assets/rt" "$ANDROID/jniLibs/arm64-v8a"
cd "$WORK/npm"
npm pack "@moonshot-ai/kimi-code@$VER"
tar -xzf "moonshot-ai-kimi-code-$VER.tgz"

python3 - "$WORK/npm/package" "$ANDROID/assets/kimi-bundle.zip" << 'PY'
import sys, zipfile, os
pkg, out = sys.argv[1], sys.argv[2]
with zipfile.ZipFile(out, "w", zipfile.ZIP_DEFLATED, compresslevel=6) as z:
    for sub in ["dist", "web-dist"]:
        for root, _, files in os.walk(os.path.join(pkg, sub)):
            for f in files:
                full = os.path.join(root, f)
                z.write(full, os.path.relpath(full, pkg))
    for top in ["package.json", "README.md"]:
        z.write(os.path.join(pkg, top), top)
print("wrote", out, os.path.getsize(out))
PY

DSH_APK="${DSH_APK:-}"
if [ -z "$DSH_APK" ]; then
  echo "Fetching public dsh-android release APK to borrow Node runtime libraries..."
  mkdir -p "$WORK/dsh"
  (export PATH="/opt/homebrew/bin:$PATH"; gh release download -R tzhazuma/dsh-android -D "$WORK/dsh" --clobber)
  DSH_APK="$(ls "$WORK"/dsh/*.apk | head -1)"
fi
[ -n "$DSH_APK" ] && [ -f "$DSH_APK" ] || { echo "DSH_APK not found"; exit 1; }
unzip -q -o "$DSH_APK" 'assets/rt/*' -d "$WORK/dsh-extract"
cp "$WORK/dsh-extract"/assets/rt/lib*.so "$ANDROID/assets/rt/"
unzip -p "$DSH_APK" lib/arm64-v8a/libnode.so > "$ANDROID/jniLibs/arm64-v8a/libnode.so"
unzip -p "$DSH_APK" lib/arm64-v8a/libbashsh.so > "$ANDROID/jniLibs/arm64-v8a/libbashsh.so"
unzip -p "$DSH_APK" lib/arm64-v8a/librg.so > "$ANDROID/jniLibs/arm64-v8a/librg.so"
chmod +x "$ANDROID"/jniLibs/arm64-v8a/*.so
for fn in bootstrap-aarch64.zip packages-aarch64.zip ubuntu-rootfs.dat; do
  unzip -p "$DSH_APK" "assets/$fn" > "$ANDROID/assets/$fn"
done
echo "Bundles prepared."
