package com.backbar.crystal.xposed.glass

import android.graphics.Bitmap
import android.graphics.Rect
import android.os.Handler
import android.os.HandlerThread
import android.os.Looper
import android.os.SystemClock
import android.view.SurfaceControl
import com.backbar.crystal.xposed.hook.Guard
import java.util.Collections
import java.util.WeakHashMap
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicReference
import kotlin.math.roundToInt
import kotlin.math.ceil

object BackdropCapture {

    private const val TAG = "BackdropCapture"
    private const val CLIENT_TAG = "BackdropCapture.client"
    private const val MIN_FRAME_INTERVAL_MS = 4L
    private const val CAPTURE_MARGIN = 96
    private const val MIN_SCALE = 0.25f
    private const val MAX_SCALE = 0.75f
    private const val CAPTURE_TIMEOUT_MS = 1000L

    private val clients: MutableSet<BackdropClient> = Collections.newSetFromMap(WeakHashMap())
    private val mainHandler = Handler(Looper.getMainLooper())
    private val inFlight = AtomicBoolean(false)
    private val urgentQueued = AtomicBoolean(false)
    private var lastRequestAt = Long.MIN_VALUE

    @Volatile
    private var inFlightSince = 0L
    private val latestCapture = AtomicReference<PendingCapture?>(null)
    private val clientRect = Rect()
    private var thread: HandlerThread? = null
    private var handler: Handler? = null
    @Volatile private var running = false
    private var generation = 0L

    @Volatile
    var maxFps = 0

    @Volatile
    private var frameIntervalMs = (1000f / DEFAULT_REFRESH_RATE).toLong()
    private val blur = BackdropBlur()

    val isAvailable: Boolean
        get() = ScreenCaptureBridge.isAvailable && !Guard.isBroken(TAG)

    fun register(client: BackdropClient) {
        synchronized(clients) { clients.add(client) }
        start()
    }

    fun captureNow() {
        val worker = handler ?: return
        if (!urgentQueued.compareAndSet(false, true)) return
        val posted = worker.post {
            urgentQueued.set(false)
            Guard.run(TAG, Unit) {
                if (inFlight.get()) return@run
                val snapshot = synchronized(clients) { clients.toList() }
                if (snapshot.isNotEmpty()) captureFor(snapshot)
            }
        }
        if (!posted) urgentQueued.set(false)
    }

    fun unregister(client: BackdropClient) {
        synchronized(clients) { clients.remove(client) }
    }

    @Synchronized
    private fun start() {
        if (running) return
        running = true
        val worker = thread ?: HandlerThread("GlassLayerBackdrop").also {
            it.start()
            thread = it
            handler = Handler(it.looper)
        }
        Handler(worker.looper).post(::safeTick)
    }

    private fun safeTick() {
        val worker = handler ?: return
        val delay = Guard.run(TAG, frameIntervalMs) { tick() }
        if (delay >= 0L && !Guard.isBroken(TAG)) {
            worker.postDelayed(::safeTick, delay)
        } else {
            synchronized(this) {
                running = false
                Guard.run(TAG, Unit) { blur.release() }
                if (!Guard.isBroken(TAG) && synchronized(clients) { clients.isNotEmpty() }) start()
            }
        }
    }

    private fun tick(): Long {
        val snapshot = synchronized(clients) { clients.toList() }

        if (snapshot.isEmpty()) {
            lastRequestAt = Long.MIN_VALUE
            return -1L
        }

        val startedAt = SystemClock.uptimeMillis()
        if (inFlight.get() && startedAt - inFlightSince > CAPTURE_TIMEOUT_MS) {
            generation++
            ScreenCaptureBridge.reset()
            inFlight.set(false)
        }
        if (!inFlight.get()) captureFor(snapshot)
        return (frameIntervalMs - (SystemClock.uptimeMillis() - startedAt)).coerceAtLeast(1L)
    }


    private fun safeProcessLatest() {
        Guard.run(TAG, Unit) { processLatest() }
    }

    private fun processLatest() {
        val pending = latestCapture.getAndSet(null) ?: return
        val bitmap = pending.bitmap
        val blurred = blur.blur(bitmap, pending.blurRadius * pending.scale)
        val screenRect = if (pending.fullDisplay) {
            Rect(
                0,
                0,
                (bitmap.width / pending.scale).roundToInt(),
                (bitmap.height / pending.scale).roundToInt()
            )
        } else {
            pending.captureRect
        }
        val frame = BackdropFrame(bitmap, screenRect, pending.scale, blurred, pending.blurRadius, pending.startedAt, pending.token)
        mainHandler.post {
            val targets = synchronized(clients) { clients.toList() }.filter { !pending.exclusive || it.wantsDisplayCapture }
            targets.forEach { client -> Guard.run(CLIENT_TAG, Unit) { client.onBackdrop(frame) } }
        }
    }

    private fun captureFor(snapshot: List<BackdropClient>) {
        val crop = Rect()
        val exclude = LinkedHashSet<SurfaceControl>()
        var displayId = 0
        var scale = 0f
        var blurRadius = 0f
        var fullDisplay = false
        var displayCapture = false
        var refreshRate = 0f
        var token: Any? = null
        val exclusiveClients = snapshot.filter { it.wantsDisplayCapture }
        val exclusive = exclusiveClients.isNotEmpty()
        val participants = if (exclusive) exclusiveClients else snapshot

        participants.forEach { client ->
            if (!client.captureRect(clientRect)) return@forEach
            if (crop.isEmpty) crop.set(clientRect) else crop.union(clientRect)
            client.excludeLayers(exclude)
            token = client.captureToken ?: token
            scale = maxOf(scale, client.preferredScale)
            blurRadius = maxOf(blurRadius, client.preferredBlur)
            fullDisplay = fullDisplay || client.wantsFullDisplay
            displayCapture = displayCapture || client.wantsDisplayCapture
            refreshRate = maxOf(refreshRate, client.refreshRate)
            displayId = client.displayId
        }

        val cap = maxFps
        if (cap > 0) refreshRate = if (refreshRate > 0f) minOf(refreshRate, cap.toFloat()) else cap.toFloat()
        if (refreshRate.isFinite() && refreshRate > 0f) {
            frameIntervalMs = ceil(1000.0 / refreshRate).toLong().coerceAtLeast(MIN_FRAME_INTERVAL_MS)
        }
        if (crop.isEmpty) return
        crop.inset(-CAPTURE_MARGIN, -CAPTURE_MARGIN)
        if (crop.left < 0) crop.left = 0
        if (crop.top < 0) crop.top = 0

        if (!fullDisplay) {
            ScreenCaptureBridge.displayBounds(displayId)?.let { bounds ->
                if (!crop.intersect(bounds)) return
            }
        }
        val startedAt = SystemClock.uptimeMillis()
        // Both periodic and urgent captures share a frame budget.
        if (lastRequestAt != Long.MIN_VALUE && startedAt - lastRequestAt < frameIntervalMs) return
        lastRequestAt = startedAt
        inFlightSince = startedAt
        inFlight.set(true)
        val request = ++generation
        val bounds = if (fullDisplay) ScreenCaptureBridge.displayBounds(displayId) else crop
        val pixels = bounds?.let { it.width().toLong() * it.height() } ?: Long.MAX_VALUE
        val captureScale = CaptureBudget.scale(scale.coerceIn(MIN_SCALE, MAX_SCALE), pixels, cap)
        val captureRect = if (fullDisplay) Rect() else Rect(crop)
        val started = ScreenCaptureBridge.capture(
            displayId,
            captureRect,
            captureScale,
            exclude.toTypedArray(),
            displayCapture
        ) { bitmap ->
            handler?.post {
                if (request != generation) return@post
                inFlight.set(false)
                if (bitmap == null) return@post
                if (exclusive) {
                    val screenRect = if (fullDisplay) {
                        Rect(0, 0, (bitmap.width / captureScale).roundToInt(), (bitmap.height / captureScale).roundToInt())
                    } else Rect(captureRect)
                    val frame = BackdropFrame(bitmap, screenRect, captureScale, null, 0f, startedAt, token)
                    mainHandler.post {
                        val targets = synchronized(clients) { clients.toList() }.filter { it.wantsDisplayCapture }
                        targets.forEach { client -> Guard.run(CLIENT_TAG, Unit) { client.onBackdrop(frame) } }
                    }
                } else {
                    val pending = PendingCapture(bitmap, captureRect, captureScale, blurRadius, fullDisplay, startedAt, token, exclusive)
                    if (latestCapture.getAndSet(pending) == null) handler?.post(::safeProcessLatest)
                }
            }
        }
        if (!started) { generation++; inFlight.set(false) }
    }
}
