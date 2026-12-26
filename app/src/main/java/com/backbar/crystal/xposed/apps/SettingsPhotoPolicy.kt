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

internal object PhotoSection {
    fun row(height: Int, density: Float, visible: Boolean): Boolean =
        visible && density.isFinite() && density > 0f && height >= 36f * density

    fun joined(gap: Int, density: Float): Boolean =
        density.isFinite() && density > 0f && gap in -1..kotlin.math.ceil(2f * density).toInt()

    fun radius(width: Int, height: Int, density: Float): Float =
        minOf(21f * density, width * .5f, height * .48f).coerceAtLeast(0f)
}
