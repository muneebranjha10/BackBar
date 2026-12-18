package com.backbar.crystal.assistant

import android.animation.ValueAnimator
import android.graphics.RenderEffect
import android.graphics.RuntimeShader
import android.os.SystemClock
import android.view.View
import android.view.ViewGroup

/** Local GPU input. The assistant receives no image, icon or wallpaper data. */
internal class BixbyRefraction(private val host: View) : Runnable, View.OnAttachStateChangeListener {
    private val shader = RuntimeShader(BixbyShader.LENS)
    private val motion = BixbyMotion()
    private val xy = IntArray(2)
    private var applied = false
    private var running = false
    private var centerX: Int? = null
    private var unit: Int? = null
    private var anchor = 0
    private var answerTop = 0
    private var answerHeight = .52f
    private var answerWidth = .94f
    private var tail: BixbySurface? = null
    private var overlayHost: ViewGroup? = null
    private var rootWidth = 0
    private var rootHeight = 0

    fun show(stage: Stage, since: Long, top: Int = 0, height: Float = .52f, cardTop: Int = 0,
             width: Float = .94f, detached: Boolean = false, x: Int? = null, scale: Int? = null) {
        if (stage == Stage.CLOSED) {
            if (!ValueAnimator.areAnimatorsEnabled()) return clear()
            if (motion.stage != Stage.CLOSED) motion.show(stage,since)
            if (!motion.moving(SystemClock.uptimeMillis())) return clear()
            // Samsung may remove its window before the release completes.
            // Finish just the remaining frames in the existing launcher decor.
            if (detached && tail == null) {
                val root = host.rootView as? ViewGroup ?: return clear()
                val view = BixbySurface(root.context,motion)
                view.failure = { clear() }
                view.anchorY = anchor
                view.anchorX = centerX
                view.anchorUnit = unit
                view.answerTop = answerTop.toFloat()
                view.layout(0,0,root.width,root.height)
                overlayHost = root
                tail = view
                root.overlay.add(view)
            }
        } else {
            removeTail()
            if (stage == motion.stage && (applied || running) && top == anchor &&
                x == centerX && scale == unit &&
                height == answerHeight && width == answerWidth && cardTop == answerTop &&
                rootWidth == host.rootView.width && rootHeight == host.rootView.height) return
            anchor = top
            centerX = x
            unit = scale
            answerTop = cardTop
            answerHeight = height
            answerWidth = width
            motion.show(stage,since,height,ValueAnimator.areAnimatorsEnabled(),width)
        }
        host.removeCallbacks(this)
        if (!running && !applied) host.addOnAttachStateChangeListener(this)
        running = true
        run()
    }
    override fun run() {
        runCatching {
            val now = SystemClock.uptimeMillis()
            if (!host.isAttachedToWindow || !host.isShown || host.width <= 0 ||
                host.height <= 0 || !host.isHardwareAccelerated) return clear()
            val frame = motion.sample(now)
            val moving = motion.moving(now)
            if (frame.wave+frame.card <= .001f && !moving) return clear()
            rootWidth = host.rootView.width
            rootHeight = host.rootView.height
            val w = (unit ?: BixbyMotion.unit(rootWidth,rootHeight)).toFloat()
            val cx = centerX?.toFloat() ?: (rootWidth*.5f)
            host.getLocationOnScreen(xy)
            shader.bindGlass(frame,motion,now,w,cx-xy[0],xy[1],anchor,answerTop.toFloat())
            host.setRenderEffect(RenderEffect.createRuntimeShaderEffect(shader,"content"))
            applied = true
            running = moving || (motion.stage.isOrb && ValueAnimator.areAnimatorsEnabled())
            if (running) host.postOnAnimation(this)
        }.onFailure { clear() }
    }
    private fun removeTail() {
        tail?.let { view ->
            view.failure = null
            runCatching { overlayHost?.overlay?.remove(view) }
        }
        tail = null
        overlayHost = null
    }
    fun clear() {
        host.removeCallbacks(this)
        host.removeOnAttachStateChangeListener(this)
        removeTail()
        if (applied) runCatching { host.setRenderEffect(null) }
        applied = false
        running = false
    }
    override fun onViewDetachedFromWindow(v: View) = clear()
    override fun onViewAttachedToWindow(v: View) = Unit
}