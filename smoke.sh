set -eu
trap 'adb logcat -d -b crash | head -30; adb logcat -d -s ControlSettings:E | tail -20' EXIT
adb install xel-Cc-0.1.89.apk
adb shell cmd uimode night no
adb shell wm size 1080x2340
adb shell wm density 380
launch() { adb shell am start -W -n io.liquidshade/settings.liquid.ControlSettings; sleep 4; }
view(){
 sleep 2
 adb shell uiautomator dump /sdcard/settings.xml
 adb exec-out cat /sdcard/settings.xml > ui.xml
 grep -o 'text="[^"]*"' ui.xml |head -40
 grep -q "$1" ui.xml
}
tap(){
 view "$1"
 python3 - "$1" <<'PY'
from xml.etree import ElementTree as ET
import re,sys,subprocess
node=next(n for n in ET.parse("ui.xml").findall('.//node') if sys.argv[1] in (n.get("text"),n.get("content-desc")))
l,t,r,b=map(int,re.findall(r'\d+',node.get("bounds")))
subprocess.check_call(["adb","shell","input","tap",str((l+r)//2),str((t+b)//2)])
PY
}
launch
view "Preview Control Centre"
tap "Start setup"
view "Accessibility"
tap "Skip for now"
view "Shizuku"
tap "Advanced pairing"
view "Open wireless debugging"
adb shell input keyevent 4
sleep 1
adb shell input keyevent 4
sleep 1
adb shell input keyevent 4
sleep 1
adb shell input swipe 500 1350 500 450 400
tap "Set up later"
view "Swipe down on the right"
python3 check.py
sleep 2
adb shell am force-stop io.liquidshade
launch
view "Swipe down on the right"
python3 check.py
tap "Permissions"
view "Guided setup"
adb shell input keyevent 4
tap "Preview Control Centre"
sleep 4
adb shell pidof io.liquidshade
test -z "$(adb logcat -b crash -d | grep 'FATAL EXCEPTION' || true)"
