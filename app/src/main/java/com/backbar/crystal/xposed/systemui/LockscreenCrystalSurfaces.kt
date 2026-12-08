package com.backbar.crystal.xposed.systemui

import android.animation.ValueAnimator
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import android.graphics.Shader
import android.graphics.drawable.Drawable
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.view.View
import android.view.ViewGroup
import com.backbar.crystal.xposed.hook.call
import com.backbar.crystal.data.source.PrefKeys
import com.backbar.crystal.domain.model.GlobalGlassTint
import com.backbar.crystal.xposed.hook.HookEnv
import com.backbar.crystal.xposed.hook.field
import com.backbar.crystal.xposed.hook.findMethod
import com.backbar.crystal.xposed.hook.hookAllAfter
import com.backbar.crystal.xposed.hook.hookAllBefore
import com.backbar.crystal.xposed.hook.intercept
import com.backbar.crystal.xposed.prefs.ModulePrefs
import java.lang.ref.WeakReference
import java.lang.reflect.Method
import java.util.WeakHashMap
import kotlin.math.abs
import kotlin.math.exp
import kotlin.math.roundToInt
import kotlin.math.sin

/**
 * Cosmetic background-only effects for the verified Samsung SystemUI build.
 * No credential, digit, input, touch, click, accessibility, authentication,
 * notification content, or window security changes. No screen sampling.
 * Keep the original Drawable instance and its native callbacks/geometry.
 */
internal object LockscreenCrystalSurfaces {
    private enum class Kind { PIN, CARD }
    private val main = Handler(Looper.getMainLooper())
    private val targets = WeakHashMap<Drawable, Surface>()
    private val pinViews = WeakHashMap<View, Surface>()
    private val installed = HashSet<Method>()
    private val rect = RectF()
    private val path = Path()
    private val fill = Paint(Paint.ANTI_ALIAS_FLAG)
    private val rim = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE }
    private var pinEnabled = false
    private var cardEnabled = false
    private var tint = 0f

    private class Surface(view: View, val kind: Kind) {
        val owner = WeakReference(view)
        // Ephemeral material animation only. Never read or store a digit.
        var progress = 0f
        var velocity = 0f
        var lastFrame = 0L
        var material: Material? = null
        val pinMaterial = if (kind == Kind.PIN) PinCrystalMaterial() else null
    }
    private data class Material(val width: Float, val height: Float, val light: Boolean,
        val kind: Kind, val border: Shader, val shine: Shader)

    fun install(): Int {
        refresh()
        var count = 0
        for (name in listOf("com.android.keyguard.SecNumPadKey", "com.android.keyguard.NumPadKey")) {
            val key = HookEnv.findClass(name)
            for (method in listOf("onLayout", "onFinishInflate", "updateViewStyle", "onAttachedToWindow",
                    "onConfigurationChanged")) {
                count += key.hookAllAfter(method) { chain, _ ->
                    val view = chain.thisObject as? View ?: return@hookAllAfter
                    if (isDevicePin(view)) registerPin(view)
                }
            }
        }
        // Samsung updateViewStyle calls View.setBackground. Re-register the
        // new Drawable immediately; do not replace the OEM background instance.
        count += View::class.java.hookAllAfter("setBackground") { chain, _ ->
            val view = chain.thisObject as? View ?: return@hookAllAfter
            if (isDevicePin(view)) registerPin(view)
        }
        for (name in listOf("com.android.keyguard.KeyguardSecPINView", "com.android.keyguard.KeyguardPINView")) {
            count += HookEnv.findClass(name).hookAllAfter("onFinishInflate") { chain, _ ->
                val root = chain.thisObject as? ViewGroup ?: return@hookAllAfter
                if (isPinRoot(root)) scanPin(root)
            }
        }
        // This is the verified native device-PIN opening path, not an overlay
        // Activity or replacement keyboard. Only animate the material itself.
        count += HookEnv.findClass("com.android.keyguard.KeyguardPINView")
            .hookAllAfter("startAppearAnimation") { chain, _ ->
                val root = chain.thisObject as? ViewGroup ?: return@hookAllAfter
                if (pinEnabled && isPinRoot(root)) {
                    PinWallpaperSource.begin(root, restart = true)
                    scanPin(root)
                }
            }
        val base = HookEnv.findClass("com.android.keyguard.KeyguardSecPinBasedInputView")
        count += base.hookAllAfter("onVisibilityChanged") { chain, _ ->
            val root = chain.thisObject as? ViewGroup ?: return@hookAllAfter
            if (!isPinRoot(root)) return@hookAllAfter
            if (root.isShown && root.isAttachedToWindow && pinEnabled) {
                PinWallpaperSource.begin(root)
                scanPin(root)
            } else PinWallpaperSource.end(root)
        }
        count += base.hookAllAfter("onDetachedFromWindow") { chain, _ ->
            (chain.thisObject as? View)?.let(PinWallpaperSource::end)
        }
        // Some themes provide no key background. Draw behind native label
        // children only in that case; never mask their rendering or hit target.
        count += ViewGroup::class.java.hookAllBefore("dispatchDraw") { chain ->
            val view = chain.thisObject as? View ?: return@hookAllBefore
            if (!pinEnabled || view.background != null || !isDevicePin(view)) return@hookAllBefore
            val canvas = chain.args.firstOrNull() as? Canvas ?: return@hookAllBefore
            if (!pinEligible(view, canvas)) return@hookAllBefore
            val surface = pinViews.getOrPut(view) { Surface(view,Kind.PIN) }
            val save = canvas.save()
            try { renderPin(surface,view,null,canvas) } catch (_: Throwable) {
                // Leave the native content visible.
            } finally { canvas.restoreToCount(save) }
        }
        // mBackground is the dedicated Samsung SeslRecoilDrawable. The
        // existing onDraw owns clipping, expansion, bounds and alpha.
        val card = HookEnv.findClass("com.android.systemui.statusbar.notification.row.NotificationBackgroundView")
        count += card.hookAllBefore("onDraw") { chain ->
            val view = chain.thisObject as? View ?: return@hookAllBefore
            if (cardEnabled && view.field("mOnKeyguard") == true)
                register(view, view.field("mBackground") as? Drawable, Kind.CARD)
        }
        DozeTracker.addListener { refresh() }
        return count
    }

    private fun isPinRoot(view: View): Boolean =
        view.javaClass.name == "com.android.keyguard.KeyguardSecPINView" ||
            view.javaClass.name == "com.android.keyguard.KeyguardPINView"

    private fun pinRoot(view: View): ViewGroup? {
        var parent = view.parent
        while (parent is View) {
            if (isPinRoot(parent)) return parent as? ViewGroup
            parent = parent.parent
        }
        return null
    }

    private fun isDevicePin(view: View): Boolean {
        // Exact classes only: never SIM, Knox, password, pattern or image PIN.
        val name = view.javaClass.name
        if (name != "com.android.keyguard.SecNumPadKey" &&
            name != "com.android.keyguard.NumPadKey") return false
        if (view.field("mIsImagePinLock") == true) return false
        return pinRoot(view) != null
    }

    private fun scanPin(root: ViewGroup) {
        fun visit(v: View) {
            if (isDevicePin(v)) registerPin(v)
            else if (v is ViewGroup) for (i in 0 until v.childCount) visit(v.getChildAt(i))
        }
        visit(root)
    }

    private fun registerPin(view: View) {
        if (Looper.myLooper() != Looper.getMainLooper()) return
        val root = pinRoot(view) ?: return
        if (pinEnabled && GlassConfig.enabled && root.isShown && root.isAttachedToWindow)
            PinWallpaperSource.begin(root)
        pinViews.getOrPut(view) { Surface(view,Kind.PIN) }
        register(view,view.background,Kind.PIN)
        if (pinEnabled) view.invalidate()
    }

    private fun pinEligible(view: View, canvas: Canvas): Boolean =
        pinEnabled && GlassConfig.enabled && !DozeTracker.isDozing && view.isShown &&
            view.isAttachedToWindow && view.isEnabled && !view.isFocused &&
            !view.isAccessibilityFocused && canvas.isHardwareAccelerated && isDevicePin(view)

    private fun renderPin(surface: Surface,view: View,drawable: Drawable?,canvas: Canvas): Boolean {
        if (!pinEligible(view,canvas)) return false
        val bounds = drawable?.bounds
        val w = bounds?.width()?.toFloat() ?: view.width.toFloat()
        val h = bounds?.height()?.toFloat() ?: view.height.toFloat()
        if (minOf(w,h) < view.resources.displayMetrics.density*20f) return false
        if (w/h !in .58f..1.75f) return false
        val root = pinRoot(view) ?: return false
        PinWallpaperSource.begin(root)
        val a = (drawable?.alpha ?: 255)/255f
        val pressed = view.isPressed || drawable?.state?.contains(android.R.attr.state_pressed) == true
        // Only native pressed presentation state, never input events, digit
        // labels, passwords, accessibility nodes or authentication methods.
        return surface.pinMaterial?.draw(canvas,view,root,w,h,
            bounds?.left?.toFloat() ?: 0f,bounds?.top?.toFloat() ?: 0f,
            a,pressed,tint) == true
    }

    private fun register(owner: View, background: Drawable?, kind: Kind) {
        if (background == null || Looper.myLooper() != Looper.getMainLooper()) return
        val known = targets[background]
        if (known?.owner?.get() === owner && known.kind == kind) return
        val method = background.javaClass.findMethod("draw") {
            it.parameterTypes.contentEquals(arrayOf(Canvas::class.java))
        } ?: return
        if (method.declaringClass == Drawable::class.java) return
        if (installed.add(method)) {
            val handle = method.intercept { chain ->
                val drawable = chain.thisObject as? Drawable ?: return@intercept chain.proceed()
                val surface = targets[drawable] ?: return@intercept chain.proceed()
                val view = surface.owner.get() ?: return@intercept chain.proceed()
                val canvas = chain.args.firstOrNull() as? Canvas ?: return@intercept chain.proceed()
                if (!eligible(surface, view, drawable, canvas)) return@intercept chain.proceed()
                val save = canvas.save()
                val drawn = try {
                    render(surface,view,drawable,canvas)
                } catch (_: Throwable) {
                    false
                } finally { canvas.restoreToCount(save) }
                if (drawn) null else chain.proceed()
            }
            if (handle == null) { installed.remove(method); return }
            // Only class-level diagnostics; never log individual key events.
            HookEnv.log("LockscreenCrystalSurfaces: hooked ${method.declaringClass.name}.draw")
        }
        targets[background] = if (kind == Kind.PIN) pinViews.getOrPut(owner) { Surface(owner,kind) }
            else Surface(owner, kind)
    }

    private fun eligible(surface: Surface, view: View, drawable: Drawable, canvas: Canvas): Boolean {
        if (!GlassConfig.enabled || DozeTracker.isDozing || !view.isShown ||
            !view.isAttachedToWindow || !view.isEnabled || view.isFocused ||
            view.isAccessibilityFocused || !canvas.isHardwareAccelerated || drawable.alpha <= 0 ||
            drawable.bounds.isEmpty) return false
        return when (surface.kind) {
            Kind.PIN -> pinEnabled && view.background === drawable && isDevicePin(view)
            Kind.CARD -> cardEnabled && view.field("mOnKeyguard") == true &&
                view.field("mBackground") === drawable && view.field("mExpandAnimationRunning") != true &&
                view.field("mIsPinned") != true
        }
    }

    private fun render(surface: Surface, view: View, drawable: Drawable, canvas: Canvas): Boolean {
        if (surface.kind == Kind.PIN) return renderPin(surface,view,drawable,canvas)
        val bounds = drawable.bounds
        val density = view.resources.displayMetrics.density
        val pin = surface.kind == Kind.PIN
        val width = bounds.width().toFloat()
        val height = bounds.height().toFloat()
        if (minOf(width,height) < density*20f) return false
        if (pin && (width/height !in .65f..1.55f)) return false
        val now = SystemClock.uptimeMillis()
        // Use the ordinary drawable pressed state for visual feedback only.
        // No input hooks, no coordinate acquisition, no logging.
        val target = if (pin && drawable.state.contains(android.R.attr.state_pressed)) 1f else 0f
        val dt = if (surface.lastFrame == 0L) 1f/60f else
            ((now-surface.lastFrame)/1000f).coerceIn(0f,.033f)
        surface.lastFrame = now
        if (ValueAnimator.areAnimatorsEnabled() && pin) {
            // Stable damped spring, substepped at 240Hz on both 60/120Hz displays.
            val steps = kotlin.math.ceil(dt*240).toInt().coerceAtLeast(1)
            val h = dt/steps
            repeat(steps) {
                surface.velocity += (280f*(target-surface.progress)-26f*surface.velocity)*h
                surface.progress += surface.velocity*h
            }
            if (abs(surface.progress-target) < .002f && abs(surface.velocity) < .02f) {
                surface.progress=target; surface.velocity=0f
            } else view.postInvalidateOnAnimation()
        } else { surface.progress=target; surface.velocity=0f }
        val p = surface.progress.coerceIn(0f,1f)
        val a = drawable.alpha/255f
        val light = view.resources.configuration.uiMode and 0x30 != 0x20
        val base = if (pin) .13f else .24f
        val opacity = GlobalGlassTint.opacity(base,tint)
        canvas.translate(bounds.left.toFloat(),bounds.top.toFloat())
        if (pin) {
            val diameter = minOf(width,height)*(.90f + .07f*p)
            rect.set((width-diameter)/2f,(height-diameter)/2f,
                (width+diameter)/2f,(height+diameter)/2f)
        } else rect.set(0f,0f,width,height)
        val corner = if (pin) rect.height()/2f else minOf(rect.height()/2f,22f*density)
        val edgeInset = .65f*density
        rect.inset(edgeInset,edgeInset)
        if (rect.isEmpty) return false
        path.rewind()
        val nativeRadii = if (!pin) view.field("mCornerRadii") as? FloatArray else null
        if (nativeRadii != null && nativeRadii.size == 8 && nativeRadii.all { it.isFinite() && it >= 0f }) {
            val radii = FloatArray(8) { (nativeRadii[it]-edgeInset).coerceIn(0f,minOf(rect.width(),rect.height())/2f) }
            path.addRoundRect(rect,radii,Path.Direction.CW)
        } else path.addRoundRect(rect,corner,corner,Path.Direction.CW)
        val mat = surface.material?.takeIf {
            it.width == width && it.height == height && it.light == light && it.kind == surface.kind
        } ?: Material(width,height,light,surface.kind,
            LinearGradient(0f,0f,width*.8f,height,
                intArrayOf(0xBFFFFFFF.toInt(),0x25FFFFFF,0x10FFFFFF,0x8ACDEAFF.toInt()),
                floatArrayOf(0f,.35f,.64f,1f),Shader.TileMode.CLAMP),
            LinearGradient(0f,0f,0f,height,
                intArrayOf(0x24FFFFFF,0x05FFFFFF,0x00000000),
                floatArrayOf(0f,.23f,.65f),Shader.TileMode.CLAMP)
        ).also { surface.material=it }
        fill.shader=null
        fill.color=Color.argb((255f*opacity*a).roundToInt().coerceIn(0,255),
            if(pin) 238 else 28,if(pin) 245 else 33,if(pin) 255 else 41)
        canvas.drawPath(path,fill)
        fill.shader=mat.shine
        fill.alpha=(255*a*(.55f+.45f*p)).roundToInt().coerceIn(0,255)
        canvas.drawPath(path,fill)
        fill.shader=null
        if (pin && p > .002f) {
            fill.color=Color.argb((165*p*a).roundToInt().coerceIn(0,255),191,229,255)
            canvas.drawPath(path,fill)
        }
        rim.shader=mat.border
        rim.strokeWidth=(.65f+.55f*p)*density
        rim.alpha=(255*a*(.60f+.40f*p)).roundToInt().coerceIn(0,255)
        canvas.drawPath(path,rim)
        rim.shader=null
        return true
    }

    internal fun releasePinMaterials() {
        pinViews.values.toList().forEach { it.pinMaterial?.release() }
    }

    fun refresh() {
        main.post {
            pinEnabled = ModulePrefs.boolean(PrefKeys.CRYSTAL_PIN_SURFACES,false)
            cardEnabled = ModulePrefs.boolean(PrefKeys.CRYSTAL_LOCKSCREEN_CARDS,false)
            tint = GlobalGlassTint.fraction(ModulePrefs.float(PrefKeys.GLOBAL_GLASS_TINT,0f))
            if (!pinEnabled || !GlassConfig.enabled || DozeTracker.isDozing) PinWallpaperSource.clear()
            pinViews.keys.toList().forEach { it.invalidate() }
            targets.values.toList().forEach { s ->
                s.progress=0f; s.velocity=0f; s.lastFrame=0L
                s.owner.get()?.invalidate()
            }
        }
    }
}
