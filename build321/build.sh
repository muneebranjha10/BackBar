set -eu
curl -fsSL --retry 3 https://github.com/iBotPeaches/Apktool/releases/download/v2.10.0/apktool_2.10.0.jar -o apktool.jar
java -Xmx4g -jar apktool.jar d -r Liquid-Bar-Tabs-3.2.0.apk -o decoded
find decoded -iname '*spotify*'
grep -r -n -F 'com.spotify.music' decoded/smali* |cut -c1-160|head -35
find decoded -ipath '*/adapters/spotify/*.smali' -exec grep -HE '^.method|const-string' {} + |sed 's/^.*spotify\///'|cut -c1-170 |head -200
grep spotify decoded/META-INF/xposed/scope.list decoded/unknown/META-INF/xposed/scope.list || true
