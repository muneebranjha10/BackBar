package com.backbar.crystal.xposed.systemui

import android.util.SparseArray
import android.view.SurfaceControl
import com.backbar.crystal.xposed.glass.ScreenCaptureBridge
import com.backbar.crystal.xposed.hook.HookEnv
import com.backbar.crystal.xposed.hook.field
import com.backbar.crystal.xposed.hook.hookAllAfter
import java.lang.ref.WeakReference

object DisplayRootTracker {

    private const val ORGANIZER = "com.android.wm.shell.RootDisplayAreaOrganizer"
    private const val LEASHES = "mLeashes"

    @Volatile
    private var organizer: WeakReference<Any>? = null

    fun install(): Int {
        val hooks = HookEnv.findClass(ORGANIZER).hookAllAfter("onDisplayAreaAppeared") { chain, _ ->
            organizer = WeakReference(chain.thisObject)
        }
        if (hooks > 0) ScreenCaptureBridge.rootLayer = ::leash
        return hooks
    }

    private fun leash(displayId: Int): SurfaceControl? = try {
        (organizer?.get()?.field(LEASHES) as? SparseArray<*>)?.get(displayId) as? SurfaceControl
    } catch (_: Throwable) {
        null
    }
}
