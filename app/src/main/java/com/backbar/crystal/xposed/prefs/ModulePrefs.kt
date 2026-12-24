package com.backbar.crystal.xposed.prefs

import android.content.Context
import android.content.IntentFilter
import android.content.SharedPreferences
import android.net.Uri
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import com.backbar.crystal.BuildConfig
import com.backbar.crystal.data.source.PrefKeys
import com.backbar.crystal.data.source.PreferenceChanges
import com.backbar.crystal.data.source.PrefsContract
import com.backbar.crystal.data.source.PrefsSnapshot
import com.backbar.crystal.xposed.hook.Guard
import com.backbar.crystal.xposed.hook.HookEnv
import com.backbar.crystal.xposed.hook.HostApplication
import io.github.libxposed.api.XposedInterface
import java.util.Optional
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.Executors

object ModulePrefs {

    private var prefs: SharedPreferences? = null
    private var snapshot: PrefsSnapshotFile? = null
    private val listeners = CopyOnWriteArrayList<(String?) -> Unit>()
    private val mainHandler = Handler(Looper.getMainLooper())
    private val worker = Executors.newSingleThreadExecutor { Thread(it, WORKER_NAME).apply { isDaemon = true } }
    private val overrides = ConcurrentHashMap<String, Optional<Any>>()
    private val dispatched = ConcurrentHashMap<String, Optional<Any>>()
    private val observer = PrefsObserver(::onProviderChanged)
    private val receiver = PrefsReceiver { intent ->
        val values = intent.extras
        worker.execute { Guard.run(BROADCAST_TAG, Unit) { applySnapshot(values) } }
    }
    private var attachAttempts = 0

    private val remoteChanges = PreferenceChanges()
    private val changeListener = SharedPreferences.OnSharedPreferenceChangeListener { _, key ->
        if (remoteChanges.enqueue(key)) mainHandler.postDelayed({
            val keys = remoteChanges.drain()
            worker.execute { Guard.run(REMOTE_TAG, Unit) { onRemoteChange(keys) } }
        }, 16L)
    }

    fun init(module: XposedInterface, dataDir: String?) {
        prefs = try {
            module.getRemotePreferences(PrefKeys.GROUP)
        } catch (throwable: Throwable) {
            HookEnv.log("Remote preferences unavailable", throwable)
            null
        }
        snapshot = dataDir?.let(::PrefsSnapshotFile)
        seed()
        Guard.run(REMOTE_TAG, Unit) { prefs?.registerOnSharedPreferenceChangeListener(changeListener) }
        attachObserver()
    }

    fun addListener(listener: (String?) -> Unit) {
        listeners += listener
    }

    fun boolean(key: String, default: Boolean): Boolean {
        if (key == PrefKeys.STACK_NOTIFICATIONS) return false
        if (key == PrefKeys.HOME_COVER_GLASS && !BuildConfig.HOME_SLIDE_AVAILABLE) return false
        return read(key, default) { it.getBoolean(key, default) }
    }

    fun long(key: String, default: Long): Long = read(key, default) { it.getLong(key, default) }

    fun float(key: String, default: Float): Float = read(key, default) { it.getFloat(key, default) }.takeIf { it.isFinite() } ?: default

    private inline fun <reified T> read(key: String, default: T, remote: (SharedPreferences) -> T): T {
        // A restart token is written immediately before process termination.
        // A persisted snapshot can lag that write by an entire process run.
        if (key != PrefKeys.RESTART_TOKEN) overrides[key]?.let { return it.orElse(null) as? T ?: default }
        return try {
            prefs?.let(remote) ?: default
        } catch (_: Throwable) {
            default
        }
    }

    private fun seed() {
        val stored = try {
            snapshot?.read()
        } catch (throwable: Throwable) {
            HookEnv.log("Settings snapshot unreadable, using the stored copy", throwable)
            null
        }
        if (stored == null) {
            HookEnv.log("No settings snapshot yet, using the stored copy")
            return
        }
        overrides.putAll(stored)
        overrides.remove(PrefKeys.RESTART_TOKEN)
        dispatched.putAll(overrides)
        HookEnv.log("Settings loaded from snapshot: ${stored.size} keys")
    }

    private fun attachObserver() {
        val context = HostApplication.get()
        if (context == null) {
            if (attachAttempts++ < ATTACH_ATTEMPTS) {
                mainHandler.postDelayed({ Guard.run(ATTACH_TAG, Unit) { attachObserver() } }, ATTACH_DELAY_MS)
            }
            return
        }
        try {
            context.contentResolver.registerContentObserver(PrefsContract.CHANGED_URI, true, observer)
        } catch (_: SecurityException) {
            listenForBroadcasts(context)
        } catch (throwable: Throwable) {
            HookEnv.log("Preference observer unavailable", throwable)
            listenForBroadcasts(context)
        }
        // Receiving change notifications and reading the current settings
        // are independent permissions. Always reconcile an old host snapshot.
        worker.execute { Guard.run(PROVIDER_TAG, Unit) { readProvider(null) } }
    }

    private fun listenForBroadcasts(context: Context) {
        try {
            context.registerReceiver(receiver, IntentFilter(PrefsContract.ACTION_CHANGED), PrefsContract.PERMISSION, null, Context.RECEIVER_EXPORTED)
            HookEnv.log("Preference changes arrive by broadcast here")
        } catch (throwable: Throwable) {
            HookEnv.log("Preference change channel unavailable", throwable)
        }
    }

    private fun onProviderChanged(uri: Uri?) {
        val key = PrefsContract.keyOf(uri)
        worker.execute { Guard.run(PROVIDER_TAG, Unit) { readProvider(key) } }
    }

    private fun readProvider(key: String?) {
        val result = runCatching {
            HostApplication.get()?.contentResolver?.call(PrefsContract.BASE_URI, PrefsContract.METHOD_READ, key, null)
        }.getOrNull()
        if (result != null) {
            applySnapshot(result)
        } else {
            // A null-key LSPosed callback is a full refresh, even when Android
            // denies the optional provider to this process.
            val mirror = runCatching { prefs?.all }.getOrNull() ?: return
            applySnapshot(PrefsSnapshot.of(mirror, key))
        }
    }

    private fun applySnapshot(result: Bundle?) {
        result ?: return
        val values = result.getBundle(PrefsContract.EXTRA_VALUES) ?: Bundle.EMPTY
        val changed = ArrayList<String>()
        val known = overrides.size
        // Comparing against an already updated remote preference would
        // swallow the first callback and leave GlassConfig at its old value.
        fun before(name: String) = dispatched[name]
        values.keySet().forEach { name ->
            if (store(name, Optional.ofNullable(values.valueOf(name)), before(name))) changed += name
        }
        result.getStringArrayList(PrefsContract.EXTRA_REMOVED)?.forEach { name ->
            if (store(name, Optional.empty(), before(name))) changed += name
        }
        persist(changed.isNotEmpty() || overrides.size != known)
        when (changed.size) {
            0 -> Unit
            1 -> dispatch(changed[0])
            else -> dispatch(null)
        }
    }

    private fun onRemoteChange(keys: List<String>?) {
        if (keys == null) {
            readProvider(null)
            return
        }
        val values = try { prefs?.all ?: return } catch (_: Throwable) { return }
        val changed = keys.filter { key ->
            key != PrefKeys.RESTART_TOKEN && store(key, Optional.ofNullable(values[key]), dispatched[key])
        }
        if (changed.isEmpty()) return
        persist(true)
        dispatch(changed.singleOrNull())
    }

    private fun store(key: String, value: Optional<Any>, before: Optional<Any>?): Boolean {
        overrides[key] = value
        dispatched[key] = value
        return value != before
    }

    private fun persist(changed: Boolean) {
        val file = snapshot ?: return
        if (!changed && file.exists()) return
        try {
            file.write(HashMap(overrides))
        } catch (throwable: Throwable) {
            HookEnv.log("Settings snapshot not saved", throwable)
        }
    }

    private fun dispatch(key: String?) {
        mainHandler.post { listeners.forEach { listener -> Guard.run(TAG, Unit) { listener(key) } } }
    }

    @Suppress("DEPRECATION")
    private fun Bundle.valueOf(key: String): Any? = get(key)
}

private const val TAG = "ModulePrefs.listener"
private const val REMOTE_TAG = "ModulePrefs.remote"
private const val PROVIDER_TAG = "ModulePrefs.provider"
private const val ATTACH_TAG = "ModulePrefs.attach"
private const val BROADCAST_TAG = "ModulePrefs.broadcast"
private const val WORKER_NAME = "GlassLayerPrefs"
private const val ATTACH_ATTEMPTS = 40
private const val ATTACH_DELAY_MS = 250L
