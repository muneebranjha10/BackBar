package com.backbar.crystal.assistant

import android.content.Context
import android.graphics.*
import android.graphics.drawable.GradientDrawable
import android.view.Gravity
import android.view.View
import android.widget.LinearLayout
import android.widget.TextView
import kotlin.math.roundToInt

internal class FollowUpBar(context: Context, action: (Int) -> Unit) : LinearLayout(context) {
    private val dp = resources.displayMetrics.density
    val diameter = (44*dp).roundToInt()
    val gap = (8*dp).roundToInt()
    val reserve get() = diameter+gap*3
    private fun glass() = GradientDrawable(GradientDrawable.Orientation.TOP_BOTTOM,
        intArrayOf(0x52ffffff,0x12ffffff,0x3cffffff)).apply {
        cornerRadius = diameter*.5f
        setStroke((.8f*dp).roundToInt().coerceAtLeast(1),0xa8ffffff.toInt())
    }
    init {
        visibility = INVISIBLE
        orientation = HORIZONTAL
        layoutDirection = LAYOUT_DIRECTION_LTR
        for (i in 0..2) {
            val item: View = if (i == 2) object : View(context) {
                val ink = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                    color = Color.WHITE
                    strokeCap = Paint.Cap.ROUND
                    strokeWidth = 1.65f
                }
                override fun onDraw(canvas: Canvas) {
                    canvas.translate(width*.5f,height*.5f)
                    canvas.scale(dp,dp)
                    ink.style = Paint.Style.FILL
                    canvas.drawRoundRect(-3.3f,-9f,3.3f,3f,3.3f,3.3f,ink)
                    ink.style = Paint.Style.STROKE
                    canvas.drawArc(-6f,-6f,6f,6f,0f,180f,false,ink)
                    canvas.drawLine(0f,6f,0f,9f,ink)
                }
            } else TextView(context).apply {
                text = if (i == 0) "+" else "Ask Bixby"
                textSize = if (i == 0) 26f else 17f
                if (i == 1) letterSpacing = -.43f/17f
                setTextColor(Color.WHITE)
                gravity = if (i == 0) Gravity.CENTER else Gravity.CENTER_VERTICAL
                isSingleLine = true
                if (i == 1) setPadding((11*dp).toInt(),0,(10*dp).toInt(),0)
            }
            item.contentDescription = listOf("Bixby actions","Type a follow-up","Speak to Bixby")[i]
            item.background = glass()
            item.setOnClickListener { action(i) }
            item.isFocusable = true
            addView(item,LayoutParams(if (i == 1) 0 else diameter,diameter,if (i == 1) 1f else 0f)
                .apply { if (i == 1) setMargins(gap,0,gap,0) })
        }
    }
    fun reveal(progress: Float) {
        val t = ReplySheet.barReveal(progress)
        alpha = t
        for (i in 0..2) {
            val child = getChildAt(i)
            val scale = if (i == 1) .91f+.09f*t else .72f+.28f*t
            child.scaleX = scale
            child.scaleY = scale
        }
        translationY = (1f-t)*diameter*.5f
        visibility = if (t > .01f) VISIBLE else INVISIBLE
    }
}

