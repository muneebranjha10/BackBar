package io.github.muneebranjha10.orbitunlock

import android.content.Context
import android.graphics.*
import android.view.View
import kotlin.math.*
import java.util.Random

/** Static wallpaper and a clock for the replay only. Never drawn over Home. */
internal class DemoSky(context: Context) : View(context) {
    var position = 0f
        set(value) { field = value; invalidate() }
    private val p = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
    private val box = RectF(0f,0f,360f,792f)
    private val space = Bitmap.createBitmap(720,1584,Bitmap.Config.ARGB_8888).apply {
        val c = Canvas(this)
        c.scale(2f,2f)
        p.shader = LinearGradient(0f,0f,0f,792f,intArrayOf(0xff001437.toInt(),0xff071130.toInt(),
            0xff0f2760.toInt(),0xff536cbd.toInt(),0xff8a9ff4.toInt()),floatArrayOf(0f,.38f,.66f,.88f,1f),Shader.TileMode.CLAMP)
        c.drawRect(box,p)
        p.shader = RadialGradient(36f,126f,280f,0x990655c5.toInt(),0x0000309c,Shader.TileMode.CLAMP)
        c.drawRect(box,p)
        val r=Random(8823)
        p.shader=null
        repeat(540) {
            p.color=Color.argb(r.nextInt(130),184,205,255)
            c.drawCircle(r.nextFloat()*360,r.nextFloat()*720,r.nextFloat()*.8f,p)
        }
        val disk=Path().apply { addCircle(184f,394f,196f,Path.Direction.CW) }
        c.save()
        c.clipPath(disk)
        p.alpha=255
        p.shader=RadialGradient(55f,234f,375f,intArrayOf(0xffe6dcff.toInt(),0xff9898ce.toInt(),
             0xff3d4177.toInt(),0xff10132c.toInt(),0xff00031b.toInt()),null,Shader.TileMode.CLAMP)
        c.drawRect(box,p)
        p.shader=null
        repeat(18800) {
            val a=r.nextDouble()*2*PI
            val radius=sqrt(r.nextDouble())*196
            val x=(184+radius*cos(a)).toFloat()
            val y=(394+radius*sin(a)).toFloat()
            val k=(r.nextDouble().pow(18)*8+.38).toFloat()
            val o=r.nextInt(48)
            p.color=Color.argb(o,252,239,255)
            c.drawOval(x-k,y-k,x+k,y+k,p)
            p.color=Color.argb(o+4,18,14,65)
            c.drawOval(x-k*1.1f,y-k*1.15f,x+k*.85f,y+k*.74f,p)
        }
        p.alpha=255
        p.shader=RadialGradient(302f,508f,344f,intArrayOf(0xff00000c.toInt(),0xff00000c.toInt(),0xf0030413.toInt(),0x05040519),
            floatArrayOf(0f,.47f,.63f,1f),Shader.TileMode.CLAMP)
        c.drawRect(box,p)
        c.restore()
        p.shader=null
    }
    private val face=Typeface.create("sans-serif-medium",Typeface.NORMAL)
    private val glass=LinearGradient(0f,142f,0f,400f,intArrayOf(0xffc7d6ff.toInt(),
        0xffe5edff.toInt(),0xffcab8ff.toInt()),null,Shader.TileMode.CLAMP)
    private val sweep=SweepGradient(179f,607f,intArrayOf(0x00ffffff,0x44c6caff,0x00ffffff),floatArrayOf(0f,.68f,1f))
    private fun fade(t:Float):Float {
        val v=t.coerceIn(0f,1f)
        return 1f-v*v*(3f-2f*v)
    }
    private val centres=floatArrayOf(67f,130f,179f,225f,289f)
    override fun onDraw(c:Canvas) {
        c.scale(width/360f,height/792f)
        p.alpha=255
        p.style=Paint.Style.FILL
        p.shader=null
        c.drawBitmap(space,null,box,p)
        val time=position*160f
        if (time>=130f) return
        p.typeface=face
        p.textAlign=Paint.Align.CENTER
        p.textSize=100f
        for(i in 0..4) {
            val a=fade((time-64f-i*9)/27f)
            if(a<=0f) continue
            c.save()
            c.translate(centres[i],0f)
            c.scale(.975f,1f)
            p.shader=glass
            p.alpha=(147*a).toInt()
            if(i==2) {
                c.drawCircle(0f,228f,8.5f,p)
                c.drawCircle(0f,317f,8.5f,p)
            } else if (i==0) {
                c.drawRoundRect(-21f,146f,10f,159f,1f,1f,p)
                c.drawRoundRect(-7f,158f,10f,383f,1f,1f,p)
                c.drawRoundRect(-21f,381f,24f,395f,1f,1f,p)
            } else {
                p.shader=null
                c.scale(1.03f,3.54f)
                p.color=Color.argb((145*a).toInt(),217,225,255)
                c.drawText("15:05",i,i+1,0f,111.5f,p)
                p.style=Paint.Style.STROKE
                p.strokeWidth=.52f
                p.color=Color.argb((180*a).toInt(),240,251,255)
                c.drawText("15:05",i,i+1,0f,111.5f,p)
                p.style=Paint.Style.FILL
            }
            c.restore()
        }
        p.shader=sweep
        p.style=Paint.Style.STROKE
        p.strokeWidth=8f
        p.alpha=(255*fade((time-39f)/53f)).toInt()
        c.rotate(time*1.6f-50f,179f,607f)
        c.drawCircle(179f,607f,53f,p)
        p.shader=null
    }
}

internal class PageIndicatorView(context: Context) : View(context) {
    private val p=Paint(Paint.ANTI_ALIAS_FLAG)
    override fun onDraw(c:Canvas) {
        c.scale(width/360f,height/16f)
        for(i in -4..4) {
            p.color=if(i==-3) Color.WHITE else 0x82e0e6ff.toInt()
            c.drawCircle(181+i*17f,8f,3.4f,p)
        }
    }
}
