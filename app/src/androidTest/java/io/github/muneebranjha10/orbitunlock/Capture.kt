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
import java.io.File
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit

/** Capture actual committed hardware frames at fixed progress, independent of CI speed. */
class Capture : Instrumentation() {
    private val dir by lazy { File(targetContext.filesDir, "frames").apply { mkdirs() } }
    override fun onCreate(arguments: Bundle?) {
        super.onCreate(arguments)
        start()
    }
    private fun save(bitmap: Bitmap, name: String) {
        File(dir,"$name.jpg").outputStream().use { check(bitmap.compress(Bitmap.CompressFormat.JPEG, 96, it)) }
    }
    override fun onStart() {
        try {
            val activity = startActivitySync(Intent(targetContext, OrbitActivity::class.java)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
            waitForIdleSync()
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
            runOnMainSync { grid.restore() }
            Log.i("OrbitTest","Replay complete")
            runOnMainSync { activity.finish() }
            finish(Activity.RESULT_OK, Bundle())
        } catch (e: Throwable) {
            Log.e("OrbitTest","Capture failed",e)
            finish(Activity.RESULT_CANCELED, Bundle().apply { putString("failure", e.toString()) })
        }
    }
}
