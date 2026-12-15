package com.backbar.crystal.xposed.systemui

/** Geometry only; no mutation of Samsung's own notification radius state. */
internal object IosNotificationGeometry {
    fun radius(width:Float,height:Float,density:Float):Float {
        if(!width.isFinite() || !height.isFinite() || !density.isFinite() ||
            width<=0f || height<=0f || density<=0f) return 0f
        return minOf(28f*density,width*.5f,height*.5f)
    }
    fun eligible(alpha:Int,keyguard:Boolean,dozing:Boolean,grouped:Boolean,transient:Boolean):Boolean =
        alpha>0 && !keyguard && !dozing && !grouped && !transient
}
