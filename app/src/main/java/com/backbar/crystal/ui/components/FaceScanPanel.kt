package com.backbar.crystal.ui.components

import android.animation.ValueAnimator
import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Path
import android.graphics.Rect
import android.graphics.RectF
import android.os.SystemClock
import android.util.Log
import android.view.View
import com.backbar.crystal.data.source.FaceReferenceAsset
import com.backbar.crystal.data.source.PrefsContract

/**
 * Display-synchronized playback of the supplied 30 fps reference, with 120 Hz frame blending.
 *
 * No procedural replacement: the cropped lossless atlas preserves the source
 * panel, green glow, face morph, ring rotation and circled check. The native
 * authentication adapter is the only lockscreen caller of confirmed().
 */
internal class FaceScanPanel(context: Context) : View(context) {
    companion object {
        const val SIDE_DP = 58f
        private const val LAST_FRAME = 158
        private const val LAST_SCAN_FRAME = 138 // Frame 139 is the first check pixel.
        private const val FPS = 30L
        private const val TARGET_REFRESH = 120f
        private const val CELL = 192
        private const val COLS = 12
        private const val ROWS = 14
        private const val ASSET = "face_scan_reference.webp"
        private var sharedAtlas: Bitmap? = null
        private var lastAttempt = -10000L

        @Synchronized
        private fun atlas(context: Context): Bitmap? {
            sharedAtlas?.let { return it }
            val now = SystemClock.uptimeMillis()
            if (now - lastAttempt < 1500L) return null
            lastAttempt = now
            val bytes = runCatching {
                val module = if (context.packageName == "com.backbar.crystal") context
                    else context.createPackageContext("com.backbar.crystal", 0)
                module.assets.open(ASSET).use(FaceReferenceAsset::readVerified)
            }.getOrNull() ?: runCatching {
                if (context.packageName == "com.backbar.crystal")
                    FaceReferenceAsset.file(context).inputStream().use(FaceReferenceAsset::readVerified)
                else context.contentResolver.openInputStream(PrefsContract.FACE_REFERENCE_URI)
                    ?.use(FaceReferenceAsset::readVerified)
            }.getOrNull()
            if (bytes != null) {
                sharedAtlas = runCatching {
                    BitmapFactory.decodeByteArray(bytes, 0, bytes.size, BitmapFactory.Options().apply {
                        inScaled = false
                        inPreferredConfig = Bitmap.Config.ARGB_8888
                    })?.takeIf { it.width == COLS * CELL && it.height == ROWS * CELL }
                }.getOrNull()
            }
            if (sharedAtlas == null) Log.w("LiquidBarFace", "Import the verified reference in LiquidBar")
            return sharedAtlas
        }

        @Synchronized
        fun retryReference() { lastAttempt = -10000L }

    }

    private val reference = atlas(context)
    val hasReferenceFrames: Boolean get() = reference != null
    private val sourceRect = Rect()
    private val destRect = RectF()
    private val mask = Path()
    private val imagePaint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
    private var scanAt = 0L
    private var successAt = 0L
    private var successStartPosition = 0.0
    private var scanning = false
    private val reducedMotion get() = !ValueAnimator.areAnimatorsEnabled()

    init {
        isClickable = false
        isFocusable = false
        importantForAccessibility = IMPORTANT_FOR_ACCESSIBILITY_NO
    }

    fun begin() {
        if (!hasReferenceFrames) return
        scanAt = SystemClock.uptimeMillis()
        successAt = 0L
        successStartPosition = 0.0
        scanning = true
        invalidate()
    }

    fun confirmed() {
        if (!hasReferenceFrames || successAt != 0L) return
        val now = SystemClock.uptimeMillis()
        successStartPosition = if (scanning) positionAt(now - scanAt).coerceIn(0.0, LAST_SCAN_FRAME.toDouble()) else 0.0
        successAt = now
        scanning = false
        invalidate()
    }

    fun reset() {
        scanning = false
        scanAt = 0L
        successAt = 0L
        successStartPosition = 0.0
        invalidate()
    }

    private fun positionAt(elapsed: Long): Double =
        (elapsed.coerceAtLeast(0L) * FPS / 1000.0).coerceAtMost(LAST_FRAME.toDouble())

    fun remainingSuccessMs(): Long = if (!hasReferenceFrames || reducedMotion) 0L else
        kotlin.math.ceil((LAST_FRAME - successStartPosition) * 1000.0 / FPS).toLong()

    private fun drawFrame(canvas: Canvas, bitmap: Bitmap, frame: Int, alpha: Int) {
        val x = (frame % COLS) * CELL
        val y = (frame / COLS) * CELL
        sourceRect.set(x, y, x + CELL, y + CELL)
        imagePaint.alpha = alpha
        canvas.drawBitmap(bitmap, sourceRect, destRect, imagePaint)
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        val bitmap = reference ?: return
        val side = minOf(width, height).toFloat()
        if (side <= 0f) return
        val now = SystemClock.uptimeMillis()
        val success = successAt != 0L
        // Never sample (even partially) a confirmed-success frame before the
        // native authentication adapter confirms success.
        val limit = if (success) LAST_FRAME else LAST_SCAN_FRAME
        val position = when {
            reducedMotion -> if (success) LAST_FRAME.toDouble() else 0.0
            success -> (successStartPosition + positionAt(now - successAt)).coerceIn(0.0, LAST_FRAME.toDouble())
            scanning -> positionAt(now - scanAt).coerceIn(0.0, LAST_SCAN_FRAME.toDouble())
            else -> 0.0
        }
        val frame = position.toInt().coerceIn(0, limit)
        val next = (frame + 1).coerceAtMost(limit)
        val blend = ((position - frame) * 255.0 + .5).toInt().coerceIn(0, 255)
        val moving = !reducedMotion && (scanning || success) && position < limit
        // API 35+ view-local vote, not a forced global display setting.
        // Android may choose a lower refresh rate according to device policy.
        if (android.os.Build.VERSION.SDK_INT >= 35) {
            runCatching {
                setRequestedFrameRate(if (moving) TARGET_REFRESH else View.REQUESTED_FRAME_RATE_CATEGORY_DEFAULT)
            }
        }
        destRect.set((width - side) / 2f, (height - side) / 2f,
            (width + side) / 2f, (height + side) / 2f)
        mask.rewind()
        mask.addRoundRect(destRect, side * .26f, side * .26f, Path.Direction.CW)
        val saved = canvas.save()
        try {
            canvas.clipPath(mask)
            // Preserve all original source frames at their original timestamps.
            // Between them, blend on the GPU at display vsync. No extra atlas
            // allocations, no four-times speedup, no motion extrapolation.
            drawFrame(canvas, bitmap, frame, 255)
            if (next != frame && blend > 0) drawFrame(canvas, bitmap, next, blend)
        } finally {
            imagePaint.alpha = 255
            canvas.restoreToCount(saved)
        }
        if (moving) postInvalidateOnAnimation()
    }

    override fun onDetachedFromWindow() {
        reset()
        super.onDetachedFromWindow()
    }
}
