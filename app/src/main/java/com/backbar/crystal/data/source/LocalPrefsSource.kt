package com.backbar.crystal.data.source

import android.content.Context
import android.content.SharedPreferences
import androidx.core.content.edit
import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.callbackFlow
import kotlinx.coroutines.flow.conflate

class LocalPrefsSource(context: Context) {

    private val prefs: SharedPreferences =
        PrefsStorage.of(context)

    fun boolean(key: String, default: Boolean): Boolean = runCatching { prefs.getBoolean(key, default) }.getOrDefault(default)

    fun float(key: String, default: Float): Float = runCatching { prefs.getFloat(key, default) }.getOrDefault(default).takeIf { it.isFinite() } ?: default

    fun commitBatch(block: SharedPreferences.Editor.() -> Unit): Boolean =
        runCatching { prefs.edit().apply(block).commit() }.getOrDefault(false)

    fun putBoolean(key: String, value: Boolean) {
        prefs.edit { putBoolean(key, value) }
    }

    fun putFloat(key: String, value: Float) {
        prefs.edit { putFloat(key, value) }
    }

    fun changes(filter: (String) -> Boolean): Flow<Unit> = callbackFlow {
        val listener = SharedPreferences.OnSharedPreferenceChangeListener { _, key ->
            if (key == null || filter(key)) trySend(Unit)
        }
        prefs.registerOnSharedPreferenceChangeListener(listener)
        trySend(Unit)
        awaitClose { prefs.unregisterOnSharedPreferenceChangeListener(listener) }
    }.conflate()
}
