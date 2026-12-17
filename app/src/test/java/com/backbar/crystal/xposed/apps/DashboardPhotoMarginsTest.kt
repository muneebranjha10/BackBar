package com.backbar.crystal.xposed.apps

import com.backbar.crystal.xposed.apps.DashboardPhotoMargins.Box
import com.backbar.crystal.xposed.apps.DashboardPhotoMargins.Card
import org.junit.Assert.*
import org.junit.Test

class DashboardPhotoMarginsTest {
    private val safe = Box(0,82,1080,2240)
    private val band = Box(28,245,1052,2240)
    private fun card(x: Int=28,r: Int=1052,t: Int=350,b: Int=480,
                     top: Boolean=true,bottom: Boolean=true) = Card(Box(x,t,r,b),55f,top,bottom)
    @Test fun viewportAndRowsReportTheObservedNarrowGutter() {
        val f = DashboardPhotoMargins.frame(safe,band,listOf(card()),2.625f)!!
        assertEquals(listOf(Box(0,245,28,2240),Box(1052,245,1080,2240)),f.strips)
        assertEquals(1,f.ends.size)
        // Full-width recycler with equally inset rows is the other OEM layout.
        assertEquals(f,DashboardPhotoMargins.frame(safe,band.copy(l=0,r=1080),listOf(card()),2.625f))
        // Full-width raw child under the same measured horizontal clip.
        assertEquals(f.strips,DashboardPhotoMargins.frame(safe,band,listOf(card(0,1080)),2.625f)!!.strips)
    }
    @Test fun edgesFollowOutermostRowNotOneNarrowPreference() {
        val rows = listOf(card(18,1060),card(54,1020,t=500,b=640))
        val f = DashboardPhotoMargins.frame(safe,band.copy(l=0,r=1080),rows,2.625f)!!
        assertEquals(18,f.strips[0].r)
        assertEquals(1060,f.strips[1].l)
        for (strip in f.strips) for (row in rows) assertFalse(strip.intersects(row.bounds))
    }
    @Test fun screenEdgesStatusBarImeAndCutoutsAreNotDashboardPixels() {
        val usable = Box(20,100,1050,1670)
        val f=DashboardPhotoMargins.frame(usable,Box(30,60,1030,2180),
            listOf(card(x=30,r=1030)),2f)!!
        assertEquals(Box(20,100,1050,1670),f.body)
        assertTrue(f.strips.all { it.intersection(usable) == it })
        assertFalse(f.strips.any { it.intersects(Box(0,1670,1080,2340)) })
    }
    @Test fun scrollingDoesNotCreateNewRoundedEndsAtClipBoundary() {
        val top = card(t=180,b=310,top=false,bottom=true)
        val plain = card(t=800,b=950,top=false,bottom=false)
        val below = card(t=2270,b=2400)
        val f = DashboardPhotoMargins.frame(safe,band,listOf(top,plain,below),2.625f)!!
        assertEquals(listOf(top),f.ends)
        assertEquals(180,f.ends.single().bounds.t) // do not round an artificial clipped top
        assertEquals(245,f.body.t)
    }
    @Test fun noWidePaneGuessOrEmptyState() {
        val rightPane = Box(560,245,1052,2240)
        assertNull(DashboardPhotoMargins.frame(safe,rightPane,listOf(card(568,1040)),2.625f))
        assertNull(DashboardPhotoMargins.frame(safe,band,listOf(card(220,860)),2.625f))
        assertNull(DashboardPhotoMargins.frame(safe,band,emptyList(),2.625f))
        assertNull(DashboardPhotoMargins.frame(safe,band,listOf(card()),Float.NaN))
    }
    @Test fun restoreRemovesAllWorkInFlushFlatLayout() {
        assertNull(DashboardPhotoMargins.frame(safe,safe,
            listOf(card(0,1080,top=false,bottom=false)),2.625f))
        assertNull(DashboardPhotoMargins.frame(safe,Box(0,245,0,245),listOf(card()),2.625f))
    }

    @Test fun realContourCoversOnlyGuttersAndOutsideOfRoundedEnds() {
        val f = DashboardPhotoMargins.frame(safe,band,listOf(card()),2.625f)!!
        fun paints(px: Int, py: Int): Boolean {
            val x = px+.5f; val y = py+.5f
            var inside = false
            DashboardPhotoMargins.trace(f, object : DashboardPhotoMargins.PathSink {
                override fun strip(box: Box) {
                    if (x>=box.l && x<box.r && y>=box.t && y<box.b) inside=true
                }
                override fun wedge(cornerX: Float,cornerY: Float,startX: Float,startY: Float,
                                   left: Float,top: Float,diameter: Float,angle: Float) {
                    val n=diameter/2; val cx=left+n; val cy=top+n
                    val dx=x-cx; val dy=y-cy
                    // The two radii bound the square containing this exterior.
                    if (x>=minOf(cornerX,cx) && x<maxOf(cornerX,cx) && y>=minOf(cornerY,cy) && y<maxOf(cornerY,cy) &&
                        dx*dx+dy*dy>n*n) inside=true
                    // Verify the arc really starts at the supplied edge tangent.
                    val theta=Math.toRadians(angle.toDouble())
                    assertEquals(startX,cx+n*kotlin.math.cos(theta).toFloat(),.001f)
                    assertEquals(startY,cy+n*kotlin.math.sin(theta).toFloat(),.001f)
                }
            })
            return inside && y >= f.body.t && y < f.body.b
        }
        for ((x,y) in listOf(2 to 440,1076 to 440,29 to 351,1050 to 351,29 to 478,1050 to 478))
            assertTrue("expected wallpaper at ($x,$y)",paints(x,y))
        for ((x,y) in listOf(540 to 390,84 to 352,995 to 476,2 to 2241,2 to 90))
            assertFalse("must preserve original pixel at ($x,$y)",paints(x,y))
    }

    @Test fun nativeControlAndScrollbarAlwaysWinWhenTheyCrossAMargin() {
        val f = DashboardPhotoMargins.frame(safe,band,listOf(card()),2.625f)!!
        val switch = Box(20,350,75,420)
        val scrollbar = Box(1045,250,1052,1200)
        assertEquals(switch,f.guard(switch))
        assertEquals(scrollbar,f.guard(scrollbar))
        assertNull(f.guard(Box(180,380,800,400)))
        assertNull(f.guard(Box(5,2250,750,2330)))
    }
}
