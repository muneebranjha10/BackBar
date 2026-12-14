package com.backbar.crystal.xposed.navbar

import android.app.ActivityManager
import com.backbar.crystal.xposed.hook.HookEnv
import com.backbar.crystal.xposed.hook.call
import com.backbar.crystal.xposed.hook.callStatic
import com.backbar.crystal.xposed.hook.field
import com.backbar.crystal.xposed.hook.hookAllAfter

/** Read only the credential mode, never the credential or its input. */
internal object CredentialTransitionLabel {
    private var lastUser = -1
    private var mode: String? = null

    fun install(): Int = HookEnv.findClass("com.android.keyguard.KeyguardSecurityModel")
        .hookAllAfter("getSecurityMode") { chain, result ->
            val user = chain.args.firstOrNull() as? Int ?: return@hookAllAfter
            val value = result as? Enum<*> ?: return@hookAllAfter
            lastUser = user
            mode = value.name
        }

    fun label(monitor: Any): String? {
        val user = ActivityManager::class.java.callStatic("getCurrentUser") as? Int ?: return null
        // Prefer the actual SystemUI security-mode enum. Special enterprise,
        // SIM, administrator and no-credential modes must remain untouched.
        if (lastUser == user && mode != null) return fromMode(mode)
        val utils = monitor.field("mLockPatternUtils") ?: return null
        val type = utils.call("getCredentialTypeForUser", user) as? Int
        if (type != null) return when (type) {
            1 -> "Use pattern"
            3 -> "Use passcode"
            4 -> "Use password"
            else -> null
        }
        // Older Samsung implementations expose only the stored quality.
        val quality = utils.call("getKeyguardStoredPasswordQuality", user) as? Int ?: return null
        return when (quality) {
            0x10000 -> "Use pattern"
            0x20000, 0x30000 -> "Use passcode"
            0x40000, 0x50000, 0x60000 -> "Use password"
            else -> null
        }
    }

    fun fromMode(mode: String?): String? = when (mode) {
        "PIN" -> "Use passcode"
        "Pattern" -> "Use pattern"
        "Password" -> "Use password"
        else -> null
    }
}
