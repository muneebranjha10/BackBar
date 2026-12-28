package com.backbar.crystal.xposed.systemui

/** Measured reference values from ControlCenter-2.61 NotifCenter's
 * static constants; native row bounds remain the authority for sizing. */
internal object IosNotificationGeometry {
    // Explicit shade state wins over a stale row flag during unlock.
    fun locked(hostState: Int?, rowKeyguard: Boolean): Boolean =
        if (hostState == null) rowKeyguard else hostState == 1

    fun width(host: Int, actual: Int?, background: Int?): Int {
        if (host <= 0) return 0
        return actual?.takeIf { it in 1..host } ?: background?.takeIf { it in 1..host } ?: host
    }

    fun ink(host: Int?, stock: Int?, samsung: Boolean): Int {
        // An explicit zero is a real dismissal fade. A missing drawable
        // can still have an OEM blur-only background.
        return host?.takeIf { it in 0..255 } ?: stock?.coerceIn(0,255) ?: if (samsung) 255 else 0
    }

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
    // Only decorate fully visible native backgrounds. Never infer a full
    // card from a zero-sized drawable or an intermediate animation frame.
    fun visibleBounds(left: Int, top: Int, right: Int, bottom: Int, width: Int, height: Int,
                      clipTop: Int, clipBottom: Int): Boolean =
        clipTop == 0 && clipBottom == 0 && left >= 0 && top >= 0 &&
            left < right && top < bottom && right <= width && bottom <= height

    // Keyguard is now supported: this styles only the existing visible
    // background, never the private/public content or its visibility.
    @Suppress("UNUSED_PARAMETER")
    fun eligible(alpha:Int,keyguard:Boolean,dozing:Boolean,grouped:Boolean,transient:Boolean):Boolean =
        alpha>0 && !dozing && !grouped && !transient
}
