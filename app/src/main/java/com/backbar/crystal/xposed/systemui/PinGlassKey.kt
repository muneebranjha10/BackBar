package com.backbar.crystal.xposed.systemui

import android.graphics.Canvas
import android.graphics.ColorFilter
import android.graphics.LinearGradient
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.PixelFormat
import android.graphics.RadialGradient
import android.graphics.Rect
import android.graphics.Shader
import android.graphics.drawable.Drawable
import android.view.View
import com.backbar.crystal.xposed.report.HookReporter
import kotlin.math.roundToInt

/** Entire number-key material. Draw behind the system's digit, with no
 * second stock disk, duplicated ripple, touch handler or input overlay. */
internal class PinGlassKey(
    private val owner: View, private val optics: LockGlass, private val deleting: Boolean,
    private val ios: Boolean = false, private val nativePad: Boolean = false
) : Drawable() {
    private val sweep = Matrix()
    private val edge = Paint(Paint.ANTI_ALIAS_FLAG)
    private val reflection = Paint(Paint.ANTI_ALIAS_FLAG)
    private val pool = Paint(Paint.ANTI_ALIAS_FLAG)
    private val halo = Paint(Paint.ANTI_ALIAS_FLAG)
    private val contrast = Paint(Paint.ANTI_ALIAS_FLAG)
    private val inkBed = Paint(Paint.ANTI_ALIAS_FLAG)
    private val tint = Paint(Paint.ANTI_ALIAS_FLAG)
    private var tinted = false
    // Keep dark OEM digits legible on a bright native theme. No label text is read.
    private fun usesDarkInk(): Boolean {
        if (!nativePad) return false
        val group = owner as? android.view.ViewGroup ?: return false
        for (i in 0 until group.childCount) {
            val label = group.getChildAt(i) as? android.widget.TextView ?: continue
            if (label.isShown) return android.graphics.Color.luminance(label.currentTextColor) < .36f
        }
        return false
    }
    private var darkInk = usesDarkInk()
    private val body = Paint(Paint.ANTI_ALIAS_FLAG)
    private val sheen = Paint(Paint.ANTI_ALIAS_FLAG)
    private val light = Paint(Paint.ANTI_ALIAS_FLAG)
    private val rim = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE }
    private var glow = 0f
    private var opacity = 255
    val hasLens get() = reported == "glasmio" || reported == "live" || reported == "canvas"
    private var reported = ""
    private var radius = 0f
    private var flash = false

    override fun isStateful() = !deleting
    override fun onStateChange(state: IntArray): Boolean {
        // Latch a visual pulse if DOWN and UP fit between adjacent draws.
        if (deleting || !state.contains(android.R.attr.state_pressed)) return false
        flash = true
        invalidateSelf()
        return true
    }

    fun consumeFlash(): Boolean {
        val pending = flash
        flash = false
        return pending
    }

    override fun onBoundsChange(bounds: Rect) {
        val d = minOf(bounds.width(), bounds.height()).toFloat()
        rim.strokeWidth = (d * (3.2f / 203f)).coerceAtLeast(1f)
        radius = if (deleting) d * .36f else (d * .5f - 1f).coerceAtLeast(0f)
        if (radius <= 0f) return
        val x = bounds.exactCenterX()
        val y = bounds.exactCenterY()
        // The highlight and internal shadow remain visible on a solid color,
        // with a cached wallpaper and when the system has no shareable texture.
        pool.shader = RadialGradient(x-radius*.26f,y-radius*.56f,radius*1.52f,
            intArrayOf(0x71ffffff,0x24f7faff,0x0905132c,0x380d1422,0x4abde6ff),
            floatArrayOf(0f,.26f,.58f,.80f,1f), Shader.TileMode.CLAMP)
        halo.shader = RadialGradient(x+radius*.17f,y+radius*.95f,radius*.92f,
            intArrayOf(0x79e8faff,0x2dc3deff,0x00d0edff),
            floatArrayOf(0f,.34f,1f), Shader.TileMode.CLAMP)
        edge.shader = RadialGradient(x, y, radius,
            intArrayOf(0x00000000, 0x02000000, 0x290b0c1a, 0x36dae8ff, 0x82ffffff.toInt()),
            floatArrayOf(0f,.65f,.875f,.976f,1f), Shader.TileMode.CLAMP)
        contrast.shader = LinearGradient(x-radius*.54f,y-radius,x+radius*.42f,y+radius,
            if (darkInk) intArrayOf(0xccffffff.toInt(),0x86ffffff.toInt(),0x9fe5eeff.toInt(),0x61ffffff)
            else intArrayOf(0x5cffffff,0x15101a2a,0x36050b18,0x40f0e2ff),
            floatArrayOf(0f,.30f,.73f,1f), Shader.TileMode.CLAMP)
        // Shade only the white numeral and legend area. Leave the
        // refracted edge and specular highlight clear.
        if (!ios && !darkInk) inkBed.shader = RadialGradient(x, y, radius,
                intArrayOf(0xA2081521.toInt(), 0x9E081521.toInt(), 0x00081521),
                floatArrayOf(0f, .64f, .96f), Shader.TileMode.CLAMP)
        if (ios) {
            // Let the real wallpaper show through when the bitmap is unavailable.
            reflection.shader = RadialGradient(x, y, radius,
                intArrayOf(0x42F5F8FF, 0x39F5F8FF, 0x2CE6F1FF, 0x40525D6A),
                floatArrayOf(0f,.62f,.84f,1f), Shader.TileMode.CLAMP)
            rim.strokeWidth = (d * .009f).coerceAtLeast(1.5f)
            body.shader = RadialGradient(x, y, radius,
                intArrayOf(0x0CFFFFFF, 0x10FFFFFF, 0x17FFFFFF, 0x30FFFFFF),
                floatArrayOf(0f, .72f, .93f, 1f), Shader.TileMode.CLAMP)
            rim.shader = LinearGradient(x, y-radius, x+radius*.12f, y+radius,
                intArrayOf(0xEBFFFFFF.toInt(), 0x48FFFFFF, 0x10FFFFFF, 0x30FFFFFF, 0xF5FFFFFF.toInt()),
                floatArrayOf(0f, .19f, .46f, .7f, 1f), Shader.TileMode.CLAMP)
            sheen.shader = LinearGradient(x, y-radius, x, y+radius,
                intArrayOf(0x23FFFFFF, 0x02FFFFFF, 0x00000000, 0x17000000),
                floatArrayOf(0f, .22f, .56f, 1f), Shader.TileMode.CLAMP)
            light.shader = RadialGradient(x - radius*.21f, y - radius*.32f, radius*1.35f,
                intArrayOf(0x58FFFFFF, 0x26FFFFFF, 0x09FFFFFF), null, Shader.TileMode.CLAMP)
            return
        }
        body.shader = RadialGradient(x, y, radius,
            intArrayOf(0x21FFFFFF, 0x25FFFFFF, 0x2DFFFFFF, 0x36FFFFFF),
            floatArrayOf(0f, .58f, .91f, 1f), Shader.TileMode.CLAMP)
        sheen.shader = LinearGradient(x-radius*.55f, y-radius, x+radius*.48f, y+radius,
            intArrayOf(0x2EFFFFFF, 0x06FFFFFF, 0x00FFFFFF, 0x02FFFFFF, 0x18FFFFFF),
            floatArrayOf(0f, .17f, .38f, .78f, 1f), Shader.TileMode.CLAMP)
        rim.shader = LinearGradient(x-radius, y-radius*.92f, x+radius*.24f, y+radius*1.08f,
            intArrayOf(0x6EFFFFFF, 0xA4FFFFFF.toInt(), 0x68FFFFFF, 0x57FFFFFF, 0x93FFFFFF.toInt()),
            floatArrayOf(0f, .14f, .35f, .68f, 1f), Shader.TileMode.CLAMP)
        // Concentrate light inside the moving edge, away from the digit.
        light.shader = RadialGradient(x, y, radius,
            intArrayOf(0x80FFFFFF.toInt(), 0x9CFFFFFF.toInt(), 0xBDFFFFFF.toInt(), 0xF1FFFFFF.toInt()),
            floatArrayOf(0f, .56f, .86f, 1f), Shader.TileMode.CLAMP)
    }

    fun illuminate(value: Float) {
        val next = if (ios) value.coerceIn(0f, 1f) else CrystalLight.intensity(value)
        if (glow == next) return
        glow = next
        invalidateSelf()
    }

    // When Samsung owns layout or motion, deform the background in its
    // existing bounds. The native digit and its touch target stay fixed.
    var localPress = false
    var growth = IosPin.GROWTH
    private val expansion get() = IosPin.expansion(localScale, growth)
    private var localScale = 1f
    fun lensScale(scale: Float) {
        if (localScale == scale) return
        localScale = scale
        invalidateSelf()
    }
    override fun draw(canvas: Canvas) {
        if (ios && !deleting && (nativePad || growth < IosPin.GROWTH)) {
            // Reserve room only on a native pad or a compressed grid. If
            // Samsung takes over a fitted key mid-tap, keep its resting size
            // unchanged and let the optical pulse continue independently.
            val save = canvas.save()
            val size = if (nativePad)
                (localScale / (1f + growth)).coerceIn(.78f,1f)
            else 1f - (IosPin.GROWTH - growth) / 1.20f * (1f - expansion)
            try {
                canvas.scale(size, size, bounds.exactCenterX(), bounds.exactCenterY())
                drawKey(canvas)
            } finally { canvas.restoreToCount(save) }
            return
        }
        if (ios || !localPress || glow <= 0f) return drawKey(canvas)
        val save = canvas.save()
        try {
            canvas.scale(1f - .065f * glow, 1f - .11f * glow,
                bounds.exactCenterX(), bounds.exactCenterY())
            drawKey(canvas)
        } finally { canvas.restoreToCount(save) }
    }

    private fun drawKey(canvas: Canvas) {
        if (nativePad && darkInk != usesDarkInk()) {
            darkInk = !darkInk
            onBoundsChange(bounds)
        }
        if (radius < 1f || opacity <= 0 || deleting && glow <= 0f) return
        val cx = bounds.exactCenterX()
        val cy = bounds.exactCenterY()
        if (!deleting) {
            optics.key(canvas, owner, cx, cy, radius, glow, ios, opacity / 255f, expansion)
            val lens = optics.lensDrawn
            val color = if (!lens) IosNotificationCards.colorFor(owner) else null
            tinted = color != null
            if (color != null) {
                tint.color = color
                tint.alpha = (opacity * .33f).roundToInt()
                canvas.drawCircle(cx, cy, radius, tint)
            }
            if (ios) {
                if (!lens || optics.material == "canvas") {
                    reflection.alpha = opacity
                    canvas.drawCircle(cx, cy, radius, reflection)
                }
                if (glow > 0f) {
                    sweep.setTranslate(glow * radius * .55f, glow * radius * .24f)
                    pool.shader?.setLocalMatrix(sweep)
                    pool.alpha = (opacity * glow * .17f).roundToInt()
                    canvas.drawCircle(cx, cy, radius, pool)
                }
                if (darkInk) {
                    contrast.alpha = opacity
                    canvas.drawCircle(cx, cy, radius, contrast)
                }
                val base = if (lens && optics.material != "canvas") .32f else .77f
                rim.alpha = (opacity * (base + .20f * glow)).roundToInt()
                canvas.drawCircle(cx, cy, radius - rim.strokeWidth*.5f, rim)
                reportDrawn()
                return
            }
            // The Clear shader already draws its face, shadow and rim.
            // Reserve the heavier painted layers for compatibility mode.
            if (lens && optics.material != "canvas") {
                // Retain a visible curved reflection even when the static
                // image contains very little local contrast at a given key.
                sweep.setTranslate(glow*radius*.36f,glow*radius*.16f)
                pool.shader?.setLocalMatrix(sweep)
                if (darkInk) {
                    contrast.alpha = (opacity*.76f).roundToInt()
                    canvas.drawCircle(cx,cy,radius,contrast)
                }
                pool.alpha = (opacity*(.10f+.36f*glow)).roundToInt()
                canvas.drawCircle(cx,cy,radius,pool)
                edge.alpha = (opacity*.14f).roundToInt()
                canvas.drawCircle(cx,cy,radius,edge)
                // The shader now sets the legend luminance without a second dark disk.
                rim.alpha = (opacity * (.46f + .48f * glow)).roundToInt()
                canvas.drawCircle(cx, cy, radius - rim.strokeWidth*.5f, rim)
                reportDrawn()
                return
            }
            // Maintain a curved, moving reflection even on a flat wallpaper
            // or when the lock wallpaper is protected. No synthetic image.
            sweep.setTranslate(glow*radius*.36f,glow*radius*.16f)
            pool.shader?.setLocalMatrix(sweep)
            pool.alpha = (opacity*(if (lens) .29f else .55f)).roundToInt()
            canvas.drawCircle(cx,cy,radius,pool)
            sweep.setTranslate(-glow*radius*.29f,-glow*radius*.11f)
            halo.shader?.setLocalMatrix(sweep)
            halo.alpha = (opacity*(if (lens) .38f else .53f)).roundToInt()
            canvas.drawCircle(cx,cy,radius,halo)
            contrast.alpha = (opacity * (if (darkInk || !lens) 1f else .62f)).roundToInt()
            canvas.drawCircle(cx, cy, radius, contrast)
            edge.alpha = (opacity * (if (lens) .81f else 1f)).roundToInt()
            canvas.drawCircle(cx, cy, radius, edge)
            if (!darkInk) {
                inkBed.alpha = (opacity * .62f).roundToInt()
                canvas.drawCircle(cx, cy, radius, inkBed)
            }
            body.alpha = if (lens) opacity / 4 else opacity / 2
            canvas.drawCircle(cx, cy, radius, body)
            sweep.setTranslate(glow * radius * .68f, -glow * radius * .2f)
            sheen.shader?.setLocalMatrix(sweep)
            sheen.alpha = opacity / 2
            canvas.drawCircle(cx, cy, radius, sheen)
        }
        // Glass transmission already supplies most of the pressed exposure.
        if (glow > 0f) {
            light.alpha = (opacity * glow * (if (deleting) .68f else if (optics.lensDrawn) .26f else .33f)).roundToInt()
            canvas.drawCircle(cx, cy, radius, light)
        }
        sweep.setTranslate(glow * radius * .34f, if (ios) glow * radius * .10f else 0f)
        if (!ios) rim.shader?.setLocalMatrix(sweep)
        rim.alpha = when {
            deleting -> (opacity * glow).roundToInt()
            ios -> (opacity * (.85f + .15f * glow)).roundToInt()
            else -> opacity
        }
        canvas.drawCircle(cx, cy, radius - rim.strokeWidth*.5f, rim)
        reportDrawn()
    }

    private fun reportDrawn() {
        val mode = if (tinted) "tinted" else optics.material
        if (!deleting && reported != mode) {
            reported = mode
            HookReporter.pinSurfaceDrawn(reported)
        }
    }

    override fun setAlpha(alpha: Int) { opacity = alpha.coerceIn(0,255); invalidateSelf() }
    override fun getAlpha() = opacity
    override fun setColorFilter(filter: ColorFilter?) { body.colorFilter = filter; invalidateSelf() }
    @Deprecated("Deprecated in Android")
    override fun getOpacity() = PixelFormat.TRANSLUCENT
}
