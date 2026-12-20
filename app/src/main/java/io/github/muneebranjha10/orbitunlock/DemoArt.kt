package io.github.muneebranjha10.orbitunlock

import android.content.Context
import android.graphics.*
import android.view.View
import kotlin.math.*

/** Local sample artwork only. Launcher tiles always come from the user's Home. */
internal class DemoArt(context: Context, private val slot: Int) : View(context) {
    private val p = Paint(Paint.ANTI_ALIAS_FLAG).apply { textAlign = Paint.Align.CENTER }
    private val path = Path()
    private val dark = 0x16132F
    private val white = 0xffffff
    private val colors = intArrayOf(0x10bf53,0x297fff,0x2723df,0xe4d9f9,0xf5ebff,0xfb0866,
        0xfa0b49,0xffcb35,0x0052d8,0xfa138d,0x0dd55c,0x07c85d,0xf1002e,0xffe6f4,
        0x4e1bcd,0xff9f22,0xeae3ff,0x3236ef,0xffddec,0xffe9f4)
    private fun color(rgb:Int) { p.color = rgb or Color.BLACK }
    private fun text(c:Canvas, s:String, x:Float, y:Float, size:Float, rgb:Int=white) {
        color(rgb)
        p.textSize=size
        c.drawText(s,x,y,p)
    }
    private fun rect(c:Canvas,x:Float,y:Float,w:Float,h:Float,r:Float,rgb:Int) {
        color(rgb)
        c.drawRoundRect(x,y,x+w,y+h,r,r,p)
    }
    private fun dot(c:Canvas,x:Float,y:Float,r:Float,rgb:Int) {
        color(rgb)
        c.drawCircle(x,y,r,p)
    }
    private fun polygon(c:Canvas,rgb:Int,vararg a:Float) {
        color(rgb)
        path.reset()
        path.moveTo(a[0],a[1])
        for (i in 2 until a.size step 2) path.lineTo(a[i],a[i+1])
        path.close()
        c.drawPath(path,p)
    }
    private fun ring(c:Canvas,x:Float,y:Float,r:Float,w:Float,rgb:Int) {
        p.style=Paint.Style.STROKE
        p.strokeWidth=w
        dot(c,x,y,r,rgb)
        p.style=Paint.Style.FILL
    }
    private fun bubble(c:Canvas,x:Float,y:Float,r:Float,rgb:Int,n:Int) {
        rect(c,x-r,y-.83f*r,2*r,1.66f*r,.83f*r,rgb)
        polygon(c,rgb,x-r*.6f,y+r*.48f,x-r*.73f,y+r,x,y+r*.63f)
        for(i in 0 until n) dot(c,x+(i-(n-1)*.5f)*r*.48f,y,r*.123f,colors[slot])
    }
    private fun phone(c:Canvas,rgb:Int) {
        c.rotate(-32f,28f,28f)
        p.style=Paint.Style.STROKE
        p.strokeWidth=6f
        color(rgb)
        c.drawArc(19f,11f,44f,45f,115f,130f,false,p)
        p.style=Paint.Style.FILL
        rect(c,22f,8f,10f,11f,4f,rgb)
        rect(c,22f,37f,10f,11f,4f,rgb)
    }
    override fun onDraw(c:Canvas) {
        if (slot>=20) {
            c.scale(width/144f,height/168f)
            c.translate(72f,84f)
            p.shader=LinearGradient(-48f,-84f,55f,84f,0xdd112651.toInt(),0xbb030725.toInt(),Shader.TileMode.CLAMP)
            p.color=Color.WHITE
            c.drawRoundRect(-72f,-84f,72f,84f,33f,33f,p)
            p.shader=LinearGradient(-72f,-84f,60f,84f,intArrayOf(0xff9fd8ff.toInt(),0x4090b8ff,0xa0ddd7ff.toInt(),0x3045598c),null,Shader.TileMode.CLAMP)
            p.style=Paint.Style.STROKE
            p.strokeWidth=2f
            c.drawRoundRect(-71f,-83f,71f,83f,32f,32f,p)
            p.shader=null
            p.style=Paint.Style.FILL
            if (slot==20) {
                for (i in 0..6) text(c,"MTWTFSS"[i].toString(),(i-3)*17f,-58f,7f,0xbcc4e4)
                for (i in 0..34) {
                    val x=(i%7-3)*17f
                    val y=-34f+(i/7)*24f
                    if (i==25) dot(c,x,y-3f,8f,0xffdbff)
                    text(c,((i+28)%31+1).toString(),x,y,10f,when(i) {
                        25 -> 0x271345
                        in 3..33 -> white
                        else -> 0x6a739c
                    })
                }
            } else {
                text(c,"storage / volume",0f,-54f,10f)
                p.style=Paint.Style.STROKE
                p.strokeWidth=1.6f
                for(i in 0..5) {
                    val r=34f+i*3.2f
                    color(0xe4cdff)
                    c.drawArc(-r,-r,r,r,133f,87f,false,p)
                }
                p.style=Paint.Style.FILL
                text(c,"30%",4f,5f,28f)
                text(c,"used",4f,20f,9f)
                text(c,"651 GB free",0f,62f,10f)
            }
            return
        }
        c.scale(width/56f,height/56f)
        path.reset()
        path.addRoundRect(0f,0f,56f,56f,20f,20f,Path.Direction.CW)
        c.clipPath(path)
        rect(c,0f,0f,56f,56f,19f,colors[slot])
        when(slot) {
            0 -> phone(c,white)
            1 -> bubble(c,28f,27f,18f,white,3)
            2 -> {
                rect(c,10f,11f,37f,33f,4f,white)
                rect(c,15f,16f,26f,23f,1f,colors[slot])
                rect(c,25f,11f,22f,5f,1f,0x999bff)
            }
            3 -> {
                dot(c,28f,28f,14f,0xa8a6c4)
                dot(c,28f,28f,11f,dark)
                dot(c,29f,27f,5f,0x382a70)
                dot(c,30f,26f,2f,0x649aff)
                dot(c,14f,16f,2f,0xeb154c)
            }
            4 -> {
                polygon(c,0x02c079,15f,9f,15f,47f,47f,28f)
                polygon(c,0xff1547,15f,47f,30f,24f,40f,32f)
                polygon(c,0x007efa,15f,9f,15f,47f,32f,28f)
                polygon(c,0xffaf00,32f,28f,38f,22f,47f,28f,38f,34f)
            }
            5 -> {
                ring(c,28f,18f,9f,2f,white)
                rect(c,10f,18f,36f,26f,4f,white)
            }
            6 -> {
                for(j in 0..7) {
                    rect(c,23f,7f,10f,21f,5f,if(j%2==0) white else 0xffc7e9)
                    c.rotate(45f,28f,28f)
                }
                dot(c,28f,28f,5f,0xffb200)
            }
            7 -> {
                color(0xf22627)
                c.drawOval(5f,18f,48f,48f,p)
                color(white)
                c.drawOval(9f,23f,42f,44f,p)
                dot(c,24f,34f,8f,dark)
                dot(c,21f,35f,3f,white)
                p.style=Paint.Style.STROKE
                p.strokeWidth=3f
                color(0xf68000)
                c.drawArc(24f,8f,49f,33f,255f,112f,false,p)
            }
            8 -> text(c,"支",28f,40f,37f)
            9 -> {
                rect(c,11f,11f,34f,34f,6f,0xfee1ff)
                rect(c,11f,11f,34f,17f,5f,0x36c8ff)
                rect(c,24f,11f,21f,17f,4f,0x4227bb)
                dot(c,29f,20f,3f,white)
                rect(c,18f,30f,13f,13f,3f,0xff9ccc)
            }
            10 -> {
                bubble(c,22f,23f,15f,white,2)
                bubble(c,35f,33f,12f,0xdbe7f0,2)
            }
            11 -> {
                ring(c,28f,28f,18f,3f,white)
                polygon(c,white,8f,48f,11f,35f,20f,44f)
                c.scale(.52f,.52f,28f,28f)
                c.rotate(-10f,28f,28f)
                phone(c,white)
            }
            12 -> text(c,"小红书",28f,34f,16f)
            13 -> {
                for(i in 0..5) {
                    p.style=Paint.Style.STROKE
                    p.strokeWidth=2.1f
                    color(dark)
                    c.drawRoundRect(20f,10f,36f,31f,8f,8f,p)
                    c.rotate(60f,28f,28f)
                }
            }
            14 -> {
                polygon(c,white,12f,13f,22f,13f,44f,43f,34f,43f)
                polygon(c,colors[slot],16f,15f,21f,15f,40f,41f,35f,41f)
                polygon(c,white,12f,43f,40f,13f,44f,13f,16f,43f)
            }
            15 -> {
                rect(c,9f,14f,17f,13f,3f,0xfff6d8)
                rect(c,9f,18f,38f,24f,4f,0xfff6d8)
            }
            16 -> {
                polygon(c,0xffee77,0f,0f,25f,0f,14f,56f,0f,56f)
                polygon(c,0x00b8ed,4f,29f,48f,7f,33f,51f,22f,35f)
                polygon(c,0x0747d4,48f,7f,22f,35f,33f,51f)
            }
            17 -> {
                c.rotate(-40f,28f,28f)
                dot(c,28f,28f,17f,white)
                rect(c,1f,23f,54f,9f,5f,0x02bfff)
                rect(c,1f,23f,30f,9f,5f,0xaa7bff)
            }
            18 -> {
                rect(c,7f,14f,42f,28f,7f,0xff0030)
                polygon(c,white,23f,21f,36f,28f,23f,35f)
            }
            19 -> {
                rect(c,13f,4f,12f,31f,6f,0xffbe00)
                rect(c,31f,4f,12f,31f,6f,0xffbe00)
                dot(c,28f,37f,18f,0xffbe00)
                dot(c,20f,35f,2.4f,dark)
                dot(c,36f,35f,2.4f,dark)
                p.style=Paint.Style.STROKE
                p.strokeWidth=1.6f
                c.drawArc(22f,36f,34f,46f,35f,110f,false,p)
            }
        }
        p.style=Paint.Style.FILL
    }
}
