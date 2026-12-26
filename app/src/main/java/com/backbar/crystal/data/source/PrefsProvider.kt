package com.backbar.crystal.data.source

import android.content.ContentProvider
import android.content.ContentValues
import android.database.Cursor
import android.net.Uri
import android.os.Binder
import android.os.Bundle
import android.os.Process
import android.os.UserHandle
import android.os.ParcelFileDescriptor
import java.io.FileNotFoundException
import com.backbar.crystal.BuildConfig

class PrefsProvider : ContentProvider() {
    @Volatile private var clockFrame: Bundle? = null
    @Volatile private var coverReceiver: android.os.IBinder? = null
    @Volatile private var coverWallpaper: Bundle? = null

    @Volatile private var homeFrame: android.os.IBinder? = null

    private fun centerAllowed(expected: String): Boolean {
        val ctx = context ?: return false
        val uid = Binder.getCallingUid()
        if (UserHandle.getUserHandleForUid(uid) != Process.myUserHandle() ||
            callingPackage != expected || ctx.packageManager.getPackagesForUid(uid)?.contains(expected) != true)
            return false
        val prefs = PrefsStorage.of(ctx)
        return PrefsStorage.isUnlocked(ctx) && prefs.getBoolean(PrefKeys.ENABLED,false) &&
            prefs.getBoolean(PrefKeys.GLASS_CENTER,false)
    }

    override fun onCreate(): Boolean = true

    override fun call(method: String, arg: String?, extras: Bundle?): Bundle? {
        if (method == "register_home_frame") {
            if (centerAllowed("com.sec.android.app.launcher")) homeFrame = extras?.getBinder("home")
            return null
        }
        if (method == "center_style") {
            if (!centerAllowed("com.android.systemui")) return null
            return com.backbar.crystal.center.Store.get(context ?: return null).apply {
                putBinder("home",homeFrame?.takeIf { it.isBinderAlive })
            }
        }
        // The remaining calls are exclusively for the Home slide. Keep
        // regular preferences available to System UI and the other hosts.
        if (!BuildConfig.HOME_SLIDE_AVAILABLE && method != PrefsContract.METHOD_READ) return null
        if (method == PrefsContract.METHOD_COVER_STACK) return null
        if(method=="cover_clock_pack_info") {
            val ctx=context ?: return null
            enforceClockPackCaller(ctx)
            val file=CoverClockPack.file(ctx)
            return Bundle().apply {
                putBoolean("present",file.isFile)
                putLong("modified",file.lastModified())
                putLong("length",file.length())
            }
        }
        if (method == "register_cover_receiver" || method == "get_cover_receiver") {
            val ctx = context ?: return null
            val uid = Binder.getCallingUid()
            val expected = if (method == "register_cover_receiver") "com.sec.android.app.launcher" else "com.android.systemui"
            if (UserHandle.getUserHandleForUid(uid) != Process.myUserHandle() ||
                callingPackage != expected ||
                ctx.packageManager.getPackagesForUid(uid)?.contains(expected) != true)
                throw SecurityException("Home cover gesture bridge caller not permitted")
            val prefs=PrefsStorage.of(ctx)
            if (!prefs.getBoolean(PrefKeys.ENABLED,PrefKeys.DEFAULT_ENABLED) ||
                !prefs.getBoolean(PrefKeys.HOME_COVER_GLASS,false)) {
                coverReceiver=null
                return null
            }
            if (method == "register_cover_receiver") {
                coverReceiver=extras?.getBinder("receiver")
                return Bundle().apply { putBoolean("ok",true) }
            }
            val receiver=coverReceiver?.takeIf { it.isBinderAlive } ?: return null
            return Bundle().apply { putBinder("receiver",receiver) }
        }
        if (method == "publish_cover_wallpaper" || method == "read_cover_wallpaper") {
            val ctx = context ?: return null
            val uid = Binder.getCallingUid()
            val expected = if (method == "publish_cover_wallpaper") "com.android.systemui" else "com.sec.android.app.launcher"
            if (UserHandle.getUserHandleForUid(uid) != Process.myUserHandle() ||
                callingPackage != expected ||
                ctx.packageManager.getPackagesForUid(uid)?.contains(expected) != true)
                throw SecurityException("Cover wallpaper caller not permitted")
            val prefs = PrefsStorage.of(ctx)
            if (!prefs.getBoolean(PrefKeys.ENABLED,PrefKeys.DEFAULT_ENABLED) ||
                !prefs.getBoolean(PrefKeys.HOME_COVER_GLASS,false)) {
                coverWallpaper = null
                return null
            }
            if (method == "publish_cover_wallpaper") {
                if (extras == null) { coverWallpaper = null; return null }
                val bytes = extras.getByteArray("jpeg") ?: return null
                val id = extras.getInt("wallpaperId",-1)
                if (bytes.size !in 1..720000) return null
                coverWallpaper = Bundle().apply {
                    putByteArray("jpeg",bytes)
                    putInt("wallpaperId",id)
                    putLong("stamp",android.os.SystemClock.elapsedRealtime())
                }
                return Bundle().apply { putBoolean("ok",true) }
            }
            val frame = coverWallpaper ?: return null
            // Compare on the provider side before marshalling a large image.
            if (arg?.toLongOrNull() == frame.getLong("stamp")) return null
            return Bundle(frame)
        }
        if (method == "publish_native_clock" || method == "read_native_clock") {
            val ctx = context ?: return null
            val uid = Binder.getCallingUid()
            val expected = if (method == "publish_native_clock") "com.android.systemui" else "com.sec.android.app.launcher"
            if (UserHandle.getUserHandleForUid(uid) != Process.myUserHandle() ||
                callingPackage != expected ||
                ctx.packageManager.getPackagesForUid(uid)?.contains(expected) != true)
                throw SecurityException("Clock bridge caller not permitted")
            val prefs = PrefsStorage.of(ctx)
            if (!prefs.getBoolean(PrefKeys.ENABLED, false) || !prefs.getBoolean(PrefKeys.HOME_COVER_GLASS,false)) {
                clockFrame = null
                return null
            }
            if (method == "publish_native_clock") {
                if (extras == null) { clockFrame = null; return null }
                val png = extras.getByteArray("png") ?: return null
                val minute = extras.getLong("minute",-1L)
                val rect = extras.getFloatArray("rect") ?: return null
                if (png.size !in 1..450000 || minute != System.currentTimeMillis()/60000L ||
                    rect.size != 4 || rect.any { !it.isFinite() || it < 0f || it > 1f } ||
                    rect[2] <= rect[0] || rect[3] <= rect[1]) return null
                clockFrame = Bundle().apply {
                    putByteArray("png",png)
                    putLong("minute",minute)
                    putLong("revision",android.os.SystemClock.elapsedRealtimeNanos())
                    putFloatArray("rect",rect)
                }
                return Bundle().apply { putBoolean("ok",true) }
            }
            val frame = clockFrame ?: return null
            if (frame.getLong("minute", -1L) != System.currentTimeMillis() / 60000L ||
                arg?.toLongOrNull() == frame.getLong("revision")) return null
            return Bundle(frame)
        }
        if (method != PrefsContract.METHOD_READ) return null
        enforceCaller()
        val context = context ?: return null
        val stored = PrefsStorage.of(context).all
        return PrefsSnapshot.of(stored, arg)
    }

    private fun enforceCaller() {
        val uid = Binder.getCallingUid()
        if (uid == Process.myUid()) return
        if (UserHandle.getUserHandleForUid(uid) != Process.myUserHandle())
            throw SecurityException("Settings are scoped to the current user")
        val packages = callingPackage?.let { listOf(it) }
            ?: context?.packageManager?.getPackagesForUid(uid)?.toList().orEmpty()
        if (packages.none { it in PrefsContract.SCOPE }) throw SecurityException("Caller $uid is not in the module scope")
    }

    override fun query(
        uri: Uri,
        projection: Array<out String>?,
        selection: String?,
        selectionArgs: Array<out String>?,
        sortOrder: String?
    ): Cursor? = null

    // The optional image is intentionally not available to the general
    // preferences allowlist. Only same-user SystemUI and this app may read it.
    private fun enforceClockPackCaller(ctx:android.content.Context) {
            if (!BuildConfig.HOME_SLIDE_AVAILABLE) throw FileNotFoundException("Home slide disabled")
            val uid=Binder.getCallingUid()
            if(uid!=Process.myUid()) {
                val expected="com.sec.android.app.launcher"
                if(UserHandle.getUserHandleForUid(uid)!=Process.myUserHandle() ||
                    callingPackage!=expected || ctx.packageManager.getPackagesForUid(uid)?.contains(expected)!=true)
                    throw SecurityException("Clock pack caller not permitted")
                val prefs=PrefsStorage.of(ctx)
                if(!prefs.getBoolean(PrefKeys.ENABLED,false) || !prefs.getBoolean(PrefKeys.HOME_COVER_GLASS,false))
                    throw FileNotFoundException("Home cover disabled")
            }
    }
    override fun openFile(uri: Uri, mode: String): ParcelFileDescriptor {
        if (uri == PrefsContract.BASE_URI.buildUpon().appendPath("center_font").build() && mode == "r") {
            if (!centerAllowed("com.android.systemui")) throw FileNotFoundException()
            return ParcelFileDescriptor.open(com.backbar.crystal.center.Store.fontFile(context ?: throw FileNotFoundException()),ParcelFileDescriptor.MODE_READ_ONLY)
        }
        if (uri == PrefsContract.SETTINGS_PHOTO_URI && mode == "r") {
            val ctx = context ?: throw FileNotFoundException()
            val uid = Binder.getCallingUid()
            val host = "com.android.settings"
            if (UserHandle.getUserHandleForUid(uid) != Process.myUserHandle() ||
                callingPackage != host || ctx.packageManager.getPackagesForUid(uid)?.contains(host) != true)
                throw SecurityException("Settings only")
            val prefs = PrefsStorage.of(ctx)
            if (!PrefsStorage.isUnlocked(ctx) || !prefs.getBoolean(PrefKeys.ENABLED, false) ||
                !prefs.getBoolean(PrefKeys.SETTINGS_PHOTO, false)) throw FileNotFoundException()
            return ParcelFileDescriptor.open(SettingsPhoto.file(ctx), ParcelFileDescriptor.MODE_READ_ONLY)
        }
        if(uri==PrefsContract.COVER_CLOCK_PACK_URI && mode=="r") {
            val ctx=context ?: throw FileNotFoundException("No context")
            enforceClockPackCaller(ctx)
            return ParcelFileDescriptor.open(CoverClockPack.file(ctx),ParcelFileDescriptor.MODE_READ_ONLY)
        }
        if(uri != PrefsContract.PIN_WALLPAPER_URI || mode != "r")
            throw FileNotFoundException("Unsupported path or mode")
        val ctx=context ?: throw FileNotFoundException("No context")
        val uid=Binder.getCallingUid()
        val systemUi = "com.android.systemui"
        if (UserHandle.getUserHandleForUid(uid) != Process.myUserHandle() ||
            callingPackage != systemUi || ctx.packageManager.getPackagesForUid(uid)?.contains(systemUi) != true)
            throw SecurityException("System UI only")
        val prefs = PrefsStorage.of(ctx)
        if (!PrefsStorage.isUnlocked(ctx) || !prefs.getBoolean(PrefKeys.ENABLED,false) ||
            !(prefs.getBoolean(PrefKeys.PIN_KEY_MOTION,false) || prefs.getBoolean(PrefKeys.IOS_NAV_BAR,false) ||
                prefs.getBoolean(PrefKeys.CRYSTAL_LOCKSCREEN_CARDS,false) || prefs.getBoolean(PrefKeys.GLASS_CENTER,false)))
            throw FileNotFoundException()
        return ParcelFileDescriptor.open(PinWallpaperAsset.file(ctx),ParcelFileDescriptor.MODE_READ_ONLY)
    }

    override fun getType(uri: Uri): String? = when(uri) {
        PrefsContract.COVER_CLOCK_PACK_URI -> "application/octet-stream"
        PrefsContract.SETTINGS_PHOTO_URI -> "image/jpeg"
        PrefsContract.PIN_WALLPAPER_URI -> "image/jpeg"
        else -> null
    }

    override fun insert(uri: Uri, values: ContentValues?): Uri? = null

    override fun delete(uri: Uri, selection: String?, selectionArgs: Array<out String>?): Int = 0

    override fun update(uri: Uri, values: ContentValues?, selection: String?, selectionArgs: Array<out String>?): Int = 0
}
