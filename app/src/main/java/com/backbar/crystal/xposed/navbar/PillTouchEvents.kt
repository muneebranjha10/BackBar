package com.backbar.crystal.xposed.navbar

/** A native MotionEvent can pass through several nested Samsung hooks.
 * Retain a small bounded history for the current physical gesture.
 */
internal class PillTouchEvents {
    private data class Key(val time: Long, val action: Int, val pointers: Int)
    private val seen = LinkedHashSet<Key>()
    private var gesture = Long.MIN_VALUE

    fun accept(downTime: Long, eventTime: Long, action: Int, pointers: Int): Boolean {
        if (gesture != downTime) {
            // Do not resurrect an older gesture arriving via a late callback.
            if (downTime < gesture) return false
            gesture = downTime
            seen.clear()
        }
        if (!seen.add(Key(eventTime, action, pointers))) return false
        if (seen.size > 64) {
            val it = seen.iterator()
            it.next()
            it.remove()
        }
        return true
    }
}
