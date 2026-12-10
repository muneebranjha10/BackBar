package com.backbar.crystal.xposed.systemui

import android.graphics.Canvas
import android.graphics.Color
import android.graphics.RectF
import android.graphics.drawable.GradientDrawable
import android.os.Handler
import android.os.Looper
import android.view.View
import android.view.ViewGroup
import android.widget.ImageView
import com.backbar.crystal.data.source.PrefKeys
import com.backbar.crystal.xposed.glass.GlassRim
import com.backbar.crystal.xposed.hook.Guard
import com.backbar.crystal.xposed.hook.field
import com.backbar.crystal.xposed.hook.hookAll
import com.backbar.crystal.xposed.prefs.ModulePrefs
import java.util.WeakHashMap

/**
 * Scoped material layer with guarded live backdrop and local rim fallback. The verified Samsung tile mBg and
 * SystemUI ClipboardOverlayView action fields are the only eligible targets.
 * Never inspect a clipboard value, preview, label, listener or click callback.
 */
internal object ScopedCrystalControls {
    private const val TILE="com.android.systemui.qs.tileimpl.SecQSTileBaseView"
    private const val CLIP="com.android.systemui.clipboardoverlay.ClipboardOverlayView"
    private val known=WeakHashMap<View,Boolean>()
    private val main=Handler(Looper.getMainLooper())
    private fun enabled(key:String)=GlassConfig.enabled && ModulePrefs.boolean(key,false)

    fun install():Int {
        var count=ImageView::class.java.hookAll("onDraw") { chain ->
            val result=chain.proceed()
            val view=chain.thisObject as? ImageView
            val canvas=chain.args.firstOrNull() as? Canvas
            if(view!=null && canvas!=null && enabled(PrefKeys.QS_CRYSTAL_TILES)) {
                Guard.run("ScopedCrystalControls.tile",Unit) {
                    if (tileBackground(view)) decorate(view,canvas,SolidShapes.of(view.drawable))
                }
            }
            result
        }
        // This draw stage precedes the native action label/icon, so the glass
        // layer never paints over clipboard text. If the host lacks the method,
        // no clipboard hook is installed and the original UI remains.
        count+=View::class.java.hookAll("drawBackground") { chain ->
            val result=chain.proceed()
            val view=chain.thisObject as? View
            val canvas=chain.args.firstOrNull() as? Canvas
            if(view!=null && canvas!=null && enabled(PrefKeys.CLIPBOARD_CRYSTAL)) {
                Guard.run("ScopedCrystalControls.clipboard",Unit) {
                    if(clipboardAction(view)) decorate(view,canvas,SolidShapes.of(view.background))
                }
            }
            result
        }
        return count
    }

    private fun isA(view:View,name:String):Boolean {
        var type:Class<*>?=view.javaClass
        while(type!=null) { if(type.name==name)return true; type=type.superclass }
        return false
    }
    private fun tileBackground(view:ImageView):Boolean {
        var parent=view.parent as? View
        repeat(4) {
            val current=parent ?: return false
            if(isA(current,TILE)) return current.field("mBg")===view
            parent=current.parent as? View
        }
        return false
    }
    private fun clipboardAction(view:View):Boolean {
        var ancestor=view.parent as? View
        repeat(7) {
            val root=ancestor ?: return false
            if(isA(root,CLIP)) {
                if(root.field("mShareChip")===view || root.field("mRemoteCopyChip")===view || root.field("mActionContainerBackground")===view)return true
                val container=root.field("mActionContainer") as? ViewGroup ?: return false
                // Immediate action children only, not the preview subtree.
                return view.parent===container && view.isClickable
            }
            ancestor=root.parent as? View
        }
        return false
    }
    private fun decorate(view:View,canvas:Canvas,shape:GradientDrawable?) {
        if(!canvas.isHardwareAccelerated || !view.isShown || !view.isEnabled)return
        val d=view.resources.displayMetrics.density
        val b=if(view is ImageView || shape==null || shape.bounds.isEmpty) RectF(0f,0f,view.width.toFloat(),view.height.toFloat()) else RectF(shape.bounds)
        if(b.isEmpty || b.width()<12*d || b.height()<12*d || !d.isFinite() || d<=0f)return
        if(b.left<0f || b.top<0f || b.right>view.width || b.bottom>view.height)return
        val outline=android.graphics.Outline()
        view.outlineProvider?.getOutline(view,outline)
        val nativeRadius=outline.radius.takeIf{it.isFinite() && it>0f}
        val radius=if(shape?.shape==GradientDrawable.OVAL) minOf(b.width(),b.height())/2f
            else shape?.cornerRadius?.takeIf{it>0f} ?: nativeRadius ?: minOf(b.width(),b.height())/2f
        val corners=if(shape?.shape==GradientDrawable.OVAL) FloatArray(8){radius}
            else shape?.cornerRadii?.takeIf{it.size==8}?.copyOf() ?: FloatArray(8){radius}
        if(corners.any{!it.isFinite() || it<0f} || corners.all{it==0f})return
        val maxRadius=minOf(b.width(),b.height())/2f
        for(i in corners.indices)corners[i]=corners[i].coerceAtMost(maxRadius)
        val saved=canvas.save()
        try {
            canvas.clipRect(b)
            val color=shape?.color?.getColorForState(view.drawableState,shape.color?.defaultColor ?: Color.GRAY) ?: (view as? ImageView)?.imageTintList?.getColorForState(view.drawableState,Color.GRAY) ?: Color.GRAY
            val bright=(Color.red(color)*.2126f+Color.green(color)*.7152f+Color.blue(color)*.0722f)/255f
            val tint=Color.argb(if(view is ImageView)150 else 75,Color.red(color),Color.green(color),Color.blue(color))
            val live=LiveControlGlass.draw(view,canvas,b.left,b.top,b.width(),b.height(),corners,tint,
                if(view is ImageView) PrefKeys.TILES else PrefKeys.BUTTONS)
            if(!live) GlassRim.draw(canvas,b,corners,d,if(view.isPressed)1f else .8f,
                sheen=true,rim=if(bright>.7f)1.1f else 1.65f,reflection=if(bright>.7f).55f else 1.4f)
            if(known.put(view,true)==null && known.size<=8) com.backbar.crystal.xposed.hook.HookEnv.log("ScopedCrystalControls: ${if(view is ImageView) "image" else "action"} rendered; live=$live")
        } finally { canvas.restoreToCount(saved) }
    }
    fun refresh() { main.post {
        known.keys.toList().forEach {
            com.backbar.crystal.xposed.glass.ComposeLiquidGlass.stopCrystalView(it)
            it.invalidate()
        }
    } }
}
