package com.backbar.crystal.xposed.systemui

import com.backbar.crystal.xposed.hook.call
import com.backbar.crystal.xposed.hook.field

/**
 * The caller iterates the direct children of the keyguard stack. Never scan
 * the raw notification collection, app badges or message text. A group
 * replaces its summary. Its attached children may all be invisible.
 */
internal object NotificationTotal {
    private fun live(row: Any) = row.field("mRemoved") != true && row.field("mWillBeGone") != true &&
        row.field("mDismissed") != true && row.field("mKeepInParentForDismissAnimation") != true

    fun units(row: Any, gone: Boolean): Int {
        // Follow getNotGoneChildCount. The shelf and maximum card limit
        // can make a live row transparent or INVISIBLE without removing it.
        if (gone) return 0
        if (!live(row) || row.field("mNotificationParent") != null) return 0
        val summary = row.field("mIsSummaryWithChildren") as? Boolean
            ?: (row.call("isSummaryWithChildren") == true)
        if (!summary) return 1
        val container = row.field("mChildrenContainer")
        val owner = container.field("mContainingNotification")
        if (owner != null && owner !== row) return 1

        // GroupCountCoordinator writes the full count before the UI cuts
        // the list down to the small number of rows it needs to render.
        val full = (container.field("mUntruncatedChildCount") as? Number)?.toInt() ?: 0
        if (full > 0) return full
        val children = container.field("mAttachedChildren") as? List<*>
            ?: row.call("getAttachedChildren") as? List<*> ?: return 1
        var n = 0
        for (i in children.indices) {
            val child = children[i] ?: continue
            if (child === row || !live(child)) continue
            val parent = child.field("mNotificationParent")
            if (parent == null || parent === row) n++
        }
        return CountPolicy.contribution(n)
    }
}
