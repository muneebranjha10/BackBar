package com.backbar.crystal.xposed.systemui

import android.graphics.Canvas
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Path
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
 * First notification-card milestone of the supplied IosShade port plan.
 * The verified Samsung NotificationBackgroundView owns its native drawing;
 * constrain only that draw to a larger rounded contour and add a soft rim.
 * Native row content, animation, group state, actions and privacy remain OEM-owned.
 * No screenshot, replacement window, background alpha change or capture.
 */
internal object IosNotificationCards {
    private const val TAG="IosNotificationCards"
    private const val TYPE="com.android.systemui.statusbar.notification.row.NotificationBackgroundView"
    private const val ROW="com.android.systemui.statusbar.notification.row.ExpandableNotificationRow"
    private val main=Handler(Looper.getMainLooper())
    private val views=WeakHashMap<View,Card>()
    private var firstDraw=false
    private class Card {
        val path=Path()
        val rim=Paint(Paint.ANTI_ALIAS_FLAG).apply {style=Paint.Style.STROKE}
        private var lastLeft=Float.NaN
        private var lastWidth=Float.NaN
        private var lastHeight=Float.NaN
        private var lastRadius=Float.NaN
        private var lastDensity=Float.NaN
        fun update(left:Float,width:Float,height:Float,radius:Float,density:Float,alpha:Int) {
            if(lastLeft!=left || lastWidth!=width || lastHeight!=height ||
                lastRadius!=radius || lastDensity!=density) {
                lastLeft=left;lastWidth=width;lastHeight=height;lastRadius=radius;lastDensity=density
                path.rewind()
                path.addRoundRect(left,0f,left+width,height,radius,radius,Path.Direction.CW)
                rim.strokeWidth=.8f*density
                rim.shader=LinearGradient(left,0f,left+width,height,
                    intArrayOf(0x32FFFFFF,0x08FFFFFF,0x20FFFFFF),
                    floatArrayOf(0f,.48f,1f),Shader.TileMode.CLAMP)
            }
            rim.alpha=alpha
        }
    }
    private fun active()=GlassConfig.enabled &&
        ModulePrefs.boolean(PrefKeys.IOS_NOTIFICATION_CENTER,false)
    fun install():Int {
        val type=HookEnv.findClass(TYPE) ?: return 0
        val rowType=HookEnv.findClass(ROW) ?: return 0
        val method=type.findMethod("onDraw") {
            it.declaringClass==type && it.parameterTypes.contentEquals(arrayOf(Canvas::class.java))
        } ?: return 0
        val handle=method.intercept { chain ->
            val v=chain.thisObject as? View ?: return@intercept chain.proceed()
            val canvas=chain.args.firstOrNull() as? Canvas ?: return@intercept chain.proceed()
            if(Looper.myLooper()!=Looper.getMainLooper()) return@intercept chain.proceed()
            val card=Guard.run("$TAG.prepare",null as Card?) {
                val state=views.getOrPut(v) {Card()}
                if(!active() || !canvas.isHardwareAccelerated) null else prepare(v,rowType,state)
            } ?: return@intercept chain.proceed()
            val saved=canvas.save()
            try {
                canvas.clipPath(card.path)
                // Invoke native onDraw exactly once. The row's separate
                // text, icons and touch handlers never pass through this clip.
                val result=chain.proceed()
                Guard.run("$TAG.rim",Unit) {
                    canvas.drawPath(card.path,card.rim)
                    if(!firstDraw) {firstDraw=true;HookEnv.log("$TAG: styled native notification card")}
                }
                result
            } finally {canvas.restoreToCount(saved)}
        } ?: return 0
        DozeTracker.addListener(::refresh)
        HookEnv.log("$TAG: native notification background hook installed")
        return 1
    }
    private fun prepare(v:View,rowType:Class<*>,card:Card):Card? {
        if(!v.isShown || !v.isAttachedToWindow || v.display?.displayId!=0 ||
            v.width<=0 || v.height<=0) return null
        var parent=v.parent
        var row:View?=null
        repeat(6) {
            val next=parent as? View ?: return@repeat
            if(rowType.isInstance(next) && row==null) row=next
            parent=next.parent
        }
        val owner=row ?: return null
        val stock=v.field("mBackground") as? Drawable ?: return null
        val km=v.context.getSystemService(android.app.KeyguardManager::class.java) ?: return null
        val onKeyguard=km.isKeyguardLocked || km.isDeviceLocked ||
            v.field("mOnKeyguard")==true || owner.field("mOnKeyguard")==true
        val alpha=((v.field("mDrawableAlpha") as? Number)?.toInt() ?: stock.alpha).coerceIn(0,255)
        val child=owner.call("isChildInGroup")==true || owner.field("mIsChildInGroup")==true
        val expanded=owner.call("isGroupExpanded")==true || owner.field("mShowNoBackground")==true
        val pinned=owner.call("isPinned")==true || v.field("mIsPinned")==true
        val headsUp=owner.field("mIsHeadsUp")==true || owner.call("isHeadsUpAnimatingAway")==true
        val changing=v.isPressed || owner.isPressed || v.field("mExpandAnimationRunning")==true ||
            owner.field("mExpandAnimationRunning")==true || owner.call("isGroupExpansionChanging")==true ||
            v.field("mDontModifyCorners")==true || stock.field("mIsPressed")==true ||
            (stock.field("mAnimator") as? android.animation.ValueAnimator)?.isRunning==true
        if(!IosNotificationGeometry.eligible(alpha,onKeyguard,DozeTracker.isDozing,child||expanded,
                pinned||headsUp||changing)) return null
        val clipTop=(v.field("mClipTopAmount") as? Number)?.toInt() ?: 0
        val clipBottom=(v.field("mClipBottomAmount") as? Number)?.toInt() ?: 0
        if(clipTop!=0 || clipBottom!=0) return null
        val width=((v.field("mActualWidth") as? Number)?.toInt()?.takeIf {it>0} ?: v.width)
            .coerceAtMost(v.width)
        val height=((v.field("mActualHeight") as? Number)?.toInt()?.takeIf {it>0} ?: v.height)
            .coerceAtMost(v.height)
        val density=v.resources.displayMetrics.density
        val radius=IosNotificationGeometry.radius(width.toFloat(),height.toFloat(),density)
        if(radius<=0f) return null
        val alignRight=v.call("isAlignedToRight") as? Boolean ?: (v.layoutDirection==View.LAYOUT_DIRECTION_RTL)
        val left=if(alignRight) (v.width-width).toFloat() else 0f
        card.update(left,width.toFloat(),height.toFloat(),radius,density,alpha)
        return card
    }
    fun refresh() {
        main.post {
            views.keys.toList().forEach {if(it.isAttachedToWindow) it.invalidate()}
        }
    }
}
