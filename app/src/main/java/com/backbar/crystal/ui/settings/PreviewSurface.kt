package com.backbar.crystal.ui.settings

/** Separate the single heads-up demo from lock-screen stack fixtures.
 * Emit stable notification IDs first; never clear a working stack between
 * a preview tap and its replacement. */
internal enum class PreviewSurface(val firstId: Int, val channel: String, val initialCount: Int) {
    BANNER(23160, "liquidbar.preview.v1", 1),
    STACK(23163, "liquidbar.stack.preview.v1", 2);

    fun owns(id: Int) = id in firstId until firstId + 3

    suspend fun deliver(count: Int, post: (id: Int, index: Int) -> Unit,
                        pause: suspend () -> Unit, remove: (id: Int) -> Unit) {
        require(count == initialCount || count == 12)
        repeat(count) { index ->
            post(firstId + index % 3, index)
            if (index + 1 < count) pause()
        }
        for (i in minOf(count, 3) until 3) remove(firstId + i)
    }

    companion object {
        // Respect a blocked app/channel. A quiet (non-zero) channel can
        // still post lock-screen cards, even when pop-ups are disabled.
        fun allowed(appEnabled: Boolean, importance: Int?) =
            appEnabled && importance != null && importance > 0
    }
}
