package com.backbar.crystal.xposed.apps

import android.content.Context
import android.content.Intent
import android.database.ContentObserver
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.os.Handler
import android.os.Looper
import android.view.ViewGroup
import com.backbar.crystal.BuildConfig
import com.backbar.crystal.data.source.PrefKeys
import com.backbar.crystal.data.source.PrefsContract
import com.backbar.crystal.xposed.hook.*
import com.backbar.crystal.xposed.prefs.ModulePrefs
import java.lang.ref.WeakReference
import java.util.WeakHashMap
import java.util.concurrent.Executors

/** Only Samsung Settings preference lists. Leave dialogs, account
 * challenges and screens outside the supported dashboard classes alone. */
internal object SettingsBackground {
    private const val KEY = "liquidbar_settings_photo"
    private val main = Handler(Looper.getMainLooper())
    private val worker = Executors.newSingleThreadExecutor()
    private val attached = WeakHashMap<Any, WeakReference<ViewGroup>>()
    private val surfaces = WeakHashMap<ViewGroup, SettingsPhotoSurface>()
    private var revision = 0L
    private var cached: Bitmap? = null
    private var observing = false
    private var loading = false
    private var installed = false
    private var drawingDashboard = false
    private val observer = object : ContentObserver(main) {
        override fun onChange(selfChange: Boolean) { refresh(true) }
    }

    private fun enabled() = ModulePrefs.boolean(PrefKeys.ENABLED, false) &&
        ModulePrefs.boolean(PrefKeys.SETTINGS_PHOTO, false)

    fun install() {
        if (installed) return
        val base = HookEnv.findClass("androidx.preference.PreferenceFragmentCompat") ?: return
        installed = true
        // Samsung paints opaque corner masks and dividers above the list.
        // Replace only those decorations while a themed list is visible.
        val decoration = HookEnv.findClass("androidx.preference.PreferenceFragmentCompat\$DividerDecoration")
        for (name in listOf("onDraw", "onDrawOver")) decoration.hookAll(name) { chain ->
            val list = chain.args.getOrNull(1) as? ViewGroup
            if (Looper.myLooper() == Looper.getMainLooper() && list != null &&
                surfaces[list]?.active() == true) null else chain.proceed()
        }
        // Some One UI versions also paint a second set of black masks in
        // RecyclerView.draw(). Limit the change to the active list draw.
        val corners = HookEnv.findClass("androidx.appcompat.util.SeslRoundedCorner")
        if (corners != null) {
            HookEnv.findClass("androidx.recyclerview.widget.RecyclerView").hookAll("draw") { chain ->
                val list = chain.thisObject as? ViewGroup
                if (list == null || Looper.myLooper() != Looper.getMainLooper() || surfaces.isEmpty())
                    return@hookAll chain.proceed()
                val previous = drawingDashboard
                drawingDashboard = surfaces[list]?.active() == true
                try { chain.proceed() } finally { drawingDashboard = previous }
            }
            corners.declaredMethods.filter { it.name == "drawRoundedCorner" &&
                it.returnType == Void.TYPE && android.graphics.Canvas::class.java in it.parameterTypes
            }.forEach { method ->
                method.intercept { chain ->
                    if (drawingDashboard && Looper.myLooper() == Looper.getMainLooper()) null
                    else chain.proceed()
                }
            }
        }
        base.hookAllAfter("onViewCreated") { chain, _ ->
            val fragment = chain.thisObject ?: return@hookAllAfter
            runCatching { attach(fragment) }
        }
        base.hookAllAfter("onDestroyView") { chain, _ ->
            val fragment = chain.thisObject ?: return@hookAllAfter
            runCatching {
                attached.remove(fragment)?.get()?.let { surfaces.remove(it)?.restore() }
                if (attached.isEmpty()) resetCache()
            }
        }
        ModulePrefs.addListener { key ->
            if (key == null || key == PrefKeys.ENABLED || key == PrefKeys.SETTINGS_PHOTO)
                main.post { refresh(true) }
        }
    }

    private fun attach(fragment: Any) {
        val name = fragment.javaClass.simpleName
        if (!SettingsPhotoPolicy.dashboard(name)) return
        val list = fragment.call("getListView") as? ViewGroup ?: return
        val context = list.context.applicationContext ?: return
        if (context.packageName != "com.android.settings") return
        attached[fragment] = WeakReference(list)
        if (!observing) observing = runCatching {
            context.contentResolver.registerContentObserver(PrefsContract.SETTINGS_PHOTO_URI, false, observer)
            true
        }.getOrDefault(false)
        list.post { if (attached[fragment]?.get() === list) refresh(false) }
    }

    private fun preference(fragment: Any, on: Boolean) {
        if (!SettingsPhotoPolicy.home(fragment.javaClass.simpleName)) return
        val screen = fragment.call("getPreferenceScreen") ?: return
        val previous = screen.call("findPreference", KEY)
        if (!on) {
            if (previous != null) screen.call("removePreference", previous)
            return
        }
        val summary = "Choose or remove your photo · LiquidBar " + BuildConfig.VERSION_NAME
        if (previous != null) {
            if (previous.call("getSummary") != summary) previous.call("setSummary", summary)
            return
        }
        val context = screen.call("getContext") as? Context ?: return
        val type = HookEnv.findClass("androidx.preference.Preference") ?: return
        val row = type.getConstructor(Context::class.java).newInstance(context)
        row.call("setKey", KEY)
        row.call("setPersistent", false)
        row.call("setOrder", Int.MAX_VALUE - 1)
        row.call("setTitle", "Settings background")
        row.call("setSummary", summary)
        row.call("setIntent", Intent().setClassName("com.backbar.crystal",
            "com.backbar.crystal.ui.display.SettingsPhotoActivity"))
        screen.call("addPreference", row)
    }

    private fun resetCache() {
        revision++
        cached = null
        loading = false
    }

    private fun refresh(reload: Boolean) {
        runCatching {
            val on = enabled()
            if (reload || !on) resetCache()
            for ((fragment, ref) in attached.toMap()) {
                val list = ref.get() ?: continue
                runCatching { preference(fragment, on) }
                if (!on) surfaces.remove(list)?.restore()
                else cached?.let { show(list, it) }
            }
            if (!on || loading || cached != null) return
            val app = attached.values.firstNotNullOfOrNull { it.get()?.context?.applicationContext } ?: return
            val request = revision
            loading = true
            worker.execute {
                val bitmap = runCatching {
                    app.contentResolver.openInputStream(PrefsContract.SETTINGS_PHOTO_URI)?.use {
                        BitmapFactory.decodeStream(it)
                    }
                }.getOrNull()
                main.post {
                    if (revision != request) return@post
                    loading = false
                    if (!enabled()) return@post
                    cached = bitmap
                    for (ref in attached.values.toList()) {
                        val list = ref.get() ?: continue
                        runCatching {
                            if (bitmap == null) surfaces.remove(list)?.restore() else show(list, bitmap)
                        }
                    }
                }
            }
        }
    }

    private fun show(list: ViewGroup, image: Bitmap) {
        val current = surfaces[list]
        if (current?.image === image && current.running()) return
        current?.restore()
        val surface = SettingsPhotoSurface(list, image)
        surfaces[list] = surface
        runCatching { surface.start() }.onFailure {
            surfaces.remove(list)
            runCatching { surface.restore() }
        }
    }
}
