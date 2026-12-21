package com.backbar.crystal.data.source

object ReportContract {
    const val APP_PACKAGE = "com.backbar.crystal"
    const val SYSTEMUI_PACKAGE = "com.android.systemui"
    const val BIXBY = "com.samsung.android.bixby.agent"
    private const val HOME = "com.sec.android.app.launcher"

    // A previous LSPosed selection can survive a change in scope.list.
    // Reject the package and its processes before generic app hooks run.
    fun isHomeHost(pkg: String, process: String?): Boolean =
        pkg == HOME || process == HOME || process?.startsWith("$HOME:") == true

    val APP_SCOPES = listOf(BIXBY, "com.android.settings", "com.samsung.android.lool", "com.android.settings.intelligence", "com.google.android.packageinstaller", "com.android.packageinstaller")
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
