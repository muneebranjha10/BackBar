package com.backbar.crystal.xposed.apps

internal object SettingsPhotoPolicy {
    private val homeNames = setOf("TopLevelSettings", "SecTopLevelSettings", "TopLevelSettingsFragment",
        "SettingsHomepageFragment", "HomepageFragment", "SecSettingsHomepageFragment")
    private val sections = setOf("DisplaySettings", "SoundSettings", "SecSoundSettings",
        "ConnectedDeviceDashboardFragment", "NetworkDashboardFragment", "ConnectionsSettings",
        "WallpaperTypeSettings", "AdvancedFeaturesSettings", "NotificationSettings",
        "ConfigureNotificationSettings", "BatterySettings", "GeneralDeviceSettings",
        "DeviceInfoSettings", "AboutPhoneSettings", "AccessibilitySettings", "AppsDashboardFragment")

    fun home(name: String) = name in homeNames
    fun dashboard(name: String) = home(name) || name in sections
}
