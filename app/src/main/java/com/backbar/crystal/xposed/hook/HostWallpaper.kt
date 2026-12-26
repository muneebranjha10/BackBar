package com.backbar.crystal.xposed.hook

import android.annotation.SuppressLint
import android.app.WallpaperManager
import android.content.pm.PackageManager
import android.os.Environment
import android.os.ParcelFileDescriptor

/**
 * Lint checks LiquidBar's manifest, while this code runs with the host's UID.
 * Require existing wallpaper permission or the host's existing storage app-op
 * and fail closed on denial. LiquidBar itself requests neither permission.
 */
@SuppressLint("MissingPermission")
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
