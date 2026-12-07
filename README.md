# BackBar — Crystal Liquid Glass (experimental)

A Samsung SystemUI LSPosed module based on [GlassLayer v1.4.0](https://github.com/Mahmud0808/GlassLayer/tree/v1.4.0), with original credits and GPL license retained. BackBar changes the back indicator material only, not the gesture controller or its animations.

- SamsungBackPanel and AOSP BackPanel drawing hooks.
- Existing GPU RuntimeShader live refraction, transparent tint, zero blur, rim highlights and subtle dispersion.
- Cropped background sampling and display-vsync invalidation targeting up to 120 Hz; thermal and battery caps remain active.
- Stock fallback when capture is missing, stale, self-including or unavailable.
- SystemUI-only scope, distinct package com.backbar.crystal. The inherited settings UI may display controls for other surfaces; their hooks are not installed.

## Build and test

Run **Actions → BackBar debug APK → Run workflow**. The workflow imports the exact base and checks the SHA-256 of the Samsung patch, builds the APK and uploads it as an artifact. If repository permissions allow, it also commits the materialized source to main. Alternatively run `bash scripts/import-source.sh`, then `bash gradlew assembleDebug` with JDK 21 and Android SDK 37.

Install the APK, enable it in a compatible LSPosed/libxposed manager (API 101+), scope only to SystemUI, disable other back-gesture modules, enable the master switch and Back Gesture, choose Full performance mode and restart SystemUI.

Test both edges, cancellation, rotation, bright and moving backgrounds. Android 16+ base requirement; compatibility, build and actual FPS are not yet verified. Protected content is not captured. If unstable, disable BackBar and reboot. 120 Hz is a target, not a guaranteed measured capture or render rate.

Credits: GlassLayer by Mahmud0808 / DrDisagree, AndroidLiquidGlass by Kyant, and other original contributors; see upstream README and license after import.
