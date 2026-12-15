package com.backbar.crystal.xposed.hook

import android.app.WallpaperManager
import android.content.pm.PackageManager
import android.os.Environment
import android.os.ParcelFileDescriptor

/** This runs inside the selected host. Never request file access from the module app. */
internal fun WallpaperManager.openHostWallpaper(which: Int): ParcelFileDescriptor? {
    val host = HostApplication.get() ?: return null
    return try {
        if (host.checkSelfPermission("android.permission.READ_WALLPAPER_INTERNAL") !=
            PackageManager.PERMISSION_GRANTED && !Environment.isExternalStorageManager()) return null
        getWallpaperFile(which)
    } catch (_: SecurityException) {
        // Policy or the active profile can change between the check and the read.
        null
    }
}
