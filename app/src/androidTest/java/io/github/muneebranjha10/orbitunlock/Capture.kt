package io.github.muneebranjha10.orbitunlock

import android.app.Instrumentation
import android.app.Activity
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.Canvas
import android.os.Bundle
import android.util.Log
import java.io.File

/** Render the shipped View at known times so CI scheduling doesn't change motion. */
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
            val frame = Bitmap.createBitmap(720, 1584, Bitmap.Config.ARGB_8888)
            val paint = Canvas(frame).apply { translate(-54f,-74f) }
            val fraction = OrbitPreview::class.java.getDeclaredField("fraction").apply { isAccessible = true }
            lateinit var preview: OrbitPreview
            runOnMainSync {
                preview = OrbitPreview(activity)
                preview.layout(0, 0, 828, 1732)
            }
            for (i in 0..160) {
                runOnMainSync {
                    fraction.setFloat(preview, i/160f)
                    frame.eraseColor(0xff080d19.toInt())
                    preview.draw(paint)
                }
                save(frame,"replay$i")
            }
            Log.i("OrbitTest","Replay complete")
            runOnMainSync { activity.finish() }
            finish(Activity.RESULT_OK, Bundle())
        } catch (e: Throwable) {
            Log.e("OrbitTest","Capture failed",e)
            finish(Activity.RESULT_CANCELED, Bundle().apply { putString("failure", e.toString()) })
        }
    }
}
