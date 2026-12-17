# LiquidBar test APKs

The `test/liquidbar-pin-motion` workflow runs the Kotlin regressions, Android lint,
APK signing checks and assembly. It uploads the APK and SHA-256 as a ZIP; this
workflow does not publish a release. A green build does not test One UI's live
view hierarchy, gestures, or frame timing.

## Updating safely

The hosted test job generates a temporary Android debug signer when no
developer keystore is configured. Two test builds with the same package name
(`com.backbar.crystal`) can have different signing certificates. A different
certificate prevents an in-place update even if the version code increased.
Check the signer in the job output or with `apksigner verify --print-certs <apk>`.
If the certificate differs from the installed APK's, do not uninstall a working
setup just to test. Test on a separate compatible device, or arrange a build
signed with the same developer-controlled key if that key is available.
Uninstalling clears LiquidBar's settings and locally saved background.
A release should use an owner-managed signer that is kept private and reused
for future updates. The existing local Gradle configuration reads
`keystore.properties` with `storeFile`, `storePassword`, `keyAlias`, and
`keyPassword`. Never commit that file, a keystore or its credentials.

## Galaxy S23 smoke test

- Settings background: pick a photo from the supported Settings dashboard.
  Scroll the toolbar, open a supported subsection, return and clear the photo.
  Use a bright or patterned image so a black gap is distinguishable from
  the photo. Watch the narrow left/right gutters and the outside of the
  rounded groups while scrolling. Rows, search, scrollbars, the keyboard
  and dialogs should remain native and usable; system bars/cutouts are
  not part of the app-owned wallpaper repair.
- Charging: plug in while locked (screen on and separately from screen off).
  The effect should appear once over the real wallpaper, leave the outer area
  visible, and stop on disconnect, screen-off or a lock-screen touch. No
  automatic wake or unlock is expected.
- PIN: open the PIN panel, try a fast tap, hold, release, delete, and enter a
  wrong PIN once. Check the original Samsung layout is preserved when the
  effect is disabled or the custom layout cannot be safely applied.
- Notification stack: post two local preview cards, lock the phone, expand
  then fold from the middle without losing notifications. Check the clock
  does not duplicate; repeat with Burst ×12 and a slowly dragged swipe.
- Assistant: with Side button assigned to Digital assistant, hold it while
  unlocked. After the light, confirm that the configured assistant opens once.
- Home slide remains disabled in this test line.
