# LiquidBar 2.9.0-pin.74 · List, Stack and Count

This Android 16+ test build extends pin.73. Keep the old APK and back up your preferences before installing. The test signing key changed since pin.73, so that version requires a clean installation. Uninstalling erases local app data.

## Setup

1. Use Samsung's detailed lock screen notification style. Disable overlapping lock screen modules. Select System UI for LiquidBar in LSPosed and reboot.
2. Open LiquidBar’s Lock tab. Enable Liquid Glass notifications and Stack notifications. For the wallpaper and English PIN options, see Lockscreen-pin73.md.
3. Tap Preview 2 cards and lock the phone. The optional preview needs permission to post local notifications. The gestures use the existing System UI module and require no notification listener.

## Phone checks

- With multiple independent cards, open the stack. Scroll the list to the top. Drag down on the cards once to stack them, then again to show the count. Swipe up to reverse one step at a time. Tap the count to show the cards. Check pinching in and spreading out.
- Check a single card, a group, a burst and dismissal of the last card. The English label counts eligible lock screen rows. Visible children replace their group summary. A collapsed group can count as one. No notification content is used for the count.
- Confirm an interrupted drag settles correctly. Check native actions, horizontal dismissal in the list, the notification shade, privacy settings, screen off and unlocking. Try with fingerprint enabled and disabled. Samsung handles PIN entry and biometrics.
- Unsupported Samsung layouts can retain stock behavior. The glass effect depends on the availability of system blur and a wallpaper texture. A compact icon-only view may lack the detailed rows needed for gestures.

## Verification

The beta build and 377 JVM tests passed, including nine new count and gesture tests. Physical device testing remains open. The separate motion clip is an illustration with sample data.
