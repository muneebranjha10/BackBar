package com.backbar.crystal.xposed.systemui

import kotlin.math.abs

/** Bounded, frame-rate independent visual-only spring. No host value writes. */
internal class JellySliderSpring {
    var press = 0f
        private set
    var velocity = 0f
        private set
    var moving = false
        private set
    private var springVelocity = 0f
    private var lastValue = Float.NaN
    private var lastAt = -1L

    fun update(value: Float, held: Boolean, now: Long, animate: Boolean) {
        if (!value.isFinite() || !animate) {
            press = 0f; velocity = 0f; springVelocity = 0f; moving = false
            lastValue = value; lastAt = now
            return
        }
        val safe = value.coerceIn(0f, 1f)
        val elapsed = if (lastAt < 0L) 16L else now - lastAt
        if (elapsed > 250L || elapsed < 0L) {
            press = 0f; springVelocity = 0f; velocity = 0f
            lastValue = safe
        }
        val dt = elapsed.coerceIn(1L, 48L).toFloat() / 1000f
        val measured = if (lastValue.isFinite()) ((safe-lastValue)*0.016f/dt).coerceIn(-0.3f,0.3f) else 0f
        velocity += (measured-velocity)*(dt*24f).coerceIn(0f,1f)
        val goal = if (held) 1f else 0f
        val steps = (dt*240f).toInt().coerceAtLeast(1)
        val step = dt / steps
        repeat(steps) {
            springVelocity += ((goal-press)*320f - springVelocity*23f)*step
            press += springVelocity*step
            if (press < 0f || press > 1.12f) {
                press = press.coerceIn(0f,1.12f)
                springVelocity = 0f
            }
        }
        if (abs(goal-press)<0.004f && abs(springVelocity)<0.08f) {
            press=goal; springVelocity=0f
        }
        if (abs(velocity)<0.0005f) velocity=0f
        moving = abs(goal-press)>0.004f || springVelocity!=0f || velocity!=0f
        lastValue=safe; lastAt=now
    }
}
