#!/bin/bash
set -euo pipefail
app=io.github.muneebranjha10.hypemotion
adb install -r -t dist/*.apk
adb install -r -t app/build/outputs/apk/androidTest/debug/*.apk
adb shell settings put global animator_duration_scale 1
adb shell input keyevent 82
adb shell am instrument -w "$app.test/$app.MotionCheck" | tee /tmp/check.log
adb logcat -d -s MotionCheck AndroidRuntime | tail -65
grep -q HYPE_CHECK_OK /tmp/check.log
