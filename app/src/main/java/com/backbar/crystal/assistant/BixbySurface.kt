package com.backbar.crystal.assistant

import android.animation.ValueAnimator
import android.content.Context
import android.graphics.*
import android.os.SystemClock
import android.view.View
import android.view.ViewGroup
import kotlin.math.*

internal fun Context.useLightGlass(): Boolean = runCatching {
    val manager = getSystemService(android.app.ActivityManager::class.java)
    val info = android.app.ActivityManager.MemoryInfo()
    manager?.getMemoryInfo(info)
    GlassTiming.economical(manager?.isLowRamDevice == true, Runtime.getRuntime().availableProcessors(),
        info.totalMem, getSystemService(android.os.PowerManager::class.java)?.isPowerSaveMode == true)
}.getOrDefault(true)

/** Shared binding for the surface and the launcher. Geometry is in screen
 * pixels until the final translation into each local coordinate system. */
internal fun RuntimeShader.bindGlass(
    f: Bubble, motion: BixbyMotion, now: Long, w: Float, cx: Float,
    localY: Int, anchor: Int, answerTop: Float
): Float {
    val pin = max(anchor.toFloat(),w*f.top)
    val top = pin+(anchor+max(answerTop,w*.028f)-pin)*f.card-localY
    setFloatUniform("center",cx,top+w*f.h*.5f)
    setFloatUniform("size",w*f.w*.5f,w*f.h*.5f)
    setFloatUniform("radius",f.r*w)
    setFloatUniform("wave",f.wave)
    setFloatUniform("card",f.card)
    setFloatUniform("time",motion.time(now))
    setFloatUniform("releaseT",motion.closing(now))
    setFloatUniform("unit",w*.001f)
    setFloatUniform("originY",max(w*.046f,anchor+w*.016f)-localY)
    return top
}

/** Touch-through. Speech, transcripts and answers stay in Bixby's own UI. */
internal class BixbySurface @JvmOverloads constructor(context: Context, private val motion: BixbyMotion = BixbyMotion()) : View(context) {
    internal val economical = context.useLightGlass()
    private val shader = RuntimeShader(BixbyShader.SHELL)
    private val shell = Paint(Paint.ANTI_ALIAS_FLAG).also { it.shader = shader }
    private val light = Paint(Paint.ANTI_ALIAS_FLAG)
    private val birth = SystemClock.uptimeMillis()
    var failure: (() -> Unit)? = null
    private var failed = false
    private var demo: ViewGroup? = null
    private var optical: BixbyRefraction? = null
    var anchorY: Int? = null
    var anchorX: Int? = null
    var anchorUnit: Int? = null
    var answerTop = 0f
        set(value) {
            if (field == value) return
            field = value
            invalidate()
        }
    private val loc = IntArray(2)
    private val animate = ValueAnimator.areAnimatorsEnabled()
    init {
        isClickable = false
        isFocusable = false
        importantForAccessibility = IMPORTANT_FOR_ACCESSIBILITY_NO
        setWillNotDraw(false)
        if (animate) requestedFrameRate = GlassTiming.frameRate(economical)
    }

    fun show(stage: Stage, answerHeight: Float = .52f, now: Long = SystemClock.uptimeMillis(),
             answerWidth: Float = .94f) {
        val was = motion.stage
        if (stage != was) {
            optical?.show(stage,now,0,answerHeight,answerTop.toInt(),answerWidth)
        }
        motion.show(stage,now,answerHeight,animate,answerWidth)
        if (stage != was || motion.moving(now) || (!animate && stage == Stage.ANSWER)) invalidate()
    }
    override fun onDraw(canvas: Canvas) {
        if (failed || width <= 0) return
        val save = canvas.save()
        try {
            val now = GlassTiming.frameTime(drawingTime,SystemClock.uptimeMillis())
            if (demo != null && now-birth >= 2990L) show(Stage.CLOSED,now=now)
            val f = motion.sample(now)
            getLocationOnScreen(loc)
            val w = (anchorUnit ?: BixbyMotion.unit(width,height)).toFloat()
            val cx = anchorX?.let { it.toFloat()-loc[0] } ?: (width*.5f)
            val top = shader.bindGlass(f,motion,now,w,cx,loc[1],anchorY ?: loc[1],answerTop)
            val h = f.h*w
            val rx = w*f.w*.5f
            shell.alpha = (255*f.opacity).roundToInt().coerceIn(0,255)
            val pad = if (f.wave>.001f) w*.106f else 1f
            if (shell.alpha>0) canvas.drawRect(cx-rx-pad,top-pad,cx+rx+pad,top+h+pad,shell)
            if (f.card>.04f) {
                light.color = Color.WHITE
                light.alpha = (209f*f.card*f.opacity).toInt()
                val y = top + h - .028f*w
                canvas.drawRoundRect(cx-.069f*w,y,cx+.069f*w,y+.009f*w,.005f*w,.005f*w,light)
            }
            if (motion.moving(now) || (animate && motion.stage.isOrb)) {
                if (economical) postInvalidateDelayed(30L) else postInvalidateOnAnimation()
            }
        } catch (_: Throwable) {
            failed = true
            post { failure?.invoke() }
        } finally {
            canvas.restoreToCount(save)
        }
    }
    private val finish: Runnable = Runnable {
        val parent = demo
        parent?.removeOnLayoutChangeListener(resize)
        demo = null
        optical?.clear()
        optical = null
        if (active === this) active = null
        removeCallbacks(finishLater)
        removeCallbacks(closeDemo)
        parent?.overlay?.remove(this)
    }
    private val finishLater: Runnable = Runnable { finish.run() }
    private val closeDemo = Runnable { invalidate() }
    override fun onDetachedFromWindow() {
        super.onDetachedFromWindow()
        if (demo != null) {
            demo?.removeOnLayoutChangeListener(resize)
            demo = null
            optical?.clear()
            optical = null
            if (active === this) active = null
            removeCallbacks(finishLater)
            removeCallbacks(closeDemo)
        }
    }
    companion object {
        private var active: BixbySurface? = null
        private val resize = OnLayoutChangeListener { root,_,_,_,_,_,_,_,_ ->
            active?.takeIf { it.demo === root }?.let {
                it.layout(0,0,root.width,root.height)
                it.invalidate()
            }
        }
        fun preview(root: ViewGroup): Boolean {
            if (!root.isAttachedToWindow || root.width <= 0 || root.height <= 0) return false
            active?.finish?.run()
            return runCatching {
                val view = BixbySurface(root.context)
                active = view
                view.demo = root
                view.failure = { view.finish.run() }
                view.optical = runCatching {
                    root.findViewById<View>(android.R.id.content)?.let { BixbyRefraction(it) }
                }.getOrNull()
                view.layout(0,0,root.width,root.height)
                view.show(Stage.LISTENING,now=view.birth)
                root.overlay.add(view)
                root.addOnLayoutChangeListener(resize)
                view.postDelayed(view.closeDemo,2995L)
                view.postDelayed(view.finishLater,2995L+BixbyMotion.MAX_CLOSE+60L)
                true
            }.getOrElse { active?.finish?.run(); false }
        }
    }
}
