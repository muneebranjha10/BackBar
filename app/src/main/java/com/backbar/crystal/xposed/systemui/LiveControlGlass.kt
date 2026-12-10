package com.backbar.crystal.xposed.systemui

import android.app.KeyguardManager
import android.graphics.Canvas
import android.view.View
import android.view.WindowManager
import com.backbar.crystal.xposed.glass.ComposeLiquidGlass
import com.backbar.crystal.xposed.hook.Guard

/** No capture on keyguard, secure windows, external displays, or unknown roots. */
internal object LiveControlGlass {
    fun draw(view:View, canvas:Canvas, x:Float,y:Float,w:Float,h:Float,
             radii:FloatArray,tint:Int,surface:String):Boolean {
        if (!GlassConfig.enabled || !canvas.isHardwareAccelerated ||
            !view.isShown || !view.isAttachedToWindow ||
            view.display?.displayId != 0 || !ComposeLiquidGlass.isViewCaptureAvailable) {
            ComposeLiquidGlass.stopCrystalView(view)
            return false
        }
        val root = view.rootView
        val lp = root.layoutParams as? WindowManager.LayoutParams
        val km = view.context.getSystemService(KeyguardManager::class.java)
        if (lp == null || lp.type < WindowManager.LayoutParams.FIRST_SYSTEM_WINDOW ||
            lp.flags and WindowManager.LayoutParams.FLAG_SECURE != 0 ||
            km == null || km.isKeyguardLocked || DozeTracker.isDozing) {
            ComposeLiquidGlass.stopCrystalView(view)
            return false
        }
        if (!x.isFinite() || !y.isFinite() || !w.isFinite() || !h.isFinite() ||
            w<=0f || h<=0f || radii.size!=8 || radii.any{!it.isFinite()}) return false
        return Guard.run("LiveControlGlass.draw",false) {
            val style=GlassConfig.surface(surface).style.copy(crystal=true,overlay=false)
            // Stable cropped live frame, excluding its own window. No full-display
            // capture request and no change to screenshot/secure-content policy.
            ComposeLiquidGlass.drawView(view,canvas,x,y,w,h,radii,0f,tint,style,
                stableCapture=true)
        }
    }
}
