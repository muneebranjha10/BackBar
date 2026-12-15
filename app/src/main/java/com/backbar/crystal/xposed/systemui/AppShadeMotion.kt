package com.backbar.crystal.xposed.systemui

/** Shared geometry for the native in-app shade. Native expansion is never sped up
 * or driven by another timer: the contour follows the real swipe. */
internal object AppShadeMotion {
    fun eligible(enabled:Boolean,unlocked:Boolean,dozing:Boolean,portrait:Boolean,
        defaultDisplay:Boolean,appOrigin:Boolean,quickSettings:Boolean):Boolean =
        enabled && unlocked && !dozing && portrait && defaultDisplay && appOrigin && !quickSettings
    fun bottom(fraction:Float,height:Float):Float =
        if(!fraction.isFinite() || !height.isFinite() || height<=0f) 0f else fraction.coerceIn(0f,1f)*height
    fun rimAlpha(fraction:Float):Float {
        if(!fraction.isFinite())return 0f
        val t=(minOf(fraction/.075f,(1f-fraction)/.06f)).coerceIn(0f,1f)
        return t*t*(3f-2f*t)
    }
    fun radius(width:Float,bottom:Float,density:Float):Float {
        if(!width.isFinite() || !bottom.isFinite() || !density.isFinite() ||
            width<=0f || bottom<=0f || density<=0f)return 0f
        return minOf(40f*density,width*.5f,bottom*.5f)
    }
}
