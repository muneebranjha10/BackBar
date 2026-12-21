package com.backbar.crystal.data.mapper

import com.backbar.crystal.data.source.PrefKeys
import com.backbar.crystal.domain.model.GlassLevel
import com.backbar.crystal.domain.model.GlassSurface
import com.backbar.crystal.domain.model.GlassToggle
import com.backbar.crystal.domain.model.StyleParam

object GlassPrefMapper {

    fun key(toggle: GlassToggle): String = when (toggle) {
        GlassToggle.ENABLED -> PrefKeys.ENABLED
        GlassToggle.TILES -> PrefKeys.TILES
        GlassToggle.FOOTER -> PrefKeys.FOOTER
        GlassToggle.BRIGHTNESS -> PrefKeys.BRIGHTNESS
        GlassToggle.MEDIA -> PrefKeys.MEDIA
        GlassToggle.SHADE_BACKGROUND -> PrefKeys.ORIGINAL_SHADE_BACKGROUND
        GlassToggle.NOTIFICATIONS -> PrefKeys.NOTIFICATIONS
        GlassToggle.HEADS_UP -> PrefKeys.HEADS_UP
        GlassToggle.LOCKSCREEN_NOTIFICATIONS -> PrefKeys.LOCKSCREEN_NOTIFICATIONS
        GlassToggle.LOCKSCREEN_SHORTCUTS -> PrefKeys.LOCKSCREEN_SHORTCUTS
        GlassToggle.LOCKSCREEN_CLOCK -> PrefKeys.LOCKSCREEN_CLOCK
        GlassToggle.FINGERPRINT -> PrefKeys.FINGERPRINT
        GlassToggle.BOUNCER -> PrefKeys.BOUNCER
        GlassToggle.VOLUME -> PrefKeys.VOLUME
        GlassToggle.POWER_MENU -> PrefKeys.POWER_MENU
        GlassToggle.SWITCHES -> PrefKeys.CRYSTAL_SWITCHES
        GlassToggle.SWITCH_COLOR_GREEN -> PrefKeys.SWITCH_COLOR_GREEN
        GlassToggle.SWITCH_SINGLE_TAP -> PrefKeys.SWITCH_SINGLE_TAP
        GlassToggle.SEARCH_BARS -> PrefKeys.SEARCH_BARS
        GlassToggle.PHONE_TABS -> PrefKeys.PHONE_TABS
        GlassToggle.CLOCK_TABS -> PrefKeys.CLOCK_TABS
        GlassToggle.VOICEMAIL_TAB -> PrefKeys.VOICEMAIL_TAB
        GlassToggle.PIN_KEY_MOTION -> PrefKeys.PIN_KEY_MOTION
        GlassToggle.CRYSTAL_PIN_SURFACES -> PrefKeys.CRYSTAL_PIN_SURFACES
        GlassToggle.CRYSTAL_LOCKSCREEN_CARDS -> PrefKeys.CRYSTAL_LOCKSCREEN_CARDS
        GlassToggle.IOS_LOCKSCREEN_GESTURES -> PrefKeys.IOS_LOCKSCREEN_GESTURES
        GlassToggle.IOS_NAV_BAR -> PrefKeys.IOS_NAV_BAR
        GlassToggle.FLUID_UNLOCK -> PrefKeys.FLUID_UNLOCK
        GlassToggle.FACE_UNLOCK_MOTION -> PrefKeys.FACE_UNLOCK_MOTION
        GlassToggle.HOME_COVER_GLASS -> PrefKeys.HOME_COVER_GLASS
        GlassToggle.IOS_NOTIFICATION_CENTER -> PrefKeys.IOS_NOTIFICATION_CENTER
        GlassToggle.SETTINGS_PHOTO -> PrefKeys.SETTINGS_PHOTO
        GlassToggle.BIXBY_GLASS -> PrefKeys.BIXBY_GLASS
        GlassToggle.ASSISTANT_LIGHT -> PrefKeys.ASSISTANT_LIGHT
        GlassToggle.STACK_NOTIFICATIONS -> PrefKeys.STACK_NOTIFICATIONS
        GlassToggle.SLIDERS -> PrefKeys.SLIDERS
        GlassToggle.BUTTONS -> PrefKeys.BUTTONS
        GlassToggle.VOLUME_PANEL -> PrefKeys.VOLUME_PANEL
        GlassToggle.DIALOGS -> PrefKeys.DIALOGS
        GlassToggle.TOASTS -> PrefKeys.TOASTS
        GlassToggle.BACK_GESTURE -> PrefKeys.BACK_GESTURE
        GlassToggle.LAUNCHER_POPUP -> PrefKeys.LAUNCHER_POPUP
        GlassToggle.STATUS_BAR_CHIPS -> PrefKeys.STATUS_BAR_CHIPS
        GlassToggle.TRANSITIONS -> PrefKeys.TRANSITIONS
        GlassToggle.SETTINGS_CARDS -> PrefKeys.SETTINGS_CARDS
        GlassToggle.INSTALLER_DIALOGS -> PrefKeys.INSTALLER_DIALOGS
        GlassToggle.KEYBOARD -> PrefKeys.KEYBOARD
        GlassToggle.QS_MOTION -> PrefKeys.QS_MOTION
        GlassToggle.UNLOCK_RIPPLE -> PrefKeys.UNLOCK_RIPPLE
        GlassToggle.CHARGING_RIPPLE -> PrefKeys.CHARGING_RIPPLE
        GlassToggle.SWITCH_PRESS -> PrefKeys.SWITCH_PRESS
        GlassToggle.BUTTON_PRESS -> PrefKeys.BUTTON_PRESS
    }

    fun default(toggle: GlassToggle): Boolean = when (toggle) {
        GlassToggle.ENABLED -> PrefKeys.DEFAULT_ENABLED
        GlassToggle.SWITCH_SINGLE_TAP -> true
        GlassToggle.SETTINGS_PHOTO -> false
        GlassToggle.BIXBY_GLASS -> false
        GlassToggle.ASSISTANT_LIGHT -> false
        GlassToggle.PHONE_TABS, GlassToggle.CLOCK_TABS, GlassToggle.VOICEMAIL_TAB, GlassToggle.PIN_KEY_MOTION -> false
        GlassToggle.CRYSTAL_PIN_SURFACES, GlassToggle.CRYSTAL_LOCKSCREEN_CARDS, GlassToggle.IOS_LOCKSCREEN_GESTURES, GlassToggle.IOS_NAV_BAR, GlassToggle.FLUID_UNLOCK, GlassToggle.FACE_UNLOCK_MOTION, GlassToggle.HOME_COVER_GLASS, GlassToggle.IOS_NOTIFICATION_CENTER, GlassToggle.STACK_NOTIFICATIONS -> false
        GlassToggle.SEARCH_BARS, GlassToggle.SWITCH_COLOR_GREEN, GlassToggle.SWITCHES, GlassToggle.LAUNCHER_POPUP, GlassToggle.NOTIFICATIONS,
        GlassToggle.SHADE_BACKGROUND, GlassToggle.INSTALLER_DIALOGS -> false
        GlassToggle.LOCKSCREEN_NOTIFICATIONS, GlassToggle.LOCKSCREEN_SHORTCUTS, GlassToggle.LOCKSCREEN_CLOCK, GlassToggle.FINGERPRINT, GlassToggle.BOUNCER -> PrefKeys.DEFAULT_LOCKSCREEN
        else -> PrefKeys.DEFAULT_MODULE
    }

    fun key(level: GlassLevel): String = when (level) {
        GlassLevel.GLOBAL_GLASS_TINT -> PrefKeys.GLOBAL_GLASS_TINT
        GlassLevel.PIN_DESIGN -> PrefKeys.PIN_DESIGN
        GlassLevel.NOTIFICATION_STYLE -> PrefKeys.NOTIFICATION_STYLE
        GlassLevel.BACK_BAR_STYLE -> PrefKeys.BACK_BAR_STYLE
        GlassLevel.NAV_BAR_STYLE -> PrefKeys.NAV_BAR_STYLE
        GlassLevel.COVER_CLOCK_STYLE -> PrefKeys.COVER_CLOCK_STYLE
        GlassLevel.COVER_CLOCK_SIZE -> PrefKeys.COVER_CLOCK_SIZE
        GlassLevel.COVER_CLOCK_POSITION -> PrefKeys.COVER_CLOCK_POSITION
        GlassLevel.COVER_CLOCK_COLOR -> PrefKeys.COVER_CLOCK_COLOR
        GlassLevel.TILE_TINT -> PrefKeys.TILE_TINT
        GlassLevel.ACTIVE_TILE_TINT -> PrefKeys.ACTIVE_TILE_TINT
        GlassLevel.FOOTER_TINT -> PrefKeys.FOOTER_TINT
        GlassLevel.ACTIVE_FOOTER_TINT -> PrefKeys.ACTIVE_FOOTER_TINT
        GlassLevel.BRIGHTNESS_TINT -> PrefKeys.BRIGHTNESS_TINT
        GlassLevel.ACTIVE_BRIGHTNESS_TINT -> PrefKeys.ACTIVE_BRIGHTNESS_TINT
        GlassLevel.MEDIA_TINT -> PrefKeys.MEDIA_TINT
        GlassLevel.BACKGROUND_DIM -> PrefKeys.BACKGROUND_DIM
        GlassLevel.BACKGROUND_BLUR -> PrefKeys.BACKGROUND_BLUR
        GlassLevel.NOTIFICATION_TINT -> PrefKeys.NOTIFICATION_TINT
        GlassLevel.NOTIFICATION_FOOTER_TINT -> PrefKeys.NOTIFICATION_FOOTER_TINT
        GlassLevel.HEADS_UP_TINT -> PrefKeys.HEADS_UP_TINT
        GlassLevel.LOCKSCREEN_NOTIFICATION_TINT -> PrefKeys.LOCKSCREEN_NOTIFICATION_TINT
        GlassLevel.LOCKSCREEN_SHORTCUT_TINT -> PrefKeys.LOCKSCREEN_SHORTCUT_TINT
        GlassLevel.LOCKSCREEN_CLOCK_TINT -> PrefKeys.LOCKSCREEN_CLOCK_TINT
        GlassLevel.FINGERPRINT_TINT -> PrefKeys.FINGERPRINT_TINT
        GlassLevel.BOUNCER_TINT -> PrefKeys.BOUNCER_TINT
        GlassLevel.BOUNCER_ACCENT_TINT -> PrefKeys.BOUNCER_ACCENT_TINT
        GlassLevel.VOLUME_TINT -> PrefKeys.VOLUME_TINT
        GlassLevel.VOLUME_SLIDER_TINT -> PrefKeys.VOLUME_SLIDER_TINT
        GlassLevel.ACTIVE_VOLUME_SLIDER_TINT -> PrefKeys.ACTIVE_VOLUME_SLIDER_TINT
        GlassLevel.POWER_MENU_TINT -> PrefKeys.POWER_MENU_TINT
        GlassLevel.POWER_MENU_BUTTON_TINT -> PrefKeys.POWER_MENU_BUTTON_TINT
        GlassLevel.POWER_MENU_ACCENT_TINT -> PrefKeys.POWER_MENU_ACCENT_TINT
        GlassLevel.SWITCH_TINT -> PrefKeys.SWITCH_TINT
        GlassLevel.SLIDER_TINT -> PrefKeys.SLIDER_TINT
        GlassLevel.ACTIVE_SLIDER_TINT -> PrefKeys.ACTIVE_SLIDER_TINT
        GlassLevel.VOLUME_PANEL_TINT -> PrefKeys.VOLUME_PANEL_TINT
        GlassLevel.VOLUME_PANEL_BUTTON_TINT -> PrefKeys.VOLUME_PANEL_BUTTON_TINT
        GlassLevel.ACTIVE_VOLUME_PANEL_BUTTON_TINT -> PrefKeys.ACTIVE_VOLUME_PANEL_BUTTON_TINT
        GlassLevel.VOLUME_PANEL_SLIDER_TINT -> PrefKeys.VOLUME_PANEL_SLIDER_TINT
        GlassLevel.ACTIVE_VOLUME_PANEL_SLIDER_TINT -> PrefKeys.ACTIVE_VOLUME_PANEL_SLIDER_TINT
        GlassLevel.DIALOG_TINT -> PrefKeys.DIALOG_TINT
        GlassLevel.DIALOG_BUTTON_TINT -> PrefKeys.DIALOG_BUTTON_TINT
        GlassLevel.DIALOG_ACCENT_TINT -> PrefKeys.DIALOG_ACCENT_TINT
        GlassLevel.DIALOG_ACTIVE_TINT -> PrefKeys.DIALOG_ACTIVE_TINT
        GlassLevel.TOAST_TINT -> PrefKeys.TOAST_TINT
        GlassLevel.BACK_GESTURE_TINT -> PrefKeys.BACK_GESTURE_TINT
        GlassLevel.BUTTON_TINT -> PrefKeys.BUTTON_TINT
        GlassLevel.STATUS_BAR_CHIP_TINT -> PrefKeys.STATUS_BAR_CHIP_TINT
        GlassLevel.TRANSITION_TINT -> PrefKeys.TRANSITION_TINT
        GlassLevel.SETTINGS_CARD_TINT -> PrefKeys.SETTINGS_CARD_TINT
        GlassLevel.SETTINGS_ICON_TINT -> PrefKeys.SETTINGS_ICON_TINT
        GlassLevel.SETTINGS_ACCENT_TINT -> PrefKeys.SETTINGS_ACCENT_TINT
        GlassLevel.INSTALLER_DIALOG_TINT -> PrefKeys.INSTALLER_DIALOG_TINT
        GlassLevel.KEYBOARD_TINT -> PrefKeys.KEYBOARD_TINT
        GlassLevel.KEYBOARD_KEY_TINT -> PrefKeys.KEYBOARD_KEY_TINT
        GlassLevel.KEYBOARD_ACCENT_TINT -> PrefKeys.KEYBOARD_ACCENT_TINT
        GlassLevel.FLUID_UNLOCK_DURATION -> PrefKeys.FLUID_UNLOCK_DURATION
        GlassLevel.UNLOCK_RIPPLE_DURATION -> PrefKeys.UNLOCK_RIPPLE_DURATION
        GlassLevel.UNLOCK_RIPPLE_STRENGTH -> PrefKeys.UNLOCK_RIPPLE_STRENGTH
        GlassLevel.UNLOCK_RIPPLE_SPEED -> PrefKeys.UNLOCK_RIPPLE_SPEED
    }

    fun default(level: GlassLevel): Float = when (level) {
        GlassLevel.GLOBAL_GLASS_TINT -> 0f
        GlassLevel.PIN_DESIGN -> 0f
        GlassLevel.NOTIFICATION_STYLE -> 0f
        GlassLevel.BACK_BAR_STYLE -> 0f
        GlassLevel.NAV_BAR_STYLE -> 0f
        GlassLevel.COVER_CLOCK_STYLE -> 0f
        GlassLevel.COVER_CLOCK_SIZE -> 19f
        GlassLevel.COVER_CLOCK_POSITION -> 19f
        GlassLevel.COVER_CLOCK_COLOR -> 0f
        GlassLevel.TILE_TINT -> PrefKeys.DEFAULT_TILE_TINT
        GlassLevel.ACTIVE_TILE_TINT -> PrefKeys.DEFAULT_ACTIVE_TILE_TINT
        GlassLevel.FOOTER_TINT -> PrefKeys.DEFAULT_FOOTER_TINT
        GlassLevel.ACTIVE_FOOTER_TINT -> PrefKeys.DEFAULT_ACTIVE_FOOTER_TINT
        GlassLevel.BRIGHTNESS_TINT -> PrefKeys.DEFAULT_BRIGHTNESS_TINT
        GlassLevel.ACTIVE_BRIGHTNESS_TINT -> PrefKeys.DEFAULT_ACTIVE_BRIGHTNESS_TINT
        GlassLevel.MEDIA_TINT -> PrefKeys.DEFAULT_MEDIA_TINT
        GlassLevel.BACKGROUND_DIM -> PrefKeys.DEFAULT_BACKGROUND_DIM
        GlassLevel.BACKGROUND_BLUR -> PrefKeys.DEFAULT_BACKGROUND_BLUR
        GlassLevel.NOTIFICATION_TINT -> PrefKeys.DEFAULT_NOTIFICATION_TINT
        GlassLevel.NOTIFICATION_FOOTER_TINT -> PrefKeys.DEFAULT_NOTIFICATION_FOOTER_TINT
        GlassLevel.HEADS_UP_TINT -> PrefKeys.DEFAULT_HEADS_UP_TINT
        GlassLevel.LOCKSCREEN_NOTIFICATION_TINT -> PrefKeys.DEFAULT_LOCKSCREEN_NOTIFICATION_TINT
        GlassLevel.LOCKSCREEN_SHORTCUT_TINT -> PrefKeys.DEFAULT_LOCKSCREEN_SHORTCUT_TINT
        GlassLevel.LOCKSCREEN_CLOCK_TINT -> PrefKeys.DEFAULT_LOCKSCREEN_CLOCK_TINT
        GlassLevel.FINGERPRINT_TINT -> PrefKeys.DEFAULT_FINGERPRINT_TINT
        GlassLevel.BOUNCER_TINT -> PrefKeys.DEFAULT_BOUNCER_TINT
        GlassLevel.BOUNCER_ACCENT_TINT -> PrefKeys.DEFAULT_BOUNCER_ACCENT_TINT
        GlassLevel.VOLUME_TINT -> PrefKeys.DEFAULT_VOLUME_TINT
        GlassLevel.VOLUME_SLIDER_TINT -> PrefKeys.DEFAULT_VOLUME_SLIDER_TINT
        GlassLevel.ACTIVE_VOLUME_SLIDER_TINT -> PrefKeys.DEFAULT_ACTIVE_VOLUME_SLIDER_TINT
        GlassLevel.POWER_MENU_TINT -> PrefKeys.DEFAULT_POWER_MENU_TINT
        GlassLevel.POWER_MENU_BUTTON_TINT -> PrefKeys.DEFAULT_POWER_MENU_BUTTON_TINT
        GlassLevel.POWER_MENU_ACCENT_TINT -> PrefKeys.DEFAULT_POWER_MENU_ACCENT_TINT
        GlassLevel.SWITCH_TINT -> PrefKeys.DEFAULT_SWITCH_TINT
        GlassLevel.SLIDER_TINT -> PrefKeys.DEFAULT_SLIDER_TINT
        GlassLevel.ACTIVE_SLIDER_TINT -> PrefKeys.DEFAULT_ACTIVE_SLIDER_TINT
        GlassLevel.VOLUME_PANEL_TINT -> PrefKeys.DEFAULT_VOLUME_PANEL_TINT
        GlassLevel.VOLUME_PANEL_BUTTON_TINT -> PrefKeys.DEFAULT_VOLUME_PANEL_BUTTON_TINT
        GlassLevel.ACTIVE_VOLUME_PANEL_BUTTON_TINT -> PrefKeys.DEFAULT_ACTIVE_VOLUME_PANEL_BUTTON_TINT
        GlassLevel.VOLUME_PANEL_SLIDER_TINT -> PrefKeys.DEFAULT_VOLUME_PANEL_SLIDER_TINT
        GlassLevel.ACTIVE_VOLUME_PANEL_SLIDER_TINT -> PrefKeys.DEFAULT_ACTIVE_VOLUME_PANEL_SLIDER_TINT
        GlassLevel.DIALOG_TINT -> PrefKeys.DEFAULT_DIALOG_TINT
        GlassLevel.DIALOG_BUTTON_TINT -> PrefKeys.DEFAULT_DIALOG_BUTTON_TINT
        GlassLevel.DIALOG_ACCENT_TINT -> PrefKeys.DEFAULT_DIALOG_ACCENT_TINT
        GlassLevel.DIALOG_ACTIVE_TINT -> PrefKeys.DEFAULT_DIALOG_ACTIVE_TINT
        GlassLevel.TOAST_TINT -> PrefKeys.DEFAULT_TOAST_TINT
        GlassLevel.BACK_GESTURE_TINT -> PrefKeys.DEFAULT_BACK_GESTURE_TINT
        GlassLevel.BUTTON_TINT -> PrefKeys.DEFAULT_BUTTON_TINT
        GlassLevel.STATUS_BAR_CHIP_TINT -> PrefKeys.DEFAULT_STATUS_BAR_CHIP_TINT
        GlassLevel.TRANSITION_TINT -> PrefKeys.DEFAULT_TRANSITION_TINT
        GlassLevel.SETTINGS_CARD_TINT -> PrefKeys.DEFAULT_SETTINGS_CARD_TINT
        GlassLevel.SETTINGS_ICON_TINT -> PrefKeys.DEFAULT_SETTINGS_ICON_TINT
        GlassLevel.SETTINGS_ACCENT_TINT -> PrefKeys.DEFAULT_SETTINGS_ACCENT_TINT
        GlassLevel.INSTALLER_DIALOG_TINT -> PrefKeys.DEFAULT_INSTALLER_DIALOG_TINT
        GlassLevel.KEYBOARD_TINT -> PrefKeys.DEFAULT_KEYBOARD_TINT
        GlassLevel.KEYBOARD_KEY_TINT -> PrefKeys.DEFAULT_KEYBOARD_KEY_TINT
        GlassLevel.KEYBOARD_ACCENT_TINT -> PrefKeys.DEFAULT_KEYBOARD_ACCENT_TINT
        GlassLevel.FLUID_UNLOCK_DURATION -> PrefKeys.DEFAULT_FLUID_UNLOCK_DURATION
        GlassLevel.UNLOCK_RIPPLE_DURATION -> PrefKeys.DEFAULT_UNLOCK_RIPPLE_DURATION
        GlassLevel.UNLOCK_RIPPLE_STRENGTH -> PrefKeys.DEFAULT_UNLOCK_RIPPLE_STRENGTH
        GlassLevel.UNLOCK_RIPPLE_SPEED -> PrefKeys.DEFAULT_UNLOCK_RIPPLE_SPEED
    }

    fun key(param: StyleParam): String = when (param) {
        StyleParam.BLUR_RADIUS -> PrefKeys.BLUR_RADIUS
        StyleParam.REFRACTION -> PrefKeys.REFRACTION
        StyleParam.REFLECTION -> PrefKeys.REFLECTION
        StyleParam.RIM -> PrefKeys.RIM
        StyleParam.SHADOW -> PrefKeys.SHADOW
    }

    fun default(param: StyleParam): Float = when (param) {
        StyleParam.BLUR_RADIUS -> PrefKeys.DEFAULT_BLUR_RADIUS
        else -> PrefKeys.DEFAULT_STYLE
    }

    fun key(surface: GlassSurface): String = when (surface) {
        GlassSurface.TILES -> PrefKeys.TILES
        GlassSurface.FOOTER -> PrefKeys.FOOTER
        GlassSurface.BRIGHTNESS -> PrefKeys.BRIGHTNESS
        GlassSurface.MEDIA -> PrefKeys.MEDIA
        GlassSurface.NOTIFICATIONS -> PrefKeys.NOTIFICATIONS
        GlassSurface.HEADS_UP -> PrefKeys.HEADS_UP
        GlassSurface.LOCKSCREEN_NOTIFICATIONS -> PrefKeys.LOCKSCREEN_NOTIFICATIONS
        GlassSurface.LOCKSCREEN_SHORTCUTS -> PrefKeys.LOCKSCREEN_SHORTCUTS
        GlassSurface.LOCKSCREEN_CLOCK -> PrefKeys.LOCKSCREEN_CLOCK
        GlassSurface.FINGERPRINT -> PrefKeys.FINGERPRINT
        GlassSurface.BOUNCER -> PrefKeys.BOUNCER
        GlassSurface.VOLUME -> PrefKeys.VOLUME
        GlassSurface.POWER_MENU -> PrefKeys.POWER_MENU
        GlassSurface.SWITCHES -> PrefKeys.SWITCHES
        GlassSurface.SLIDERS -> PrefKeys.SLIDERS
        GlassSurface.BUTTONS -> PrefKeys.BUTTONS
        GlassSurface.VOLUME_PANEL -> PrefKeys.VOLUME_PANEL
        GlassSurface.DIALOGS -> PrefKeys.DIALOGS
        GlassSurface.TOASTS -> PrefKeys.TOASTS
        GlassSurface.BACK_GESTURE -> PrefKeys.BACK_GESTURE
        GlassSurface.STATUS_BAR_CHIPS -> PrefKeys.STATUS_BAR_CHIPS
        GlassSurface.TRANSITIONS -> PrefKeys.TRANSITIONS
        GlassSurface.SETTINGS_CARDS -> PrefKeys.SETTINGS_CARDS
        GlassSurface.INSTALLER_DIALOGS -> PrefKeys.INSTALLER_DIALOGS
        GlassSurface.KEYBOARD -> PrefKeys.KEYBOARD
    }

    fun key(surface: GlassSurface, param: StyleParam): String = PrefKeys.styleOverride(key(surface), key(param))
}
