package com.backbar.crystal.ui.settings

import com.backbar.crystal.domain.model.GlassToggle
import com.backbar.crystal.domain.model.GlassToggle.*

internal enum class StudioTab(val label: String) {
    HOME("Home"), EFFECTS("Effects"), SETTINGS("Settings"), ABOUT("About")
}

internal enum class EffectGroup(val label: String, val title: String, val description: String, vararg val effects: GlassToggle) {
    LOCK("Lock", "Lock screen", "PIN, gestures and notification stack",
        IOS_NAV_BAR, FACE_UNLOCK_MOTION, PIN_KEY_MOTION, FLUID_UNLOCK, IOS_LOCKSCREEN_GESTURES, STACK_NOTIFICATIONS),
    SYSTEM("System", "System effects", "Switches, apps and assistant",
        PHONE_TABS, CLOCK_TABS, VOICEMAIL_TAB, BACK_GESTURE, SWITCHES, SEARCH_BARS, CHARGING_RIPPLE, BIXBY_GLASS, ASSISTANT_LIGHT, LAUNCHER_POPUP, INSTALLER_DIALOGS)
}

internal data class StudioPage(val tab: StudioTab, val group: EffectGroup) {
    val key get() = if (tab == StudioTab.EFFECTS) group.name else tab.name
    val order get() = tab.ordinal * EffectGroup.entries.size + if (tab == StudioTab.EFFECTS) group.ordinal else 0
}
