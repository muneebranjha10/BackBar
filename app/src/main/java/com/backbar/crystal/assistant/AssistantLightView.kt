package com.backbar.crystal.assistant

import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.RuntimeShader
import android.os.SystemClock
import android.view.RoundedCorner
import android.view.View
import android.view.ViewGroup
import java.lang.ref.WeakReference

/** Both the local preview and SystemUI render this same non-interactive surface. */
internal class AssistantLightView(context: Context, warm: Boolean, val started: Long) : View(context) {
    constructor(context: Context) : this(context,false,SystemClock.uptimeMillis())

    private val light = RuntimeShader(EDGE_LIGHT)
    private val ink = Paint().apply { shader = light }
    private var radius = 0f
    private var button = 0f
    var failed: (() -> Unit)? = null

    init {
        importantForAccessibility = IMPORTANT_FOR_ACCESSIBILITY_NO
        isFocusable = false
        isClickable = false
        light.setFloatUniform("warm", if (warm) 1f else 0f)
    }

    override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) {
        if (w <= 0 || h <= 0) return
        val short = minOf(w,h).toFloat()
        radius = (rootWindowInsets?.getRoundedCorner(RoundedCorner.POSITION_TOP_RIGHT)?.radius
            ?.takeIf { it > 0 }?.toFloat() ?: (short*.072f)).coerceAtMost(short*.22f)
        val y = runCatching {
            val id = resources.getIdentifier("physical_power_button_center_screen_location_y","dimen","android")
            if (id == 0) 0f else resources.getDimension(id)
        }.getOrDefault(0f)
        button = AssistantMotion.origin(y,h)
    }

    override fun onDraw(canvas: Canvas) {
        if (width <= 0 || height <= 0) return
        val elapsed = SystemClock.uptimeMillis() - started
        if (elapsed >= AssistantMotion.DURATION) return
        runCatching {
            check(canvas.isHardwareAccelerated)
            light.setFloatUniform("size",width.toFloat(),height.toFloat())
            light.setFloatUniform("time",AssistantMotion.seconds(elapsed))
            light.setFloatUniform("radius",radius)
            light.setFloatUniform("keyY",button)
            val save = canvas.save()
            try {
                // Skip the empty middle even on drivers without branch pruning.
                val margin = minOf(width,height)*.17f
                canvas.clipOutRect(margin,margin,width-margin,height-margin)
                canvas.drawRect(0f,0f,width.toFloat(),height.toFloat(),ink)
            } finally { canvas.restoreToCount(save) }
            postInvalidateOnAnimation()
        }.onFailure { failed?.let { callback -> failed = null; post { callback() } } }
    }

    companion object {
        private var previous = WeakReference<AssistantLightView>(null)
        private var warmNext = false
        fun preview(root: ViewGroup): Boolean = runCatching {
            require(root.isAttachedToWindow && root.isShown && root.isHardwareAccelerated &&
                root.width > 0 && root.height > 0)
            previous.get()?.let { root.overlay.remove(it) }
            val light = AssistantLightView(root.context,warmNext,SystemClock.uptimeMillis())
            warmNext = !warmNext
            light.layout(0,0,root.width,root.height)
            root.overlay.add(light)
            previous = WeakReference(light)
            root.postDelayed({ root.overlay.remove(light) }, AssistantMotion.DURATION)
            true
        }.getOrDefault(false)
    }
}
