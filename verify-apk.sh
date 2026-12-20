#!/bin/bash
set -euo pipefail
app=io.github.muneebranjha10.orbitunlock
apk=dist/OrbitUnlock-1.0.0-test.3.apk
adb install -r -t "$apk"
adb install -r -t app/build/outputs/apk/androidTest/debug/*.apk
adb shell wm size 900x1920
adb shell wm density 320
adb shell input keyevent 82
adb shell pm clear "$app"
adb shell am instrument -w "$app.test/$app.Capture" | tee instrumentation.log
adb logcat -d -s OrbitTest AndroidRuntime | tail -60
python3 - <<'PY'
import re,pathlib
s=pathlib.Path("instrumentation.log").read_text()
assert "ORBIT_SPEED 350..1000 step 50 reset 650 OK" in s
assert "ORBIT_RESTORED 22 OK" in s
assert "ORBIT_DENSE 3 pages 24 icons 2 dock restored OK" in s
frames=dict(re.findall(r"ORBIT_FRAME replay(\d+) ([0-9a-f]{64})",s))
assert set(frames)==set(map(str,range(161))),len(frames)
pathlib.Path("dist/frames.sha256").write_text("".join(f"{frames[str(i)]}  replay{i}.jpg\n" for i in range(161)))
dense=dict(re.findall(r"ORBIT_FRAME dense(\d+) ([0-9a-f]{64})",s))
assert len(dense)==82
pathlib.Path("dist/dense.sha256").write_text("".join(f"{dense[str(i)]}  dense{i}.jpg\n" for i in range(82)))
print("All 161 reference and 82 dense frames captured in the installed APK")
PY
adb pull "/sdcard/Android/media/$app/frames" frames
(cd frames && sha256sum --quiet -c ../dist/frames.sha256 ../dist/dense.sha256)
