package com.backbar.crystal

import android.app.Application
import com.backbar.crystal.data.source.PrefsChangeNotifier
import com.backbar.crystal.data.source.PrefsStorage
import com.backbar.crystal.data.source.XposedServiceSource
import com.backbar.crystal.di.AppContainer

class GlassLayerApp : Application() {

    @Volatile
    private var current: AppContainer? = null
    private var prefsNotifier: PrefsChangeNotifier? = null

    val container: AppContainer
        get() = current ?: prepare()

    override fun onCreate() {
        super.onCreate()
        XposedServiceSource.init()
        if (PrefsStorage.isUnlocked(this)) prepare()
    }

    @Synchronized
    private fun prepare(): AppContainer = current ?: AppContainer(this).also { created ->
        prefsNotifier = PrefsChangeNotifier(this).also { it.start() }
        current = created
    }
}
