package io.github.muneebranjha10.orbitunlock

import android.app.Instrumentation
import android.app.Activity
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.Rect
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.util.Log
import android.view.Gravity
import android.view.PixelCopy
import android.widget.FrameLayout
import android.widget.SeekBar
import android.widget.TextView
import android.view.View
import android.view.ViewGroup
import android.view.KeyEvent
import java.security.MessageDigest
import java.io.File
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit

/** Capture actual committed hardware frames at fixed progress, independent of CI speed. */
class Capture : Instrumentation() {
    // The test runner exports only generated Android sample frames on the CI emulator.
    @Suppress("DEPRECATION")
    private val dir by lazy {
        File(targetContext.externalMediaDirs.first(), "frames").apply { check(isDirectory || mkdirs()) }
    }
    override fun onCreate(arguments: Bundle?) {
        super.onCreate(arguments)
        start()
    }
    private fun save(bitmap: Bitmap, name: String) {
        val file=File(dir,"$name.jpg")
        file.outputStream().use { check(bitmap.compress(Bitmap.CompressFormat.JPEG, 96, it)) }
        val sum=MessageDigest.getInstance("SHA-256").digest(file.readBytes())
            .joinToString("") { "%02x".format(it) }
        sendStatus(1,Bundle().apply { putString("stream","ORBIT_FRAME $name $sum\n") })
    }

    private fun allViews(v: View): List<View> = buildList {
        add(v)
        if (v is ViewGroup) for (i in 0 until v.childCount) addAll(allViews(v.getChildAt(i)))
    }

    private fun checkSpeed(activity: Activity) {
        val app = activity.application as OrbitApp
        val views = allViews(activity.window.decorView)
        val slider = views.filterIsInstance<SeekBar>().single()
        val reset = views.filterIsInstance<TextView>().first { it.text.startsWith("Reset") }
        val prefs = activity.getSharedPreferences(OrbitConfig.GROUP, 0)
        check(slider.max == 13 && app.speed == 650 && slider.progress == 6)
        fun advance(key: Int) {
            check(slider.onKeyDown(key, KeyEvent(KeyEvent.ACTION_DOWN, key)))
            val ms = 350 + 50 * slider.progress
            check(app.speed == ms && prefs.getInt(OrbitConfig.SPEED,-1) == ms)
            check(views.filterIsInstance<TextView>().any { it.text.toString() == "$ms ms" })
        }
        repeat(6) { advance(KeyEvent.KEYCODE_DPAD_LEFT) }
        check(app.speed == 350)
        repeat(13) { advance(KeyEvent.KEYCODE_DPAD_RIGHT) }
        check(app.speed == 1000)
        for ((label, ms) in listOf("Classic" to 650, "Cinema" to 900, "Quick" to 450)) {
            val chip = views.filterIsInstance<TextView>().single { it.text.toString() == label }
            chip.performClick()
            check(chip.isSelected && app.speed == ms && slider.progress == (ms - 350) / 50)
        }
        val trails = views.filterIsInstance<android.widget.Switch>().single { it.text.toString() == "Motion trails" }
        check(app.trails)
        trails.performClick()
        check(!app.trails && !prefs.getBoolean(OrbitConfig.TRAILS, true))
        trails.performClick()
        check(app.trails)
        reset.performClick()
        check(slider.progress == 6 && app.speed == 650 && prefs.getInt(OrbitConfig.SPEED,-1) == 650)
        sendStatus(1,Bundle().apply { putString("stream","ORBIT_SPEED 350..1000 step 50 reset 650 OK\n") })
    }
    private class QSBContainer(c:android.content.Context) : TextView(c)
    private fun denseCheck(activity: Activity) {
        lateinit var screen: FrameLayout
        lateinit var pager: FrameLayout
        lateinit var dock: FrameLayout
        val pages=ArrayList<OrbitPreview.Grid>()
        fun position(selected:Int, zoom:Float) {
            for ((index,sheet) in pages.withIndex()) {
                val dx=720f*(index-selected)
                sheet.translationX=dx
                sheet.pivotX=360f-dx
                sheet.pivotY=780f
                sheet.scaleX=zoom
                sheet.scaleY=zoom
            }
        }
        val pos=IntArray(2)
        val ui=Handler(Looper.getMainLooper())
        fun sync(op:()->Unit) {
            var caught:Throwable?=null
            runOnMainSync { caught=runCatching { op() }.exceptionOrNull() }
            caught?.let { throw it }
        }
        fun FrameLayout.put(v: View,x:Int,y:Int,w:Int,h:Int) {
            addView(v,FrameLayout.LayoutParams(w,h).apply { leftMargin=x;topMargin=y })
        }
        sync {
            val root=FrameLayout(activity)
            activity.setContentView(root)
            screen=FrameLayout(activity)
            root.addView(screen,FrameLayout.LayoutParams(720,1560,Gravity.CENTER))
            screen.addView(DemoSky(activity).apply { position=1f },-1,-1)
            pager=FrameLayout(activity).apply { clipChildren=false;clipToPadding=false }
            screen.addView(pager,-1,-1)
            for(page in 0..2) {
                val sheet=OrbitPreview.Grid(activity)
                pages.add(sheet)
                pager.put(sheet,0,0,720,1280)
                for(row in 0..5) for(col in 0..3) {
                    val tile=FrameLayout(activity)
                    val id=(row*4+col+page*5)%20
                    tile.put(DemoArt(activity,id),19,0,126,126)
                    val label=TextView(activity).apply {
                        text=listOf("Maps","Gallery","Mail","Camera","Notes","Music","Chat","Tools")[id%8]
                        setTextColor(-1)
                        setTextSize(android.util.TypedValue.COMPLEX_UNIT_PX,21f)
                        gravity=Gravity.CENTER
                        includeFontPadding=false
                    }
                    tile.put(label,0,128,164,34)
                    sheet.put(tile,28+col*166,102+row*190,164,168)
                }
            }
            position(1,.71f)
            screen.put(QSBContainer(activity).apply {
                text="Search";gravity=Gravity.CENTER;setTextColor(-1)
                background=android.graphics.drawable.GradientDrawable().apply {
                    setColor(0x80253451.toInt());cornerRadius=48f
                }
            },44,1254,632,90)
            dock=FrameLayout(activity)
            dock.background=android.graphics.drawable.GradientDrawable().apply {
                setColor(0x90425476.toInt());cornerRadius=64f
            }
            screen.put(dock,14,1364,692,170)
            dock.put(DemoArt(activity,2),116,22,126,126)
            dock.put(DemoArt(activity,3),450,22,126,126)
        }
        waitForIdleSync()
        Thread.sleep(320)
        val bounds=Rect()
        lateinit var grid:UnlockWorkspace
        sync {
            // An empty active page still has a usable dock.
            val active = pages[1]
            for (i in 0 until active.childCount) active.getChildAt(i).visibility = View.INVISIBLE
            val dockOnly = UnlockWorkspace(screen, OrbitPreview.Grid::class.java)
            check(dockOnly.prepare())
            dockOnly.start()
            check(dock.getChildAt(0).transitionAlpha == 0f)
            val firstDockIcon = dock.getChildAt(0)
            firstDockIcon.visibility = View.INVISIBLE
            check(runCatching { dockOnly.frame(.4f) }.isFailure)
            dockOnly.restore()
            firstDockIcon.visibility = View.VISIBLE
            dockOnly.restore()
            check(dock.getChildAt(0).transitionAlpha == 1f)
            for (i in 0 until active.childCount) active.getChildAt(i).visibility = View.VISIBLE
            screen.getLocationInWindow(pos)
            bounds.set(pos[0],pos[1],pos[0]+720,pos[1]+1560)
            val neighbor=pages[0].getChildAt(3)
            val point=IntArray(2)
            neighbor.getLocationInWindow(point)
            val legacyX=point[0]-pos[0]+neighbor.width/2
            val visibleBounds=Rect()
            val adjacent=neighbor.getGlobalVisibleRect(visibleBounds)
            Log.i("OrbitTest","neighbor oldX=$legacyX bounds=$visibleBounds screen=$bounds")
            check(legacyX in 0..720 && adjacent) { "Must reproduce adjacent page: $legacyX $visibleBounds" }
            val first=pages[1].getChildAt(0)
            first.getLocationInWindow(point)
            val legacyY=point[1]-pos[1]
            check(legacyY-102>120)
            Log.i("OrbitTest","Old projection admits neighbor x=$legacyX, top drift=${legacyY-102}")
            grid=UnlockWorkspace(screen,OrbitPreview.Grid::class.java)
            check(grid.prepare())
            grid.start()
            check(pages[0].transitionAlpha==0f)
            check((0..23).all { pages[1].getChildAt(it).transitionAlpha==0f })
            check((0..1).all { dock.getChildAt(it).transitionAlpha==0f })
        }
        val bitmap=Bitmap.createBitmap(540,1170,Bitmap.Config.ARGB_8888)
        for(i in 0..81) {
            val done=CountDownLatch(1)
            var status=-1
            sync {
                screen.viewTreeObserver.registerFrameCommitCallback {
                    PixelCopy.request(activity.window,bounds,bitmap,{ r -> status=r;done.countDown() },ui)
                }
                val t=(i/80f).coerceAtMost(1f)
                val u=(t/.53f).coerceAtMost(1f)
                position(1,.71f+.29f*(u*u*(3f-2f*u)))
                if(i==81) grid.restore() else grid.frame(t)
                screen.invalidate()
            }
            check(done.await(10,TimeUnit.SECONDS) && status==PixelCopy.SUCCESS)
            save(bitmap,"dense$i")
        }
        sync {
            check(allViews(screen).all { it.transitionAlpha==1f && it.animationMatrix==null })
            for (page in listOf(0,2)) {
                position(page,.73f)
                val next=UnlockWorkspace(screen,OrbitPreview.Grid::class.java)
                check(next.prepare())
                next.start()
                next.frame(.45f)
                check((0..23).all { pages[page].getChildAt(it).transitionAlpha==0f })
                check((0..23).all { pages[1].getChildAt(it).transitionAlpha==1f })
                pages[page].translationX+=300f
                check(runCatching { next.frame(.6f) }.isFailure)
                next.restore()
                check(allViews(screen).all { it.transitionAlpha==1f && it.animationMatrix==null })
            }
        }
        sendStatus(1,Bundle().apply { putString("stream","ORBIT_DENSE 3 pages 24 icons 2 dock restored OK\n") })
    }

    override fun onStart() {
        try {
            val activity = startActivitySync(Intent(targetContext, OrbitActivity::class.java)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
            waitForIdleSync()
            var problem: Throwable? = null
            runOnMainSync { problem = runCatching { checkSpeed(activity) }.exceptionOrNull() }
            problem?.let { throw it }
            lateinit var preview: OrbitPreview
            runOnMainSync {
                preview=OrbitPreview(activity)
                val root=FrameLayout(activity)
                activity.setContentView(root)
                root.addView(preview,FrameLayout.LayoutParams(828,1732,Gravity.CENTER))
            }
            waitForIdleSync()
            Thread.sleep(450)
            lateinit var grid: UnlockWorkspace
            val bounds=Rect()
            val ui=Handler(Looper.getMainLooper())
            val screen=preview.screen
            runOnMainSync {
                val pos=IntArray(2)
                screen.getLocationInWindow(pos)
                bounds.set(pos[0],pos[1],pos[0]+screen.width,pos[1]+screen.height)
                Log.i("OrbitTest","Hardware: ${screen.isHardwareAccelerated}, bounds: $bounds")
                repeat(3) {
                    preview.play(650)
                    preview.cancelReplay()
                    check(preview.sky.position == 1f)
                    check(allViews(screen).all { it.transitionAlpha == 1f && it.animationMatrix == null })
                }
                grid=UnlockWorkspace(screen, OrbitPreview.Grid::class.java)
                check(grid.prepare())
                grid.start()
            }
            check(bounds.width()==720 && bounds.height()==1584)
            val frame=Bitmap.createBitmap(540,1188,Bitmap.Config.ARGB_8888)
            for(i in 0..160) {
                val done=CountDownLatch(1)
                var status=-1
                runOnMainSync {
                    screen.viewTreeObserver.registerFrameCommitCallback {
                        PixelCopy.request(activity.window,bounds,frame,{ result ->
                            status=result
                            done.countDown()
                        },ui)
                    }
                    preview.sky.position=i/160f
                    grid.frame(i/160f)
                    screen.invalidate()
                }
                check(done.await(10,TimeUnit.SECONDS) && status==PixelCopy.SUCCESS) { "Frame $i copy status $status" }
                save(frame,"replay$i")
            }
            runOnMainSync {
                grid.restore()
                val children = allViews(screen)
                check(children.filterIsInstance<DemoArt>().size == 22)
                check(children.all { it.transitionAlpha == 1f && it.animationMatrix == null })
            }
            sendStatus(1,Bundle().apply { putString("stream","ORBIT_RESTORED 22 OK\n") })
            denseCheck(activity)
            Log.i("OrbitTest","Replay complete")
            runOnMainSync { activity.finish() }
            finish(Activity.RESULT_OK, Bundle())
        } catch (e: Throwable) {
            Log.e("OrbitTest","Capture failed",e)
            finish(Activity.RESULT_CANCELED, Bundle().apply { putString("failure", e.toString()) })
        }
    }
}
