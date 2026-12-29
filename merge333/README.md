# Liquid Bar Tabs 3.3.3 · test build 257

This branch combines two signed APKs for `io.github.offlineglass`. It targets Android 15+ (API 35 minimum). The two inputs both used version code 256 with different signing certificates. The merged APK uses a separate test key.

## What changed

- **Snapchat** uses 3.2.5's row detection, tab count, tap forwarding and selected-state handling. The registry, app specification and version map all select the same adapter. The older 3.3.2 handler and its helper were removed to avoid double registration.
- **Samsung Phone, Clock and Gallery** keep 3.3.2's handling of native tab plates, shadows and decorations before drawing. The dock uses the 3.3.2 renderer so custom blur, refraction, motion and shadow settings still reach Glasmio.
- **YouTube** retains 3.3.2's tab label mapping and its check that a candidate is a view group.
- **Optimisation** retains 3.3.2's menu, presets, sliders, power-saving preference and glass defaults. The 3.2.5 change listener and resume observer connect those settings to running apps. Its separate panel and dock switch are excluded because they conflict with the newer controls.
- **Size** follows the smaller 3.3.2 asset set. The 71 extra SFCompose catalog files in 3.2.5 account for most of its added size. This build retains the 3.3.2 icon coverage. The LSPosed entry, scope and native libraries remain unchanged. No new permissions.

## Install and test

Record your settings first. Android will reject an in-place update from either input because the certificates differ. Disable the previous module, uninstall **Liquid Bar Tabs only**, install the new APK, then enable it in LSPosed. Review the scope and enable only the apps you want to test. Restart those apps or reboot. Uninstalling clears local settings.

1. In Snapchat, try each tab and swipe back and forth. Check selection and tap targets after opening a chat, rotating and returning from the background.
2. In Samsung Phone, Gallery and Clock, scroll and switch tabs. Check that the floating bar does not show two backgrounds and that native controls still respond.
3. In YouTube, try Home, Shorts, Subscriptions and You. Check the selected label after returning from a video.
4. Save an Optimisation preset, change the blur slider and reopen the same app. Check battery saver on and off.

Package checks and bytecode comparisons do not verify behavior inside the target apps. This test build still needs a device run. Keep the prior APK for rollback.

## Rebuild from the two input APKs

This is a binary integration project. Original Kotlin/Java sources for these two uploads were unavailable. The Python scripts read the two APKs, select class definitions, use Android D8 to emit clean DEX files and verify the resulting package. The old 3.2.4 sources alone cannot recreate these inputs. Supply the original files locally. The script checks their SHA-256 digests and verifies both signatures.

Use Python 3.10+, a JDK and Android SDK Build Tools 37.0.0 on PATH. From the directory containing these scripts, set BASE and DONOR to your own files.

```sh
export PATH="$ANDROID_HOME/build-tools/37.0.0:$PATH"
BASE=/path/to/Liquid-Bar-Tabs-3.3.2.apk
DONOR=/path/to/Liquid-Bar-Tabs-3.2.5-build256.apk
python3 merge.py "$BASE" "$DONOR" aligned.apk
apksigner sign --ks /path/to/your-keystore.jks --v4-signing-enabled false --out rebuilt.apk aligned.apk
python3 merge.py --verify-signed "$BASE" "$DONOR" rebuilt.apk
python3 test_code.py "$BASE" "$DONOR" rebuilt.apk
```

The test compares symbolic instructions and class/member definitions in the two rewritten DEX files, including the two calls routed through Presets.attach. The five other DEX files and all non-signature resources are compared byte for byte. Rebuilding with another key changes the signature and overall hash. Keep your key private and reuse it for later updates.

## Verify the published test file

```text
0579d915ecb07ce020a9d0f4bd37d42706eca43b7fc865517dec8d92fd90513b  Liquid-Bar-Tabs-3.3.3-build257.apk
```

The GitHub branch also includes the signed output split into compressed parts for transfer. From its root, run `python3 merge333/restore.py` to restore or verify the exact APK without any signing key.
