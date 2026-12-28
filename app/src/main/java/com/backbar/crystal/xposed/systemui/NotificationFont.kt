package com.backbar.crystal.xposed.systemui

import android.graphics.Paint
import android.graphics.Typeface
import android.os.SystemClock
import android.util.TypedValue
import android.view.ViewGroup
import android.widget.TextView
import com.backbar.crystal.xposed.hook.field

/** Use native text styling only. Never read, replace or restyle the source label. */
internal class NotificationFont(private val sp: Float) {
    private var nextCheck = 0L
    private var configuration = 0
    private var count = -1
    private var fallback: Typeface? = null
    private var spacing = 0f

    private fun badge(group: ViewGroup): TextView? {
        for (i in 0 until group.childCount) {
            val container = group.getChildAt(i).field("mChildrenContainer") ?: continue
            val labels = container.field("mChildrenCountViews") as? List<*>
            if (labels != null) for (view in labels) if (view is TextView) return view
            (container.field("mOverflowNumber") as? TextView)?.let { return it }
        }
        return null
    }

    fun refresh(group: ViewGroup, paint: Paint, force: Boolean): Boolean {
        val now = SystemClock.uptimeMillis()
        val config = group.resources.configuration.hashCode()
        if (!force && count == group.childCount && now < nextCheck && config == configuration)
            return false
        nextCheck = now + 500L
        count = group.childCount
        if (configuration != config || fallback == null) {
            configuration = config
            // Resolve Samsung's current theme, including user-selected fonts.
            val sample = runCatching { TextView(group.context) }.getOrNull()
            fallback = sample?.typeface ?: Typeface.DEFAULT
            spacing = sample?.letterSpacing ?: 0f
        }
        val source = badge(group)
        val face = source?.typeface ?: fallback
        val space = source?.letterSpacing ?: spacing
        val px = TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_SP,sp,group.resources.displayMetrics)
        if (paint.typeface == face && paint.letterSpacing == space && paint.textSize == px) return false
        paint.typeface = face
        paint.letterSpacing = space
        paint.textSize = px
        return true
    }
}
