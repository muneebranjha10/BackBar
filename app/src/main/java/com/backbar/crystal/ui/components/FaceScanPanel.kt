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
 * Playback of the supplied 30 fps dark Face ID reference video.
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
    private var successStartFrame = 0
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
        successStartFrame = 0
        scanning = true
        invalidate()
    }

    fun confirmed() {
        if (!hasReferenceFrames || successAt != 0L) return
        val now = SystemClock.uptimeMillis()
        successStartFrame = if (scanning) frameAt(now - scanAt).coerceIn(0, LAST_SCAN_FRAME) else 0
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

    private fun frameAt(elapsed: Long): Int =
        ((elapsed.coerceAtLeast(0L) * FPS / 1000L).coerceAtMost(LAST_FRAME.toLong())).toInt()

    fun remainingSuccessMs(): Long = if (!hasReferenceFrames || reducedMotion) 0L else
        ((LAST_FRAME - successStartFrame) * 1000L + FPS - 1L) / FPS

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        val bitmap = reference ?: return
        val side = minOf(width, height).toFloat()
        if (side <= 0f) return
        val now = SystemClock.uptimeMillis()
        val success = successAt != 0L
        val frame = when {
            reducedMotion -> if (success) LAST_FRAME else 0
            success -> (successStartFrame + frameAt(now - successAt)).coerceIn(0, LAST_FRAME)
            scanning -> frameAt(now - scanAt).coerceIn(0, LAST_SCAN_FRAME)
            else -> 0
        }
        val x = (frame % COLS) * CELL
        val y = (frame / COLS) * CELL
        sourceRect.set(x, y, x + CELL, y + CELL)
        destRect.set((width - side) / 2f, (height - side) / 2f,
            (width + side) / 2f, (height + side) / 2f)
        // The panel's rounded silhouette is present in the source pixels;
        // clip away the surrounding app background outside that silhouette.
        mask.rewind()
        mask.addRoundRect(destRect, side * .26f, side * .26f, Path.Direction.CW)
        val saved = canvas.save()
        try {
            canvas.clipPath(mask)
            canvas.drawBitmap(bitmap, sourceRect, destRect, imagePaint)
        } finally { canvas.restoreToCount(saved) }
        if (!reducedMotion && (scanning && frame < LAST_SCAN_FRAME ||
                    success && frame < LAST_FRAME)) postInvalidateOnAnimation()
    }

    override fun onDetachedFromWindow() {
        reset()
        super.onDetachedFromWindow()
    }
}
