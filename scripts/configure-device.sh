#!/usr/bin/env bash
# Push your local Kimi Code config & OAuth credentials into the installed Android app's private KIMI_CODE_HOME.
# Nothing is written into this repository; credentials go straight from your local Kimi home to the phone via adb.
# Usage: ADB_SERIAL=192.168.x.x:PORT [SRC_KIMI_HOME=~/.kimi-code] [MODEL=kimi-code/k3.2-flash] ./scripts/configure-device.sh
set -euo pipefail
PKG="com.azuma.kimicode"
ADB="${ADB:-$HOME/Library/Android/sdk/platform-tools/adb}"
SER="${ADB_SERIAL:?set ADB_SERIAL to device:port}"
SRC="${SRC_KIMI_HOME:-$HOME/.kimi-code}"
MODEL="${MODEL:-kimi-code/k3.2-flash}"
ST="$(mktemp -d)"
trap 'rm -rf "$ST"' EXIT
mkdir -p "$ST/credentials" "$ST/oauth"
python3 - "$SRC" "$ST/config.toml" "$MODEL" << 'PY'
import sys, os, re
src, dst, model = sys.argv[1], sys.argv[2], sys.argv[3]
cfg = open(os.path.join(src, "config.toml")).read()
if re.search(r"(?m)^default_model\s*=", cfg):
    cfg = re.sub(r"(?m)^default_model\s*=.*$", f'default_model = "{model}"', cfg, count=1)
else:
    cfg = f'default_model = "{model}"\n' + cfg
open(dst, "w").write(cfg)
PY
for sub in credentials oauth; do
  if [ -d "$SRC/$sub" ]; then
    cp -R "$SRC/$sub/." "$ST/$sub/" 2>/dev/null || true
  fi
done
chmod -R a+rX "$ST"
"$ADB" -s "$SER" shell "rm -rf /data/local/tmp/kimi-cfg-tmp; mkdir -p /data/local/tmp/kimi-cfg-tmp/credentials /data/local/tmp/kimi-cfg-tmp/oauth"
"$ADB" -s "$SER" push "$ST/config.toml" /data/local/tmp/kimi-cfg-tmp/config.toml >/dev/null
for f in "$ST"/credentials/*; do [ -f "$f" ] && "$ADB" -s "$SER" push "$f" /data/local/tmp/kimi-cfg-tmp/credentials/ >/dev/null; done
for f in "$ST"/oauth/*; do [ -f "$f" ] && "$ADB" -s "$SER" push "$f" /data/local/tmp/kimi-cfg-tmp/oauth/ >/dev/null; done
"$ADB" -s "$SER" shell "chmod -R a+rX /data/local/tmp/kimi-cfg-tmp"
"$ADB" -s "$SER" shell "run-as $PKG sh -c '
KH=/data/user/0/$PKG/files/.kimi-code
mkdir -p \$KH/credentials \$KH/oauth
cp /data/local/tmp/kimi-cfg-tmp/config.toml \$KH/config.toml
for f in /data/local/tmp/kimi-cfg-tmp/credentials/*; do [ -f \"\$f\" ] && cp \"\$f\" \$KH/credentials/\$(basename \"\$f\"); done
for f in /data/local/tmp/kimi-cfg-tmp/oauth/*; do [ -f \"\$f\" ] && cp \"\$f\" \$KH/oauth/\$(basename \"\$f\"); done
chmod 700 \$KH \$KH/credentials \$KH/oauth
chmod 600 \$KH/config.toml \$KH/credentials/* 2>/dev/null || true
'"
"$ADB" -s "$SER" shell "rm -rf /data/local/tmp/kimi-cfg-tmp; am force-stop $PKG"
echo "Config deployed to $PKG on $SER; app restarted stopped (launch Kimi Code icon to start)."
