package io.github.muneebranjha10.orbitunlock

import android.animation.ValueAnimator
import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import android.graphics.Shader
import android.graphics.Typeface
import android.view.View
import android.view.animation.LinearInterpolator
import io.github.muneebranjha10.orbitunlock.UnlockFlight.Kind
import io.github.muneebranjha10.orbitunlock.UnlockFlight.Pose
import kotlin.math.min
import kotlin.math.roundToInt

/** A local demonstration. Uses the same pose sampler as the live launcher. */
internal class OrbitPreview(context: Context) : View(context) {
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply { textAlign = Paint.Align.CENTER }
    private val bold = Typeface.create("sans-serif", Typeface.BOLD)
    private val shape = Path()
    private val rect = RectF(0f, 0f, 360f, 792f)
    private var fraction = 0f
    private var animator: ValueAnimator? = null
    private val names = listOf("Phone","Chat","Web","Camera","Store","Shop","Gallery","Social",
        "Wallet","Tools","Talk","Messages","Notes","Assistant","News","Files","Maps","Internet","Video","Food")
    private val colors = intArrayOf(0x24C879,0x409FFF,0x5957FA,0x8B99B8,0x24ACCA,0xF35D8F,
        0xFB5F6C,0xF29633,0x1967D6,0xB34AE6,0x18C185,0x1DBC72,0xFA545F,0x648FEE,
        0x6B48EC,0xED9029,0x458ED8,0x5868F8,0xEA4260,0xF6A42F)
    private val wall = Bitmap.createBitmap(360, 792, Bitmap.Config.ARGB_8888).also { bitmap ->
        val c = Canvas(bitmap)
        c.drawColor(0xff08122b.toInt())
        val shades = intArrayOf(0x548FFE, 0x43D4FB, 0x62FAD9, 0x23A7FA, 0x746BFF, 0x8256FF)
        for (i in shades.indices) {
            val y = 94f + i * 70f
            val spread = 26f * i
            shape.reset()
            shape.moveTo(-20f, y + 20f + spread)
            shape.cubicTo(105f, y - 120f + spread, 177f, y + 350f, 395f, y + 155f - spread)
            shape.lineTo(395f, 792f)
            shape.lineTo(-20f, 792f)
            shape.close()
            paint.shader = LinearGradient(0f, y, 0f, y + 260f,
                shades[i] or Color.BLACK, 0xff081128.toInt(), Shader.TileMode.CLAMP)
            c.drawPath(shape, paint)
        }
        paint.shader = null
    }
    private val poses = Array(22) { i ->
        val t = UnlockTracks.tracks[i]
        val kind = when (i) {
            in 0..3 -> Kind.DOCK
            in 4..19 -> Kind.ICON
            else -> Kind.WIDGET
        }
        Pose(kind, t[400]/360f, t[401]/792f, (i/4-1).coerceAtLeast(0), 4)
    }
    private val glyphs = listOf("☎","• • •","◎","◉","▶","▣","✿","◉","≋","◧","••","◍","✎","✳","X","▰","➤","◒","▶","✦")

    fun play(ms: Int) {
        animator?.cancel()
        fraction = 0f
        invalidate()
        animator = ValueAnimator.ofFloat(0f, 1f).apply {
            duration = UnlockFlight.duration(ms.toFloat())
            startDelay = 350L
            interpolator = LinearInterpolator()
            addUpdateListener { fraction = it.animatedFraction; invalidate() }
            start()
        }
    }

    override fun onDetachedFromWindow() {
        animator?.cancel()
        animator = null
        super.onDetachedFromWindow()
    }

    private fun color(rgb: Int, opacity: Float) {
        paint.color = rgb or Color.BLACK
        paint.alpha = (opacity.coerceIn(0f,1f)*255f).roundToInt()
    }

    private fun caption(c: Canvas, s: String, y: Float, size: Float, alpha: Float) {
        color(Color.WHITE, alpha)
        paint.textSize = size
        c.drawText(s, 0f, y, paint)
    }

    private fun tile(c: Canvas, i: Int, x: Float, y: Float, k: Float, alpha: Float) {
        val save = c.save()
        c.translate(x,y)
        c.scale(k,k)
        if (i < 20) {
            color(colors[i],alpha)
            c.drawRoundRect(-28f,-28f,28f,28f,19f,19f,paint)
            caption(c, glyphs[i], 9f, if (i == 1) 18f else 28f, alpha)
        } else {
            color(0x0C1737, .85f*alpha)
            c.drawRoundRect(-72f,-84f,72f,84f,32f,32f,paint)
            paint.style = Paint.Style.STROKE
            paint.strokeWidth = 2f
            color(0xB4EEFF,.65f*alpha)
            c.drawRoundRect(-72f,-84f,72f,84f,32f,32f,paint)
            paint.style = Paint.Style.FILL
            if (i == 20) {
                caption(c,"DECEMBER",-52f,13f,alpha)
                for (n in 0..30) {
                    val tx = -51f + (n%7)*17
                    val ty = -27f + (n/7)*21
                    if (n == 19) {
                        color(0x327AC8,alpha)
                        c.drawCircle(tx,ty-3,9f,paint)
                    }
                    color(Color.WHITE,alpha)
                    paint.textSize=10.5f
                    c.drawText((n+1).toString(),tx,ty,paint)
                }
            } else {
                caption(c,"Storage",-49f,15f,alpha)
                caption(c,"30%",10f,32f,alpha)
                caption(c,"used",48f,14f,alpha)
            }
        }
        c.restoreToCount(save)
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        val c = canvas
        val scale = min(height / 866f, width / 414f)
        if (scale <= 0f) return
        val save = c.save()
        c.translate((width - 360f*scale)/2f, (height - 792f*scale)/2f)
        c.scale(scale,scale)
        paint.style = Paint.Style.STROKE
        paint.strokeWidth = 2.5f
        for (i in 0..3) {
            color(0x7488FE,.21f-.043f*i)
            c.drawCircle(180f,390f,260f+i*63f,paint)
        }
        paint.strokeWidth = 5f
        color(0x677EA8,.95f)
        c.drawRoundRect(rect,40f,40f,paint)
        paint.style = Paint.Style.FILL
        shape.reset()
        shape.addRoundRect(rect,40f,40f,Path.Direction.CW)
        c.clipPath(shape)
        c.drawBitmap(wall, null, rect, null)
        val time = fraction*160
        val clock = c.save()
        c.translate(179f,271f)
        c.scale(.72f,2.52f)
        paint.typeface = bold
        for (i in 0..4) {
            paint.color = 0xffe2f8ff.toInt()
            paint.alpha = (184 * (1f - ((time-64f-i*9)/27f).coerceIn(0f,1f))).toInt()
            paint.textSize = 125f
            c.drawText("15:05",i,i+1,(i-2)*75f,43f,paint)
        }
        paint.typeface = Typeface.DEFAULT
        c.restoreToCount(clock)
        color(0xE2EEFF, (time-1f)/8f)
        for (i in -4..4) c.drawCircle(181+i*17f,659f,3.3f,paint)
        for (i in poses.indices) {
            val pose = poses[i]
            pose.sample(fraction)
            if (pose.alpha <= 0f) continue
            val t = UnlockTracks.tracks[i]
            val x = t[400]+pose.dx*360f
            val y = t[401]+pose.dy*792f
            val blur = pose.exposure
            if (blur > 0) {
                tile(c,i,x+pose.trailX*360,y+pose.trailY*792,pose.scale,pose.alpha*blur*.16f)
                tile(c,i,x+pose.trailX*180,y+pose.trailY*396,pose.scale,pose.alpha*blur*.28f)
            }
            tile(c,i,x,y,pose.scale,pose.alpha*(1-.08f*blur))
            if (i in 4..19 && pose.labelAlpha>0) {
                color(Color.WHITE,pose.labelAlpha)
                paint.textSize = 10.4f*pose.scale
                c.drawText(names[i],x,y+39f*pose.scale,paint)
            }
        }
        c.restoreToCount(save)
    }
}
