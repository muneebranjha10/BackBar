package com.backbar.crystal.xposed.hook

import android.app.WallpaperManager
import android.graphics.Bitmap
import android.graphics.BitmapFactory

/** Only permitted wallpaper files. Decode on a worker and bound GPU upload size. */
internal fun WallpaperManager.wallpaperTexture(which: Int): Bitmap? =
    openHostWallpaper(which)?.use { file ->
        val options = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeFileDescriptor(file.fileDescriptor,null,options)
        val largest = maxOf(options.outWidth,options.outHeight)
        if (minOf(options.outWidth,options.outHeight) <= 0 || largest > 65536) return@use null
        val pixels = options.outWidth.toLong()*options.outHeight
        options.inSampleSize = 1
        while (largest > 3072*options.inSampleSize ||
            pixels > 3_145_728L*options.inSampleSize*options.inSampleSize) options.inSampleSize *= 2
        options.inJustDecodeBounds = false
        options.inPreferredConfig = Bitmap.Config.ARGB_8888
        BitmapFactory.decodeFileDescriptor(file.fileDescriptor,null,options)?.also { runCatching { it.prepareToDraw() } }
    }
