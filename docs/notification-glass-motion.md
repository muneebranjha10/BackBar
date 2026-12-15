# Notification glass on One UI

The opt-in **iOS Notification Center** setting styles visible SystemUI backgrounds on the lock screen and in the native shade. It works independently of **Liquid Glass slide**. Notification glass alone never requests a wallpaper copy, decodes a wallpaper file, encodes a JPEG or starts the launcher wallpaper bridge.

## Drawing and fallback

Samsung draws the background once at its original opacity and sets the final drawable bounds. LiquidBar adds a translucent highlight and rim inside those bounds, behind native text and actions. The module skips software canvases, doze, clipped or empty rows, groups, presses, heads-up banners and transient expansion states. Glass styling alone leaves notification visibility, privacy, touch handling and action dispatch to SystemUI.

The optional lens samples an existing same-user lock wallpaper or a fully open slide showing an opaque wallpaper. The module never samples app windows or notification content. Missing textures leave the lightweight glass highlight visible. A shader exception stops further lens attempts for that SystemUI process. The module logs the first successful background and refraction draws separately under `IosNotificationCards`.

The ControlCenter 2.61 spring parameters remain 15.5 rad/s and 0.7 damping. The bounded interpolator uses the native appearance hook when available. Samsung controls the animation duration.

## Optional notification stacks

Turn on **iOS Notification Center** followed by **Stack notifications**. Both default to off. The lock screen needs SystemUI scope and Samsung's detailed notification cards. No notification access grant is needed for the lock screen.

On a stable portrait lock screen, LiquidBar folds two or more visible native rows into a front card with up to two narrow edges behind it. The first touch within the original row area unfolds the cards. Samsung then handles actions, swipes, groups and redaction. The stack resets on the next lock cycle. Touch exploration, unsupported One UI hooks, ongoing gestures and incompatible layouts leave the original list in place.

For the unlocked slide, add **One UI Home** scope and enable **Liquid Glass slide**. Use **Allow notifications on Home** to open Android's notification access settings. This optional permission lets LiquidBar read notifications. Swipe down on the Home workspace to open the slide. Tap the stack or swipe up on it to expand. Swipe down on it or tap **Show less** to collapse. Tapping a single or expanded card requests the native shade. Pull down from the status bar if the launcher cannot open it.

The slide fits up to five recent cards between the clock and handle. Only the same user's One UI Home can read the preview. It contains app identifiers, timestamps, public titles and public descriptions. Private notifications use their app-provided public version or a hidden-preview label. Secret, ongoing, suspended, suppressed, group-summary and other-profile entries are skipped. The listener stores no notification history. The visible slide checks for changes once per second on a worker thread and drops its preview when closed. Revoking access in Android Settings disables Home previews.

The highlight shader comes from [AndroidLiquidGlass](https://github.com/Kyant0/AndroidLiquidGlass/blob/28df770f7a7b4e5aec58b3a27e4e242c72739625/backdrop/src/commonMain/kotlin/com/kyant/backdrop/internal/Shaders.kt). The rim, shadow and Home styling adapt [ionic-theme-ios27](https://github.com/webview-native-ui/ionic-theme-ios27/tree/3d03ef291e581f9cf5d652ccece11b099a7f45ef). The app includes their Apache 2.0 and MIT notices.

## Verification on Android 17 and One UI 9

1. Keep the module disabled during recovery from a freeze. Once the device is stable, test a debug build on a recoverable device with SystemUI scope. Keep **Liquid Glass slide** off initially.
2. With existing notifications visible, toggle **iOS Notification Center**. Check that the effect appears and disappears without a restart. Open and close the shade, expand a group, tap an action and dismiss a row. Confirm native content and clipping remain intact.
3. Lock, wake and unlock the phone. Check redacted notifications, always-on display, heads-up banners and the first shade opening after a normal restart. Confirm that notification styling alone produces no periodic `LiquidBarCoverWallpaper` publishing.
4. Separately test **Liquid Glass slide** with a static wallpaper. Verify that the card lens appears on a fully open wallpaper-backed shade and that closing the shade or disabling the slide releases that texture.
5. Enable stacking with several detailed cards, including a private message. Check that the first tap unfolds without launching anything and the next tap invokes Samsung's usual action. Check unlock, rotation, screen off, doze, arrival and removal while folded, and disabling the switch.
6. Check the Home slide before granting access, with access, and after revocation. Try a tall clock, a single card, a stack, a private message with no public version and a secret notification. Check that the handle still closes the cover. Confirm that no preview remains after returning to Home or locking the device.
7. If SystemUI becomes unstable, disable LiquidBar in LSPosed and reboot. Keep only the relevant exception, stack trace or ANR section for diagnosis. Remove notification contents and personal information.
