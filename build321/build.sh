set -eu
curl -fsSL --retry 3 https://github.com/iBotPeaches/Apktool/releases/download/v2.10.0/apktool_2.10.0.jar -o apktool.jar
java -Xmx4g -jar apktool.jar d -r Liquid-Bar-Tabs-3.2.0.apk -o decoded
cd decoded
find . -iname '*scope*list' -exec grep spotify {} + || true
cd smali/io/github/offlineglass/hook/adapters/spotify
sed -n '/^\.method public final getLayoutKnown/,/^\.end method/p;/^\.method public final indices/,/^\.end method/p' SpotifyNativeTabs.smali |grep -vE '^ *($|\.line|#)'
sed -n '/^\.method public beforeNavigationScan/,/^\.end method/p' SpotifyAdapter.smali|grep -vE '^ *($|\.line|#)'
grep -n 'getLayoutKnown' *.smali
