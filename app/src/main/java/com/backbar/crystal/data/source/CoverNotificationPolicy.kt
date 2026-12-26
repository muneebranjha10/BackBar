package com.backbar.crystal.data.source

/** Only public descriptions may leave LiquidBar for the unlocked Home slide. */
internal object CoverNotificationPolicy {
    enum class Preview { OMIT, APP_ONLY, PUBLIC_VERSION, PUBLIC }

    fun preview(sameUser: Boolean, clearable: Boolean, summary: Boolean, suppressed: Boolean,
                visibility: Int, override: Int, hasPublicVersion: Boolean): Preview {
        // Android visibility values are SECRET (-1), PRIVATE (0), PUBLIC (1).
        // A missing ranking override has a separate sentinel, not a visibility.
        if (!sameUser || !clearable || summary || suppressed || visibility == -1 || override == -1)
            return Preview.OMIT
        if (visibility == 1 && (override == -1000 || override == 1)) return Preview.PUBLIC
        return if (hasPublicVersion) Preview.PUBLIC_VERSION else Preview.APP_ONLY
    }

    fun text(value: CharSequence?, limit: Int = 120): String {
        if (value.isNullOrEmpty()) return ""
        return value.take(limit).toString().replace(controls, " ").trim()
    }
    private val controls = Regex("[\\p{Cntrl}\\u202A-\\u202E\\u2066-\\u2069]+")
}
