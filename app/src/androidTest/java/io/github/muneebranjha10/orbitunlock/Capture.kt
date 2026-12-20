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
        reset.performClick()
        check(slider.progress == 6 && app.speed == 650 && prefs.getInt(OrbitConfig.SPEED,-1) == 650)
        sendStatus(1,Bundle().apply { putString("stream","ORBIT_SPEED 350..1000 step 50 reset 650 OK\n") })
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
            Log.i("OrbitTest","Replay complete")
            runOnMainSync { activity.finish() }
            finish(Activity.RESULT_OK, Bundle())
        } catch (e: Throwable) {
            Log.e("OrbitTest","Capture failed",e)
            finish(Activity.RESULT_CANCELED, Bundle().apply { putString("failure", e.toString()) })
        }
    }
}
