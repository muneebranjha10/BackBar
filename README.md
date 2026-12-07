# LiquidBar — Crystal Liquid Glass (experimental)

A Samsung SystemUI LSPosed module based on [GlassLayer v1.4.0](https://github.com/Mahmud0808/GlassLayer/tree/v1.4.0), with original credits and GPL license retained. BackBar changes the back indicator material only, not the gesture controller or its animations.

- SamsungBackPanel and AOSP BackPanel drawing hooks.
- Existing GPU RuntimeShader live refraction, transparent tint, zero blur, rim highlights and subtle dispersion.
- Cropped background sampling and display-vsync invalidation targeting up to 120 Hz; thermal and battery caps remain active.
- Stock fallback when capture is missing, stale, self-including or unavailable.
- SystemUI-only scope, distinct package com.backbar.crystal. The settings home only exposes BackBar's active back-gesture switch and dedicated material controls. Unrelated surfaces and unsupported tint/blur controls are hidden. Status and credits remain available.

## Build and test

Run **Actions → BackBar debug APK → Run workflow**. The workflow imports the exact base and checks the SHA-256 of the Samsung patch, builds the APK and uploads it as an artifact. If repository permissions allow, it also commits the materialized source to main. Alternatively run `bash scripts/import-source.sh`, then `bash gradlew assembleDebug` with JDK 21 and Android SDK 37.

Install the APK, enable it in a compatible LSPosed/libxposed manager (API 101+), scope only to SystemUI, disable other back-gesture modules, enable the master switch and Back Gesture, choose Full performance mode and restart SystemUI.

Test both edges, cancellation, rotation, bright and moving backgrounds. Android 16+ base requirement; compatibility, build and actual FPS are not yet verified. Protected content is not captured. If unstable, disable BackBar and reboot. 120 Hz is a target, not a guaranteed measured capture or render rate.

Credits: GlassLayer by Mahmud0808 / DrDisagree, AndroidLiquidGlass by Kyant, and other original contributors; see upstream README and license after import.

## One UI Home popup (1.1.0 beta)

Optional, off by default. Scope `com.sec.android.app.launcher` in LSPosed alongside SystemUI, enable the new toggle, and restart the launcher. APK analysis identified `com.honeyspace.ui.common.quickoption.QuickOptionPopup.animateOpen`, `quickOptionContainer`, and Samsung's `BackgroundUtils.takeScreenshot` signature. The shader draws only the container material using a fresh in-memory pre-open backdrop, with stock icons, text, pointer, layout, touch, and animations retained. This is real GPU refraction of a captured background, not continuous live background capture; opening a new menu refreshes the sample. DeX, separate panel windows and unsupported firmware remain stock. No images are stored or transmitted. Test on device before release; disable the toggle or remove the launcher scope to revert.

## Notification crystal glass (1.2.0 beta)

Optional, off by default. Reuses the original GlassLayer notification geometry/renderer with BackBar's transparent, zero-blur crystal mode. The supplied Samsung SystemUI APK confirms NotificationBackgroundView and SeslRecoilDrawable.draw. The native notification background bounds and clipping are retained; only the actual background drawable draw is replaced, and only after successful glass rendering. Regular notification cards and heads-up banners use the same notification toggle and material settings. Lock screen, group headers, footer buttons and native press/recoil/expand animations fall back to stock or remain unchanged. BackBar's existing gesture and launcher code is unchanged. The app's LiquidToggle and DampedDragAnimation are byte-identical to the supplied GlassLayer v1.4.0 source after the package rename. Device validation is required; disabling the toggle restores stock notification rendering.

## 1.2.1 beta: crystal surface tuning and notification recovery

Popup edge refraction is localized, with a smaller lens band, stronger rim and a subtle contrast tint. Refresh the pre-open backdrop on every popup; release renderer when detached. Notification material now draws directly in the native notification background onDraw after stock geometry is calculated, avoiding the nested drawable hook. It retains stock clipping and fallback, with stronger edge reflections and a small contrast tint. Card backgrounds and heads-up banners only; the overall notification shade, lockscreen and quick settings are not changed. Back gesture style defaults are unchanged. Diagnostic tag: BackBarCrystal. No notification content is logged. Real-world operation and FPS require device validation.

## 1.3.0 beta

Restores original GlassLayer v1.4.0 ShadeGlass and WindowBlurState hooks with a separate opt-in notification panel background switch. This is native shade scrim transparency/blur, not a full-screen refraction shader. Notification cards keep the BackBar crystal shader, with the view-capture availability check separated from the Compose-specific availability gate, additional geometry fallback and diagnostics. Restores original InstallerDialogGlass and ViewGlassUnderlay only in package installer processes, opt-in; native confirmation buttons, text and modal dim remain unchanged. Installer uses window blur and glass rim/sheen rather than privileged live capture; it is not identical to the back gesture shader. Scope Google Package Installer on Samsung and restart it/reboot. Unsupported drawables fall back to stock. Device verification is pending.

## 1.4.0 beta — S23_Hype edition

BackBar customization by S23_Hype — https://t.me/s23_hype (channel username supplied by creator). AMOLED/ice-blue app theme, crystal back-arrow adaptive icon, short GPU backdrop-lens opening animation, simplified creator About page. Original GlassLayer and dependency licenses remain accessible under the separate Licenses menu and bundled GPL text. Liquid Glass Optimizer exposes the existing renderer frame cap and thermal/battery policy with a one-tap adaptive preset (full display rate target, 30 FPS under thermal or battery saver constraints). Urgent backdrop requests are coalesced and share the scheduled frame budget. No shader geometry, animation controller, or existing surface preferences are reset by the branding update. Actual performance is device-dependent.

## LiquidBar 2.0.0 beta

Formerly BackBar. Same application ID (`com.backbar.crystal`) and repository to preserve LSPosed scope and preferences. New grouped dashboard, fixed toolbar, typography and graphite/mint theme, redesigned adaptive icon and animated opening screen. First LiquidBar launch presents the S23_Hype Telegram channel and opens it once unless skipped; the user can revisit the channel from About. Original source and license notices remain available under Open-source licenses. Existing system effects and optimizer logic are unchanged. Device validation required.

## LiquidBar 2.1.0 beta — AMOLED Prism

Pure-black base with localized ice-blue and violet light, color-coded surface tiles (single column on narrow displays), floating quick-access dock, new crystal engine hero, matching launch and Telegram colors, and more visible in-app edge refraction. Forward and reverse navigation use spring translation, scale and opacity, with the existing predictive-back transition entry and transition input protection retained. Pressable controls use a spring scale response. System gesture animations, hooks, package ID, settings and optimizer policy are unchanged. In-app effects use the existing AndroidLiquidGlass library; actual visual quality and frame timing require device testing.

## LiquidBar 2.2.0 beta — rooted iOSVolume theme port

Uses the actual cached `GlassCard` gradient and rim drawable from [S23_Hype's rooted iOSVolume module](https://github.com/muneebranjha10/iOSVolume) (GPLv3, `AmoledGlass.kt`). The Compose adapter retains backdrop export for the original animated glass controls. Replaces the colorful dashboard with the rooted app's pure AMOLED background, raised 32dp preview header, 24dp icon-led menu rows, silver-blue palette, and centered toolbar. The hero is a new back-gesture optical preview adapted to LiquidBar. Navigation uses the original AppMotion easing curves, 300ms enter and 120ms exit, adapted to Compose Navigation3; press timing is adapted to Compose. Source credit and original licenses retained. Existing module hooks, settings, and Telegram welcome behavior unchanged. Build and visual device validation required.

## LiquidBar 2.3.0 — compact and performance-focused

Notification cards and notification shade effects are retired: neither hook is installed, even if older preferences remain enabled. Only the back gesture, launcher menu and installer dialog effects remain exposed. A reboot after upgrading is needed to unload old hooks. Fixed back-panel availability gating to use the View capture API rather than Compose, honor power pause, stop capture on detach/disable, reject late capture callbacks, and lower capture scale at capped frame rates. Launcher menus retain pre-open background refraction, not continuous live sampling; capture resolution follows the optimizer profile. The adaptive preset now targets up to 60 FPS normally and 30 FPS in saver/hot conditions. Full is still available. The app uses compact rooted iOSVolume styling, pure black static backgrounds, no large home hero or version badge, static smaller tuning previews, a short lightweight startup, and interaction-only toggle refraction with cancelled gestures rolled back. Existing app identity, settings and system gesture animations are retained. Build success does not establish device compatibility or measured FPS. Installer dialogs still use native window blur/reflective material rather than live refraction. Release label is 2.3.0; device testing remains necessary.

## LiquidBar 2.4.0 — native crystal switches (opt-in)

New master-independent feature preference (off until explicitly selected; master must also be enabled). Enable Liquid Glass switches in LiquidBar and select Settings (com.android.settings) in LSPosed, then restart the process or reboot. SystemUI and One UI Home are supported for compatible native switch widgets; additional apps may be manually scoped using LSPosed's dynamic scope. Standard framework Switch and known AppCompat/SESL switch classes only. Native checked/disabled state, touch, layout, listeners, accessibility and RTL remain intact. The existing KyantThumb renderer refracts a locally reconstructed track and parent color during press/movement, not the whole screen; no screenshot capture is added. It uses the app's silver-blue/white capsule palette and native thumb geometry, with motion adapted from GlassLayer's ViewSwitchMotion. Unsupported custom drawables/layouts, switches with native on/off text, software canvases and non-matching classes fall back to stock. Custom Compose, Flutter, web and game widgets are not universal and are not hooked here. Extra apps read only the existing LSPosed remote settings; provider access is not widened. Reboot after disabling or unscoping if a third-party process still displays the old style. Device testing required; not a pixel-identical universal Compose port.

## 2.4.1 — shared LiquidToggle optics and motion

The native switch now reuses the actual `DampedDragAnimation` from LiquidBar, shares `ToggleSpec` dimensions and lens/scale constants with the app, and uses the original AndroidLiquidGlass 2.0.1 chromatic-dispersion and Ambient highlight AGSL verbatim (Apache 2.0, Kyant copyright retained). Native Canvas adapts the shaders to a local analytical capsule/parent-color source instead of the Compose backdrop layer; rim blur and host geometry can differ. No screen capture, no idle lens pass. Native control logic and hit targets are retained. System animator-disabled state is respected. Not a claim of pixel-identical behavior on all apps; device validation required.

## 2.4.2 — Samsung Settings switch activation

Dedicated Settings package startup uses the existing preference-provider and remote-preference synchronization, including Settings in the existing trusted system-app scope. Native adapter recognizes Samsung's SeslToggleSwitch (found in supplied Samsung APKs), compatible Settings subclasses, and native drawable bounds as a fallback when private geometry differs. Relaxed minimum dimensions to handle compact OEM switches. Original app optics and spring class remain unchanged. Added one-time per-class logs for preference state, missing geometry, rendering fallback and successful drawing; home UI reports the Settings scope from the connected framework service. Manual Settings scope selection and process restart are required. The device's Settings APK was not available for direct verification, so precise class/field match remains unverified.

## 2.4.3 — Settings widget discovery and diagnostics

Samsung's previously supplied SystemUI and One UI Home DEX files contain separate mTrackOnDrawable/mTrackOffDrawable fields alongside mTrackDrawable. Accept those tracks and include their valid bounds in the draw mask. In the Settings process only, observe attached Checkable switch views and install their actual onDraw implementation once (deduplicated by reflected Method); preserve original behavior for unrelated or unknown controls. Recognize SettingsLib subclasses and log attachment, matching, preference state, canvas and geometry rejection, and successful draw to the LiquidBarSwitch logcat tag. No new shaders or capture services. Actual Settings APK and on-device logs remain necessary to confirm the root cause and visual compatibility.

## 2.4.4 — exact supplied Samsung Settings APK integration

Inspected the supplied Settings APK DEX: `androidx.appcompat.widget.SwitchCompat.draw(Canvas)` computes track/thumb bounds then delegates to super.draw; `onDraw(Canvas)` draws the split track, mTrackOffDrawable/mTrackOnDrawable, thumb, and mOnLayout/mOffLayout text. `SeslToggleSwitch` inherits SwitchCompat, `SwitchPreferenceCompat.syncSwitchView$1(View)` binds checked state and accessibility text, and `SettingsMainSwitchBar` inherits `SecMainSwitchBar`/`SeslSwitchBar` with an actual SeslToggleSwitch. Hook the verified outer draw and binding method in Settings, use actual visible text layouts (not accessibility labels) for eligibility, and pre-record the replacement in a RenderNode before masking original drawables. Keep the original Compose spring driver when compatible; independent native analytical fallback uses the same spring constants and unchanged original optical shader. Stock draw is preserved if preparation fails; native checked state/listeners are unchanged. No screenshots. The root cause on the running phone still requires logs/device testing; static APK inspection establishes class/method compatibility but not runtime LSPosed injection. Native size and backdrop limitations remain.
