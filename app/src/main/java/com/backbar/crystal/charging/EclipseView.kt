package com.backbar.crystal.charging

import android.content.Context
import android.content.res.AssetManager
import android.graphics.*
import android.media.AudioAttributes
import android.media.AudioManager
import android.media.MediaPlayer
import android.os.BatteryManager
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.view.View
import android.view.ViewGroup
import kotlin.math.*

/** Transparent throughout. Only sound comes from the original recording. */
@android.annotation.SuppressLint("ViewConstructor")
internal class EclipseView(
    context: Context, private val assetsSource: AssetManager,
    private val level: Int, private val finish: () -> Unit
) : View(context) {
    private var player: MediaPlayer? = null
    private var closed = false
    private var epoch = -1L
    private val timeout = Runnable { stop() }
    private val silentStart = Runnable {
        if (!closed && epoch < 0L) {
            releaseAudio()
            start()
        }
    }
    private val orbit = Paint(Paint.ANTI_ALIAS_FLAG)
    private var shader = runCatching {
        val source = assetsSource.open("eclipse/orbit.agsl").bufferedReader().use { it.readText() }
        RuntimeShader(source).also { orbit.shader = it }
    }.getOrNull()
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        textAlign = Paint.Align.CENTER
        color = Color.WHITE
        typeface = runCatching { Typeface.createFromAsset(assetsSource, "eclipse/inter.ttf") }.getOrNull()
    }
    private val bolt = Path().apply {
        moveTo(8f,-136f); lineTo(-22f,-95f); lineTo(-3f,-95f)
        lineTo(-9f,-70f); lineTo(23f,-112f); lineTo(4f,-112f); close()
    }
    private val label = "$level%"
    private val sparks = EclipseSparks()

    init {
        importantForAccessibility = IMPORTANT_FOR_ACCESSIBILITY_NO_HIDE_DESCENDANTS
        setBackgroundColor(Color.TRANSPARENT)
    }

    override fun onAttachedToWindow() {
        super.onAttachedToWindow()
        if (closed) return
        postDelayed(timeout, 7300L)
        // A missing audio asset or a busy audio service cannot delay the visual indefinitely.
        postDelayed(silentStart, 500L)
        runCatching {
            val audio = context.getSystemService(AudioManager::class.java)
            if (audio?.ringerMode != AudioManager.RINGER_MODE_NORMAL || audio.mode != AudioManager.MODE_NORMAL) {
                start()
                return
            }
            val mp = MediaPlayer()
            player = mp
            mp.setAudioAttributes(AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_ASSISTANCE_SONIFICATION)
                .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION).build())
            assetsSource.openFd("eclipse/eclipse.m4a").use { mp.setDataSource(it.fileDescriptor, it.startOffset, it.length) }
            mp.setOnErrorListener { _, _, _ -> releaseAudio(); start(); true }
            mp.setOnPreparedListener {
                if (!closed && player === it) {
                    runCatching { it.start() }.onFailure { releaseAudio() }
                    start()
                }
            }
            mp.prepareAsync()
        }.onFailure { releaseAudio(); start() }
    }

    private fun start() {
        if (closed || epoch >= 0L) return
        removeCallbacks(silentStart)
        epoch = SystemClock.uptimeMillis()
        postInvalidateOnAnimation()
    }

    override fun onDraw(canvas: Canvas) {
        if (closed || epoch < 0L || width <= 0 || height <= 0) return
        val elapsed = SystemClock.uptimeMillis()-epoch
        if (elapsed >= 6000L) { stop(); return }
        postInvalidateOnAnimation()
        val time = elapsed / 1000f
        val opacity = EclipseMotion.envelope(time)
        if (opacity <= 0f) return
        val scale = min(width / 720f, height / 1280f)
        val hw = width / (2*scale)
        val hh = height / (2*scale)
        val save = canvas.save()
        try {
            canvas.translate(width / 2f, height / 2f)
            canvas.scale(scale,scale)
            val radius = EclipseMotion.radius(time)
            val outer = radius / .868f
            if (!paintOrbit(canvas, time, outer, hw, hh) && outer > 1f) {
                // Keep a local, translucent backing if the GPU rejects the
                // shader; even the fallback never paints over the whole wallpaper.
                paint.style = Paint.Style.FILL
                paint.color = 0xff091022.toInt()
                paint.alpha = EclipseMotion.fallbackAlpha(time)
                canvas.drawCircle(0f,0f,outer,paint)
                paint.style = Paint.Style.STROKE
                paint.color = 0xff76ceff.toInt()
                paint.alpha = (240 * opacity).roundToInt()
                paint.strokeWidth = 3f
                canvas.drawCircle(0f,0f,outer,paint)
            }
            sparks.draw(canvas,time,outer,hh)
            if (radius > 1f) drawCharge(canvas,time,radius)
        } finally { canvas.restoreToCount(save) }
    }

    private fun paintOrbit(canvas: Canvas, time: Float, outer: Float, hw: Float, hh: Float): Boolean {
        val program = shader ?: return false
        if (!canvas.isHardwareAccelerated) return false
        return try {
            program.setFloatUniform("timeSec", time)
            program.setFloatUniform("ring", outer)
            program.setFloatUniform("halfHeight", hh)
            canvas.drawRect(-hw, -hh, hw, hh, orbit)
            true
        } catch (_: RuntimeException) {
            shader = null
            orbit.shader = null
            false
        }
    }

    private fun drawCharge(canvas: Canvas, time: Float, radius: Float) {
        val sweep = EclipseMotion.sweep(time, level)
        paint.style = Paint.Style.STROKE
        paint.strokeCap = Paint.Cap.ROUND
        for (i in 0..2) {
            paint.strokeWidth = when (i) { 0 -> 12f; 1 -> 6f; else -> 3f }
            paint.color = when (i) { 0 -> 0x303ecbff; 1 -> 0x752ecfff; else -> Color.WHITE }
            canvas.drawArc(-radius,-radius,radius,radius,-90f,sweep,false,paint)
        }
        paint.style = Paint.Style.FILL
        paint.color = Color.WHITE
        val opacity = EclipseMotion.opacity(time)
        if (opacity > 0f) {
            val s = 1f / (1 + .22f * (1 - opacity))
            canvas.scale(s,s)
            paint.alpha = (255 * opacity).toInt()
            canvas.drawPath(bolt,paint)
            paint.textSize = if (level == 100) 100f else 115f
            canvas.drawText(label,0f,-14f - (paint.ascent()+paint.descent())/2,paint)
            paint.textSize = 20f
            canvas.drawText(if (level == 100) "Fully charged" else "Charging",0f,
                67f - (paint.ascent()+paint.descent())/2,paint)
        }
    }

    private fun releaseAudio() {
        val mp = player ?: return
        player = null
        runCatching { mp.release() }
    }

    override fun onWindowVisibilityChanged(visibility: Int) {
        super.onWindowVisibilityChanged(visibility)
        if (visibility != VISIBLE && isAttachedToWindow && (epoch >= 0L || player != null)) stop()
    }

    override fun onDetachedFromWindow() {
        super.onDetachedFromWindow()
        stop()
    }

    fun stop() {
        if (closed) return
        closed = true
        removeCallbacks(timeout)
        removeCallbacks(silentStart)
        releaseAudio()
        Handler(Looper.getMainLooper()).post { runCatching { finish() } }
    }

    companion object {
        fun preview(root: ViewGroup): Boolean = runCatching {
            if (root.width >= root.height || !root.isHardwareAccelerated) return false
            if (root.findViewWithTag<View>("LiquidBarEclipse") != null) return true
            val battery = root.context.getSystemService(BatteryManager::class.java)
                ?.getIntProperty(BatteryManager.BATTERY_PROPERTY_CAPACITY)?.takeIf { it in 0..100 } ?: 68
            lateinit var clip: EclipseView
            clip = EclipseView(root.context,root.context.assets,battery) { root.removeView(clip) }
            clip.tag = "LiquidBarEclipse"
            clip.setOnClickListener { clip.stop() }
            root.addView(clip, ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT)
            true
        }.getOrDefault(false)
    }
}

/** Fixed-size batches. No particle objects or temporary arrays during playback. */
private class EclipseSparks {
    private val seeds = java.util.Random(456)
    private val samples = FloatArray(760*5) { seeds.nextFloat() }
    private val colors = intArrayOf(0xFF82CDFF.toInt(),0xFFFFC2A0.toInt(),0xFFCAACFF.toInt())
    private val lines = Array(18) { FloatArray(760*4) }
    private val counts = IntArray(18)
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply { strokeWidth = 1.25f }
    fun draw(c: Canvas,t: Float,ring: Float,hh: Float) {
        val u = t-1.11f
        val end = EclipseMotion.smooth((5.18f-t)/.63f)
        if (end <= 0f) return
        val on = EclipseMotion.smooth((t-.18f)/.92f)
        val power = on*end*EclipseMotion.smooth(u/.23f)
        val head = hh*(1f-EclipseMotion.smooth((t-.38f)/.74f))
        counts.fill(0)
        for (i in samples.indices step 5) {
            val early = u < 0f
            if (early && i >= 700) break
            val seed = samples[i+1]
            val speed = .16f+samples[i+2]*.5f
            val bright = samples[i+3]
            val hue = samples[i+4]
            val p = (seed+speed*max(u,0f))%1f
            val r = if (early) hue*156f else
                (210+745*p)*EclipseMotion.smooth(u/(.41f+.62f*seed))*end
            val alpha = if (early) on*bright else power*EclipseMotion.smooth(p/.1f)*
                EclipseMotion.smooth((1-p)/.3f)*EclipseMotion.smooth((r-ring)/33f)*bright*bright
            if (alpha < .035f) continue
            val a = samples[i]*6.283f+u*speed+.7f*sin(u*1.1f+seed*3)+1.5f*(1-end)
            val x = r*cos(a)
            val y = if (early) head+seed*hh else r*sin(a)
            val bucket = (i%3)*6+(alpha*6).toInt().coerceIn(0,5)
            val j = counts[bucket]
            val points = lines[bucket]
            points[j] = x
            points[j+1] = y
            val delta = (u-.38f)/.3f
            val len = 1+bright*3+45/(1+delta*delta)+28*(1-end)
            points[j+2] = if (early) x else (r-len)*cos(a-len*.0025f)
            points[j+3] = if (early) y+12f else (r-len)*sin(a-len*.0025f)
            counts[bucket] += 4
        }
        for (i in lines.indices) if (counts[i] > 0) {
            paint.color = colors[i/6]
            paint.alpha = 16+33*(i%6)
            c.drawLines(lines[i],0,counts[i],paint)
        }
    }
}
