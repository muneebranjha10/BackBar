#!/usr/bin/env bash
# Run after compilar.py with the same LT_CLAVE and default local keystore.
set -euo pipefail
root=${1:-LiquidTab-codigo}
out=${2:-Liquid-Bar-Tabs.apk}
tools="$ANDROID_HOME/build-tools/35.0.0"
: "${LT_CLAVE:?Use the same signing password as compilar.py}"
"$tools/zipalign" -f -P 16 4 "$root/obra/sin-firma.apk" "$root/obra/aligned.apk"
"$tools/apksigner" sign --alignment-preserved true --v4-signing-enabled false \
  --ks "${LT_LLAVE:-$root/mi-firma.jks}" --ks-pass env:LT_CLAVE \
  --out "$out" "$root/obra/aligned.apk"
"$tools/zipalign" -c -P 16 4 "$out"
"$tools/apksigner" verify --verbose "$out"
python3 "$(dirname "$0")/verify_apk.py" "$root" "$out"
