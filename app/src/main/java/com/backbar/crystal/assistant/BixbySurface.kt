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
    private val bloom = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        shader = RadialGradient(0f,0f,1f,
            intArrayOf(0xffffffff.toInt(),0xbbfff8ed.toInt(),0x38fff4e8,0x00fff4e8),
            floatArrayOf(0f,.20f,.52f,1f),Shader.TileMode.CLAMP)
    }
    // Keep the text bed dark while the lower lip still transmits Home.
    private val bed = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        shader = LinearGradient(0f,0f,0f,1f,
            intArrayOf(0xff08080a.toInt(),0xf008080a.toInt(),0xcc09090b.toInt(),0x0009090b),
            floatArrayOf(0f,.65f,.85f,.988f),Shader.TileMode.CLAMP)
    }
    private val label = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.WHITE
        typeface = Typeface.create(Typeface.DEFAULT,400,false)
        letterSpacing = -.43f/17f
    }
    private val birth = SystemClock.uptimeMillis()
    var failure: (() -> Unit)? = null
    var speech: SpeechLight? = null
    private var failed = false
    private var demo: ViewGroup? = null
    private var demoBar: FollowUpBar? = null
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

    val sheet = ReplySheet()
    private var shadeHeight = 0
    private var shade: LinearGradient? = null
    fun replyFrame(now: Long): Bubble? =
        if (motion.stage == Stage.ANSWER) motion.sample(now) else null

    var nativeConversation = false
    var editorVisible = false
        set(value) {
            if (field == value) return
            field = value
            invalidate()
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
            if (demo != null) {
                val elapsed = now-birth
                when {
                    elapsed >= DEMO_END -> show(Stage.CLOSED,now=now)
                    elapsed >= DEMO_REPLY -> show(Stage.ANSWER,.57f,now)
                    elapsed >= DEMO_WAIT -> show(Stage.THINKING,now=now)
                }
            }
            if (demo != null) {
                val expand = now-birth in DEMO_OPEN until DEMO_FOLD
                if (sheet.open != expand) {
                    sheet.set(expand,now,animate)
                    optical?.followUp(if (expand) demoGeometry() else null)
                }
            }
            val f = motion.sample(now)
            getLocationOnScreen(loc)
            val w = (anchorUnit ?: BixbyMotion.unit(width,height)).toFloat()
            val cx = anchorX?.let { it.toFloat()-loc[0] } ?: (width*.5f)
            val top = shader.bindGlass(f,motion,now,w,cx,loc[1],anchorY ?: loc[1],answerTop)
            val voice = when {
                !animate || motion.stage != Stage.LISTENING -> 0f
                demo != null -> BixbyMotion.demoVoice(now-birth)
                else -> speech?.amplitude(now) ?: 0f
            }
            shader.setFloatUniform("voice",voice)
            shader.setFloatUniform("onset",if (voice > 0f) speech?.onset() ?: voice*.55f else 0f)
            val h = f.h*w
            val rx = w*f.w*.5f
            val progress = if (motion.stage == Stage.ANSWER) sheet.progress(now) else 0f
            if (progress > 0f) {
                if (shadeHeight != height) {
                    shadeHeight = height
                    shade = LinearGradient(0f,0f,0f,height.toFloat(),
                        intArrayOf(0xfc080809.toInt(),0xf309090b.toInt(),0x20090910),
                        floatArrayOf(0f,.73f,1f),Shader.TileMode.CLAMP)
                }
                val side = (width*.5f-rx)*(1f-progress)
                val corner = w*f.r*(1f-progress)
                light.shader = shade
                light.alpha = (255*progress).roundToInt()
                canvas.drawRoundRect(side,top*(1f-progress),width-side,
                    top+h+(height-top-h)*progress,corner,corner,light)
                light.shader = null
            }
            if (motion.stage == Stage.ANSWER && progress != (if (sheet.open) 1f else 0f))
                postInvalidateOnAnimation()
            shell.alpha = (255*f.opacity*(1f-progress)).roundToInt().coerceIn(0,255)
            val pad = if (f.wave>.001f) w*.106f else 1f
            if (f.card > 0f && progress < 1f && h > 0f) {
                val layer = canvas.save()
                canvas.translate(cx-rx,top)
                canvas.scale(1f,h)
                bed.alpha = (255f*f.opacity*f.card*(1f-progress)).roundToInt().coerceIn(0,255)
                canvas.drawRoundRect(0f,0f,2f*rx,1f,w*f.r,w*f.r/h,bed)
                canvas.restoreToCount(layer)
            }
            if (shell.alpha>0) canvas.drawRect(cx-rx-pad,top-pad,cx+rx+pad,top+h+pad,shell)
            val typing = motion.stage == Stage.TYPING
            val reveal = if (typing) motion.fieldReveal(now) else motion.statusProgress(now)
            if (reveal > .25f) {
                val t = ReplySheet.barReveal(reveal)
                label.textSize = w*.0436f
                label.alpha = (255*t*f.opacity).roundToInt().coerceIn(0,255)
                val mid = top+h*(.5f+.09f*(1f-t))
                val x = cx-rx+w*(if (typing) .105f else .178f)
                if (!typing || !editorVisible) canvas.drawText(if (typing) "Ask Bixby" else "Thinking…",x,
                    mid-(label.ascent()+label.descent())*.5f,label)
                if (typing && !nativeConversation) {
                    val magnifier = cx-rx+w*.061f
                    label.style = Paint.Style.STROKE
                    label.strokeWidth = w*.0045f
                    canvas.drawCircle(magnifier,mid-w*.003f,w*.016f,label)
                    canvas.drawLine(magnifier+w*.011f,mid+w*.008f,magnifier+w*.024f,mid+w*.021f,label)
                    label.style = Paint.Style.FILL
                    label.alpha = (255f*f.opacity*((reveal-.35f)/.45f).coerceIn(0f,1f)).roundToInt()
                    val mic = cx+rx-w*.112f
                    canvas.drawRoundRect(mic-.009f*w,mid-.023f*w,mic+.009f*w,mid+.006f*w,.009f*w,.009f*w,label)
                    label.style = Paint.Style.STROKE
                    label.strokeWidth = .004f*w
                    canvas.drawArc(mic-.016f*w,mid-.017f*w,mic+.016f*w,mid+.015f*w,0f,180f,false,label)
                    canvas.drawLine(mic,mid+.015f*w,mic,mid+.024f*w,label)
                    label.style = Paint.Style.FILL
                }
            }
            if (f.dots > .01f) {
                val cycle = motion.dotPhase(now)
                val fade = f.dots*f.dots*f.opacity
                val x0 = cx - (rx - .083f*w)*(1f-f.wave)
                val y0 = top + h*.5f
                light.color = Color.WHITE
                repeat(6) { i ->
                    val angle = i*1.0471976f + .78f*(1f-f.dots)
                    val pulse = Spinner.brightness(angle,cycle)
                    val x = x0+cos(angle)*w*.036f*f.dots*f.dots
                    val y = y0+sin(angle)*w*.036f*f.dots*f.dots
                    val radius = (.0062f+.007f*pulse)*w
                    if (pulse > .01f) {
                        val saveDot = canvas.save()
                        canvas.translate(x,y)
                        val extent = radius*3.4f
                        canvas.scale(extent,extent)
                        bloom.alpha = (fade*pulse*225f).toInt()
                        canvas.drawCircle(0f,0f,1f,bloom)
                        canvas.restoreToCount(saveDot)
                    }
                    light.alpha = (fade*(197f+58f*pulse)).toInt()
                    canvas.drawCircle(x,y,radius,light)
                }
            }
            if (demo != null && motion.stage == Stage.ANSWER) {
                val age = now-birth-DEMO_REPLY
                drawWeatherSample(canvas,cx,top+w*.12f*progress,w,age)
                if (progress > .25f) drawDemoBar(canvas,progress)
                if (animate && age < 500L) postInvalidateOnAnimation()
            }
            if (f.card>.04f && progress < .1f) {
                light.color = Color.WHITE
                light.alpha = (209f*f.card*f.opacity).toInt()
                val y = top + h - .028f*w
                canvas.drawRoundRect(cx-.069f*w,y,cx+.069f*w,y+.009f*w,.005f*w,.005f*w,light)
            }
            if (motion.moving(now) || (animate && (motion.stage.isOrb || motion.stage == Stage.THINKING))) {
                if (economical) postInvalidateDelayed(30L) else postInvalidateOnAnimation()
            }
        } catch (_: Throwable) {
            failed = true
            post { failure?.invoke() }
        } finally {
            canvas.restoreToCount(save)
        }
    }
    // Sample data only in the settings preview. The assistant uses its live result.
    private var tile: LinearGradient? = null
    private var tileWidth = 0f
    private fun drawWeatherSample(canvas: Canvas, cx: Float, top: Float, w: Float, age: Long) {
        val headline = if (animate) BixbyMotion.replyOpacity(age) else 1f
        val detail = if (animate) BixbyMotion.replyOpacity(age-88L) else 1f
        if (headline <= 0f) return
        val save = canvas.save()
        try {
            canvas.translate(cx-w*.5f,top+w*.024f*(1f-headline))
            light.color = Color.WHITE
            light.alpha = (headline*248f).toInt()
            light.textSize = w*.046f
            canvas.drawText("It’s currently cloudy and 17°C in",w*.113f,w*.131f,light)
            canvas.drawText("San Francisco, CA, United States.",w*.113f,w*.19f,light)
            if (detail <= 0f) return
            canvas.translate(0f,w*.036f*(1f-detail))
            if (w != tileWidth) {
                tileWidth = w
                tile = LinearGradient(0f,w*.263f,0f,w*.523f,
                    intArrayOf(0xff13375a.toInt(),0xff356991.toInt(),0xff99bad5.toInt()),
                    floatArrayOf(0f,.65f,1f),Shader.TileMode.CLAMP)
            }
            light.shader = tile
            light.alpha = (detail*247f).toInt()
            canvas.drawRoundRect(w*.07f,w*.263f,w*.93f,w*.523f,w*.084f,w*.084f,light)
            light.shader = null
            light.textSize = w*.036f
            canvas.drawText("San Francisco, CA",w*.114f,w*.361f,light)
            light.textSize = w*.078f
            canvas.drawText("17°",w*.114f,w*.457f,light)
            light.textAlign = Paint.Align.RIGHT
            light.textSize = w*.029f
            canvas.drawText("Mostly Cloudy",w*.884f,w*.422f,light)
            light.textSize = w*.024f
            canvas.drawText("H:19°  L:14°",w*.884f,w*.456f,light)
            light.alpha = (detail*255f).toInt()
            canvas.drawCircle(w*.855f,w*.339f,w*.017f,light)
            canvas.drawRoundRect(w*.825f,w*.338f,w*.886f,w*.359f,w*.012f,w*.012f,light)
        } finally {
            light.shader = null
            light.textAlign = Paint.Align.LEFT
            canvas.restoreToCount(save)
        }
    }

    private fun demoGeometry(): IntArray {
        val bar = requireNotNull(demoBar)
        val inset = rootWindowInsets?.getInsets(android.view.WindowInsets.Type.systemBars() or
            android.view.WindowInsets.Type.displayCutout())?.bottom ?: 0
        return intArrayOf(height-inset-bar.gap-bar.diameter/2,
            (width-4*bar.gap).coerceAtLeast(1),bar.diameter,bar.gap)
    }

    private fun drawDemoBar(canvas: Canvas, progress: Float) {
        val bar = demoBar ?: return
        val b = demoGeometry()
        if (bar.width != b[1]) {
            bar.measure(MeasureSpec.makeMeasureSpec(b[1],MeasureSpec.EXACTLY),
                MeasureSpec.makeMeasureSpec(b[2],MeasureSpec.EXACTLY))
            bar.layout(0,0,b[1],b[2])
        }
        val t = ReplySheet.barReveal(progress)
        val y = b[0]-t*b[2]*.5f
        val save = canvas.saveLayerAlpha(0f,y,width.toFloat(),y+b[2],(255*t).roundToInt())
        canvas.translate(2f*b[3],y)
        bar.draw(canvas)
        canvas.restoreToCount(save)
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
        private const val DEMO_WAIT = 2520L
        private const val DEMO_REPLY = 3860L
        private const val DEMO_OPEN = 5050L
        private const val DEMO_FOLD = 7350L
        private const val DEMO_END = 8000L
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
                view.demoBar = FollowUpBar(root.context) {}.apply { visibility = VISIBLE }
                view.light.typeface = runCatching {
                    Typeface.createFromAsset(root.context.assets,"eclipse/inter.ttf")
                }.getOrNull()
                view.failure = { view.finish.run() }
                view.optical = runCatching {
                    root.findViewById<View>(android.R.id.content)?.let { BixbyRefraction(it) }
                }.getOrNull()
                view.layout(0,0,root.width,root.height)
                view.show(Stage.LISTENING,now=view.birth)
                root.overlay.add(view)
                root.addOnLayoutChangeListener(resize)
                view.postDelayed(view.closeDemo,DEMO_WAIT+5L)
                view.postDelayed(view.closeDemo,DEMO_REPLY+5L)
                view.postDelayed(view.closeDemo,DEMO_OPEN+5L)
                view.postDelayed(view.closeDemo,DEMO_FOLD+5L)
                view.postDelayed(view.closeDemo,DEMO_END+5L)
                view.postDelayed(view.finishLater,DEMO_END+5L+BixbyMotion.MAX_CLOSE+60L)
                true
            }.getOrElse { active?.finish?.run(); false }
        }
    }
}
