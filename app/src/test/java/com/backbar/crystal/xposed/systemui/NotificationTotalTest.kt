package com.backbar.crystal.xposed.systemui

import org.junit.Assert.assertEquals
import org.junit.Test

class NotificationTotalTest {
    // Use the same reflected field names as the Samsung row and container.
    private class Row {
        var mWillBeGone = false
        var mRemoved = false
        var mDismissed = false
        var mKeepInParentForDismissAnimation = false
        var mNotificationParent: Row? = null
        var mIsSummaryWithChildren = false
        var mChildrenContainer: Container? = null
        fun group(total: Int, attached: Int) = apply {
            mIsSummaryWithChildren = true
            mChildrenContainer = Container(this,total,List(attached) {
                Row().also { it.mNotificationParent = this }
            })
        }
    }
    private class Container(var mContainingNotification: Row, var mUntruncatedChildCount: Int,
                            val mAttachedChildren: List<Row>)

    private fun count(vararg rows: Row) = rows.sumOf { NotificationTotal.units(it,gone = false) }

    @Test fun fullCountReplacesBothBadgeAndAttachedRows() {
        val summary = Row().group(32,3)
        assertEquals(32,count(summary))
        assertEquals(32,count(summary,*summary.mChildrenContainer!!.mAttachedChildren.toTypedArray()))
    }
    @Test fun oneUiCanRenderNoChildrenAtAll() {
        assertEquals(104,count(Row().group(104,0)))
        assertEquals(1,count(Row().group(0,0)))
    }
    @Test fun collapsedGroupsAndSinglesAddUpWithoutLimit() {
        assertEquals("19 Notifications",CountPolicy.label(count(Row(),Row().group(12,2),Row().group(6,1))))
        assertEquals("1063 Notifications",CountPolicy.label(count(Row().group(1000,3),Row().group(63,0))))
    }
    @Test fun changesWithNoChangeInVisibleCardCount() {
        val row = Row().group(22,2)
        for (n in listOf(22,23,180,4,2)) {
            row.mChildrenContainer!!.mUntruncatedChildCount = n
            assertEquals(n,count(row))
        }
        row.mIsSummaryWithChildren = false
        assertEquals("1 Notification",CountPolicy.label(count(row)))
        row.mRemoved = true
        assertEquals("",CountPolicy.label(count(row)))
    }
    @Test fun shelfAndHiddenRows() {
        val row = Row().group(8,1)
        assertEquals(0,NotificationTotal.units(row,gone = true))
        assertEquals(8,NotificationTotal.units(row,gone = false))
        row.mDismissed = true
        assertEquals(0,NotificationTotal.units(row,gone = false))
    }
    @Test fun untruncatedMissingUsesCollapsedChildrenWithoutReadingText() {
        val row = Row().group(-1,7)
        val children = row.mChildrenContainer!!.mAttachedChildren
        assertEquals(7,count(row))
        children[0].mRemoved = true
        children[1].mDismissed = true
        children[2].mKeepInParentForDismissAnimation = true
        children[3].mNotificationParent = Row()
        assertEquals(3,count(row))
    }
    @Test fun staleOrUnsupportedLayoutsFallBackToOne() {
        val row = Row().group(91,1)
        row.mChildrenContainer!!.mContainingNotification = Row()
        assertEquals(1,count(row))
        assertEquals(1,NotificationTotal.units(Any(),gone = false))
    }
    @Test fun unrelatedRowsCannotKeepAZeroCountAlive() {
        assertEquals(0,count(Row().apply { mRemoved = true },Row().apply { mDismissed = true },
            Row().apply { mWillBeGone = true },Row().apply { mKeepInParentForDismissAnimation = true }))
    }
}
