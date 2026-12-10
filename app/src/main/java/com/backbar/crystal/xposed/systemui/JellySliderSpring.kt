package com.backbar.crystal.xposed.systemui

import kotlin.math.abs
import kotlin.math.exp
import kotlin.math.sqrt

/**
 * Press and jelly spring constants adapted from Appndroid Store 2.1.0,
 * IosLiquidGlassSlider.kt (GPL-3.0). Position remains Samsung's actual
 * drawable position, not an independent spring that can lag input.
 */
internal class JellySliderSpring {
    var press = 0f
        private set
    var velocity = 0f
        private set
    var stretch = 0f
        private set
    var moving = false
        private set
    private var springVelocity = 0f
    private var jellyVelocity = 0f
    private var lastValue = Float.NaN
    private var lastAt = -1L
    fun update(value: Float, held: Boolean, now: Long, animate: Boolean) {
        if (!value.isFinite() || !animate) {
            reset(); lastValue=value; lastAt=now; return
        }
        val safe=value.coerceIn(0f,1f)
        val elapsed=if(lastAt<0L)16L else now-lastAt
        if(elapsed>250L || elapsed<0L) { reset(); lastValue=safe }
        val dt=elapsed.coerceIn(1L,32L).toFloat()/1000f
        val measured=if(lastValue.isFinite())((safe-lastValue)*.016f/dt).coerceIn(-.3f,.3f) else 0f
        velocity+=(measured-velocity)*(1f-exp(-dt*28f))
        val goal=if(held)1f else 0f
        val targetStretch=(1f-exp(-abs(velocity)*8f))*.30f
        val k=if(held)460f else 520f
        val damping=2f*(if(held).50f else .68f)*sqrt(k)
        val steps=ceilSteps(dt)
        val step=dt/steps
        repeat(steps){
            springVelocity+=((goal-press)*k-springVelocity*damping)*step
            press+=springVelocity*step
            if(press<0f || press>1.08f){press=press.coerceIn(0f,1.08f);springVelocity=0f}
            jellyVelocity+=((targetStretch-stretch)*340f-jellyVelocity*(2f*.40f*sqrt(340f)))*step
            stretch+=jellyVelocity*step
            if(stretch<-.18f || stretch>.38f){stretch=stretch.coerceIn(-.18f,.38f);jellyVelocity=0f}
        }
        if(abs(goal-press)<.004f && abs(springVelocity)<.08f){press=goal;springVelocity=0f}
        if(abs(velocity)<.0005f)velocity=0f
        if(velocity==0f && abs(stretch)<.001f && abs(jellyVelocity)<.015f){stretch=0f;jellyVelocity=0f}
        moving=press!=goal || springVelocity!=0f || velocity!=0f || stretch!=0f || jellyVelocity!=0f
        lastValue=safe;lastAt=now
    }
    private fun ceilSteps(dt:Float)=kotlin.math.ceil(dt*240f).toInt().coerceAtLeast(1)
    private fun reset(){press=0f;velocity=0f;stretch=0f;springVelocity=0f;jellyVelocity=0f;moving=false}
}
