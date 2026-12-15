package com.backbar.crystal.data.source

import android.content.Context
import android.content.Intent
import android.content.SharedPreferences
import android.net.Uri
import android.os.Handler
import android.os.Looper
import java.util.concurrent.Executors
import com.backbar.crystal.data.mapper.SyncedPrefKeys

class PrefsChangeNotifier(context: Context) {

    private val appContext = context.applicationContext
    private val prefs: SharedPreferences = PrefsStorage.of(appContext)

    private val pending = PreferenceChanges()
    private val main = Handler(Looper.getMainLooper())
    private val worker = Executors.newSingleThreadExecutor()

    private val listener = SharedPreferences.OnSharedPreferenceChangeListener { _, key ->
        if ((key == null || key in SyncedPrefKeys.all) && pending.enqueue(key)) {
            // A preset writes over a hundred entries in a single transaction.
            // Send one consistent snapshot to each host after the callback burst.
            main.post {
                val changed = pending.drain()?.singleOrNull()
                worker.execute {
                    notify(changed?.let(PrefsContract::changedUri) ?: PrefsContract.CHANGED_URI, changed)
                }
            }
        }
    }

    fun start() {
        prefs.registerOnSharedPreferenceChangeListener(listener)
    }

    private fun notify(uri: Uri, key: String?) {
        try {
            appContext.contentResolver.notifyChange(uri, null, 0)
        } catch (_: Throwable) {
        }
        val snapshot = PrefsSnapshot.of(prefs.all, key)
        ReportContract.APP_SCOPES.forEach { target ->
            try {
                appContext.sendBroadcast(Intent(PrefsContract.ACTION_CHANGED).setPackage(target).putExtras(snapshot))
            } catch (_: Throwable) {
            }
        }
    }
}
