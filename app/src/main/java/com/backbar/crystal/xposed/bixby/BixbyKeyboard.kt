package com.backbar.crystal.xposed.bixby

import android.view.View
import android.view.ViewGroup
import android.view.accessibility.AccessibilityNodeInfo
import android.view.accessibility.AccessibilityNodeProvider

/** The real Compose button, scoped to the visible compact conversation only. */
internal object BixbyKeyboard {
    private val childId by lazy {
        runCatching { AccessibilityNodeInfo::class.java.getMethod("getChildId", Int::class.javaPrimitiveType) }.getOrNull()
    }

    private fun provider(view: View, depth: Int = 0): AccessibilityNodeProvider? {
        view.accessibilityNodeProvider?.let { return it }
        if (depth < 3 && view is ViewGroup) for (i in 0 until view.childCount)
            provider(view.getChildAt(i),depth+1)?.let { return it }
        return null
    }

    fun open(host: View) {
        runCatching {
            if (!host.isShown || !host.isAttachedToWindow) return
            val id = host.resources.getIdentifier("keyboard_button_description","string",host.context.packageName)
            if (id == 0) return
            val label = host.resources.getString(id)
            val method = childId ?: return
            val nodes = provider(host) ?: return
            val queue = ArrayDeque<Int>()
            queue.add(AccessibilityNodeProvider.HOST_VIEW_ID)
            val seen = hashSetOf<Int>()
            while (queue.isNotEmpty() && seen.size < 32) {
                val key = queue.removeFirst()
                if (!seen.add(key)) continue
                val node = nodes.createAccessibilityNodeInfo(key) ?: continue
                if (node.isEditable || node.isPassword) continue
                if (node.isEnabled && node.isClickable && node.contentDescription?.toString() == label) {
                    nodes.performAction(key,AccessibilityNodeInfo.ACTION_CLICK,null)
                    return
                }
                repeat(node.childCount.coerceAtMost(12)) { i ->
                    val child = method.invoke(node,i) as Long
                    queue.add((child ushr 32).toInt())
                }
            }
        }
    }
}
