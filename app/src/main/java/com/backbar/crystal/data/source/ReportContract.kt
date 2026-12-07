package com.backbar.crystal.data.source

object ReportContract {
    const val APP_PACKAGE = "com.backbar.crystal"
    const val SYSTEMUI_PACKAGE = "com.android.systemui"
    val APP_SCOPES = listOf("com.android.settings", "com.samsung.android.lool", "com.android.settings.intelligence", "com.sec.android.app.launcher", "com.google.android.packageinstaller", "com.android.packageinstaller")
    const val ACTION_REPORT = "com.backbar.crystal.action.HOOK_REPORT"
    const val ACTION_REQUEST = "com.backbar.crystal.action.REQUEST_HOOK_REPORT"
    const val EXTRA_REPORT = "report"
}
