package io.github.muneebranjha10.hypemotion

import android.app.Application
import android.os.Handler
import android.os.Looper
import io.github.libxposed.service.XposedService
import io.github.libxposed.service.XposedServiceHelper

class HypeApp:Application(),XposedServiceHelper.OnServiceListener {
    private val ui=Handler(Looper.getMainLooper())
    private var link:XposedService?=null
    private val local by lazy { getSharedPreferences(GROUP,MODE_PRIVATE) }
    val enabled get()=local.getBoolean("enabled",false)
    val effects get()=local.getBoolean("effects",true)
    var changed:(()->Unit)?=null
    var status="LSPosed disconnected"
        private set
    override fun onCreate() {
        super.onCreate()
        runCatching { XposedServiceHelper.registerListener(this) }
    }
    override fun onServiceBind(service:XposedService) {
        ui.post { link=service;sync() }
    }
    override fun onServiceDied(service:XposedService) {
        ui.post { if(link===service) { link=null;sync() } }
    }
    fun save(on:Boolean,fx:Boolean) {
        local.edit().putBoolean("enabled",on).putBoolean("effects",fx).apply()
        sync()
    }
    fun sync() {
        val s=link
        status=if(s==null) "LSPosed disconnected" else runCatching {
            s.getRemotePreferences(GROUP).edit().putBoolean("enabled",enabled)
                .putBoolean("effects",effects).apply()
            if(HOME in s.scope) "One UI Home selected" else "Select One UI Home in LSPosed"
        }.getOrElse { "Sync failed. Reopen after enabling LSPosed." }
        changed?.invoke()
    }
}
