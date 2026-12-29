set -eu
curl -fsSL --retry 3 https://github.com/iBotPeaches/Apktool/releases/download/v2.10.0/apktool_2.10.0.jar -o apktool.jar
java -Xmx4g -jar apktool.jar d -r Liquid-Bar-Tabs-3.2.0.apk -o decoded
cd decoded
find . -iname '*scope*list' -exec grep spotify {} + || true
cd smali/io/github/offlineglass/hook/adapters/spotify
for f in SpotifyAdapter SpotifyNavigationIndex SpotifyBackdropScene; do
echo "$f"
grep -E '^\.method|const-string' "$f.smali" | cut -c1-230
done
sed -n '/^\.method .*\(find\|resolve\|match\|Source\|Candidate\|Hook\|get.*[Ss]ignal\)/,/^\.end method/p' SpotifyAdapter.smali |grep -vE '^ *($|\.line|#)'|head -550
