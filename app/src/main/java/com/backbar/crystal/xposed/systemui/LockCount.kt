package com.backbar.crystal.xposed.systemui

import android.animation.Animator
import android.animation.AnimatorListenerAdapter
import android.animation.ValueAnimator
import android.graphics.*
import android.graphics.drawable.Drawable
import android.os.SystemClock
import android.view.View
import android.view.ViewGroup
import android.view.WindowInsets
import android.view.animation.LinearInterpolator
import com.backbar.crystal.xposed.hook.field
import java.lang.ref.WeakReference
import java.util.IdentityHashMap
import kotlin.math.abs
import kotlin.math.roundToInt

/** A label in the shade window's overlay. Nothing is added to the notification list. */
internal class LockCount(group: ViewGroup) : Drawable() {
    private val host = WeakReference(group)
    private var window = WeakReference<View>(null)
    private val density = group.resources.displayMetrics.density
    private val font = NotificationFont(14f)
    private val ink = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.WHITE
        setShadowLayer(3f*density,0f,density,0x97000000.toInt())
    }
    private val location = IntArray(2)
    private val clearance = LockClearance(group)
    private var label = ""
    private var total = 0
    private var checkAt = 0L
    private var centerY = 0f
    private var fold = 0f
    private var motion: ValueAnimator? = null
    private var pull: CountPull? = null
    val active get() = fold > 0f || motion != null || pull != null
    val pulling get() = pull != null

    // Do not touch row visibility, layout, content, dismiss state or ordinary alpha.
    private class Pose(v: View) {
        private var oldAlpha = v.transitionAlpha
        private var assignedAlpha = Float.NaN
        private val applied = Matrix()
        private var changed = false
        var seen = false
        fun apply(v: View, f: Float, x: Float, y: Float) {
            seen = true
            if (v.transitionAlpha != assignedAlpha) oldAlpha = v.transitionAlpha
            assignedAlpha = oldAlpha * CountPolicy.cardAlpha(f)
            if (v.transitionAlpha != assignedAlpha) v.transitionAlpha = assignedAlpha
            val current = v.animationMatrix
            // An OEM transform always has priority.
            if (current != null && !current.isIdentity && (!changed || current != applied)) {
                changed = false
                return
            }
            val scale = CountPolicy.cardScale(f)
            val cx = v.width / 2f
            val cy = minOf((v.field("mActualHeight") as? Int)?.takeIf { it > 0 } ?: v.height,v.height) / 2f
            val travel = CountPolicy.blend(f)
            applied.setScale(scale,scale,cx,cy)
            applied.postTranslate((x - v.x - cx)*travel,(y - v.y - cy)*travel)
            if (current != applied) v.animationMatrix = applied
            changed = true
        }
        fun restore(v: View) {
            if (changed && v.animationMatrix == applied) v.animationMatrix = null
            if (v.transitionAlpha == assignedAlpha) v.transitionAlpha = oldAlpha
        }
    }

    private val poses = IdentityHashMap<View,Pose>()
    private fun pose(v: View, x: Float, y: Float) {
        poses.getOrPut(v) { Pose(v) }.apply(v,fold,x,y)
    }
    private fun stop() {
        val old = motion
        motion = null
        old?.cancel()
    }
    fun reset() {
        stop()
        pull = null
        fold = 0f
        checkAt = 0L
        for ((view,p) in poses) runCatching { p.restore(view) }
        poses.clear()
        window.get()?.overlay?.remove(this)
        window.clear()
    }

    fun begin(slop: Float, down: Long) {
        stop()
        pull = CountPull(fold,density,slop,down)
    }
    fun drag(dx: Float, dy: Float, time: Long) {
        val value = pull?.move(dx,dy,time) ?: return
        if (fold != value) {
            fold = value
            host.get()?.postInvalidateOnAnimation()
        }
    }
    fun finish(cancel: Boolean, tap: Boolean) {
        val to = pull?.finish(cancel,tap) ?: return
        pull = null
        settle(to)
    }
    fun reveal() = settle(false)
    private fun settle(hide: Boolean) {
        stop()
        val target = if (hide) 1f else 0f
        val start = fold
        fun done() {
            fold = target
            if (!hide) reset()
            host.get()?.postInvalidateOnAnimation()
        }
        if (abs(target-start) < .001f || !ValueAnimator.areAnimatorsEnabled()) { done(); return }
        val next = ValueAnimator.ofFloat(0f,1f)
        motion = next
        next.duration = (125 + 215 * abs(target-start)).toLong()
        next.interpolator = LinearInterpolator()
        next.addUpdateListener {
            if (motion === next) {
                fold = start + (target-start)*NotificationSpring.progress(it.animatedFraction)
                host.get()?.postInvalidateOnAnimation()
            }
        }
        next.addListener(object: AnimatorListenerAdapter() {
            override fun onAnimationEnd(animation: Animator) {
                if (motion !== animation) return
                motion = null
                done()
            }
        })
        next.start()
    }

    fun hit(rawX: Float, rawY: Float): Boolean {
        val root = window.get() ?: return false
        root.getLocationOnScreen(location)
        return fold > .3f && bounds.contains((rawX-location[0]).toInt(),(rawY-location[1]).toInt())
    }

    fun render(group: ViewGroup, rowType: Class<*>?, eligible: (View) -> Boolean) {
        if (!active) return
        val root = group.rootView
        val fontChanged = font.refresh(group,ink,root !== window.get())
        val now = SystemClock.uptimeMillis()
        if (root !== window.get() || now >= checkAt) {
            val inset = root.rootWindowInsets?.getInsets(WindowInsets.Type.navigationBars())?.bottom ?: 0
            val top = clearance.sensorTop(root, LockClearance.keypadFingerprint())
            centerY = CountPolicy.center(root.height, density, inset, top) ?: return reset()
            checkAt = now + 250L
        }
        if (root !== window.get()) {
            window.get()?.overlay?.remove(this)
            window = WeakReference(root)
            root.overlay.add(this)
        }
        root.getLocationOnScreen(location)
        val rx = location[0]
        val ry = location[1]
        group.getLocationOnScreen(location)
        val x = root.width * .5f + rx - location[0]
        val y = centerY + ry - location[1]
        for (p in poses.values) p.seen = false
        var n = 0
        for (i in 0 until group.childCount) {
            val row = group.getChildAt(i)
            if (rowType?.isInstance(row) != true) continue
            val units = NotificationTotal.units(row, gone = row.visibility == View.GONE)
            n += units
            if (units > 0 && eligible(row)) pose(row,x,y)
        }
        if (n == 0) return reset()
        val shelf = group.field("mShelf") as? View
        if (shelf != null && shelf.parent === group && shelf.isShown) pose(shelf,x,y)
        val iterator = poses.entries.iterator()
        while (iterator.hasNext()) {
            val item = iterator.next()
            if (!item.value.seen) { item.value.restore(item.key); iterator.remove() }
        }
        val changed = n != total
        if (changed) { total = n; label = CountPolicy.label(n) }
        val half = minOf(root.width * .28f, ink.measureText(label)/2 + 22*density).roundToInt()
        val cx = root.width / 2
        val cy = centerY.roundToInt()
        val pad = (24*density).roundToInt()
        setBounds(cx-half,cy-pad,cx+half,cy+pad)
        if (changed || fontChanged || motion != null || pull != null || painted != fold) invalidateSelf()
    }

    private var painted = -1f
    override fun draw(canvas: Canvas) {
        painted = fold
        val a = CountPolicy.labelAlpha(fold)
        if (a <= 0f) return
        val x = bounds.exactCenterX()
        val y = bounds.exactCenterY() - (1f-a)*8*density
        val save = canvas.save()
        val s = (.91f + .09f*a) * minOf(1f, (bounds.width()-12*density)/(ink.measureText(label)+12*density))
        canvas.scale(s,s,x,y)
        ink.alpha = (255*a).roundToInt()
        val left = x - (ink.measureText(label)+12*density)/2
        canvas.drawCircle(left+3*density,y,3.1f*density,ink)
        canvas.drawText(label,left+12*density,y-(ink.ascent()+ink.descent())/2,ink)
        canvas.restoreToCount(save)
    }
    override fun setAlpha(alpha: Int) = Unit
    override fun setColorFilter(filter: ColorFilter?) = Unit
    @Deprecated("Deprecated in Android") override fun getOpacity() = PixelFormat.TRANSLUCENT
}
