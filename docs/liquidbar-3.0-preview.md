# LiquidBar 3.0 engine preview — experimental

First isolated implementation stage; not a release. The crystal-only shared shader now uses a bounded convex core lens (inspired by Appndroid Store 2.1.0, IQ200Y, GPL-3.0, https://github.com/IQ200Y/Appndroid-Store) and luminance-aware edge lighting without extra backdrop reads. The existing non-crystal and overlay modes are unchanged. Existing licenses remain in place.

Renderer rejects malformed geometry and oversized recording targets; recording and canvas state are restored with finally. Back gesture rejects invalid transformed bounds. No new capture access, authentication changes, scope expansion, or PIN hooks. No dormant SystemUI hook is activated. Existing preferences and app identity are unchanged.

Verification required: CI unit tests and APK assembly; on-device AGSL compilation, both gesture edges, rapid cancels, switching light/dark apps, rotation, launcher menus, battery saver, frame timing, stock fallback. No claim of measured 120 Hz or resolved flickering. Future stages: slider motion and Samsung Quick Panel controls, clipboard, recent-app blur, launcher page indicator, new presets, and optional notifications. These are not implemented by this commit.

Build using the existing LiquidBar debug APK workflow, selecting the preview branch. Do not merge before checking device behavior.
