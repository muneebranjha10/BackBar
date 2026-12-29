set -euo pipefail
echo '4671fa983db0a3a485a4bd6a7d44235dea6e28ecfc4c1912786dee60c7ff5bac  Liquid-Bar-Tabs-3.2.0.apk
f4aeff5d38a08e981cb5c48a642957f7d00b91b193eb004d0c5da76bdde4709a  Liquid-Bar-Tabs-3.2.0-source-patch.zip' | sha256sum -c -
export JAVA_HOME="$JAVA_HOME_17_X64"
bt=$(find "$ANDROID_HOME/build-tools" -mindepth 1 -maxdepth 1 -type d |sort -V|tail -1)
android=$(find "$ANDROID_HOME/platforms" -name android.jar|sort -V|tail -1)
export PATH="$JAVA_HOME/bin:$bt:$PATH"
curl -fsSL --retry 3 https://github.com/iBotPeaches/Apktool/releases/download/v2.10.0/apktool_2.10.0.jar -o apktool.jar
if ! command -v kotlinc; then
  curl -fsSL --retry 3 https://github.com/JetBrains/kotlin/releases/download/v2.1.21/kotlin-compiler-2.1.21.zip -o compiler.zip
  unzip -q compiler.zip
  export PATH="$PWD/kotlinc/bin:$PATH"
fi
mkdir dex obj
python3 build321/check.py
kotlinc build321/NavigationTabMotion.kt -jvm-target 1.8 -d obj
kotlinc -cp obj build321/Test.kt -d test
kotlin -classpath obj:test TestKt
javac --release 8 -cp "obj:$android" -d obj build321/SamsungBar.java
jar cf bridge.jar -C obj .
cat > rules.pro <<'RULES'
-keep class tabs.samsung321.SamsungBar { *; }
-repackageclasses 'tabs.samsung321.internal'
-dontwarn org.jetbrains.annotations.**
-dontwarn kotlin.reflect.jvm.internal.**
RULES
lib=$(dirname "$(readlink -f "$(command -v kotlinc)")")/../lib
java -cp "$bt/lib/d8.jar" com.android.tools.r8.R8 --release --min-api 28 --lib "$android" --pg-conf rules.pro --output dex bridge.jar "$lib/kotlin-stdlib.jar"
java -Xmx4g -jar apktool.jar d -r Liquid-Bar-Tabs-3.2.0.apk -o decoded
python3 build321/patch.py
python3 build321/dock.py
java -Xmx4g -jar apktool.jar b -j 3 decoded -o rebuilt.apk
dockapk=$(find dock/build/outputs/apk/release -name '*.apk' | head -1)
java -Xmx4g -jar apktool.jar d -r "$dockapk" -o component
python3 build321/isolate.py
java -Xmx4g -jar apktool.jar b -j 3 component -o component.apk
python3 build321/pack.py
zipalign -P 16 -f 4 unsigned.apk aligned.apk
out=Liquid-Bar-Tabs-3.2.4.apk
keytool -genkeypair -keystore "$RUNNER_TEMP/test.jks" -storepass android -keypass android -alias test -dname "CN=Liquid Bar Tabs 3.2.4 Test" -keyalg RSA -keysize 3072 -validity 3650
apksigner sign --ks "$RUNNER_TEMP/test.jks" --ks-pass pass:android --out "$out" aligned.apk
apksigner verify --verbose --print-certs "$out"
apksigner verify --print-certs Liquid-Bar-Tabs-3.2.0.apk
zipalign -c -P 16 4 "$out"
aapt dump badging "$out" | grep '^package:' | grep "versionCode='248'" | grep "versionName='3.2.4'"
python3 - <<'PY'
import zipfile,re
with zipfile.ZipFile('Liquid-Bar-Tabs-3.2.0.apk') as a,zipfile.ZipFile('Liquid-Bar-Tabs-3.2.4.apk') as b:
    for n in a.namelist():
        if n in ('classes.dex','AndroidManifest.xml') or re.fullmatch('META-INF/[^/]+\\.(SF|RSA|DSA|EC|MF)',n,re.I):continue
        assert a.read(n)==b.read(n),n
    assert b'Ltabs/samsung321/SamsungBar;' in b.read('classes.dex')
    print('Original resources, libraries, secondary dex and assets verified')
PY
sha256sum "$out"
