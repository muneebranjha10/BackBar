package com.backbar.crystal.xposed.systemui

/** Measured reference values from ControlCenter-2.61 NotifCenter's
 * static constants; native row bounds remain the authority for sizing. */
internal object IosNotificationGeometry {
    const val CARD_RADIUS=23f
    const val CARD_HEIGHT=65.27f
    const val CARD_FILL=0x329d9d9d
    const val EDGE_IN=.6f
    const val EDGE_LIT=.75f
    const val EDGE_DARK=.85f
    fun radius(width:Float,height:Float,density:Float):Float {
        if(!width.isFinite() || !height.isFinite() || !density.isFinite() ||
            width<=0f || height<=0f || density<=0f)return 0f
        return minOf(CARD_RADIUS*density,width*.5f,height*.5f)
    }
    // Keyguard is now supported: this styles only the existing visible
    // background, never the private/public content or its visibility.
    @Suppress("UNUSED_PARAMETER")
    fun eligible(alpha:Int,keyguard:Boolean,dozing:Boolean,grouped:Boolean,transient:Boolean):Boolean =
        alpha>0 && !dozing && !grouped && !transient
}
