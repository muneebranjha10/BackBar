# LiquidBar 2.9.0-pin.73 · Samsung lock screen

This is a test build for Android 16 and later, based on the pin.72.4 line of BackBar (GitHub revision 3274e8ad). It uses the existing com.backbar.crystal package. The test certificate differs from the previous pin.72 APK. Android will reject an in-place update across those signatures. Keep your old APK and back up your settings before changing installations. Uninstalling clears app data.

## What the reference does

I inspected the manifest, Xposed entry point and DEX method bodies in the supplied OneGlass 10.60 APK, version code 497. This was static analysis. I did not run it on a phone.

| OneGlass component | Observed behavior | LiquidBar implementation |
| --- | --- | --- |
| LockNotifications | Hooks NotificationBackgroundView.onDraw, checks keyguard state, calculates actual geometry and clips the card. It also modifies text, row heights and the stock blur. | Decorates Samsung’s existing background, checks the host state, respects fades and clips. Keeps native content, text layout, redaction, grouping and row heights. |
| LockCard and LockNotifications | Creates a background blur drawable through the window root. Can use a wallpaper image when system blur is unavailable. | LockCardBlur uses per-view regions. LiquidBar uses wallpaper pixels for the Glasmio lens. Without a texture it can show system blur with a rim. With neither source it keeps Samsung’s fill with a light rim. |
| LockBottom | Positions notifications low, handles piles, watches shade transitions and checks the fingerprint hit area. | The optional Stack notifications setting puts a single stable row lower or folds independent rows. It preserves the scale of the actual rows. A grouped summary, an unsuitable list or a missing touch hook can retain Samsung positioning. |
| LockBottom and FingerprintIcon | Reads AuthController.mUdfpsBounds and checks detection state. DeviceState dimensions provide fallback coordinates. FingerprintIcon can hide artwork in another process. | LockClearance checks sensor geometry and reserves space. Gestures starting near the sensor stay with Samsung. The iOS PIN layout leaves fingerprint artwork visible. No separate biometric package is required. |
| LockKeys, LockPad and LockFinger | Style numeric keys, animate entry indicators and follow fingerprint feedback callbacks. | LiquidBar uses its own iOS glass keys, press animation and Latin letter groups. Only the permanent numeral labels are formatted. Samsung owns entry, errors, emergency access, fingerprint feedback and authentication. |

Both supplied Glasmio ZIPs have the same SHA-256 hash. The PIN lens uses the existing Glasmio 0.1.7 adaptation. The lock card shader adds its seven-band spectral function at the refracting edge. See app/src/main/assets/licenses for credits. The OneGlass APK and its executable code are excluded from this archive.

## Setup and phone checks

1. Disable overlapping OneGlass lock-screen effects before comparing. Enable LiquidBar for System UI in LSPosed and reboot. Use Samsung’s detailed lock-screen notification mode. The lock-screen changes add no permission and require no notification listener.
2. Turn on Liquid Glass notifications. For static refraction, add the same wallpaper and crop as your lock screen. For supported live wallpapers, remove the saved image, enable the wallpaper provider in scope and reboot.
3. Turn on Stack notifications if you want the lower placement. Test one notification, then two from different apps, then a burst. Tap to expand, dismiss, pull down the shade and unlock. Check that private previews remain hidden under the phone’s privacy setting.
4. Enable Liquid PIN layout and select iOS Liquid Glass. Check the keys, emergency button and fingerprint target with fingerprint unlock enabled and disabled. On unsupported layouts the original grid can remain. English applies to the custom key legends. System security messages keep the phone’s language.
5. Test screen off, always-on display, battery saver and return to the lock screen. If a lock-screen effect interferes with input, turn it off and restart System UI or disable the module in LSPosed.

Exact visual timing, fingerprint alignment on a specific model and frame rate require Samsung hardware testing.

## Build

Use the Android SDK platform 37.1 and the Gradle wrapper. Run `./gradlew :app:assembleBeta :app:testDebugUnitTest`. Use your own signing configuration for updates to a distributed build.
