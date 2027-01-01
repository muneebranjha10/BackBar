set -eu
trap 'adb logcat -d -b crash | tail -110; adb logcat -d -s ControlSettings:E | tail -30' EXIT
adb install LiquidShade-Control-Centre.apk
launch() {
    adb shell am start -W -n io.liquidshade/settings.liquid.ControlSettings
    sleep 5
    adb shell uiautomator dump /sdcard/settings.xml
    adb exec-out cat /sdcard/settings.xml > ui.xml
    grep -o 'text="[^"]*"' ui.xml | head -40
    grep -q 'Swipe down on the right' ui.xml
}
launch
python3 check.py
sleep 2
adb shell am force-stop io.liquidshade
launch
python3 check.py
adb shell am start -W -n io.liquidshade/io.liquidshade.MainActivity --es screen connect
sleep 4
adb shell uiautomator dump /sdcard/connection.xml
adb exec-out cat /sdcard/connection.xml | grep -o 'text="[^"]*"' | head -30
adb shell input keyevent 4
sleep 2
adb shell am start -W -n io.liquidshade/io.liquidshade.MainActivity --es screen preview
sleep 4
adb shell pidof io.liquidshade
test -z "$(adb logcat -b crash -d | grep 'FATAL EXCEPTION' || true)"
