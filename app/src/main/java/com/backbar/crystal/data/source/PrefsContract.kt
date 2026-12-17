package com.backbar.crystal.data.source

import android.net.Uri

object PrefsContract {
    const val AUTHORITY = "com.backbar.crystal.prefs"
    const val METHOD_COVER_STACK = "read_cover_stack"
    const val METHOD_READ = "read"
    const val EXTRA_VALUES = "values"
    const val EXTRA_REMOVED = "removed"
    const val ACTION_CHANGED = "com.backbar.crystal.action.PREFS_CHANGED"
    const val PERMISSION = "com.backbar.crystal.permission.PREFS"
    private const val PATH_CHANGED = "changed"

    val BASE_URI: Uri = Uri.Builder().scheme("content").authority(AUTHORITY).build()
    val CHANGED_URI: Uri = BASE_URI.buildUpon().appendPath(PATH_CHANGED).build()
    val COVER_CLOCK_PACK_URI: Uri = BASE_URI.buildUpon().appendPath("cover_clock_pack").build()
    val SETTINGS_PHOTO_URI: Uri = BASE_URI.buildUpon().appendPath("settings_photo").build()
    val PIN_WALLPAPER_URI: Uri = BASE_URI.buildUpon().appendPath("pin_wallpaper").build()
    val SCOPE: Set<String> = setOf(ReportContract.SYSTEMUI_PACKAGE) + ReportContract.APP_SCOPES

    fun changedUri(key: String): Uri = CHANGED_URI.buildUpon().appendPath(key).build()

    fun keyOf(uri: Uri?): String? = uri?.pathSegments?.getOrNull(1)
}
