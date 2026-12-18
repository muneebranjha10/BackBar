package com.backbar.crystal.assistant

import android.animation.ValueAnimator
import android.content.Context
import android.graphics.*
import android.os.SystemClock
import android.view.View
import android.view.ViewGroup
import kotlin.math.*

/** A touch-through decoration. Only the settings preview paints sample text. */
internal class BixbySurface(context: Context) : View(context) {
    private val shader = RuntimeShader(BixbyShader.SHELL)
    private val shell = Paint(Paint.ANTI_ALIAS_FLAG).also { it.shader = shader }
    private val light = Paint(Paint.ANTI_ALIAS_FLAG)
    private val motion = BixbyMotion()
    private val birth = SystemClock.uptimeMillis()
    var failure: (() -> Unit)? = null
    private var failed = false
    private var demo: ViewGroup? = null
    private var optical: BixbyRefraction? = null
    private var listeningSince = birth
    private var replySince = birth
    private var thinkingSince = birth
    var answerTop = 0f
    private val demoTypeface by lazy { Typeface.create(Typeface.SANS_SERIF,500,false) }
    private var top = 0f
    private val loc = IntArray(2)
    private val animate = ValueAnimator.areAnimatorsEnabled()
    private val glow = RadialGradient(0f,0f,1f,
        intArrayOf(Color.WHITE,0xffcbdeff.toInt(),0x927c9fff.toInt(),0x006297ff),
        floatArrayOf(0f,.20f,.42f,1f),Shader.TileMode.CLAMP)
    init {
        isClickable = false
        isFocusable = false
        importantForAccessibility = IMPORTANT_FOR_ACCESSIBILITY_NO
        setWillNotDraw(false)
    }

    fun show(stage: Stage, answerHeight: Float = .52f, now: Long = SystemClock.uptimeMillis()) {
        val was = motion.stage
        if (stage != was) {
            if (stage == Stage.LISTENING) listeningSince = now
            if (stage == Stage.ANSWER) replySince = now
            if (stage == Stage.THINKING) thinkingSince = now
            optical?.show(stage,now,0,answerHeight,answerTop.toInt())
        }
        motion.show(stage,now,answerHeight,animate)
        if (stage != was || motion.moving(now) || (!animate && stage == Stage.ANSWER)) invalidate()
    }
    private fun advanceDemo(now: Long) {
        when (now-birth) {
            in 0L..3050L -> show(Stage.LISTENING,now=now)
            in 3051L..3670L -> show(Stage.THINKING,now=now)
            in 3671L..6130L -> show(Stage.ANSWER,now=now)
            else -> show(Stage.CLOSED,now=now)
        }
    }
    override fun onDraw(canvas: Canvas) {
        if (failed || width <= 0) return
        val save = canvas.save()
        try {
            val now = SystemClock.uptimeMillis()
            if (demo != null) advanceDemo(now)
            val f = motion.sample(now)
            getLocationOnScreen(loc)
            val w = width.toFloat()
            val pin = max(0f,w*BixbyMotion.TOP-loc[1])
            top = pin + (max(answerTop,w*.028f)-pin)*f.card
            val h = f.h*w
            val cx = w*.5f
            val cy = top+h*.5f
            val rx = w*f.w*.5f
            val t = if (animate) (now-listeningSince)%600000L / 1000f else .55f
            shader.setFloatUniform("center",cx,cy)
            shader.setFloatUniform("size",rx,h*.5f)
            shader.setFloatUniform("radius",f.r*w)
            shader.setFloatUniform("wave",f.wave)
            shader.setFloatUniform("card",f.card)
            shader.setFloatUniform("time",t)
            shell.alpha = (255*f.opacity).roundToInt()
            canvas.drawRect(cx-rx-1,top-1,cx+rx+1,top+h+1,shell)
            if (f.dots>.02f) {
                val build = if (animate) ((now-thinkingSince-115L)/180f).coerceIn(0f,1f) else 1f
                val opacity = f.opacity*f.dots*build
                val radius = .020f*w*build
                val x0 = cx-rx+h*.52f
                light.shader = glow
                for (i in 0..5) {
                    val angle = t*4.4f+i*PI.toFloat()/3
                    val z = canvas.save()
                    canvas.translate(x0+cos(angle)*radius,cy+sin(angle)*radius)
                    val scale = .020f*w*(.85f+.15f*sin(t*9f-i))
                    canvas.scale(scale,scale)
                    light.alpha = (opacity*(188+66*sin(t*8f-i))).toInt()
                    canvas.drawCircle(0f,0f,1f,light)
                    canvas.restoreToCount(z)
                }
                light.shader = null
            }
            if (f.card>.04f) {
                light.color = Color.WHITE
                light.alpha = (209f*f.card*f.opacity).toInt()
                val y = top + h - .028f*w
                canvas.drawRoundRect(cx-.069f*w,y,cx+.069f*w,y+.009f*w,.005f*w,.005f*w,light)
                if (demo != null) drawDemo(canvas,now,w,f)
            }
            if (motion.moving(now) || (animate && (motion.stage == Stage.LISTENING ||
                    motion.stage == Stage.THINKING)) || (demo!=null && now-birth < 4120L)) {
                postInvalidateOnAnimation()
            }
        } catch (_: Throwable) {
            failed = true
            post { failure?.invoke() }
        } finally {
            canvas.restoreToCount(save)
        }
    }
    private fun drawDemo(canvas: Canvas, now: Long, w: Float, f: Bubble) {
        val a = if (animate) BixbyMotion.replyOpacity(now-replySince) else 1f
        if (a<=0f) return
        light.alpha = (255*a*f.card*f.opacity).toInt()
        light.textSize = w*.041f
        light.typeface = demoTypeface
        val replyAt = top + w*(.111f+.014f*(1f-a))
        val replySize = w*.055f
        light.setShadowLayer((1f-a)*w*.028f,0f,0f,0xb0ccddff.toInt())
        for ((i,line) in sample.withIndex()) canvas.drawText(line,.119f*w,replyAt+i*replySize,light)
        light.clearShadowLayer()
    }

    private val finish: Runnable = Runnable {
        val parent = demo
        demo = null
        optical?.clear()
        optical = null
        if (active === this) active = null
        removeCallbacks(finishLater)
        removeCallbacks(endCard)
        parent?.overlay?.remove(this)
    }
    private val finishLater: Runnable = Runnable { finish.run() }
    private val endCard = Runnable { invalidate() }
    override fun onDetachedFromWindow() {
        super.onDetachedFromWindow()
        if (demo != null) {
            demo = null
            optical?.clear()
            optical = null
            if (active === this) active = null
            removeCallbacks(finishLater)
            removeCallbacks(endCard)
        }
    }
    companion object {
        private var active: BixbySurface? = null
        private val sample = listOf("I can help you with all sorts of", "things, like sending messages,",
            "making calls, setting timers, and", "answering your questions. You can",
            "also just ask, “What can you do?”", "to see more examples.")
        fun preview(root: ViewGroup): Boolean {
            if (!root.isAttachedToWindow || root.width !in 1 until root.height) return false
            active?.finish?.run()
            return runCatching {
                val view = BixbySurface(root.context)
                active = view
                view.demo = root
                view.failure = { view.finish.run() }
                view.optical = runCatching {
                    root.findViewById<View>(android.R.id.content)?.let { BixbyRefraction(it) }
                }.getOrNull()
                view.answerTop = maxOf(root.width*.028f,
                    (root.rootWindowInsets?.getInsets(android.view.WindowInsets.Type.statusBars() or
                        android.view.WindowInsets.Type.displayCutout())?.top ?: 0) + root.width*.009f)
                view.layout(0,0,root.width,(root.width*.84f).toInt())
                root.overlay.add(view)
                view.postDelayed(view.endCard,6150L)
                view.postDelayed(view.finishLater,6360L)
                true
            }.getOrElse { active?.finish?.run(); false }
        }
    }
}
