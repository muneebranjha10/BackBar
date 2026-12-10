# Quick Panel and clipboard experimental controls

Three independent default-off switches appear on the LiquidBar dashboard. All obey the master switch and power pause. The supplied SystemUI DEX class definitions identify ToggleSeekBar and VolumeToggleSeekBar (both SeekBar subclasses), SecQSTileBaseView.mBg, ClipboardOverlayView.mShareChip, mRemoteCopyChip and mActionContainer.

Jelly sliders reuse the existing KyantThumb renderer (40×24dp slider capsule and local track reconstruction) and a bounded visual spring. Only the two verified native classes, horizontal geometry with sufficient room, and no tick marks are eligible. Native values, input, listeners, accessibility and haptics remain unchanged. Compose-only and custom-drawn sliders are not covered by this change. The local track lens is not live full-screen refraction.

Quick Panel tile and clipboard action effects add directional glass rim and sheen to compatible native rounded backgrounds. They preserve the original content and clicks. This is decorative local material, not live refraction. Clipboard scope is SystemUI's overlay only, not the keyboard or app text-selection toolbar; no clipboard content is read or captured. The native background must expose a supported drawable; otherwise it stays stock.

CI and actual device testing are required. Check slider endpoints, rapid release, RTL, disabled state, reduced motion, tile toggle state, clipboard share/remote copy, and disable/re-enable. No APK or release has been validated by this commit.
