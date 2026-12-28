# LiquidBar 2.9.0-pin.77

This Samsung test build targets Android 16 or newer. It changes the iOS PIN style and its settings preview. The notification totals, notification fonts and grouping from pin.75 are unchanged.

## Try it

1. Save your existing settings before replacing a build signed with a different certificate. The pin.77 test APK uses a different signing key from pin.76. Uninstalling clears app data.
2. Install the APK, enable LiquidBar for System UI in LSPosed and reboot.
3. For a static wallpaper, open Lock and use Add lock screen wallpaper. Choose the exact lock photo and match its crop. For a supported live wallpaper, remove the static copy, follow the wallpaper scope instructions in the app and reboot.
4. Enable Liquid PIN layout and select iOS Liquid Glass under PIN design. Tap the tile to replay its sample. Open your normal phone PIN screen to see the full keypad.

## Appearance

The Glasmio 0.1.7 adaptation uses a 13-sample filter inside the circles, stronger refraction at the edge, a soft highlight above and below, and a narrow shadow behind white text. The 400 ms opening spreads the top three rows and brings in the last row after 80 ms. A full-size PIN host with an empty background fades from 22% to 16.5% black over 260 ms. These values approximate a filmed display. Wallpaper exposure, crop, Samsung theme and system animation settings can change the result.

The renderer keeps Samsung's input targets and authentication. English labels are applied only to the fitted layout. A moving parent suppresses additional travel. Samsung per-key animations retain priority. If the grid cannot be fitted, the module may apply glass to the original Samsung keys or preserve the stock appearance. Without a usable wallpaper frame the PIN screen stays native.

## Device checks

Compare a bright and a dark area of the same wallpaper. Check the first opening and a second opening, including tapping during entry. Check fingerprint unlock with the sensor enabled, and confirm the dim layer clears when leaving the PIN screen. Test with animations disabled too. Do not record a real passcode.
