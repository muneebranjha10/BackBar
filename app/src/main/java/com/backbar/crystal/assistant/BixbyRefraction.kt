package com.backbar.crystal.assistant

import android.graphics.RenderEffect
import android.graphics.RuntimeShader
import android.os.SystemClock
import android.view.View

/** Local GPU input. The assistant receives no image, icon or wallpaper data. */
internal class BixbyRefraction(private val host: View) : Runnable, View.OnAttachStateChangeListener {
    private val shader = RuntimeShader(BixbyShader.LENS)
    private val motion = BixbyMotion()
    private val xy = IntArray(2)
    private var applied = false
    private var running = false
    private var anchor = 0
    fun show(listening: Boolean, since: Long, top: Int = 0) {
        if (!listening && !running && !applied) return
        val next = if (listening) Stage.LISTENING else Stage.THINKING
        if (next == motion.stage && (applied || running) && top == anchor) return
        if (listening) anchor = top
        motion.show(next, since, animate = android.animation.ValueAnimator.areAnimatorsEnabled())
        host.removeCallbacks(this)
        if (!running && !applied) host.addOnAttachStateChangeListener(this)
        running = true
        run()
    }
    override fun run() {
        runCatching {
            val now = SystemClock.uptimeMillis()
            if (!host.isAttachedToWindow || !host.isShown || host.width <= 0 ||
                host.width >= host.height || !host.isHardwareAccelerated) return clear()
            val frame = motion.sample(now)
            val moving = motion.moving(now)
            if (frame.wave <= .001f && !moving) return clear()
            val w = host.rootView.width.toFloat()
            host.getLocationOnScreen(xy)
            shader.setFloatUniform("center",w*.5f-xy[0],maxOf(w*BixbyMotion.TOP,anchor.toFloat())+w*frame.h*.5f-xy[1])
            shader.setFloatUniform("size",w*frame.w*.5f,w*frame.h*.5f)
            shader.setFloatUniform("radius",w*frame.r)
            shader.setFloatUniform("power",frame.wave)
            host.setRenderEffect(RenderEffect.createRuntimeShaderEffect(shader,"content"))
            applied = true
            running = moving
            if (moving) host.postOnAnimation(this)
        }.onFailure { clear() }
    }
    fun clear() {
        host.removeCallbacks(this)
        host.removeOnAttachStateChangeListener(this)
        if (applied) runCatching { host.setRenderEffect(null) }
        applied = false
        running = false
    }
    override fun onViewDetachedFromWindow(v: View) = clear()
    override fun onViewAttachedToWindow(v: View) = Unit
}
