package com.backbar.crystal.assistant

import kotlin.math.sin

internal enum class Stage { CLOSED, LISTENING, THINKING, ANSWER }

/** Dimensions are fractions of the display width, including in the launcher process. */
internal data class Bubble(
    val w: Float, val h: Float, val r: Float, val wave: Float,
    val dots: Float, val card: Float, val opacity: Float
) {
    fun blend(b: Bubble, t: Float): Bubble {
        fun lerp(a: Float, z: Float) = a + (z - a) * t
        return Bubble(lerp(w,b.w), lerp(h,b.h), lerp(r,b.r), lerp(wave,b.wave),
            lerp(dots,b.dots), lerp(card,b.card), lerp(opacity,b.opacity))
    }
}

/** Retarget from the current silhouette during rapid show, interrupt and re-listen. */
internal class BixbyMotion {
    var stage = Stage.CLOSED
        private set
    private var start = 0L
    private var from = rest
    private var to = rest
    private var duration = 1L
    fun show(next: Stage, now: Long, height: Float = .52f, animate: Boolean = true) {
        val target = when (next) {
            Stage.CLOSED -> rest
            Stage.LISTENING -> lens
            Stage.THINKING -> pill
            Stage.ANSWER -> answer.copy(h = height.coerceIn(.29f, 1.12f))
        }
        if (stage == next && to == target) return
        from = sample(now)
        start = now
        duration = if (!animate) 0L else when (next) {
            Stage.LISTENING -> 246L
            Stage.THINKING -> 225L
            Stage.ANSWER -> if (stage == next) 145L else 300L
            Stage.CLOSED -> 165L
        }
        stage = next
        to = target
    }
    fun moving(now: Long) = now - start < duration
    fun sample(now: Long): Bubble {
        if (!moving(now)) return to
        val t = ((now-start).toFloat() / duration).coerceIn(0f,1f)
        val u = 1f-t
        val f = 1f - u*u*u*(1f+2.4f*t)
        val v = from.blend(to, f)
        val kick = if (stage == Stage.LISTENING || stage == Stage.ANSWER)
            .027f * sin(t*3.141593f) * sin(t*3.141593f) else 0f
        return v.copy(h = v.h * (1f + kick))
    }
    companion object {
        // Leave space for the status bar above and one glass handle below.
        fun answerHeight(width: Int, resultHeight: Int) =
            maxOf(.52f, resultHeight.toFloat() / width + .162f)

        const val TEXT_SCALE = .89f
        const val TEXT_TOP = .078f
        fun compactHeight(width: Int, inkHeight: Float): Float =
            maxOf(.29f, TEXT_TOP + inkHeight * TEXT_SCALE / width + .122f)

        fun replyOpacity(elapsed: Long): Float {
            val t = ((elapsed - 180L) / 190f).coerceIn(0f,1f)
            return t*t*(3f-2f*t)
        }

        const val TOP = .012f
        private val rest = Bubble(.30f,.086f,.043f,0f,0f,0f,0f)
        val lens = Bubble(.405f,.31f,.155f,1f,0f,0f,1f)
        private val pill = Bubble(.60f,.135f,.0675f,0f,1f,0f,1f)
        private val answer = Bubble(.94f,.52f,.12f,0f,0f,1f,1f)
    }
}

/** Use visual state only. The view model holds all recognition and reply content. */
internal class BixbyStages {
    var current = Stage.LISTENING
        private set
    private var thinkingSince = -1L
    fun update(state: String, phase: String, hasVisibleResult: Boolean, now: Long): Stage {
        val fresh = state == "LISTENING"
        val response = hasVisibleResult && !fresh &&
            (state == "RESPONDING" || phase == "Completed" || phase == "Streaming" ||
                (current == Stage.ANSWER && state == "IDLE"))
        val waiting = !fresh && (state == "PROCESSING" || state == "RESPONDING" ||
            phase == "Loading" || phase == "Reasoning")
        if (response || waiting) {
            if (thinkingSince < 0L) thinkingSince = now
            current = if (response && now - thinkingSince >= 510L) Stage.ANSWER else Stage.THINKING
        } else {
            thinkingSince = -1L
            current = Stage.LISTENING
        }
        return current
    }
}
