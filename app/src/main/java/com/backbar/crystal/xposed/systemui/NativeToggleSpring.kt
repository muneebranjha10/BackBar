package com.backbar.crystal.xposed.systemui

import com.backbar.crystal.ui.components.liquid.ToggleSpec
import kotlin.math.abs
import kotlin.math.sqrt
import kotlin.math.exp
import kotlin.math.cos
import kotlin.math.sin

/** Allocation-free analytic mass-one spring fallback with the app's exact spring constants. */
internal class NativeToggleSpring(initial: Boolean) {
    private class Axis(initial: Float, private var damping: Float, private var stiffness: Float) {
        var value = initial
        var velocity = 0f
        var target = initial
        fun lift(expand: Boolean, lifted: Float, resting: Float) {
            // Glasmio DampedDragAnimation: distinct small-lens lift and release springs.
            damping = if (expand) .625f else .7f
            stiffness = if (expand) 541.54208f else 157.91367f
            target = if (expand) lifted else resting
        }
        fun snap(v: Float) { value = v; target = v; velocity = 0f }
        fun moving() = abs(value-target) > .001f || abs(velocity) > .01f
        fun step(dt: Float) {
            if (!moving()) { snap(target); return }
            val w = sqrt(stiffness.toDouble())
            val x = (value-target).toDouble()
            val v = velocity.toDouble()
            val t = dt.toDouble()
            val a = damping*w
            val decay = exp(-a*t)
            if (damping >= 1f) {
                val b = v+w*x
                value = (target+(x+b*t)*decay).toFloat()
                velocity = ((b-w*(x+b*t))*decay).toFloat()
            } else {
                val wd = w*sqrt(1.0-damping*damping)
                val b = (v+a*x)/wd
                val cs = cos(wd*t)
                val sn = sin(wd*t)
                val p = x*cs+b*sn
                value = (target+decay*p).toFloat()
                velocity = (decay*(-x*wd*sn+b*wd*cs-a*p)).toFloat()
            }
            if (!moving()) snap(target)
        }
    }
    private val position = Axis(if (initial) 1f else 0f, ToggleSpec.VALUE_DAMPING, ToggleSpec.VALUE_STIFFNESS)
    private val speed = Axis(0f, ToggleSpec.VELOCITY_DAMPING, ToggleSpec.VELOCITY_STIFFNESS)
    private val press = Axis(0f, ToggleSpec.PRESS_DAMPING, ToggleSpec.PRESS_STIFFNESS)
    private val x = Axis(1f, ToggleSpec.X_DAMPING, ToggleSpec.SCALE_STIFFNESS)
    private val y = Axis(1f, ToggleSpec.Y_DAMPING, ToggleSpec.SCALE_STIFFNESS)
    private var last = 0L
    private var lastGoal = position.value
    private var wasHeld = false
    private var waitForTravel = false
    private var releaseDeadline = 0L
    fun update(checked: Boolean, held: Boolean, dragging: Boolean, nativePosition: Float, now: Long, animate: Boolean) {
        val goal = if (dragging && nativePosition.isFinite()) nativePosition.coerceIn(0f,1f) else if (checked) 1f else 0f
        if (!animate) {
            position.snap(goal); speed.snap(0f); press.snap(0f); x.snap(1f); y.snap(1f)
            last = now; lastGoal = goal; wasHeld = false; waitForTravel = false; releaseDeadline = 0L
            return
        }
        val dt = if (last == 0L || now-last > 100L) .016f else ((now-last)/1000f).coerceIn(0f,.05f)
        last = now
        if (abs(goal-lastGoal) > .0001f) {
            if (!held) { waitForTravel = true; releaseDeadline = now + 240L }
            lastGoal = goal
        }
        if (wasHeld && !held && abs(position.value-goal) >= .025f) {
            waitForTravel = true; releaseDeadline = now + 240L
        }
        if (held || (waitForTravel && (abs(position.value-goal) < .025f || now >= releaseDeadline)))
            waitForTravel = false
        wasHeld = held
        position.target = goal
        val expand = held || waitForTravel
        press.lift(expand, 1f, 0f)
        x.lift(expand, 58f / ToggleSpec.THUMB_W, 1f)
        y.lift(expand, 38.333333f / ToggleSpec.THUMB_H, 1f)
        position.step(dt)
        speed.target = position.velocity
        speed.step(dt); press.step(dt); x.step(dt); y.step(dt)
    }
    fun sample() = ToggleSample(position.value.coerceIn(0f,1f), press.value.coerceIn(0f,1f), x.value, y.value, speed.value)
    fun moving() = position.moving() || speed.moving() || press.moving() || x.moving() || y.moving() || waitForTravel
}
