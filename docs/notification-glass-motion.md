# Notification glass on One UI

The opt-in **iOS Notification Center** setting styles visible SystemUI backgrounds on the lock screen and in the native shade. It works independently of **Liquid Glass slide**. Notification glass alone never requests a wallpaper copy, decodes a wallpaper file, encodes a JPEG or starts the launcher wallpaper bridge.

## Drawing and fallback

Samsung draws the background once at its original opacity and sets the final drawable bounds. LiquidBar adds a translucent highlight and rim inside those bounds, behind native text and actions. The module skips software canvases, doze, clipped or empty rows, groups, presses, heads-up banners and transient expansion states. It leaves notification visibility, privacy, touch handling and action dispatch to SystemUI.

The optional lens samples an existing same-user lock wallpaper or a fully open slide showing an opaque wallpaper. The module never samples app windows or notification content. Missing textures leave the lightweight glass highlight visible. A shader exception stops further lens attempts for that SystemUI process. The module logs the first successful background and refraction draws separately under `IosNotificationCards`.

The ControlCenter 2.61 spring parameters remain 15.5 rad/s and 0.7 damping. The bounded interpolator uses the native appearance hook when available. Samsung controls the animation duration.

## Verification on Android 17 and One UI 9

1. Keep the module disabled during recovery from a freeze. Once the device is stable, test a debug build on a recoverable device with SystemUI scope. Keep **Liquid Glass slide** off initially.
2. With existing notifications visible, toggle **iOS Notification Center**. Check that the effect appears and disappears without a restart. Open and close the shade, expand a group, tap an action and dismiss a row. Confirm native content and clipping remain intact.
3. Lock, wake and unlock the phone. Check redacted notifications, always-on display, heads-up banners and the first shade opening after a normal restart. Confirm that notification styling alone produces no periodic `LiquidBarCoverWallpaper` publishing.
4. Separately test **Liquid Glass slide** with a static wallpaper. Verify that the card lens appears on a fully open wallpaper-backed shade and that closing the shade or disabling the slide releases that texture.
5. If SystemUI becomes unstable, disable LiquidBar in LSPosed and reboot. Keep only the relevant exception, stack trace or ANR section for diagnosis. Remove notification contents and personal information.
