package com.backbar.crystal.xposed.systemui

import com.backbar.crystal.ui.components.liquid.ToggleSpec
import kotlin.math.abs
import kotlin.math.sqrt

/** Native host approximation of the original Compose springs. Position stays OEM-owned. */
internal class TorchThumbMotion {
    private class Spring(var value: Float) {
        var speed=0f
        fun advance(goal: Float, stiffness: Float, damping: Float, dt: Float) {
            val force=(goal-value)*stiffness-2f*damping*sqrt(stiffness)*speed
            speed+=force*dt
            value+=speed*dt
            if(abs(goal-value)<.001f && abs(speed)<.02f) { value=goal; speed=0f }
        }
    }
    private val p=Spring(0f)
    private val sx=Spring(1f)
    private val sy=Spring(1f)
    private val v=Spring(0f)
    private var lastAt=0L
    private var lastX:Float?=null
    val press get()=p.value.coerceIn(0f,1f)
    val scaleX get()=sx.value.coerceIn(.8f,1.8f)
    val scaleY get()=sy.value.coerceIn(.8f,1.8f)
    val velocity get()=v.value.coerceIn(-10f,10f)
    var animating=false
        private set
    fun update(x:Float?,held:Boolean,now:Long) {
        val elapsed=if(lastAt==0L) 16L else (now-lastAt).coerceIn(1L,48L)
        val targetV=if(held && x!=null && lastX!=null) ((x-lastX!!)*1000f/elapsed).coerceIn(-10f,10f) else 0f
        lastX=x
        lastAt=now
        val goal=if(held) 1.5f else 1f
        val pressGoal=if(held) 1f else 0f
        val steps=((elapsed+3)/4).toInt()
        val dt=elapsed/1000f/steps
        repeat(steps) {
            p.advance(pressGoal,ToggleSpec.PRESS_STIFFNESS,ToggleSpec.PRESS_DAMPING,dt)
            sx.advance(goal,ToggleSpec.SCALE_STIFFNESS,ToggleSpec.X_DAMPING,dt)
            sy.advance(goal,ToggleSpec.SCALE_STIFFNESS,ToggleSpec.Y_DAMPING,dt)
            v.advance(targetV,ToggleSpec.VELOCITY_STIFFNESS,ToggleSpec.VELOCITY_DAMPING,dt)
        }
        animating=p.value!=pressGoal || sx.value!=goal || sy.value!=goal || abs(v.value)>.001f
    }
}
