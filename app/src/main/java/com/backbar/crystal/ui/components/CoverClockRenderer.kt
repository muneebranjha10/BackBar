package com.backbar.crystal.ui.components

import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Typeface
import android.text.format.DateFormat
import com.backbar.crystal.domain.model.CoverClockDesign
import com.backbar.crystal.data.source.CoverClockPack
import java.util.Calendar
import java.util.Date
import java.util.Locale

/** Same live clock typography for the editor preview and the moving cover.
 * Draws only time/date, never reads or modifies keyguard state. */
internal class CoverClockRenderer {
    var lastBottom = 0f
        private set
    private val timePaint=Paint(Paint.ANTI_ALIAS_FLAG).apply { textAlign=Paint.Align.CENTER }
    private val datePaint=Paint(Paint.ANTI_ALIAS_FLAG).apply {
        textAlign=Paint.Align.CENTER
        typeface=Typeface.create("sans-serif-medium",Typeface.NORMAL)
    }
    private val fonts=listOf(
        Typeface.create("sans-serif-light",Typeface.NORMAL),
        Typeface.create("sans-serif-light",Typeface.NORMAL),
        Typeface.create("sans-serif-condensed",Typeface.BOLD),
        Typeface.create("serif",Typeface.NORMAL),
        Typeface.create("sans-serif-condensed",Typeface.BOLD),
        Typeface.create("monospace",Typeface.NORMAL))
    private val samplePaint=Paint(Paint.ANTI_ALIAS_FLAG).apply {textAlign=Paint.Align.CENTER}
    fun drawSample(canvas:Canvas,w:Float,h:Float,style:Int,font:Typeface?=null) {
        samplePaint.typeface=font ?: fonts[style.coerceIn(0,5)]
        samplePaint.color=Color.WHITE
        samplePaint.textSize=h*.62f
        val sample="12:48"
        val measured=samplePaint.measureText(sample)
        if(measured>w*.90f)samplePaint.textSize*=w*.90f/measured
        canvas.drawText(sample,w*.5f,(h-samplePaint.ascent()-samplePaint.descent())*.5f,samplePaint)
    }
    private var minute=Long.MIN_VALUE
    private var format24=false
    private var zone=""
    private var locale=""
    private var horizontal=""
    private var hours=""
    private var minutes=""
    private var date=""
    private var lastHue=Float.NaN
    private var color=Color.WHITE
    fun draw(canvas:Canvas,context:Context,w:Float,h:Float,design:CoverClockDesign,alpha:Float,now:Long=System.currentTimeMillis(),pack:CoverClockPack.Design?=null) {
        if(w<=0f || h<=0f || !alpha.isFinite() || alpha<=0f) return
        val cal=Calendar.getInstance()
        val is24=DateFormat.is24HourFormat(context)
        val loc=Locale.getDefault().toLanguageTag()
        if(minute!=now/60000L || is24!=format24 || zone!=cal.timeZone.id || locale!=loc) {
            minute=now/60000L; format24=is24;zone=cal.timeZone.id;locale=loc
            cal.timeInMillis=now
            val instant=Date(now)
            val pattern=if(is24) "HH" else "h"
            hours=DateFormat.format(pattern,instant).toString()
            minutes=DateFormat.format("mm",instant).toString()
            horizontal=DateFormat.getTimeFormat(context).format(instant)
            date=DateFormat.format("EEEE, MMMM d",instant).toString()
        }
        if(lastHue!=design.hue) {
            lastHue=design.hue
            color=if(design.hue==0f) Color.WHITE else Color.HSVToColor(floatArrayOf(design.hue%360f,.60f,1f))
        }
        val opacity=(255f*alpha.coerceIn(0f,1f)).toInt()
        val imported=pack.takeIf { design.style==6 }
        val stacked=if(imported!=null) imported.stacked else design.style==4
        val showDate=imported?.showDate ?: true
        // Digit-only imported fonts cannot render arbitrary localized date
        // letters. Keep the readable date in the system family.
        timePaint.typeface=imported?.font ?: fonts[if(design.style==6) 1 else design.style.coerceIn(0,5)]
        timePaint.color=color;timePaint.alpha=opacity;timePaint.textScaleX=1f
        timePaint.textSize=minOf(w*design.size/100f,if(stacked) h*.23f else h*.24f)
        val maxWidth=w*.86f
        val textWidth=if(stacked) maxOf(timePaint.measureText(hours),timePaint.measureText(minutes)) else timePaint.measureText(horizontal)
        if(textWidth>maxWidth) timePaint.textSize*=maxWidth/textWidth
        val line=timePaint.descent()-timePaint.ascent()
        datePaint.color=color;datePaint.alpha=opacity
        datePaint.textSize=minOf(w*.038f,h*.035f)
        datePaint.textScaleX=minOf(1f,maxWidth/maxOf(1f,datePaint.measureText(date)))
        val dateHeight=if(showDate) datePaint.descent()-datePaint.ascent()+w*.018f else 0f
        val total=dateHeight+line*(if(stacked) 2f else 1f)
        val top=(h*design.position/100f).coerceIn(0f,maxOf(0f,h-total-w*.06f))
        lastBottom = top + total
        if(showDate) canvas.drawText(date,w*.5f,top-datePaint.ascent(),datePaint)
        val baseline=top+dateHeight-timePaint.ascent()
        if(stacked) {
            canvas.drawText(hours,w*.5f,baseline,timePaint)
            canvas.drawText(minutes,w*.5f,baseline+line,timePaint)
        } else canvas.drawText(horizontal,w*.5f,baseline,timePaint)
    }
}
