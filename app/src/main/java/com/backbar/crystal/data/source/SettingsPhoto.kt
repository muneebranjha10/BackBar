package com.backbar.crystal.data.source

import android.content.Context
import android.graphics.Bitmap
import android.graphics.ImageDecoder
import android.net.Uri
import android.util.AtomicFile
import java.io.File
import kotlin.math.roundToInt

object SettingsPhoto {
    fun file(context: Context): File {
        val app = context.applicationContext ?: context
        check(!app.isDeviceProtectedStorage)
        return File(app.noBackupFilesDir, "settings_background.jpg")
    }

    fun decode(context: Context, uri: Uri): Bitmap {
        require(uri.scheme == "content")
        return ImageDecoder.decodeBitmap(ImageDecoder.createSource(context.contentResolver, uri)) { decoder, info, _ ->
            val w = info.size.width
            val h = info.size.height
            val scale = PhotoFit.resize(w, h)
            decoder.allocator = ImageDecoder.ALLOCATOR_SOFTWARE
            decoder.setTargetSize((w * scale).roundToInt().coerceAtLeast(1), (h * scale).roundToInt().coerceAtLeast(1))
        }
    }

    @Synchronized fun replace(context: Context, image: Bitmap?) {
        val dest = AtomicFile(file(context))
        if (image == null) {
            dest.delete()
            check(!dest.baseFile.exists())
        } else {
            val stream = dest.startWrite()
            try {
                check(image.compress(Bitmap.CompressFormat.JPEG, 94, stream))
                dest.finishWrite(stream)
            } catch (failure: Throwable) {
                dest.failWrite(stream)
                throw failure
            }
        }
        context.contentResolver.notifyChange(PrefsContract.SETTINGS_PHOTO_URI, null)
    }
}
