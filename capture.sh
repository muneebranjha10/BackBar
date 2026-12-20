#!/bin/bash
set -euo pipefail
app=io.github.muneebranjha10.orbitunlock
adb install -r -t app/build/outputs/apk/debug/*.apk
adb install -r -t app/build/outputs/apk/androidTest/debug/*.apk
adb shell wm size 900x1920
adb shell wm density 320
adb shell input keyevent 82
mkdir -p frames
adb shell am instrument -w "$app.test/$app.Capture" | tee instrumentation.log
adb logcat -d -s OrbitTest AndroidRuntime | tail -80
adb exec-out run-as "$app" tar -cf - files/frames | tar -xf - --strip-components=2 -C frames
ls frames | wc -l
test -s frames/replay160.jpg
