# Orbit Unlock

Standalone Android app and LSPosed module for Samsung One UI Home. The in-app demo works without LSPosed. The live animation runs in the launcher only. It never authenticates the user, dismisses the keyguard, changes the wallpaper or supplies its own lock screen.

## Test 5

Recheck Home focus and screen state after delayed unlock callbacks. Cancel interrupted animations and restore the preview clock. Support empty workspace pages with dock icons and keep preview placement consistent in RTL layouts.

## Test 4

Choose Quick (450 ms), Classic (650 ms) or Cinema (900 ms), or use the slider. Switch off Motion trails to skip the two extra icon passes. Replay starts immediately. The launcher waits for the vendor delay before capturing icons and retries briefly when Home is still loading after unlock. Screen off cancels pending work.

## Test 3

The launcher uses page-relative layout coordinates while the workspace zooms, checks the current page and reconciles the landing position with the live cell before restoring it. Dense pages use staggered tracks. A two-icon dock and a bottom search bar have separate timing. The independent Android test adds three pages, six rows and a changing parent scale. It also checks restoration when a page scroll interrupts the effect.

 Replay uses the same workspace renderer as the launcher, including the independent label layer, motion trails and widget paths. It supplies a sample grid, clock and static backdrop. During a real unlock, One UI controls the lock screen, clock, launcher layout and system timing. Test builds use a temporary signing certificate. A different certificate requires uninstalling the previous Orbit Unlock test app, which clears its settings.

## Try it

1. Install the preview APK, then open Orbit Unlock.
2. Tap Replay preview. Move the speed slider to replay from 350 to 1,000 ms in 50 ms increments. The default is 650 ms.
3. For live use, enable Orbit Unlock in a compatible modern LSPosed environment and select One UI Home. Turn off any other module's competing icon unlock animation. Restart the launcher once after enabling or updating the module.
4. Open Orbit Unlock and switch on Unlock animation. Return to Home, lock the phone and unlock to Home. An unlock directly into another app has no Home animation.

The preview uses sample artwork. The live effect uses your existing workspace and keeps the normal system clock, unlock method and wallpaper behavior. Changes to the launcher layout can affect the paths and caption separation. Unsupported layouts retain the native effect. If needed, disable the module in LSPosed and restart the launcher.

## Build and verify

Use JDK 25 and the Android 37 SDK. The Gradle wrapper is included.

```sh
./gradlew :app:testDebugUnitTest :app:lintDebug :app:assemblePreview
```

The verification workflow installs the signed preview APK, checks all 14 speed positions and reset, captures 161 frames of the Android test grid and verifies that the view transforms are restored. An emulator does not verify the Samsung firmware or LSPosed connection.

The test APK is under `app/build/outputs/apk/preview`. It uses the build machine's debug certificate. Keep a private, persistent signing key for distribution so later updates install in place. Never commit signing keys.

The pure Kotlin animator reads 81 poses for each of the 20 icon and two widget slots. Each sample stores center, width, opacity and caption opacity. Tests verify the preview data checksum, sample interpolation, speed range and final geometry. No rendered video or personal wallpaper is bundled.

Package ID is `io.github.muneebranjha10.orbitunlock`. The only module scope is `com.sec.android.app.launcher`.

## License and credits

GPL-3.0. See LICENSE. The standalone app includes adapted unlock motion and launcher rendering code from the owner's BackBar project. Original launcher animation credit to Alireza. The Gradle wrapper is distributed under the Apache License 2.0. The module uses libxposed API and service 102.0.0.
