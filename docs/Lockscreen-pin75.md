# LiquidBar 2.9.0-pin.75 · Notification totals and device fonts

This beta replaces the counting and font behavior described for pin.74. The Android 16+ requirement, Samsung detailed notification style and LSPosed System UI scope remain the same. Enable Liquid Glass notifications and Stack notifications in the Lock tab. Swipe down from Stack to see Count. Swipe up or tap to return.

## What the number means

LiquidBar counts notifications represented in the current lock screen stack. A standalone notification adds one. A group adds the number of its children, with no extra point for the summary. If Samsung reports 21 children in one group and four standalone notifications, the label reads **25 Notifications**. The number has no display cap. An app can put multiple chat messages inside one notification. Those messages still count as one notification.

The total updates on System UI draw passes, even while the same group stays collapsed. Transparent and shelf rows can still contribute. Removed, dismissed and gone rows do not. The implementation does not query the unfiltered collection, read message content, parse badge text or request notification listener access. Notifications omitted entirely by Samsung cannot be counted. If the full group size is unavailable, LiquidBar counts attached children and falls back to one for an unresolved summary.

## Reference findings

I inspected the bytecode of OneGlass 10.60 (497) and the provided Samsung SystemUI package for Android 17 (37). These findings are from static analysis.

| Reference | Finding | Use in this build |
| --- | --- | --- |
| OneGlass LockCount.find and LockCount.Mark.set | A view search locates an existing numeric label. Its typeface supplies the drawing paint. | Reuse the System UI count or overflow label’s typeface and letter spacing. A numeric badge alone cannot establish the total across all apps. |
| Samsung GroupCountCoordinator and NotificationChildrenContainer | Samsung stores a full group size in mUntruncatedChildCount and uses it for the expander. | Prefer that value even when few or no child rows are visible. |
| Samsung NotificationStackScrollLayout.getNotGoneChildCount | Gone and departing views and the shelf itself are excluded. | Separate counting from animation eligibility. Include eligible notifications represented in the shelf once. |

The count and Notification Center heading fall back to a themed System UI TextView when a native badge is unavailable. Sizes use scaled pixels and adapt to Android font settings. The label still fits between the bottom controls, so long labels may shrink. Samsung keeps control of notification content, PIN verification and biometrics.

## Device checks

1. Update from pin.74, keep System UI in scope and reboot. Select detailed lock screen notifications and enable both switches above.
2. Tap Preview 2 cards. Lock the device and collapse the cards. Allow for other active notifications when checking the total.
3. With a group and several standalone notifications, expand and collapse the group. Verify the same total in Count. Add and dismiss a child, then clear the final notification.
4. Repeat after changing the system font and text size. Check both the heading and the count. Confirm the fingerprint area remains clear.
5. Check hidden previews and screen off. Actual font appearance and Samsung UI behavior still need testing on hardware.
