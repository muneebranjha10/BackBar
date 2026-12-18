package com.backbar.crystal.xposed.hook

import android.view.View
import com.backbar.crystal.assistant.GlassTiming
import java.lang.ref.WeakReference

/** Temporary vote only on the animating host. Preserve a new vote by One UI. */
internal class MotionRate : Runnable {
    private var target: WeakReference<View>? = null
    private var previous = 0f

    fun request(view: View, duration: Long) {
        if (target?.get() !== view) {
            run()
            val old = view.requestedFrameRate
            if (old >= GlassTiming.TARGET_HZ) return
            previous = old
            target = WeakReference(view)
            view.requestedFrameRate = GlassTiming.TARGET_HZ
        }
        view.removeCallbacks(this)
        view.postDelayed(this,duration+50L)
    }

    override fun run() {
        val view = target?.get()
        target = null
        if (view == null) return
        view.removeCallbacks(this)
        if (view.requestedFrameRate == GlassTiming.TARGET_HZ) view.requestedFrameRate = previous
    }
}
