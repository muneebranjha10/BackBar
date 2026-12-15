package com.backbar.crystal.xposed.systemui

import android.app.KeyguardManager
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import android.graphics.Shader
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
 * Hook the real ExpandableNotificationRow.dispatchDraw (verified in the
 * supplied Samsung SystemUI DEX), not only NotificationBackgroundView.
 * Samsung may draw its card material through a separate blur/effect view.
 * Both remain within the rounded native row clip. No replacement content,
 * notification capture, hidden views, or changes to actions/privacy.
 */
internal object IosNotificationCards {
    private const val TAG="IosNotificationCards"
    private const val ROW="com.android.systemui.statusbar.notification.row.ExpandableNotificationRow"
    private val main=Handler(Looper.getMainLooper())
    private val cards=WeakHashMap<View,Card>()
    private var firstDraw=false
    private class Card {
        val path=Path()
        val rim=Paint(Paint.ANTI_ALIAS_FLAG).apply {style=Paint.Style.STROKE}
        var left=Float.NaN;var top=Float.NaN;var right=Float.NaN;var bottom=Float.NaN;var radius=Float.NaN
        fun update(rect:RectF,r:Float,density:Float) {
            if(left==rect.left && top==rect.top && right==rect.right && bottom==rect.bottom && radius==r)return
            left=rect.left;top=rect.top;right=rect.right;bottom=rect.bottom;radius=r
            path.rewind();path.addRoundRect(rect,r,r,Path.Direction.CW)
            rim.strokeWidth=1.15f*density
            rim.shader=LinearGradient(left,top,right,bottom,
                intArrayOf(0x70FFFFFF,0x12FFFFFF,0x35FFFFFF),
                floatArrayOf(0f,.5f,1f),Shader.TileMode.CLAMP)
        }
    }
    private fun active()=GlassConfig.enabled && ModulePrefs.boolean(PrefKeys.IOS_NOTIFICATION_CENTER,false)
    fun install():Int {
        val type=HookEnv.findClass(ROW) ?: return 0
        val draw=type.findMethod("dispatchDraw") {
            it.declaringClass==type && it.parameterTypes.contentEquals(arrayOf(Canvas::class.java))
        } ?: return 0
        val hook=draw.intercept { chain ->
            val row=chain.thisObject as? View ?: return@intercept chain.proceed()
            val c=chain.args.firstOrNull() as? Canvas ?: return@intercept chain.proceed()
            if(Looper.myLooper()!=Looper.getMainLooper())return@intercept chain.proceed()
            val card=Guard.run("$TAG.prepare",null as Card?) {
                val state=cards.getOrPut(row){Card()}
                if(active())prepare(row,state) else null
            } ?: return@intercept chain.proceed()
            val save=c.save()
            try {
                c.clipPath(card.path)
                val result=chain.proceed()
                Guard.run("$TAG.rim",Unit) {
                    c.drawPath(card.path,card.rim)
                    if(!firstDraw) {firstDraw=true;HookEnv.log("$TAG: native row clip and glass rim rendered")}
                }
                result
            } finally {c.restoreToCount(save)}
        } ?: return 0
        DozeTracker.addListener(::refresh)
        HookEnv.log("$TAG: verified native row drawing hook installed")
        return 1
    }
    private fun prepare(row:View,card:Card):Card? {
        if(!row.isShown || !row.isAttachedToWindow || row.display?.displayId!=0 ||
            row.width<=0 || row.height<=0 || row.alpha<=0f)return null
        val km=row.context.getSystemService(KeyguardManager::class.java) ?: return null
        if(km.isKeyguardLocked || km.isDeviceLocked || DozeTracker.isDozing ||
            row.field("mOnKeyguard")==true)return null
        // Preserve expanding groups, heads-up and native transition geometry.
        if(row.call("isPinned")==true || row.call("isHeadsUp")==true ||
            row.call("isHeadsUpAnimatingAway")==true || row.field("mIsHeadsUpAnimation")==true ||
            row.call("isChildInGroup")==true || row.call("isGroupExpanded")==true ||
            row.field("mShowNoBackground")==true || row.field("mExpandAnimationRunning")==true ||
            row.field("mDrawingAppearAnimation")==true || row.isPressed)return null
        val bg=row.field("mBackgroundNormal") as? View ?: return null
        if(bg.visibility!=View.VISIBLE)return null
        val alpha=(bg.field("mDrawableAlpha") as? Number)?.toInt() ?: 255
        if(alpha<=0)return null
        val clipTop=(row.field("mClipTopAmount") as? Number)?.toInt() ?: 0
        val clipBottom=(row.field("mClipBottomAmount") as? Number)?.toInt() ?: 0
        if(clipTop>0 || clipBottom>0)return null
        val height=((row.field("mActualHeight") as? Number)?.toInt()?.takeIf {it>0} ?: row.height)
            .coerceAtMost(row.height)
        val actualWidth=(bg.field("mActualWidth") as? Number)?.toInt()?.takeIf {it>0} ?: bg.width
        val width=actualWidth.coerceAtMost(row.width)
        if(width<=0 || height<=0)return null
        val alignRight=bg.call("isAlignedToRight") as? Boolean ?: (row.layoutDirection==View.LAYOUT_DIRECTION_RTL)
        val left=(bg.left+if(alignRight) (bg.width-width).coerceAtLeast(0) else 0).toFloat()
            .coerceIn(0f,row.width.toFloat())
        val right=(left+width).coerceAtMost(row.width.toFloat())
        val d=row.resources.displayMetrics.density
        val r=IosNotificationGeometry.radius(right-left,height.toFloat(),d)
        if(r<=0f)return null
        card.update(RectF(left,0f,right,height.toFloat()),r,d)
        card.rim.alpha=(alpha*row.alpha.coerceIn(0f,1f)).toInt().coerceIn(0,255)
        return card
    }
    fun refresh() {main.post {
        cards.keys.toList().forEach {if(it.isAttachedToWindow)it.invalidate()}
    }}
}
