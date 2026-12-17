package com.backbar.crystal.charging

import android.content.Context
import android.content.res.AssetManager
import android.graphics.*
import android.media.AudioAttributes
import android.media.AudioManager
import android.media.MediaPlayer
import android.view.*
import android.widget.FrameLayout
import kotlin.math.max

/** One decoder and one audio clock for both the demo and the live version. */
@android.annotation.SuppressLint("ViewConstructor") // Programmatic only, requires module assets.
internal class EclipseView(
    context: Context, private val assetsSource: AssetManager,
    private val level: Int?, private val finish: () -> Unit
) : FrameLayout(context), TextureView.SurfaceTextureListener {
    private val video = TextureView(context)
    private var player: MediaPlayer? = null
    private var surface: Surface? = null
    private var closed = false
    private val timeout = Runnable { stop() }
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
    private var time = 0f

    init {
        importantForAccessibility = IMPORTANT_FOR_ACCESSIBILITY_NO_HIDE_DESCENDANTS
        video.surfaceTextureListener = this
        // Keep the TextureView eligible for drawing while its first frame is prepared.
        video.alpha = .005f
        addView(video, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT, Gravity.CENTER))
    }

    override fun onAttachedToWindow() {
        super.onAttachedToWindow()
        postDelayed(timeout, 8500)
    }

    override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) {
        super.onSizeChanged(w,h,oldw,oldh)
        val factor = max(w / 720f, h / 1560f)
        video.scaleX = factor * 720 / w.coerceAtLeast(1)
        video.scaleY = factor * 1560 / h.coerceAtLeast(1)
    }

    override fun onSurfaceTextureAvailable(texture: SurfaceTexture, width: Int, height: Int) {
        if (closed) return
        runCatching {
            val mp = MediaPlayer()
            player = mp
            surface = Surface(texture)
            mp.setSurface(surface)
            mp.setAudioAttributes(AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_ASSISTANCE_SONIFICATION)
                .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION).build())
            val audio = context.getSystemService(AudioManager::class.java)
            if (audio?.ringerMode != AudioManager.RINGER_MODE_NORMAL || audio.mode != AudioManager.MODE_NORMAL)
                mp.setVolume(0f,0f)
            val file = if (level == null) "LiquidBar-Eclipse.mp4" else "eclipse.mp4"
            assetsSource.openFd("eclipse/$file").use { mp.setDataSource(it.fileDescriptor, it.startOffset, it.length) }
            mp.setOnErrorListener { _, _, _ -> stop(); true }
            mp.setOnCompletionListener { stop() }
            mp.setOnPreparedListener { if (!closed) runCatching { it.start() }.onFailure { stop() } }
            mp.prepareAsync()
        }.onFailure { stop() }
    }

    override fun onSurfaceTextureUpdated(texture: SurfaceTexture) {
        val mp = player ?: return
        time = runCatching { mp.currentPosition / 1000f }.getOrDefault(time)
        // Crossfade the render into the actual keyguard without a black first frame.
        video.alpha = if (level == null) 1f else
            (EclipseMotion.smooth(time / .34f) * EclipseMotion.smooth((6f - time) / .48f)).coerceAtLeast(.005f)
        if (level != null) invalidate()
    }

    override fun dispatchDraw(canvas: Canvas) {
        super.dispatchDraw(canvas)
        val pct = level ?: return
        val radius = EclipseMotion.radius(time)
        if (radius < 1f) return
        val save = canvas.save()
        val scale = max(width / 720f, height / 1560f)
        canvas.translate(width / 2f, height / 2f)
        canvas.scale(scale,scale)
        val sweep = EclipseMotion.sweep(time, pct)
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
        if (opacity > 0) {
            val s = 1f / (1 + .22f * (1 - opacity))
            canvas.scale(s,s)
            paint.alpha = (255 * opacity).toInt()
            canvas.drawPath(bolt,paint)
            paint.textSize = 115f
            canvas.drawText(label,0f, -14f - (paint.ascent()+paint.descent())/2,paint)
            paint.textSize = 20f
            canvas.drawText(if (pct == 100) "Fully charged" else "Charging",0f,
                67f - (paint.ascent()+paint.descent())/2,paint)
        }
        canvas.restoreToCount(save)
    }

    override fun onSurfaceTextureSizeChanged(texture: SurfaceTexture, width: Int, height: Int) = Unit
    override fun onSurfaceTextureDestroyed(texture: SurfaceTexture): Boolean { post { stop() }; return true }
    override fun onWindowVisibilityChanged(visibility: Int) {
        super.onWindowVisibilityChanged(visibility)
        if (visibility != VISIBLE && player != null) stop()
    }

    override fun onDetachedFromWindow() {
        super.onDetachedFromWindow()
        stop()
    }

    fun stop() {
        if (closed) return
        closed = true
        removeCallbacks(timeout)
        runCatching { player?.release() }
        player = null
        runCatching { surface?.release() }
        surface = null
        postOnMain(finish)
    }

    companion object {
        private fun postOnMain(action: () -> Unit) {
            android.os.Handler(android.os.Looper.getMainLooper()).post { runCatching { action() } }
        }
        fun preview(root: ViewGroup): Boolean = runCatching {
            if (root.width >= root.height || !root.isHardwareAccelerated) return false
            if (root.findViewWithTag<View>("LiquidBarEclipse") != null) return true
            lateinit var clip: EclipseView
            clip = EclipseView(root.context, root.context.assets, null) { root.removeView(clip) }
            clip.tag = "LiquidBarEclipse"
            clip.setOnClickListener { clip.stop() }
            root.addView(clip, LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT)
            true
        }.getOrDefault(false)
    }
}
