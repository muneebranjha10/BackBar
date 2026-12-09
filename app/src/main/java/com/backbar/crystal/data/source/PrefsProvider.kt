package com.backbar.crystal.data.source

import android.content.ContentProvider
import android.content.ContentValues
import android.database.Cursor
import android.net.Uri
import android.os.Binder
import android.os.Bundle
import android.os.Process
import android.os.ParcelFileDescriptor
import java.io.FileNotFoundException

class PrefsProvider : ContentProvider() {

    override fun onCreate(): Boolean = true

    override fun call(method: String, arg: String?, extras: Bundle?): Bundle? {
        if (method != PrefsContract.METHOD_READ) return null
        enforceCaller()
        val context = context ?: return null
        val stored = PrefsStorage.of(context).all
        return PrefsSnapshot.of(stored, arg)
    }

    private fun enforceCaller() {
        val uid = Binder.getCallingUid()
        if (uid == Process.myUid()) return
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
    override fun openFile(uri: Uri, mode: String): ParcelFileDescriptor {
        if (uri == PrefsContract.FACE_REFERENCE_URI && mode == "r") {
            val ctx = context ?: throw FileNotFoundException("No context")
            val uid = Binder.getCallingUid()
            // Only the app or the same-user SystemUI UID can access this
            // fixed, checksum-verified public animation asset.
            if (uid != Process.myUid()) {
                val expected = runCatching { ctx.packageManager.getPackageUid("com.android.systemui", 0) }.getOrNull()
                if (expected != uid || android.os.UserHandle.getUserHandleForUid(uid) != Process.myUserHandle())
                    throw SecurityException("Face reference reader not authorized")
            }
            val file = FaceReferenceAsset.file(ctx)
            if (!file.isFile) throw FileNotFoundException("Import the reference in LiquidBar first")
            return ParcelFileDescriptor.open(file, ParcelFileDescriptor.MODE_READ_ONLY)
        }
        if(uri != PrefsContract.PIN_WALLPAPER_URI || mode != "r")
            throw FileNotFoundException("Unsupported path or mode")
        val ctx=context ?: throw FileNotFoundException("No context")
        val uid=Binder.getCallingUid()
        // The PIN effect is postponed; no external wallpaper reads in this beta.
        if(uid!=Process.myUid()) throw SecurityException("PIN wallpaper is disabled in this beta")
        return ParcelFileDescriptor.open(PinWallpaperAsset.file(ctx),ParcelFileDescriptor.MODE_READ_ONLY)
    }

    override fun getType(uri: Uri): String? = when (uri) {
        PrefsContract.FACE_REFERENCE_URI -> "image/webp"
        PrefsContract.PIN_WALLPAPER_URI -> "image/jpeg"
        else -> null
    }

    override fun insert(uri: Uri, values: ContentValues?): Uri? = null

    override fun delete(uri: Uri, selection: String?, selectionArgs: Array<out String>?): Int = 0

    override fun update(uri: Uri, values: ContentValues?, selection: String?, selectionArgs: Array<out String>?): Int = 0
}

