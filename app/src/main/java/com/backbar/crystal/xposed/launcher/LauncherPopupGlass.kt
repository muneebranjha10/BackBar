package com.backbar.crystal.xposed.launcher

import android.content.pm.ApplicationInfo
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.ColorFilter
import android.graphics.Matrix
import android.graphics.Outline
import android.graphics.Path
import android.graphics.PixelFormat
import android.graphics.Point
import android.graphics.Rect
import android.graphics.RectF
import android.graphics.drawable.Drawable
import android.view.View
import android.view.ViewGroup
import com.backbar.crystal.data.source.PrefKeys
import com.backbar.crystal.xposed.glass.BackdropFrame
import com.backbar.crystal.xposed.glass.LiquidGlassRenderer
import com.backbar.crystal.xposed.glass.LiquidGlassStyle
import com.backbar.crystal.xposed.hook.Guard
import com.backbar.crystal.xposed.hook.HookEnv
import com.backbar.crystal.xposed.hook.call
import com.backbar.crystal.xposed.hook.field
import com.backbar.crystal.xposed.hook.hookAllBefore
import com.backbar.crystal.xposed.prefs.ModulePrefs
import java.lang.ref.WeakReference
import java.util.concurrent.atomic.AtomicBoolean
import java.util.WeakHashMap
import kotlin.math.abs

/** Only the regular home/app-drawer QuickOption menu. No icon, child or animator hooks. */
object LauncherPopupGlass {
    const val PACKAGE = "com.sec.android.app.launcher"
    private const val POPUP = "com.honeyspace.ui.common.quickoption.QuickOptionPopup"
    private val started = AtomicBoolean(false)
    private val visible = WeakHashMap<View, Boolean>()

    fun claim() = started.compareAndSet(false, true)

    fun start(info: ApplicationInfo?) {
        ModulePrefs.init(HookEnv.module, info?.deviceProtectedDataDir)
        ModulePrefs.addListener { key ->
            if (key == null || key == PrefKeys.GLOBAL_GLASS_TINT || key == PrefKeys.ENABLED ||
                key == PrefKeys.LAUNCHER_POPUP) visible.keys.toList().forEach { it.invalidate() }
        }
        val hooks = HookEnv.findClass(POPUP).hookAllBefore("animateOpen") { chain ->
            val popup = chain.thisObject as? ViewGroup ?: return@hookAllBefore
            if (!enabled() || popup.isAttachedToWindow || popup.field("isPanelWindow") == true)
                return@hookAllBefore
            Guard.run("LauncherPopupGlass.prepare", Unit) {
                prepare(popup, chain.args.firstOrNull() as? View)
            }
        }
        HookEnv.log("LauncherPopupGlass: $hooks QuickOption animateOpen hooks")
    }

    private fun enabled() =
        ModulePrefs.boolean(PrefKeys.ENABLED, PrefKeys.DEFAULT_ENABLED) &&
            ModulePrefs.boolean(PrefKeys.LAUNCHER_POPUP, false)

    @Suppress("DEPRECATION")
    private fun prepare(popup: ViewGroup, screen: View?) {
        val target = popup.field("quickOptionContainer") as? View ?: return
        val current = target.background ?: return
        val background = if (current is CrystalBackground) current.stock else current
        val utils = popup.field("backgroundUtils") ?: return
        val host = screen ?: return
        val display = host.display ?: return
        if (display.displayId != 0 || !host.isAttachedToWindow) return
        val size = Point()
        display.getRealSize(size)
        if (size.x <= 0 || size.y <= 0 || size.x.toLong() * size.y > 16_000_000L) return

        // Samsung BackgroundUtils signature confirmed in QuickOptionBlurBackground.
        // Keep the final optional policy flag false; do not request any policy override.
        // Capture before animateOpen attaches the popup; no repeated screenshot or secure-layer override.
        val profile = ModulePrefs.float(PrefKeys.PERFORMANCE_MODE, 0f).toInt()
        val captureScale = when (profile) { 2, 3 -> .40f; 1 -> .60f; else -> .75f }
        val bitmap = utils.call("takeScreenshot", display.displayId, 1000, true,
            Rect(), (size.x * captureScale).toInt().coerceAtLeast(1),
            (size.y * captureScale).toInt().coerceAtLeast(1), false, 0, false) as? Bitmap ?: return
        if (bitmap.isRecycled || bitmap.width <= 0 || bitmap.height <= 0) return
        val sx = bitmap.width.toFloat() / size.x
        val sy = bitmap.height.toFloat() / size.y
        if (abs(sx - sy) > 0.015f || sx < 0.25f || sx > 2f) return
        val frame = BackdropFrame(bitmap, Rect(0, 0, size.x, size.y), sx)
        val wrapper = CrystalBackground(target, background, frame)
        target.background = wrapper
        visible[target] = true
        target.addOnAttachStateChangeListener(object : View.OnAttachStateChangeListener {
            override fun onViewAttachedToWindow(v: View) = Unit
            override fun onViewDetachedFromWindow(v: View) {
                v.removeOnAttachStateChangeListener(this)
                if (v.background === wrapper) v.background = background
                visible.remove(v)
                wrapper.release()
            }
        })
        // Native child content, arrow, clipping, touch and animations stay untouched.
        // The original drawable is still used whenever the GPU renderer cannot draw.
    }

    private class CrystalBackground(
        view: View,
        val stock: Drawable,
        private val frame: BackdropFrame
    ) : Drawable() {
        private val viewRef = WeakReference(view)
        private val renderer = LiquidGlassRenderer()
        private val path = Path()
        private val outline = Outline()
        private val local = Rect()
        private val rect = RectF()
        private val matrix = Matrix()
        private val point = FloatArray(4)
        private val location = IntArray(2)
        private val radii = FloatArray(4)
        private val material = LiquidGlassStyle(refraction = 0.46f, reflection = 1.6f, rim = 1.65f,
            shadow = 0.7f, crystal = true, edgeScale = 0.45f, rimWidthScale = 1.4f)
        private var drawAlpha = 255

        override fun draw(canvas: Canvas) {
            val view = viewRef.get()
            if (!enabled() || view == null || !canvas.isHardwareAccelerated ||
                !view.isAttachedToWindow || bounds.isEmpty || frame.bitmap.isRecycled) {
                stock.draw(canvas)
                return
            }
            val drawn = Guard.run("LauncherPopupGlass.draw", false) {
                val width = bounds.width().toFloat()
                val height = bounds.height().toFloat()
                if (width <= 0f || height <= 0f) return@run false
                outline.setEmpty()
                view.outlineProvider?.getOutline(view, outline)
                val radius = if (outline.getRect(local) && outline.radius >= 0f)
                    outline.radius else 24f * view.resources.displayMetrics.density
                val r = radius.coerceIn(0f, minOf(width, height) * .5f)
                radii.fill(r)
                matrix.reset()
                view.transformMatrixToGlobal(matrix)
                point[0] = bounds.left.toFloat()
                point[1] = bounds.top.toFloat()
                point[2] = bounds.right.toFloat()
                point[3] = bounds.bottom.toFloat()
                matrix.mapPoints(point)
                val scaleX = (point[2] - point[0]) / width
                val scaleY = (point[3] - point[1]) / height
                if (!scaleX.isFinite() || !scaleY.isFinite() || scaleX < .05f || scaleY < .05f)
                    return@run false
                view.getLocationOnScreen(location)
                val left = location[0] + bounds.left * scaleX
                val top = location[1] + bounds.top * scaleY
                if (left < 0 || top < 0 || left + width * scaleX > frame.screenRect.right + 1 ||
                    top + height * scaleY > frame.screenRect.bottom + 1) return@run false
                rect.set(0f, 0f, width, height)
                path.rewind()
                path.addRoundRect(rect, r, r, Path.Direction.CW)
                val save = canvas.save()
                try {
                    canvas.translate(bounds.left.toFloat(), bounds.top.toFloat())
                    renderer.drawDirect(canvas, path, frame, frame.bitmap, left, top, width, height,
                        radii, 0x12000000, material,
                        drawAlpha / 255f, screenScaleX = scaleX, screenScaleY = scaleY)
                } finally {
                    canvas.restoreToCount(save)
                }
            }
            if (!drawn) stock.draw(canvas)
        }

        fun release() { renderer.release() }

        override fun onBoundsChange(bounds: Rect) { stock.bounds = bounds }
        override fun getPadding(padding: Rect): Boolean = stock.getPadding(padding)
        override fun getOutline(outline: Outline) = stock.getOutline(outline)
        override fun isStateful(): Boolean = stock.isStateful
        override fun onStateChange(state: IntArray): Boolean = stock.setState(state)
        override fun setAlpha(alpha: Int) {
            drawAlpha = alpha
            stock.alpha = alpha
            invalidateSelf()
        }
        override fun setColorFilter(colorFilter: ColorFilter?) {
            stock.colorFilter = colorFilter
            invalidateSelf()
        }
        @Deprecated("Deprecated in Android")
        override fun getOpacity(): Int = PixelFormat.TRANSLUCENT
    }
}
