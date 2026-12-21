package com.backbar.crystal.data.source

object ReportContract {
    const val APP_PACKAGE = "com.backbar.crystal"
    const val SYSTEMUI_PACKAGE = "com.android.systemui"
    const val BIXBY = "com.samsung.android.bixby.agent"
    // Home effects belong only to the main launcher process.
    fun mainHome(pkg: String, process: String?): Boolean =
        pkg == "com.sec.android.app.launcher" && process == pkg

    val APP_SCOPES = listOf(BIXBY, "com.android.settings", "com.samsung.android.lool", "com.android.settings.intelligence", "com.sec.android.app.launcher", "com.google.android.packageinstaller", "com.android.packageinstaller")
    fun restartCommand(scope: Collection<String>): String {
        val targets = APP_SCOPES.filter { it in scope }
        val restart = "killall $SYSTEMUI_PACKAGE"
        if (targets.isEmpty()) return restart
        return "$restart && { killall " + targets.joinToString(" ") + " 2>/dev/null; true; }"
    }
    const val ACTION_REPORT = "com.backbar.crystal.action.HOOK_REPORT"
    const val ACTION_REQUEST = "com.backbar.crystal.action.REQUEST_HOOK_REPORT"
    const val EXTRA_REPORT = "report"
}
