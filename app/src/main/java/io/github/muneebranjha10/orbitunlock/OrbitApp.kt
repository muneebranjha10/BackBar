package io.github.muneebranjha10.orbitunlock

import android.app.Application
import android.content.Context
import android.os.Handler
import android.os.Looper
import io.github.libxposed.service.XposedService
import io.github.libxposed.service.XposedServiceHelper

internal object OrbitConfig {
    const val HOME = "com.sec.android.app.launcher"
    const val GROUP = "orbit_motion"
    const val ENABLED = "enabled"
    const val TRAILS = "motion_trails"
    const val SPEED = "duration_ms"
}

class OrbitApp : Application(), XposedServiceHelper.OnServiceListener {
    private val ui = Handler(Looper.getMainLooper())
    private var service: XposedService? = null
    private val local by lazy { getSharedPreferences(OrbitConfig.GROUP, Context.MODE_PRIVATE) }
    var changed: (() -> Unit)? = null
    val enabled get() = local.getBoolean(OrbitConfig.ENABLED, false)
    val trails get() = local.getBoolean(OrbitConfig.TRAILS, true)
    val speed get() = local.getInt(OrbitConfig.SPEED, UnlockFlight.DEFAULT_MS)
    var status = "Connect LSPosed to apply on unlock"
        private set
    var ready = false
        private set

    override fun onCreate() {
        super.onCreate()
        runCatching { XposedServiceHelper.registerListener(this) }
    }

    override fun onServiceBind(service: XposedService) {
        ui.post { this.service = service; sync() }
    }

    override fun onServiceDied(service: XposedService) {
        ui.post { if (this.service === service) { this.service = null; sync() } }
    }

    fun save(on: Boolean, ms: Int, motionTrails: Boolean = trails) {
        local.edit().putBoolean(OrbitConfig.TRAILS, motionTrails).putBoolean(OrbitConfig.ENABLED, on)
            .putInt(OrbitConfig.SPEED, ms.coerceIn(UnlockFlight.MIN_MS, UnlockFlight.MAX_MS)).apply()
        sync()
    }

    fun sync() {
        val link = service
        ready = false
        status = if (link == null) "Preview only  ·  LSPosed disconnected" else runCatching {
            link.getRemotePreferences(OrbitConfig.GROUP).edit()
                .putBoolean(OrbitConfig.ENABLED, enabled).putInt(OrbitConfig.SPEED, speed)
                .putBoolean(OrbitConfig.TRAILS, trails).apply()
            ready = OrbitConfig.HOME in link.scope
            if (ready) "One UI Home selected" else "Select One UI Home in LSPosed"
        }.getOrElse { "Sync failed  ·  Reopen after enabling LSPosed" }
        changed?.invoke()
    }
}
