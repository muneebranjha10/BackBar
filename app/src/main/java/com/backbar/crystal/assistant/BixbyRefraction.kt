package com.backbar.crystal.assistant

import android.animation.ValueAnimator
import android.graphics.Bitmap
import android.os.SystemClock
import android.view.View
import android.view.ViewGroup

/** Local GPU input. The assistant receives no image, icon or wallpaper data. */
internal class BixbyRefraction(private val host: View) : View.OnAttachStateChangeListener {
    private var layer: OrbBackdrop? = null
    private var photo: Bitmap? = null
    private val motion = BixbyMotion()
    private var centerX: Int? = null
    private var unit: Int? = null
    private var anchor = 0
    private var answerTop = 0
    private var answerHeight = .52f
    private var answerWidth = .94f
    private var tail: BixbySurface? = null
    private var overlayHost: ViewGroup? = null
    fun followUp(bar: IntArray?) { layer?.followUp(bar) }

    fun wallpaper(bitmap: Bitmap?) {
        photo = bitmap
        layer?.sync(anchor,answerTop,answerWidth,answerHeight,centerX,unit,bitmap)
    }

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
            if (stage == motion.stage && layer != null && top == anchor &&
                x == centerX && scale == unit &&
                height == answerHeight && width == answerWidth && cardTop == answerTop) return
            anchor = top
            centerX = x
            unit = scale
            answerTop = cardTop
            answerHeight = height
            answerWidth = width
            motion.show(stage,since,height,ValueAnimator.areAnimatorsEnabled(),width)
        }
        if (layer == null) {
            if (stage == Stage.CLOSED || !host.isAttachedToWindow || !host.isHardwareAccelerated) return clear()
            val root = host.rootView as? ViewGroup ?: return clear()
            if (host === root) return clear()
            val view = OrbBackdrop(host,root,motion) { clear() }
            view.layout(0,0,root.width,root.height)
            layer = view
            overlayHost = root
            root.overlay.add(view)
            host.addOnAttachStateChangeListener(this)
        }
        layer?.sync(anchor,answerTop,answerWidth,answerHeight,centerX,unit,photo)
    }
    private fun removeTail() {
        tail?.let { view ->
            view.failure = null
            runCatching { overlayHost?.overlay?.remove(view) }
        }
        tail = null
    }
    fun clear() {
        host.removeOnAttachStateChangeListener(this)
        removeTail()
        layer?.let { view -> runCatching { overlayHost?.overlay?.remove(view) } }
        layer = null
        overlayHost = null
        photo = null
    }
    override fun onViewDetachedFromWindow(v: View) = clear()
    override fun onViewAttachedToWindow(v: View) = Unit
}