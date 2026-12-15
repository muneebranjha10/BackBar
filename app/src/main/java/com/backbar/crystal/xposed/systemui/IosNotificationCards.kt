package com.backbar.crystal.xposed.systemui

import android.content.res.Configuration
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import android.graphics.Rect
import android.view.animation.Interpolator
import com.backbar.crystal.xposed.glass.BackdropFrame
import com.backbar.crystal.xposed.glass.BackdropV2Lens
import com.backbar.crystal.xposed.hook.proceedWithArgs
import android.graphics.Shader
import android.graphics.drawable.Drawable
import android.os.Handler
import android.os.Looper
import android.view.View
import com.backbar.crystal.data.source.PrefKeys
import com.backbar.crystal.xposed.hook.Guard
import com.backbar.crystal.xposed.hook.HookEnv
import com.backbar.crystal.xposed.hook.call
import com.backbar.crystal.xposed.hook.field
import com.backbar.crystal.xposed.hook.findMethod
import com.backbar.crystal.xposed.hook.intercept
import com.backbar.crystal.xposed.prefs.ModulePrefs
import java.util.WeakHashMap

/**
 * Native notification skin based on the card geometry and material constants
 * from the user-provided ControlCenter 2.61 APK (NotifCenter).
 *
 * No separate notification listener, no reads of message contents, no
 * replacement notification list, no pending-intent or privacy policy hooks.
 * Both secure keyguard and shade use the very same visible native row.
 */
internal object IosNotificationCards {
    private const val TAG="IosNotificationCards"
    private const val BG="com.android.systemui.statusbar.notification.row.NotificationBackgroundView"
    private const val ACTIVATABLE="com.android.systemui.statusbar.notification.row.ActivatableNotificationView"
    private const val ROW="com.android.systemui.statusbar.notification.row.ExpandableNotificationRow"
    private val main=Handler(Looper.getMainLooper())
    private val cards=WeakHashMap<View,Card>()
    private var firstLock=false
    private var firstShade=false
    private val spring=Interpolator {NotificationSpring.progress(it)}
    private val xy=IntArray(2)
    private var sharedLens:BackdropV2Lens?=null
    private val localPath=Path()
    private val radii=FloatArray(4)
    private class Card {
        val bounds=RectF()
        val path=Path()
        val fill=Paint(Paint.ANTI_ALIAS_FLAG)
        val edge=Paint(Paint.ANTI_ALIAS_FLAG).apply {style=Paint.Style.STROKE}
        private var r=0f
        private var dark=false
        fun geometry(left:Float,top:Float,right:Float,bottom:Float,radius:Float,d:Float,night:Boolean) {
            if(bounds.left==left && bounds.top==top && bounds.right==right && bounds.bottom==bottom &&
                r==radius && dark==night)return
            bounds.set(left,top,right,bottom);r=radius;dark=night
            path.rewind()
            // Keep native content bounds and hit regions unchanged. Rounded
            // contours are shared between the backing fill and edge optics.
            path.addRoundRect(bounds,r,r,Path.Direction.CW)
            edge.strokeWidth=IosNotificationGeometry.EDGE_LIT*d
            edge.shader=LinearGradient(left,top,right,bottom,
                intArrayOf(0x72FFFFFF,0x18FFFFFF,0x0CFFFFFF,0x42FFFFFF),
                floatArrayOf(0f,.28f,.75f,1f),Shader.TileMode.CLAMP)
        }
        fun draw(c:Canvas,alpha:Int,night:Boolean) {
            val a=alpha.coerceIn(0,255)
            fill.color=IosNotificationGeometry.CARD_FILL
            fill.alpha=(Color.alpha(IosNotificationGeometry.CARD_FILL)*a/255f).toInt()
            c.drawPath(path,fill)
            edge.alpha=(a*.86f).toInt()
            c.drawPath(path,edge)
        }
        fun opticalRadius()=r
    }
    private fun active()=GlassConfig.enabled && ModulePrefs.boolean(PrefKeys.IOS_NOTIFICATION_CENTER,false)
    fun install():Int {
        val type=HookEnv.findClass(BG) ?: return 0
        val rowType=HookEnv.findClass(ROW) ?: return 0
        val method=type.findMethod("onDraw") {
            it.declaringClass==type && it.parameterTypes.contentEquals(arrayOf(Canvas::class.java))
        } ?: return 0
        val hook=method.intercept {chain ->
            val v=chain.thisObject as? View ?: return@intercept chain.proceed()
            val c=chain.args.firstOrNull() as? Canvas ?: return@intercept chain.proceed()
            if(Looper.myLooper()!=Looper.getMainLooper() || !active())return@intercept chain.proceed()
            val pose=Guard.run("$TAG.prepare",null as Pose?) {prepare(v,rowType)}
                ?: return@intercept chain.proceed()
            val save=c.save()
            try {
                c.clipPath(pose.card.path)
                // Retain a portion of the OEM material for contrast and
                // theme compatibility. This changes only background drawing.
                // Do not suppress the real row, text, RemoteViews or actions.
                val layer=c.saveLayerAlpha(pose.card.bounds,pose.stockOpacity)
                val result=try {chain.proceed()}finally{c.restoreToCount(layer)}
                Guard.run("$TAG.paint",Unit) {
                    pose.card.draw(c,pose.alpha,pose.night)
                    if(pose.locked && !firstLock) {firstLock=true;HookEnv.log("$TAG: lock-screen reference material rendered")}
                    if(!pose.locked && !firstShade) {firstShade=true;HookEnv.log("$TAG: shade reference material rendered")}
                }
                result
            } finally {c.restoreToCount(save)}
        } ?: return 0
        var count=1
        val activatable=HookEnv.findClass(ACTIVATABLE)
        // The uploaded Samsung DEX declares this exact signature.
        val interpolation=activatable?.findMethod("setCurrentAppearInterpolator") {
            it.declaringClass==activatable &&
                it.parameterTypes.contentEquals(arrayOf(Interpolator::class.java))
        }
        if(interpolation?.intercept {chain ->
            val row=chain.thisObject as? View
            if(row==null || !active() || DozeTracker.isDozing || !rowType.isInstance(row) ||
                row.call("isPinned")==true || row.call("isHeadsUp")==true ||
                row.call("isChildInGroup")==true || row.call("isGroupExpanded")==true ||
                chain.args.firstOrNull()==null) chain.proceed()
            else chain.proceedWithArgs {it[0]=spring}
        }!=null)count++
        // Samsung may render its native blur using mBackgroundNormalEffect,
        // over the background View. Draw the optical bevel at the outer
        // row perimeter after native dispatchDraw, not over its center/text.
        val dispatch=activatable?.findMethod("dispatchDraw") {
            it.declaringClass==activatable &&
                it.parameterTypes.contentEquals(arrayOf(Canvas::class.java))
        }
        if(dispatch?.intercept {chain ->
            val result=chain.proceed()
            val row=chain.thisObject as? View ?: return@intercept result
            val c=chain.args.firstOrNull() as? Canvas ?: return@intercept result
            if(!active() || !c.isHardwareAccelerated || !rowType.isInstance(row) ||
                row.field("mDrawingAppearAnimation")==true ||
                Looper.myLooper()!=Looper.getMainLooper())return@intercept result
            Guard.run("$TAG.optical",Unit) {
                val bg=row.field("mBackgroundNormal") as? View ?: return@run
                val pose=prepare(bg,rowType) ?: return@run
                val frame=if(pose.locked) HomeLockWallpaper.opticalFrame(row)
                    else AppShadeCover.visibleWallpaperFrame(row)
                if(frame!=null)drawOptics(c,row,bg,pose,frame)
            }
            result
        }!=null)count++
        DozeTracker.addListener(::refresh)
        HookEnv.log("$TAG: reference material, spring and optical hooks=$count")
        return count
    }
    private fun drawOptics(c:Canvas,row:View,bg:View,pose:Pose,frame:BackdropFrame) {
        val b=pose.card.bounds
        val w=b.width();val h=b.height()
        if(w<=0f || h<=0f)return
        val d=row.resources.displayMetrics.density
        val radius=pose.card.opticalRadius()
        radii.fill(radius)
        localPath.rewind();localPath.addRoundRect(0f,0f,w,h,radius,radius,Path.Direction.CW)
        bg.getLocationOnScreen(xy)
        val save=c.save()
        try {
            c.translate(bg.left+bg.translationX+b.left,bg.top+bg.translationY+b.top)
            c.clipPath(localPath)
            val lens=sharedLens ?: BackdropV2Lens().also {sharedLens=it}
            // True displacement of the same wallpaper shown behind the
            // native card. Narrow edge, no full-screen blur or screenshot.
            lens.draw(c,localPath,frame,xy[0]+b.left,xy[1]+b.top,w,h,radii,
                minOf(8f*d,h*.2f),4f*d,continuousEdge=true,
                fast=(row.display?.refreshRate ?: 60f)>90f,
                opacity=.82f*pose.alpha/255f,dispersionOverride=.32f,clearCover=true)
        } finally {c.restoreToCount(save)}
    }
    private data class Pose(val card:Card,val alpha:Int,val locked:Boolean,val night:Boolean,val stockOpacity:Int)
    private fun prepare(v:View,rowType:Class<*>):Pose? {
        if(!v.isShown || !v.isAttachedToWindow || v.display?.displayId!=0 ||
            v.width<=0 || v.height<=0 || v.alpha<=0f || DozeTracker.isDozing)return null
        var parent=v.parent
        var row:View?=null
        for(i in 0 until 8) {
            val next=parent as? View ?: break
            if(rowType.isInstance(next)) {row=next;break}
            parent=next.parent
        }
        val owner=row ?: return null
        if(owner.alpha<=0f || !owner.isShown)return null
        val stock=v.field("mBackground") as? Drawable ?: return null
        val km=v.context.getSystemService(android.app.KeyguardManager::class.java) ?: return null
        val locked=km.isKeyguardLocked || v.field("mOnKeyguard")==true
        val alpha=((v.field("mDrawableAlpha") as? Number)?.toInt()?.takeIf{it>=0} ?: stock.alpha).coerceIn(0,255)
        val grouped=owner.call("isChildInGroup")==true || owner.call("isGroupExpanded")==true ||
            owner.field("mShowNoBackground")==true
        val transient=v.isPressed || owner.isPressed || owner.call("isPinned")==true ||
            v.field("mIsPinned")==true || owner.call("isHeadsUp")==true ||
            owner.call("isHeadsUpAnimatingAway")==true || v.field("mExpandAnimationRunning")==true ||
            owner.field("mExpandAnimationRunning")==true || owner.call("isGroupExpansionChanging")==true
        if(!IosNotificationGeometry.eligible(alpha,locked,DozeTracker.isDozing,grouped,transient))return null
        val width=((v.field("mActualWidth") as? Number)?.toInt()?.takeIf{it>0} ?: v.width).coerceAtMost(v.width)
        val height=((v.field("mActualHeight") as? Number)?.toInt()?.takeIf{it>0} ?: v.height).coerceAtMost(v.height)
        if(width<=0 || height<=0)return null
        val clipTop=((v.field("mClipTopAmount") as? Number)?.toInt() ?: 0).coerceAtLeast(0)
        val clipBottom=((v.field("mClipBottomAmount") as? Number)?.toInt() ?: 0).coerceAtLeast(0)
        // Respect the existing stack scroll clipping, including keyguard.
        if(clipTop>0 || clipBottom>0)return null
        val d=v.resources.displayMetrics.density
        val radius=IosNotificationGeometry.radius(width.toFloat(),height.toFloat(),d)
        if(radius<=0f)return null
        val alignRight=v.call("isAlignedToRight") as? Boolean ?: (v.layoutDirection==View.LAYOUT_DIRECTION_RTL)
        val left=if(alignRight)(v.width-width).toFloat() else 0f
        val night=v.resources.configuration.uiMode and Configuration.UI_MODE_NIGHT_MASK==Configuration.UI_MODE_NIGHT_YES
        val card=cards.getOrPut(v){Card()}
        card.geometry(left,0f,left+width,height.toFloat(),radius,d,night)
        // Reference fill is translucent. Keep stronger OEM contrast on
        // lock screen and in light mode; preserve accessibility legibility.
        val opacity=if(locked || !night) 212 else 174
        return Pose(card,alpha,locked,night,opacity)
    }
    fun refresh() {main.post {
        if(!active() || DozeTracker.isDozing) {sharedLens?.clearTexture();sharedLens=null}
        cards.keys.toList().forEach {if(it.isAttachedToWindow)it.invalidate()}
    }}
}
