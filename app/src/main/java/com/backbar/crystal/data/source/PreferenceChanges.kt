package com.backbar.crystal.data.source

/** Coalesce callbacks from one SharedPreferences editor while retaining single-key updates. */
internal class PreferenceChanges {
    private val keys = linkedSetOf<String>()
    private var all = false

    @Synchronized fun enqueue(key: String?): Boolean {
        val schedule = !all && keys.isEmpty()
        if (key == null) all = true else if (!all) keys.add(key)
        return schedule
    }

    /** Null denotes a full refresh. */
    @Synchronized fun drain(): List<String>? {
        val batch = if (all) null else keys.toList()
        keys.clear()
        all = false
        return batch
    }
}
