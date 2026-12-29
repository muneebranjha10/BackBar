# Liquid Bar Tabs 3.3.4 · Snapchat test

The update starts from the signed [3.3.3 test build 257](https://github.com/muneebranjha10/BackBar/raw/refs/heads/test/liquid-tabs-3.3.3/Liquid-Bar-Tabs-3.3.3-build257.apk). All other app adapters and the existing optimisation and preset hooks are retained.

## What changed

- Snapchat uses the module's YouTube artwork spacing, optical mixing, transition backdrop, elevation and snapshot settings. There is a single selection lens. The camera stays inside the row.
- Map, Chat, Camera, Stories and Spotlight now use separate drawing positions in the visible tab order. Recognized numeric counts and dots are drawn separately. Some Snapchat versions render badges inside their own custom icon. The adapter can draw those individual cells when available.
- The adapter hides the validated native row and removes backgrounds or shadows on short navigation wrappers while the glass host is visible. It restores tracked properties on rebind or detach. The chat list and system gesture area keep their original dimensions.
- Row discovery, active tab detection, native taps and swipe updates still use the controller from build 257.

## Installation and testing

Use Android 15 or above and LSPosed. Update the module over test build 257. Check that Snapchat is enabled in its scope and force-stop and reopen Snapchat. Restart the device if the framework still has the older code loaded. Do not uninstall Snapchat.

Check Chat with unread messages, switch between all five tabs by tapping and swiping, then return from a conversation. Check the count and Spotlight dot, dark and light themes, label and icon-only modes, rotation, reopening and disabling the module. Look for ghost layers, stale highlights, double taps and badge clipping. An opaque region reserved by Snapchat outside the navigation hierarchy may still be visible. Custom tab implementations can also hide badge information from the module.

Build checks passed for geometry, icon order, badge parsing, module references, unchanged entries, symbolic DEX comparison, APK signature and 16 KB alignment. Physical testing in Snapchat is pending.

## Build from the prior APK

The Java files implement the new adapter. This is a binary patch project. The original application is supplied by build 257. Compile-only signatures in `stubs/` stay out of the APK. A single registry call is redirected to the wrapper via D8. Only the signed base APK with the exact expected SHA-256 is accepted.

Use Python 3.10+, a JDK with Java 8 compilation support, Android SDK Build Tools 37.0.0 on PATH, and a platform android.jar. Run these commands from the directory containing the base APK and the snap334 folder.

```sh
python3 snap334/build.py Liquid-Bar-Tabs-3.3.3-build257.apk aligned.apk --jar "$ANDROID_HOME/platforms/android-37.0/android.jar"
python3 snap334/tests/links.py aligned.apk
apksigner sign --ks "$KEYSTORE" --v4-signing-enabled false --out my-test.apk aligned.apk
python3 snap334/build.py Liquid-Bar-Tabs-3.3.3-build257.apk my-test.apk --verify-signed
```

Use your own signing key for local builds. A different key cannot update an installed test build signed with the project key. No private signing material is included.

The repository also carries a zstd delta for the exact signed output. With build 257 and zstd available, run `python3 snap334/restore.py` to recover build 258. The branch workflow checks the digest, signature, version and alignment before committing that APK.

Build 258 SHA-256 is `802856ed056b69aa39b4ebb8841993ff3615d16fed92b3a14c7632ffaee4d2f9`.
