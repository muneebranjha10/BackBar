package com.backbar.crystal.ui.components

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Rect
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Path
import android.graphics.PathMeasure
import android.graphics.RectF
import android.os.SystemClock
import android.view.View
import com.faceid.animation.FaceGlyph
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.sin

/**
 * Video-inspired scan presentation around the unmodified supplied FaceGlyph.
 * No biometric decisions here: only the adapter may call confirmed().
 * The settings preview calls it explicitly in a labeled visual-only demo.
 */
internal class FaceScanPanel(context: Context) : View(context) {
    companion object {
        const val SIDE_DP = 58f
        const val SUCCESS_MS = 5100L
        private const val LAST_FRAME = 153
        private const val LAST_SCAN_FRAME = 138
        private const val CELL = 192
        private const val COLS = 12
        private const val ASSET = "face_scan_reference.webp"
        private var sharedAtlas: Bitmap? = null
        private var attempted = false

        @Synchronized private fun atlas(context: Context): Bitmap? {
            if (!attempted) {
                attempted = true
                sharedAtlas = runCatching {
                    val module = if (context.packageName == "com.backbar.crystal") context
                        else context.createPackageContext("com.backbar.crystal", 0)
                    module.assets.open(ASSET).use { input ->
                        BitmapFactory.decodeStream(input, null, BitmapFactory.Options().apply {
                            inScaled = false
                            inPreferredConfig = Bitmap.Config.ARGB_8888
                        })?.takeIf { it.width == 2304 && it.height == 2496 }
                    }
                }.getOrNull()
            }
            return sharedAtlas
        }
        private const val GREEN = 0xFF91F28F.toInt()
    }
    private val glyph = FaceGlyph()
    private val reference = atlas(context)
    val hasReferenceFrames: Boolean get() = reference != null
    private val sourceRect = Rect()
    private val destRect = RectF()
    private val mask = Path()
    private val imagePaint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
    private var successStartFrame = 0
    private val fill = Paint(Paint.ANTI_ALIAS_FLAG)
    private val stroke = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeCap = Paint.Cap.ROUND
        strokeJoin = Paint.Join.ROUND
    }
    private val rect = RectF()
    private val ring = Path()
    private val tick = Path().apply { moveTo(-13f, 0f); lineTo(-3f, 10f); lineTo(15f, -13f) }
    private val tickMeasure = PathMeasure(tick, false)
    private val tickPart = Path()
    private var scanAt = 0L
    private var successAt = 0L
    private var successMix = 0f
    private var successAngle = 0f
    private var scanning = false
    private val reducedMotion get() = !android.animation.ValueAnimator.areAnimatorsEnabled()

    init {
        isClickable = false
        isFocusable = false
        importantForAccessibility = IMPORTANT_FOR_ACCESSIBILITY_NO
    }

    fun begin() {
        scanAt = SystemClock.uptimeMillis()
        successAt = 0L
        successStartFrame = 0
        scanning = true
        invalidate()
    }

    fun confirmed() {
        if (successAt != 0L) return
        val now = SystemClock.uptimeMillis()
        if (scanAt == 0L) scanAt = now
        val elapsed = (now - scanAt).coerceAtLeast(0)
        successStartFrame = ((elapsed * 30L / 1000L).toInt()).coerceIn(0, LAST_SCAN_FRAME)
        successMix = smooth(((elapsed - 1700f) / 500f).coerceIn(0f, 1f))
        successAngle = elapsed * .006f
        successAt = now
        scanning = false
        invalidate()
    }

    fun reset() {
        scanning = false
        scanAt = 0L
        successAt = 0L
        successStartFrame = 0
        invalidate()
    }

    fun remainingSuccessMs(): Long = if (reference == null) 3200L else
        ((LAST_FRAME - successStartFrame) * 1000L / 30L).coerceAtLeast(0L)

    // The atlas is cropped from the uploaded 30 fps video, with no surrounding
    // status bar or app UI. The only path that can enter checkmark frames is confirmed().
    private fun drawReference(canvas: Canvas, side: Float): Boolean {
        val bitmap = reference ?: return false
        val now = SystemClock.uptimeMillis()
        val success = successAt != 0L
        val frame = when {
            reducedMotion -> if (success) LAST_FRAME else 0
            success -> (successStartFrame + ((now - successAt).coerceAtLeast(0L) * 30L / 1000L).toInt())
                .coerceIn(0, LAST_FRAME)
            scanning -> (((now - scanAt).coerceAtLeast(0L) * 30L / 1000L).toInt())
                .coerceIn(0, LAST_SCAN_FRAME)
            else -> 0
        }
        val x = (frame % COLS) * CELL
        val y = (frame / COLS) * CELL
        sourceRect.set(x, y, x + CELL, y + CELL)
        destRect.set((width - side) / 2f, (height - side) / 2f,
            (width + side) / 2f, (height + side) / 2f)
        mask.rewind()
        mask.addRoundRect(destRect, side * .26f, side * .26f, Path.Direction.CW)
        val saved = canvas.save()
        try {
            canvas.clipPath(mask)
            canvas.drawBitmap(bitmap, sourceRect, destRect, imagePaint)
        } finally { canvas.restoreToCount(saved) }
        if (!reducedMotion && (scanning && frame < LAST_SCAN_FRAME || success && frame < LAST_FRAME)) {
            postInvalidateOnAnimation()
        }
        return true
    }

    private fun smooth(x: Float): Float {
        val t = x.coerceIn(0f, 1f)
        return t * t * (3f - 2f * t)
    }
    private fun opacity(value: Float) = (255f * value.coerceIn(0f, 1f)).toInt()

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        val side = minOf(width, height).toFloat()
        if (side <= 0f) return
        if (drawReference(canvas, side)) return
        val save = canvas.save()
        canvas.translate(width / 2f, height / 2f)
        canvas.scale(side / 100f, side / 100f)
        rect.set(-48f, -48f, 48f, 48f)
        fill.color = Color.BLACK
        canvas.drawRoundRect(rect, 27f, 27f, fill)
        stroke.color = 0xFF102519.toInt()
        stroke.strokeWidth = .7f
        canvas.drawRoundRect(rect, 27f, 27f, stroke)

        val now = SystemClock.uptimeMillis()
        val elapsed = if (scanAt != 0L) (now - scanAt).coerceAtLeast(0) else 0L
        val success = successAt != 0L
        val sinceSuccess = if (success) (now - successAt).coerceAtLeast(0) else 0L
        val settle = if (success) smooth(sinceSuccess / 2100f) else smooth((elapsed - 3500f) / 600f)
        val mix = when {
            reducedMotion -> if (success) 1f else 0f
            success -> successMix + (1f - successMix) * smooth(sinceSuccess / 500f)
            scanning -> smooth((elapsed - 1700f) / 500f)
            else -> 0f
        }
        if (mix < 1f) {
            val pulse = if (scanning && !reducedMotion) .69f + .31f * cos(elapsed * .010f) else 1f
            val a = opacity((1f - mix) * pulse)
            val faceSave = canvas.saveLayerAlpha(-30f, -30f, 30f, 30f, a)
            val size = 46f * (1f - .10f * mix)
            canvas.translate(-size / 2f, -size / 2f)
            canvas.scale(size / FaceGlyph.CANVAS_SIZE, size / FaceGlyph.CANVAS_SIZE)
            glyph.draw(canvas, 0f, -5f)
            canvas.restoreToCount(faceSave)
        }
        if (mix > 0f) {
            val angle = if (success) successAngle + sinceSuccess * .006f * (1f - settle) else elapsed * .006f
            val orbit = if (reducedMotion) 0f else (1f - settle) * smooth((mix - .25f) / .75f)
            // Project a rotating tilted 3D ring onto the canvas. Layered strokes
            // give the soft luminous trail without screenshot capture or blur allocations.
            if (orbit > .01f) {
                for (trail in 4 downTo 0) {
                    val time = angle - trail * .16f
                    projectedRing(time, orbit, ring)
                    stroke.color = GREEN
                    stroke.strokeWidth = 2f + trail * 2.1f
                    stroke.alpha = opacity(mix * orbit * if (trail == 0) .92f else .11f)
                    canvas.drawPath(ring, stroke)
                }
                projectedRing(angle + 1.05f, orbit * .85f, ring)
                stroke.color = GREEN
                stroke.strokeWidth = 1.5f
                stroke.alpha = opacity(.34f * mix * orbit)
                canvas.drawPath(ring, stroke)
            }
            stroke.color = GREEN
            stroke.strokeWidth = 2.5f
            stroke.alpha = opacity(mix * (1f - orbit * .82f))
            canvas.drawCircle(0f, 0f, 22f, stroke)

            // Only explicit confirmed state draws a check inside the settled circle.
            if (success) {
                val progress = if (reducedMotion) 1f else smooth((sinceSuccess - 2700f) / 480f)
                if (progress > 0f) {
                    tickPart.rewind()
                    tickMeasure.getSegment(0f, tickMeasure.length * progress, tickPart, true)
                    val saved = canvas.save()
                    canvas.scale(.75f, .75f)
                    stroke.color = GREEN
                    stroke.strokeWidth = 3.6f
                    stroke.alpha = opacity(progress)
                    canvas.drawPath(tickPart, stroke)
                    canvas.restoreToCount(saved)
                }
            }
        }
        canvas.restoreToCount(save)
        if (!reducedMotion && (scanning || success && sinceSuccess < SUCCESS_MS)) postInvalidateOnAnimation()
    }

    private fun projectedRing(angle: Float, amount: Float, target: Path) {
        target.rewind()
        val tilt = .18f + .72f * abs(cos(angle))
        val flat = 1f - amount * (1f - tilt)
        val rotation = angle * .72f
        val cr = cos(rotation)
        val sr = sin(rotation)
        for (i in 0..64) {
            val a = (i * 2.0 * PI / 64).toFloat()
            val x = 22f * cos(a)
            val y = 22f * flat * sin(a)
            val px = x * cr - y * sr
            val py = x * sr + y * cr
            if (i == 0) target.moveTo(px, py) else target.lineTo(px, py)
        }
        target.close()
    }

    override fun onDetachedFromWindow() {
        reset()
        super.onDetachedFromWindow()
    }
}
