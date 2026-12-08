package com.backbar.crystal.xposed.apps

import android.content.Context
import android.content.Intent
import android.os.Bundle
import com.backbar.crystal.xposed.hook.HookEnv
import com.backbar.crystal.xposed.hook.findMethod
import com.backbar.crystal.xposed.hook.intercept
import com.backbar.crystal.xposed.hook.call

/** Samsung DisplaySettings.onCreate(Bundle) verified in Settings.zip classes.dex. */
internal object DisplayGlassPreference {
    private const val KEY = "liquidbar_global_appearance"
    private var installed = false
    fun install() {
        if (installed) return
        installed = true
        val type = HookEnv.findClass("com.android.settings.DisplaySettings") ?: return
        val preference = HookEnv.findClass("androidx.preference.Preference") ?: return
        val method = type.findMethod("onCreate") {
            it.declaringClass == type && it.parameterTypes.contentEquals(arrayOf(Bundle::class.java))
        } ?: return
        val ctor = runCatching { preference.getConstructor(Context::class.java) }.getOrNull() ?: return
        val handle = method.intercept { chain ->
            val result = chain.proceed()
            runCatching {
                val fragment = chain.thisObject
                val screen = fragment.call("getPreferenceScreen") ?: return@runCatching
                if (screen.call("findPreference", KEY) != null) return@runCatching
                val context = screen.call("getContext") as? Context ?: return@runCatching
                val row = ctor.newInstance(context)
                row.call("setKey", KEY)
                row.call("setTitle", "Liquid Glass")
                row.call("setSummary", "Clear to Tinted")
                row.call("setPersistent", false)
                row.call("setIntent", Intent().setClassName("com.backbar.crystal",
                    "com.backbar.crystal.ui.display.GlassAppearanceActivity"))
                // Keep native display rows and ordering unchanged; append one row.
                row.call("setOrder", Int.MAX_VALUE-1)
                if (screen.call("addPreference", row) == true)
                    HookEnv.log("DisplayGlassPreference: added Liquid Glass entry")
            }.onFailure { HookEnv.log("DisplayGlassPreference: stock preserved", it) }
            result
        }
        HookEnv.log("DisplayGlassPreference: " + if (handle != null) "installed" else "not installed")
    }
}
