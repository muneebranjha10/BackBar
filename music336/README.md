# YouTube Music touch compatibility test

This update addresses reports of unresponsive Search and buttons with build 259. The Music adapter now installs a Drawable on the existing pivot_bar view. Native labels, icons, touch targets and selection remain under the app's control. No Music touch host is created. The selection follows actual tab positions and respects disabled animations. The background is restored on detach. This uses gradients without live refraction in Music.

The base is the signed build 258 on this branch. The module package and test certificate match builds 258 and 259. The uploaded YouTube Music application and private signing material are excluded.

## Build and verify

Use Python 3.10+, a JDK with Java 8 compilation support, Android SDK Build Tools 37 on PATH and a platform android.jar. From the repository root run

```sh
python3 music336/build.py Liquid-Bar-Tabs-3.3.4-build258.apk aligned.apk --jar "$ANDROID_HOME/platforms/android-37.0/android.jar"
python3 music336/tests/links.py aligned.apk
python3 music336/tests/touch.py aligned.apk
apksigner sign --ks "$KEYSTORE" --v4-signing-enabled false --out my-test.apk aligned.apk
python3 music336/build.py Liquid-Bar-Tabs-3.3.4-build258.apk my-test.apk --verify-signed
```

Local builds with a different key cannot update the published APK in place. To restore the exact signed test build from the base and zstd delta, use `python3 music336/restore.py` with zstd on PATH.

The layout and animation checks run at build time. Static tests verify DEX references, absence of touch handling in the Music patch and unchanged existing code outside registration. Live testing on YouTube Music 9.51.51 remains pending. Check Search, typing, opening a result, Cast, mini-player, scrolling, changing tabs and returning from Now Playing. If controls stay blocked, remove only YouTube Music from LSPosed scope and restart that app.
