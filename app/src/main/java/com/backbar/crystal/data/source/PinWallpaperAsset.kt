package com.backbar.crystal.data.source

import android.content.Context
import android.graphics.Bitmap
import android.graphics.ImageDecoder
import android.net.Uri
import android.util.AtomicFile
import java.io.File

/** Explicitly selected wallpaper only; private, credential protected,
 * excluded from backup. No URI retained, no upload or display capture. */
object PinWallpaperAsset {
    private const val NAME="lock_glass_selected_v31.jpg"
    fun file(context:Context):File {
        // The application uses ordinary credential-protected storage (no
        // defaultToDeviceProtectedStorage in the manifest). Use public APIs
        // only and fail closed rather than copying into device-protected data.
        val app=context.applicationContext ?: context
        check(!app.isDeviceProtectedStorage) { "Credential-protected storage required" }
        return File(app.noBackupFilesDir,NAME)
    }

    fun exists(context:Context):Boolean=runCatching {
        if (!file(context).isFile) return@runCatching false
        val options = android.graphics.BitmapFactory.Options().apply { inJustDecodeBounds = true }
        android.graphics.BitmapFactory.decodeFile(file(context).absolutePath,options)
        options.outWidth > 0 && options.outHeight > 0
    }.getOrDefault(false)

    fun importImage(context:Context,uri:Uri):Boolean=runCatching {
        val image=ImageDecoder.decodeBitmap(ImageDecoder.createSource(context.contentResolver,uri)) { decoder,info,_ ->
            decoder.allocator=ImageDecoder.ALLOCATOR_SOFTWARE
            val w=info.size.width
            val h=info.size.height
            val factor=minOf(1f,1920f/maxOf(w,h).coerceAtLeast(1))
            decoder.setTargetSize((w*factor).toInt().coerceAtLeast(1),(h*factor).toInt().coerceAtLeast(1))
        }
        try {
            val atomic=AtomicFile(file(context))
            val out=atomic.startWrite()
            try {
                check(image.compress(Bitmap.CompressFormat.JPEG,92,out))
                atomic.finishWrite(out)
            } catch(t:Throwable) {
                atomic.failWrite(out)
                throw t
            }
            true
        } finally { image.recycle() }
    }.getOrDefault(false)

    fun changed(context: Context) {
        runCatching { context.contentResolver.notifyChange(PrefsContract.PIN_WALLPAPER_URI,null) }
    }

    fun remove(context:Context) { runCatching { AtomicFile(file(context)).delete() } }
}
