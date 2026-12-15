package com.backbar.crystal.xposed.systemui

import kotlin.math.cos
import kotlin.math.exp
import kotlin.math.sin
import kotlin.math.sqrt

/** Reference NotifCenter spring: angular frequency 15.5 rad/s, damping .7.
 * Native appear fractions must remain inside [0,1]. Preserve OEM animator
 * duration/callbacks and use a bounded response for native content geometry. */
internal object NotificationSpring {
    const val OMEGA=15.5
    const val DAMPING=.7
    fun progress(fraction:Float):Float {
        if(!fraction.isFinite())return 0f
        val x=fraction.coerceIn(0f,1f)
        if(x==0f || x==1f)return x
        val wd=OMEGA*sqrt(1.0-DAMPING*DAMPING)
        // Evaluate one half-cycle up to the first peak; monotone and
        // continuous, no invalid negative/overshooting native bounds.
        val t=x*Math.PI/wd
        val response=1.0-exp(-DAMPING*OMEGA*t)*
            (cos(wd*t)+DAMPING*OMEGA/wd*sin(wd*t))
        val peak=1.0+exp(-DAMPING*OMEGA*Math.PI/wd)
        return (response/peak).toFloat().coerceIn(0f,1f)
    }
}
