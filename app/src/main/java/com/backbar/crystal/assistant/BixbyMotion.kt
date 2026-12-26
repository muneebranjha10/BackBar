package com.backbar.crystal.assistant

import kotlin.math.*

/**
 * One compact session only. The callback and renderer can run on different
 * threads. Keep level statistics only. No audio buffers.
 */
internal class SpeechLight {
    private var last = -1L
    private var frame = -1L
    private var peak = 0f
    private var floor = 0f
    private var target = 0f
    private var value = 0f

    private var vendorAt = -1L
    private var accent = 0f
    private var noiseDb = Float.NaN

    // Android's recognizer reports dB, unlike Samsung's linear UI callback.
    // Never mix the two gain scales. Prefer Samsung when both are firing.
    @Synchronized fun offerDb(db: Float, now: Long) {
        if (!db.isFinite() || now < last || (vendorAt >= 0 && now-vendorAt < 250)) return
        last = now
        target = ((db-1.5f)/9f).coerceIn(0f,1f)
    }

    @Synchronized fun offer(rms: Float, now: Long) {
        if (!rms.isFinite() || now < last) return
        // Some meters expose a negative dB floor. Establish the quiet value
        // first so a constant negative reading never drives the animation.
        if (rms < 0f) {
            if (rms < -120f) return
            if (noiseDb.isNaN() || now-last > 900L) noiseDb = rms
            noiseDb = min(rms,noiseDb)
            target = ((rms-noiseDb-4f)/20f).coerceIn(0f,1f)
            last = now
            vendorAt = now
            return
        }
        val dt = if (last < 0) 0f else (now-last).coerceAtMost(500).toFloat()
        last = now
        if (vendorAt < 0 || now-vendorAt > 900L) {
            floor = 0f
            peak = 0f
        }
        vendorAt = now
        val sample = rms.coerceAtMost(65535f)
        peak = max(sample,peak*exp(-dt/1900f))
        floor = min(sample,floor+(sample-floor)*(1f-exp(-dt/1600f)))
        val span = max(peak.coerceIn(.32f,6f),peak-floor)
        val level = ((sample-floor)/span-.075f).coerceIn(0f,.925f)/.925f
        target = sqrt(level)
    }

    @Synchronized fun onset() = accent

    @Synchronized fun amplitude(now: Long): Float {
        val dt = if (frame < 0) 8f else (now-frame).coerceIn(0,1000).toFloat()
        frame = max(frame,now)
        val drive = if (last < 0L || now-last > 110L) 0f else target
        val tau = if (drive > value) 31f else 115f
        // Preserve the onset of a consonant between two display frames.
        accent = max(accent*exp(-dt/76f), (drive-value).coerceAtLeast(0f))
        value += (drive-value)*(1f-exp(-dt/tau))
        return if (value < .002f) 0f else value
    }
}

internal enum class Stage {
    CLOSED, LISTENING, THINKING, ANSWER, TYPING;
    val isOrb get() = this == LISTENING
}

/** Dimensions are fractions of the short side, including in the launcher process. */
internal data class Bubble(
    val w: Float, val h: Float, val r: Float, val wave: Float,
    val card: Float, val opacity: Float, val top: Float = .009f, val dots: Float = 0f
) {
    fun blend(b: Bubble, t: Float): Bubble {
        fun lerp(a: Float, z: Float) = a + (z - a) * t
        return Bubble(lerp(w,b.w), lerp(h,b.h), lerp(r,b.r), lerp(wave,b.wave),
            lerp(card,b.card), lerp(opacity,b.opacity), lerp(top,b.top),lerp(dots,b.dots))
    }
}

/** Retarget from the current silhouette during rapid show, interrupt and re-listen. */
internal class BixbyMotion {
    var stage = Stage.CLOSED
        private set
    private var start = 0L
    private var from = rest
    private var to = rest
    private var duration = 0L
    private var born = 0L
    private var opening = false
    private var gather = 0L
    private var enabled = true
    fun show(next: Stage, now: Long, height: Float = .52f, animate: Boolean = true, width: Float = .94f) {
        val target = when (next) {
            Stage.CLOSED -> rest
            Stage.LISTENING -> lens
            Stage.THINKING -> capsule
            Stage.TYPING -> search
            Stage.ANSWER -> answer.copy(h = height.coerceIn(.29f,1.12f),w = width.coerceIn(.94f,3.2f))
        }
        // Duplicate state polls must not restart an in-flight transition.
        if (to == target && enabled == animate) {
            stage = next
            return
        }
        exitPhase = dotPhase(now)
        from = sample(now)
        start = now
        enabled = animate
        opening = next.isOrb && stage == Stage.CLOSED && from.opacity == 0f
        if (opening || (stage == Stage.CLOSED && next == Stage.THINKING)) born = now
        else if (stage == Stage.CLOSED || next.isOrb) born = now - 1280L
        gather = if (stage.isOrb && from.wave > .999f && from.h > .29f) 0L else 160L
        duration = if (!animate) 0L else when (next) {
            Stage.THINKING -> 360L
            Stage.TYPING -> TYPE_MS
            Stage.LISTENING -> if (opening) 720L else 300L
            Stage.ANSWER -> if (stage == next) 145L else 300L
            Stage.CLOSED -> gather + RELEASE
        }
        stage = next
        to = target
    }
    fun dotPhase(now: Long): Float {
        if (!enabled) return 0f
        val age = (now-start).coerceAtLeast(0L)
        return if (stage == Stage.THINKING) Spinner.phase(age) else exitPhase
    }
    private var exitPhase = 0f
    // Keep the initial spinner compact. A longer wait makes room for status.
    fun statusProgress(now: Long): Float {
        if (stage != Stage.THINKING) return 0f
        if (!enabled) return 1f
        val t = ((now-start-900L)/450f).coerceIn(0f,1f)
        val x = sqrt(195f)*.45f
        return (1f-(1f+x*t)*exp(-x*t))/(1f-(1f+x)*exp(-x))
    }
    fun fieldReveal(now: Long): Float = if (!enabled) 1f else
        smooth(.26f,.64f,(now-start).toFloat()/TYPE_MS)
    fun moving(now: Long) = now-start < duration
    fun time(now: Long) = if (enabled) (now-born).coerceAtLeast(0L)/1000f else .85f
    fun closing(now: Long) = if (stage == Stage.CLOSED && enabled)
        ((now-start-gather)/1400f).coerceAtLeast(-1f) else -1f
    private fun smooth(a: Float,b: Float,x: Float): Float {
        val u = ((x-a)/(b-a)).coerceIn(0f,1f)
        return u*u*(3f-2f*u)
    }
    private fun bell(x: Float) = exp(-x*x)

    // Seconds and 1000-unit coordinates from the real-time shot of the concept.
    private fun orb(t: Float,c: Float): Bubble {
        // A black capsule extends downwards while its top stays near the cutout.
        // Match the first 330 ms separately from the slower dismissal.
        if (c < 0f && t < .72f) {
            val grow = 1f - (1f + 15f*t)*exp(-15f*t)
            val settle = smooth(.35f,.72f,t)
            val depth = grow + (1f-grow)*settle
            val breath = sin(5.1f*t)*smooth(.3f,.72f,t)
            val w = .356f+.026f*depth+.0027f*breath
            val h = .089f+.223f*depth-.0037f*breath
            return Bubble(w,h,h*.5f,1f,0f,smooth(0f,.038f,t),.032f-.023f*depth)
        }
        val kick = bell((c-.080f)*15f)
        val neck = bell((c-.258f)*17f)
        val x = (1f-smooth(.102f,.38f,c))*
            (1f+.036f*kick-.073f*neck)
        val y = (1f-smooth(.13f,.432f,c))*
            (1f+.060f*kick+.132f*neck)
        val breath = sin(5.1f*t)*smooth(.3f,.72f,t)*(1f-smooth(-.1f,.12f,c))
        val w = .032f+.350f*x+.0027f*breath
        val h = .032f+.280f*y-.0037f*breath
        val top = .030f-.021f*smooth(0f,.204f,t)*(1f-smooth(.15f,.43f,c))
        val alpha = smooth(-.06f,.08f,t)*(1f-smooth(.395f,.475f,c))
        return Bubble(w,h,min(w,h)*.5f,1f,0f,alpha,top)
    }
    fun sample(now: Long): Bubble {
        if (stage == Stage.THINKING && now-start >= duration)
            return capsule.blend(search.copy(dots = 1f),statusProgress(now))
        if (!enabled) return to
        if (now <= start && duration > 0) return from
        val age = time(now)
        if (stage.isOrb && (opening || !moving(now))) return orb(age,-1f)
        if (!moving(now)) return to
        if (stage == Stage.CLOSED) {
            val c = closing(now)
            val u = if (gather == 0L) smooth(0f,.064f,c)
                else smooth(-gather/1400f,0f,c)
            return from.blend(orb(age,c),u)
        }
        val t = ((now-start).toFloat() / duration).coerceIn(0f,1f)
        val u = 1f-t
        // GlasmioSearchTransition, damping ratio 1 and stiffness 195.
        // Normalize the analytic response at the end of our finite window.
        fun spring(seconds: Float): Float {
            val z = sqrt(195f)*seconds
            return 1f-(1f+z)*exp(-z)
        }
        // The top edge stays at the cutout. The sides arrive before the
        // lower edge settles, with the waveform gone by the text reveal.
        if (stage == Stage.TYPING) {
            val width = spring(t*.51f)/spring(.51f)
            val fold = smooth(0f,.84f,t)
            val b = from.blend(to,width)
            val h = from.h+(to.h-from.h)*fold+.009f*sin(PI.toFloat()*t*2f)*(1f-t)
            return b.copy(h=h,r=min(b.r,min(h,b.w)*.5f),wave=from.wave*(1f-smooth(.09f,.48f,t)))
        }
        val f = if (stage == Stage.THINKING) spring(t*.36f)/spring(.36f)
            else if (stage == Stage.ANSWER && from.dots > .5f) spring(t*.37f)/spring(.37f)
            else 1f - u*u*u*(1f+.95f*t)
        val v = from.blend(if (stage.isOrb) orb(age,-1f) else to, f)
        val kick = if (stage != Stage.CLOSED)
            .027f * sin(t*3.141593f) * sin(t*3.141593f) else 0f
        val dots = if (stage == Stage.THINKING)
            from.dots+(1f-from.dots)*smooth(.25f,.70f,f) else v.dots
        return v.copy(h = v.h * (1f + kick), dots = dots)
    }
    companion object {
        const val RELEASE = 665L
        const val MAX_CLOSE = RELEASE + 160L
        fun unit(width: Int,height: Int) = min(width,height).coerceAtLeast(1)
        fun panelWidth(width: Int,height: Int,area: Int): Float {
            val unit = unit(width,height).toFloat()
            return max(.94f,area/unit+.035f).coerceAtMost(width/unit-.04f)
        }
        // Leave space for the status bar above and one glass handle below.
        fun answerHeight(width: Int, resultHeight: Int) =
            maxOf(.52f, resultHeight.toFloat() / width + .162f)

        const val TEXT_SCALE = .89f
        const val TEXT_TOP = .078f
        fun compactHeight(width: Int, inkHeight: Float): Float =
            maxOf(.29f, TEXT_TOP + inkHeight * TEXT_SCALE / width + .122f)

        fun demoVoice(ms: Long): Float {
            // In-app preview only. Six short syllables with a pause.
            fun pulse(at: Int, duration: Int) = exp(-((ms-at).toFloat()/duration).pow(2))
            return min(1f, .8f*pulse(630,72)+pulse(815,100)+.58f*pulse(1030,90)+
                pulse(1360,80)+.62f*pulse(1510,70)+.96f*pulse(1660,100))
        }

        fun replyOpacity(elapsed: Long): Float {
            val t = ((elapsed - 180L) / 190f).coerceIn(0f,1f)
            return t*t*(3f-2f*t)
        }

        const val TOP = .009f
        private val rest = Bubble(.356f,.089f,.0445f,0f,0f,0f,.032f)
        val lens = Bubble(.382f,.312f,.156f,1f,0f,1f)
        const val TYPE_MS = 360L
        val search = Bubble(.94f,.258f,.129f,0f,0f,1f,.023f)
        private val capsule = Bubble(.632f,.156f,.078f,0f,0f,1f,.036f,1f)
        private val answer = Bubble(.94f,.52f,.12f,0f,1f,1f)
    }
}

/** Use visual state only. The view model holds all recognition and reply content. */
internal class BixbyStages {
    var current = Stage.LISTENING
        private set
    private var thinkingSince = -1L
    private var visibleSince = -1L
    private var missingSince = -1L
    private var fallbackSince = -1L
    private var wasLoading = false

    // A real answer gets its own reveal budget, independent of how long
    // Samsung kept a visible loading plate on screen.
    fun timedOut(now: Long): Boolean =
        fallbackSince >= 0L && now - fallbackSince > (if (wasLoading) 8000L else 1200L)

    fun update(state: String, phase: String, hasVisibleResult: Boolean, now: Long): Stage {
        val fresh = state == "LISTENING"
        // Bixby 4.1.30.2 can enter RESPONDING before the renderer leaves Empty.
        val loading = phase == "Loading" || phase == "Reasoning" ||
            (phase == "Empty" && state == "RESPONDING")
        if (!hasVisibleResult || fresh) fallbackSince = -1L
        else if (fallbackSince < 0L || loading != wasLoading) fallbackSince = now
        wasLoading = loading
        // Preserve the silhouette through a short WebView layout gap. The
        // caller keeps invisible native controls offscreen during the gap.
        if (current == Stage.ANSWER && !hasVisibleResult && !fresh && !loading &&
            (state == "RESPONDING" || state == "IDLE" || phase == "Streaming" || phase == "Completed")) {
            if (missingSince < 0L) missingSince = now
            if (now - missingSince < 180L) return current
        }
        missingSince = -1L
        val response = hasVisibleResult && !fresh && !loading &&
            (state == "RESPONDING" || phase == "Completed" || phase == "Streaming" ||
                (current == Stage.ANSWER && state == "IDLE"))
        val waiting = !fresh && (state == "PROCESSING" || state == "RESPONDING" ||
            phase == "Streaming" ||
            loading)
        // One UI mounts a coloured placeholder before its live result.
        // Require a second sample even when recognition took a long time.
        if (!response) visibleSince = -1L
        else if (visibleSince < 0L) visibleSince = now
        if (response || waiting) {
            if (thinkingSince < 0L) thinkingSince = now
            current = if (response && now - thinkingSince >= 510L && now - visibleSince >= 80L) Stage.ANSWER else Stage.THINKING
        } else {
            thinkingSince = -1L
            current = Stage.LISTENING
        }
        if (current == Stage.ANSWER) fallbackSince = -1L
        return current
    }
}

/** A vendor update may rename the state enum. Match its semantics, and
 * never invoke arbitrary zero-argument methods to guess the current state. */
internal object CompactAssistantState {
    fun supports(names: Set<String>) = "LISTENING" in names &&
        ("IDLE" in names || "NONE" in names) &&
        ("PROCESSING" in names || "RESPONDING" in names)
}

/** The optical lease and the foreground must use exactly the same dimensions.
 * The renderer keeps its real size. Only the visible slice is limited. */
internal object ReplyViewport {
    fun limit(unit: Int, available: Int) =
        (available.toFloat()/unit).coerceIn(.29f,1.10f)

    fun extent(unit: Int, card: Float, result: Int) =
        ((card-.162f)*unit).roundToInt().coerceIn(1,result.coerceAtLeast(1))

    fun offset(scroll: Int, result: Int, extent: Int) =
        scroll.coerceIn(0,(result-extent).coerceAtLeast(0))
}

/** Six white beads. The leading glint traverses one quadrant per 250 ms. */
internal object Spinner {
    fun phase(ms: Long) = (ms % 1000L)*.0062831853f
    fun brightness(angle: Float, phase: Float): Float {
        val x = .5f+.5f*cos(phase-angle)
        return x*x*x
    }
}
