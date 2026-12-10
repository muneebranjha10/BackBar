package com.backbar.crystal.xposed.systemui

internal data class NativeSliderSize(val width:Float,val height:Float)

/** Never change the native thumb center. Shrink the lens near host edges. */
internal object NativeSliderGeometry {
    fun fit(cx:Float,cy:Float,vw:Float,vh:Float,d:Float,press:Float,stretch:Float):NativeSliderSize? {
        if(!cx.isFinite() || !cy.isFinite() || !vw.isFinite() || !vh.isFinite() ||
            !d.isFinite() || d<=0f || !press.isFinite() || !stretch.isFinite())return null
        val p=press.coerceIn(0f,1.08f)
        val s=stretch.coerceIn(-.18f,.38f)
        val w=minOf(40f*d*(1f+.30f*p)*(1f+s),2f*minOf(cx,vw-cx))
        val h=minOf(24f*d*(1f+.24f*p)*(1f-s*.55f),2f*minOf(cy,vh-cy))
        if(w<6f*d || h<6f*d)return null
        return NativeSliderSize(w,h)
    }
}
