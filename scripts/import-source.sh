#!/usr/bin/env bash
set -euo pipefail
root="$(cd "$(dirname "$0")/.." && pwd)"
if [ -f "$root/app/build.gradle.kts" ]; then
  echo "BackBar source already materialized"
  exit 0
fi
tmp="$(mktemp -d)"
trap 'rm -rf "$tmp"' EXIT
git clone --depth 1 --branch v1.4.0 https://github.com/Mahmud0808/GlassLayer.git "$tmp/upstream"
base64 -d "$root/patches/crystal-back.patch.gz.b64" | gzip -dc > "$tmp/crystal.patch"
echo "e4c6b12ff2fa0e5f4444ddd96b0a4e7f5ecaf95fa815a577466fb34a69a9d981  $tmp/crystal.patch" | sha256sum -c -
git -C "$tmp/upstream" apply --check "$tmp/crystal.patch"
git -C "$tmp/upstream" apply "$tmp/crystal.patch"
python3 - "$tmp/upstream" <<'PY'
from pathlib import Path
import sys
root = Path(sys.argv[1])
for p in (root / 'app').rglob('*'):
    if not p.is_file(): continue
    try: s = p.read_text(encoding='utf-8')
    except UnicodeError: continue
    t = s.replace('com.drdisagree.glasslayer', 'com.backbar.crystal')
    if t != s: p.write_text(t, encoding='utf-8')
old = root / 'app/src/main/java/com/drdisagree/glasslayer'
new = root / 'app/src/main/java/com/backbar/crystal'
new.parent.mkdir(parents=True, exist_ok=True)
old.rename(new)
PY
for name in app assets gradle gradlew gradlew.bat gradle.properties settings.gradle.kts build.gradle.kts LICENSE .gitignore; do
    cp -a "$tmp/upstream/$name" "$root/"
done
cp "$tmp/upstream/README.md" "$root/UPSTREAM-README.md"
chmod +x "$root/gradlew"
