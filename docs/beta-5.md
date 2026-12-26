## LiquidBar 2.9.0 Beta 5

This experimental LSPosed build targets Samsung One UI on Android 16 and 17. It includes an opt-in glass notification stack for the lock screen and Home slide. Device compatibility and recovery from the reported One UI 9 freeze still need physical testing. Use a device where you can disable the module if SystemUI becomes unstable.

### Changes

- The status bar no longer waits for a launcher reply on the touch thread. Late replies leave the swipe with Samsung.
- Presets batch settings changes. Restarts target SystemUI and supported apps selected in LSPosed.
- The Home slide avoids repeated transfers of unchanged wallpaper and clock images. It checks notification visibility again before displaying new results.
- Lock-screen cards expand on first touch and yield to the credential screen. Clock and animation cleanup has been improved.

### Installation

1. This package uses a temporary CI test certificate. If you have a previous LiquidBar build, record your settings and disable the old module first. A different signature requires uninstalling the old app, which clears its settings.
2. Install the attached APK and enable LiquidBar in LSPosed. Select **SystemUI** for lock-screen cards and **One UI Home** for the Home slide. Reboot normally.
3. Enable **iOS Notification Center** first. Once stable, enable **Stack notifications** with detailed Samsung notifications visible. Stacking is off by default.
4. For Home previews, enable **Liquid Glass slide** and optionally grant **Allow notifications on Home**. Android notification access lets the module read notifications. The Home slide displays app labels and public previews only. You can revoke access in Android Settings.
5. If the phone becomes unstable, disable LiquidBar in LSPosed and reboot. Keep the previous stable setup available.

The attached SHA-256 checksum identifies the APK built from this tag. The visual result varies by firmware, wallpaper and Samsung's native card layout.
