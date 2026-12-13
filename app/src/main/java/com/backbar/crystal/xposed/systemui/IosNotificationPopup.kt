package com.backbar.crystal.xposed.systemui

import android.animation.Animator
import android.animation.AnimatorListenerAdapter
import android.animation.ValueAnimator
import android.app.KeyguardManager
import android.content.res.Configuration
import android.graphics.Canvas
import android.graphics.Rect
import android.graphics.RectF
import android.graphics.Paint
import android.graphics.Path
import android.graphics.LinearGradient
import android.graphics.Shader
import android.graphics.Color
import android.graphics.drawable.GradientDrawable
import android.graphics.drawable.LayerDrawable
import android.graphics.drawable.InsetDrawable
import com.backbar.crystal.xposed.glass.GlassRim
import android.graphics.drawable.Drawable
import android.os.Handler
import android.os.Looper
import android.view.View
import android.view.animation.LinearInterpolator
import com.backbar.crystal.data.source.PrefKeys
import com.backbar.crystal.xposed.glass.ComposeLiquidGlass
import com.backbar.crystal.xposed.hook.Guard
import com.backbar.crystal.xposed.hook.HookEnv
import com.backbar.crystal.xposed.hook.call
import com.backbar.crystal.xposed.hook.field
import com.backbar.crystal.xposed.hook.hookAllAfter
import com.backbar.crystal.xposed.hook.findMethod
import com.backbar.crystal.xposed.hook.intercept
import com.backbar.crystal.xposed.prefs.ModulePrefs
import java.lang.ref.WeakReference
import java.util.WeakHashMap

/**
 * Optional unlocked notification card material and native heads-up motion. Never creates an overlay,
 * reads notification contents, changes posting/dismissal, or alters shade layout.
 * The OEM owns lifetime, touches, accessibility and notification privacy.
 */
internal object IosNotificationPopup {
    private const val ROW = "${SystemUiModule.PACKAGE}.statusbar.notification.row.ExpandableNotificationRow"
    private const val BACKGROUND = "${SystemUiModule.PACKAGE}.statusbar.notification.row.NotificationBackgroundView"
    private const val ACTIVATABLE = "${SystemUiModule.PACKAGE}.statusbar.notification.row.ActivatableNotificationView"
    private const val ENTRY = "${SystemUiModule.PACKAGE}.statusbar.notification.collection.NotificationEntry"
    private const val HEADS_ENTRY = "${SystemUiModule.PACKAGE}.statusbar.notification.headsup.HeadsUpManagerImpl\$HeadsUpEntry"
    private const val APPEARANCE = "${SystemUiModule.PACKAGE}.statusbar.phone.HeadsUpAppearanceController"
    private val main = Handler(Looper.getMainLooper())
    private val motions = WeakHashMap<View, Motion>()
    private val backgrounds = WeakHashMap<View, WeakReference<View>>()
    private val fallbackPaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val fallbackPath = Path()
    private val installedDraws = HashSet<java.lang.reflect.Method>()
    private val rendering = java.util.Collections.newSetFromMap(WeakHashMap<View, Boolean>())
    private val rowBackgrounds = WeakHashMap<View, WeakReference<View>>()
    private var lastDiagnostic = 0L
    private fun diagnostic(message: String) {
        val now = android.os.SystemClock.uptimeMillis()
        if (now-lastDiagnostic > 3000L) {
            lastDiagnostic=now
            HookEnv.log("LiquidNotification: $message")
        }
    }

    private class Motion {
        var phase = 0 // 0: unseen, 1: entering/shown, 2: leaving
        var animator: ValueAnimator? = null
        var originalPivotX = 0f
        var originalPivotY = 0f
        var lastX = 1f
        var lastY = 1f
        var ownsTransform = false
    }

    private fun enabled() = GlassConfig.enabled && !GlassConfig.powerPaused &&
        ModulePrefs.boolean(PrefKeys.NOTIFICATIONS, false) && !DozeTracker.isDozing

    private fun unlocked(row: View): Boolean = row.field("mOnKeyguard") != true &&
        runCatching { row.context.getSystemService(KeyguardManager::class.java)?.isKeyguardLocked == false }
            .getOrDefault(false)

    private fun pinned(row: View) = row.call("isPinned") == true || row.field("mIsPinned") == true ||
        row.field("mPinnedStatus").call("isPinned") == true
    private fun headsUp(row: View) = pinned(row) || row.call("isHeadsUpState") == true || row.call("isHeadsUp") == true ||
        row.field("mIsHeadsUp") == true || row.field("mHeadsUp") == true
    private fun away(row: View) = row.call("isHeadsUpAnimatingAway") == true ||
        row.field("mHeadsUpAnimatingAway") == true
    private fun cardEligible(row: View) = enabled() && unlocked(row) && row.isAttachedToWindow && row.isShown

    private fun eligible(row: View) = cardEligible(row) && (headsUp(row) || away(row))

    private fun rowOf(view: View): View? {
        rowBackgrounds[view]?.get()?.let { row ->
            if (row.isAttachedToWindow && (row.field("mBackgroundNormal") === view || row.field("mBackgroundNormalEffect") === view)) return row
        }
        var current = view.parent
        repeat(16) {
            val candidate = current as? View ?: return null
            if (generateSequence(candidate.javaClass as Class<*>?) { it.superclass }
                    .any { it.name == ROW || it.simpleName == "ExpandableNotificationRow" }) return candidate
            current = candidate.parent
        }
        return rowBackgrounds[view]?.get()
    }

    private fun isRow(view: View) = generateSequence(view.javaClass as Class<*>?) { it.superclass }.any { it.name == ROW }

    private fun registerRow(row: View) {
        if (!isRow(row)) return
        // Both fields are present on the supplied Samsung SystemUI DEX.
        val normal = (row.field("mBackgroundNormal") as? View)
            ?: (row.field("mBackgroundView") as? View)
            ?: (row.call("getBackgroundNormal") as? View)
        val effect = row.field("mBackgroundNormalEffect") as? View
        listOfNotNull(normal, effect).distinct().forEach { bg ->
            rowBackgrounds[bg] = WeakReference(row)
            installBackgroundDraw(bg.javaClass)
            if (bg.isAttachedToWindow) bg.invalidate()
        }
    }

    private fun activeBackground(view: View, row: View): Boolean {
        val effect = row.field("mBackgroundNormalEffect") as? View ?: return true
        val normal = row.field("mBackgroundNormal") as? View ?: return true
        if (effect === normal) return true
        val effectVisible = effect.isShown && effect.alpha > .01f &&
            effect.width > 0 && effect.height > 0 &&
            ((effect.field("mDrawableAlpha") as? Number)?.toInt() ?: 255) > 0
        return if (effectVisible) view === effect else view === normal
    }

    private fun entryChanged(entry: Any?) {
        val row = entry.field("row") as? View ?: return
        if (!isRow(row)) return
        // OEM owns notification eligibility and visibility. React after state changes.
        val task = Runnable {
            Guard.run("IosNotificationPopup.entry", Unit) {
                registerRow(row)
                sync(row)
                row.invalidate()
            }
        }
        if (Looper.myLooper() == Looper.getMainLooper()) task.run() else main.post(task)
    }

    private fun installBackgroundDraw(type: Class<*>): Int {
        val draw = type.findMethod("onDraw") { it.parameterTypes.contentEquals(arrayOf(Canvas::class.java)) } ?: return 0
        if (!installedDraws.add(draw)) return 0
        val handle = draw.intercept { chain ->
            val view = chain.thisObject as? View ?: return@intercept chain.proceed()
            if (!type.isInstance(view) && rowBackgrounds[view]?.get() == null) return@intercept chain.proceed()
            val canvas = chain.args.firstOrNull() as? Canvas ?: return@intercept chain.proceed()
            if (!rendering.add(view)) return@intercept chain.proceed()
            try {
                val result = chain.proceed()
                Guard.run("IosNotificationPopup.draw", Unit) {
                    val row = rowOf(view)
                    if (row == null || !cardEligible(row)) {
                        ComposeLiquidGlass.stopCrystalView(view)
                        backgrounds.remove(view)
                        if (row != null && motions.containsKey(row)) cleanup(row)
                        if (enabled() && row == null) diagnostic("notification row not found")
                    } else if (!activeBackground(view, row)) {
                        ComposeLiquidGlass.stopCrystalView(view)
                        backgrounds.remove(view)
                    } else {
                        if (eligible(row)) sync(row) else if (motions.containsKey(row)) cleanup(row)
                        backgrounds[view] = WeakReference(row)
                        material(view,row,canvas)
                    }
                }
                result
            } finally {
                rendering.remove(view)
            }
        }
        if (handle == null) { installedDraws.remove(draw); return 0 }
        return 1
    }

    fun install(): Int {
        var count = 0
        val rowClass = HookEnv.findClass(ROW)
        count += rowClass.hookAllAfter("onFinishInflate") { chain, _ ->
            val row = chain.thisObject as? View ?: return@hookAllAfter
            Guard.run("IosNotificationPopup.inflate", Unit) { registerRow(row) }
        }
        count += rowClass.hookAllAfter("onAttachedToWindow") { chain, _ ->
            val row = chain.thisObject as? View ?: return@hookAllAfter
            Guard.run("IosNotificationPopup.attach", Unit) { registerRow(row); sync(row) }
        }
        count += rowClass.hookAllAfter("setPinned") { chain, _ ->
            val row = chain.thisObject as? View ?: return@hookAllAfter
            Guard.run("IosNotificationPopup.pinned", Unit) { registerRow(row); sync(row) }
        }
        count += rowClass.hookAllAfter("setHeadsUp") { chain, _ ->
            val row = chain.thisObject as? View ?: return@hookAllAfter
            Guard.run("IosNotificationPopup.headsUp", Unit) { registerRow(row); sync(row); row.invalidate() }
        }
        count += rowClass.hookAllAfter("setHeadsUpAnimatingAway") { chain, _ ->
            val row = chain.thisObject as? View ?: return@hookAllAfter
            Guard.run("IosNotificationPopup.away", Unit) { sync(row) }
        }
        count += rowClass.hookAllAfter("onDetachedFromWindow") { chain, _ ->
            val row = chain.thisObject as? View ?: return@hookAllAfter
            Guard.run("IosNotificationPopup.detach", Unit) { cleanup(row) }
        }
        // Verified in supplied firmware: NotificationEntry.setHeadsUp(boolean),
        // HeadsUpEntry.setRowPinnedStatus(PinnedStatus), and appearance callbacks.
        val entryClass = HookEnv.findClass(ENTRY)
        count += entryClass.hookAllAfter("setHeadsUp") { chain, _ ->
            entryChanged(chain.thisObject)
        }
        count += HookEnv.findClass(HEADS_ENTRY).hookAllAfter("setRowPinnedStatus") { chain, _ ->
            entryChanged(chain.thisObject.field("mEntry"))
        }
        val appearance = HookEnv.findClass(APPEARANCE)
        for (name in listOf("onHeadsUpPinned", "onHeadsUpUnPinned", "onHeadsUpStateChanged")) {
            count += appearance.hookAllAfter(name) { chain, _ -> entryChanged(chain.args.firstOrNull()) }
        }
        val activatable = HookEnv.findClass(ACTIVATABLE)
        for (name in listOf("initBackground", "initBlurBackground", "applyHeadsUpBackground", "updateBlurBackground")) {
            count += activatable.hookAllAfter(name) { chain, _ ->
                val row = chain.thisObject as? View ?: return@hookAllAfter
                if (isRow(row)) Guard.run("IosNotificationPopup.nativeBackground", Unit) { registerRow(row) }
            }
        }
        count += activatable.hookAllAfter("onDetachedFromWindow") { chain, _ ->
            val row = chain.thisObject as? View ?: return@hookAllAfter
            if (isRow(row)) Guard.run("IosNotificationPopup.nativeDetach", Unit) { cleanup(row) }
        }
        val backgroundClass = HookEnv.findClass(BACKGROUND)
        if (backgroundClass != null) count += installBackgroundDraw(backgroundClass)
        diagnostic("installed $count hooks; background class = ${backgroundClass != null}")
        DozeTracker.addListener(::refresh)
        return count
    }

    private fun sync(row: View) {
        if (!eligible(row)) {
            cleanup(row)
            return
        }
        val motion = motions.getOrPut(row) { Motion() }
        if (headsUp(row) && !away(row)) {
            if (motion.phase != 1 && row.width > 0 && row.height > 0) {
                motion.phase = 1
                animate(row, motion, entering = true)
            }
        } else if (away(row) && motion.phase == 1) {
            motion.phase = 2
            animate(row, motion, entering = false)
        }
    }

    private fun animate(row: View, motion: Motion, entering: Boolean) {
        // Never take over an OEM scale animation. On collision leave it stock.
        if (!ValueAnimator.areAnimatorsEnabled()) return
        val prior = motion.animator
        motion.animator = null // cancel must not restore the previous transform before reversal
        prior?.cancel()
        if (motion.ownsTransform && !ownsScale(row, motion)) restore(row, motion)
        if (!motion.ownsTransform && (kotlin.math.abs(row.scaleX - 1f) > 0.01f ||
                    kotlin.math.abs(row.scaleY - 1f) > 0.01f)) return
        val continuing = motion.ownsTransform
        if (!motion.ownsTransform) {
            motion.originalPivotX = row.pivotX
            motion.originalPivotY = row.pivotY
            motion.ownsTransform = true
            motion.lastX = row.scaleX
            motion.lastY = row.scaleY
            row.pivotX = row.width / 2f
            row.pivotY = 0f
        }
        val fromX = if (entering && !continuing) .72f else row.scaleX
        val fromY = if (entering && !continuing) .82f else row.scaleY
        row.scaleX = fromX
        row.scaleY = fromY
        motion.lastX = fromX
        motion.lastY = fromY
        val ref = WeakReference(row)
        val animator = ValueAnimator.ofFloat(0f, 1f).apply {
            duration = if (entering) 340L else 190L
            interpolator = LinearInterpolator()
        }
        motion.animator = animator
        animator.addUpdateListener { animation ->
            val target = ref.get() ?: run { animation.cancel(); return@addUpdateListener }
            if (!eligible(target) || !ownsScale(target, motion)) {
                animation.cancel()
                return@addUpdateListener
            }
            val t = animation.animatedValue as Float
            val sx = NotificationMotion.scale(t, fromX, entering, horizontal = true)
            val sy = NotificationMotion.scale(t, fromY, entering, horizontal = false)
            target.scaleX = sx
            target.scaleY = sy
            motion.lastX = sx
            motion.lastY = sy
            backgrounds.entries.forEach { (background, owner) ->
                if (owner.get() === target) background.postInvalidateOnAnimation()
            }
        }
        animator.addListener(object : AnimatorListenerAdapter() {
            override fun onAnimationEnd(animation: Animator) {
                val target = ref.get() ?: return
                if (motion.animator !== animation) return
                motion.animator = null
                // Never hold an OEM row shrunk after its own animation ends.
                restore(target, motion)
            }
        })
        animator.start()
    }

    private fun ownsScale(row: View, motion: Motion) = motion.ownsTransform &&
        kotlin.math.abs(row.scaleX - motion.lastX) < .015f &&
        kotlin.math.abs(row.scaleY - motion.lastY) < .015f

    private fun restore(row: View, motion: Motion) {
        if (!motion.ownsTransform) return
        // Respect native scale changes that occurred while our animation ran.
        if (ownsScale(row, motion)) {
            row.scaleX = 1f
            row.scaleY = 1f
        }
        if (row.pivotX == row.width / 2f && row.pivotY == 0f) {
            row.pivotX = motion.originalPivotX
            row.pivotY = motion.originalPivotY
        }
        motion.ownsTransform = false
    }

    private fun cleanup(row: View) {
        motions.remove(row)?.let { motion ->
            motion.animator?.cancel()
            restore(row, motion)
        }
        val iterator = backgrounds.entries.iterator()
        while (iterator.hasNext()) {
            val item = iterator.next()
            if (item.value.get() === row) {
                ComposeLiquidGlass.stopCrystalView(item.key)
                iterator.remove()
            }
        }
    }

    fun refresh() {
        main.post {
            val rows = motions.keys.toList()
            rows.forEach { row -> if (!eligible(row)) cleanup(row) }
            backgrounds.keys.toList().forEach { view ->
                val row = backgrounds[view]?.get()
                if (row == null || !cardEligible(row)) {
                    ComposeLiquidGlass.stopCrystalView(view)
                    backgrounds.remove(view)
                }
                view.invalidate()
            }
        }
    }

    private fun material(view: View, row: View, canvas: Canvas) {
        if (!canvas.isHardwareAccelerated || !view.isShown || view.isPressed ||
            row.isPressed || view.field("mExpandAnimationRunning") == true ||
            row.field("mOnKeyguard") == true ||
            (row.call("isSummaryWithChildren") == true && row.field("mShowNoBackground") == true)) {
            ComposeLiquidGlass.stopCrystalView(view)
            return
        }
        val stock = (view.field("mBackground") as? Drawable) ?: view.background
        if (stock == null) { diagnostic("native background drawable unavailable"); ComposeLiquidGlass.stopCrystalView(view); return }
        if (stock.field("mIsPressed") == true) {
            ComposeLiquidGlass.stopCrystalView(view)
            return
        }
        val rect = Rect(stock.bounds)
        val density = view.resources.displayMetrics.density
        if (rect.isEmpty) {
            val w = (view.field("mActualWidth") as? Number)?.toInt()?.takeIf { it>0 } ?: view.width
            val h = (view.field("mActualHeight") as? Number)?.toInt()?.takeIf { it>0 } ?: view.height
            val left = if (view.call("isAlignedToRight") == true) view.width-w else 0
            rect.set(left,0,left+w,h)
        }
        if (rect.isEmpty) { ComposeLiquidGlass.stopCrystalView(view); return }
        val limit = minOf(rect.width(),rect.height())/2f
        val nativeRadii = view.field("mCornerRadii") as? FloatArray
        val radius = ((stock as? GradientDrawable)?.cornerRadius?.takeIf { it.isFinite() && it>0f }
            ?: (view.field("mCornerRadius") as? Number)?.toFloat()?.takeIf { it.isFinite() && it>0f }
            ?: 24f*density).coerceIn(0f,limit)
        val radii = if (nativeRadii != null && nativeRadii.size>=8 && nativeRadii.take(8).all { it.isFinite() && it>=0f })
            FloatArray(8) { nativeRadii[it].coerceIn(0f,limit) } else FloatArray(8) { radius }
        val top = ((view.field("mClipTopAmount") as? Number)?.toInt() ?: 0).coerceAtLeast(rect.top)
        val bottomClip = ((view.field("mClipBottomAmount") as? Number)?.toInt() ?: 0).coerceAtLeast(0)
        val actualHeight = (view.field("mActualHeight") as? Number)?.toInt()?.takeIf { it > 0 } ?: view.height
        val bottom = (actualHeight - bottomClip).coerceAtMost(rect.bottom)
        val opacity = ((view.field("mDrawableAlpha") as? Number)?.toInt() ?: stock.alpha).coerceIn(0,255)
        if (top >= bottom || opacity == 0) {
            ComposeLiquidGlass.stopCrystalView(view)
            return
        }
        val popup = headsUp(row) || away(row)
        val surface = GlassConfig.surface(PrefKeys.NOTIFICATIONS)
        val dark = (view.resources.configuration.uiMode and Configuration.UI_MODE_NIGHT_MASK) == Configuration.UI_MODE_NIGHT_YES
        // Moderate smoked density; retain background color and soften optical edges.
        val amount = if (popup) GlassConfig.headsUpTint else GlassConfig.notificationTint
        val tint = NotificationMaterial.tint(dark, amount)
        val save = canvas.save()
        try {
            canvas.clipRect(rect.left, top, rect.right, bottom)
            val corners = radii.copyOf(8)
            val alpha = opacity / 255f
            val captured = if (ComposeLiquidGlass.isViewCaptureAvailable) {
                ComposeLiquidGlass.ensureExcluded(view.rootView)
                ComposeLiquidGlass.drawView(view, canvas, rect.left.toFloat(), rect.top.toFloat(),
                    rect.width().toFloat(), rect.height().toFloat(), corners,
                    26f * density, tint, surface.style.copy(crystal = true, overlay = false,
                        edgeScale = .60f,
                        refraction = (.55f * surface.style.refraction).coerceIn(0f,1.1f),
                        reflection = (.55f * surface.style.reflection).coerceIn(0f,1.1f),
                        rim = (.55f * surface.style.rim).coerceIn(0f,1.1f),
                        rimWidthScale = .85f, shadow = surface.style.shadow * .55f),
                    alpha, openSmallEdges = true, stableCapture = popup, trackViewScale = popup)
            } else false
            if (!captured) {
                diagnostic("safe backdrop not ready; using smoked material")
                // Actual native backdrop remains intact. Visible material fallback,
                // not a claim of real-time optical refraction.
                fallbackPath.rewind()
                fallbackPath.addRoundRect(RectF(rect),corners,Path.Direction.CW)
                fallbackPaint.shader = null
                fallbackPaint.color = tint
                fallbackPaint.alpha = (Color.alpha(tint)*alpha).toInt().coerceIn(0,255)
                canvas.drawPath(fallbackPath,fallbackPaint)
                fallbackPaint.alpha = 255
                fallbackPaint.shader = LinearGradient(0f,rect.top.toFloat(),0f,rect.bottom.toFloat(),
                    Color.argb((24*alpha*surface.style.reflection).toInt().coerceIn(0,255),255,255,255),Color.TRANSPARENT,Shader.TileMode.CLAMP)
                canvas.drawPath(fallbackPath,fallbackPaint)
                fallbackPaint.shader = null
                GlassRim.drawSegment(canvas,rect,corners,density,alpha,rim=surface.style.rim*.55f,reflection=surface.style.reflection*.40f)
            } else diagnostic("live excluded backdrop rendered")
        } finally {
            canvas.restoreToCount(save)
        }
    }
}
