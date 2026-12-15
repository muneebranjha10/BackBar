package com.backbar.crystal.domain.model

/** Settings shared by the preview and the real launcher renderer. */
internal data class CoverClockDesign(val style:Int,val size:Float,val position:Float,val hue:Float) {
    val custom get() = style in 1..5
    companion object {
        fun of(style:Float,size:Float,position:Float,hue:Float)=CoverClockDesign(
            style.takeIf { it.isFinite() }?.toInt()?.coerceIn(0,5) ?: 0,
            size.takeIf { it.isFinite() }?.coerceIn(8f,38f) ?: 19f,
            position.takeIf { it.isFinite() }?.coerceIn(8f,65f) ?: 19f,
            hue.takeIf { it.isFinite() }?.coerceIn(0f,360f) ?: 0f)
    }
}
