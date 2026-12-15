package com.backbar.crystal.xposed.navbar

import android.graphics.Canvas
import android.graphics.Rect
import android.graphics.RectF
import android.os.Bundle
import android.os.SystemClock
import com.backbar.crystal.data.source.PrefKeys
import com.backbar.crystal.xposed.glass.BackdropFrame
import com.backbar.crystal.xposed.prefs.ModulePrefs
import kotlin.math.roundToInt

/** Draw the same configured material as the native navigation handle. */
internal class CoverNavMaterial {
    private val normal=PillPainter()
    private val glass=GlassPainter()
    private var style=-1
    private var config=PillConfig(null)
    fun draw(c:Canvas,rect:RectF,frame:BackdropFrame?,sampleY:Float,dark:Float):Boolean {
        val next=ModulePrefs.float(PrefKeys.NAV_BAR_STYLE,0f).toInt().coerceIn(0,3)
        if(next!=style) {style=next;config=PillConfig(Bundle().apply {putInt("material",style)});glass.clear()}
        if(config.glass() && frame!=null && !frame.bitmap.isRecycled) {
            val crop=Rect(frame.screenRect).apply {offset(0,(rect.top-sampleY).roundToInt())}
            if(glass.draw(c,rect,config,dark,255,null,NavBackdrop.Frame(frame.bitmap,crop,SystemClock.uptimeMillis()))) return true
        }
        normal.draw(c,rect,config,dark,255)
        return true
    }
    fun clear()=glass.clear()
}
