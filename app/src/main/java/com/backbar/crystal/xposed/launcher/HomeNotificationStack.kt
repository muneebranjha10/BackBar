package com.backbar.crystal.xposed.launcher

import android.animation.ValueAnimator
import android.app.KeyguardManager
import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.Typeface
import android.os.Handler
import android.os.Looper
import android.text.TextPaint
import android.text.TextUtils
import android.view.View
import android.view.ViewConfiguration
import android.view.animation.LinearInterpolator
import com.backbar.crystal.data.source.CoverNotificationPolicy
import com.backbar.crystal.data.source.PrefsContract
import com.backbar.crystal.xposed.glass.BackdropFrame
import com.backbar.crystal.xposed.glass.BackdropV2Lens
import com.backbar.crystal.xposed.hook.Guard
import com.backbar.crystal.xposed.notifications.GlassNotificationCard
import com.backbar.crystal.xposed.notifications.StackGeometry
import com.backbar.crystal.xposed.systemui.NotificationSpring
import java.lang.ref.WeakReference
import java.util.concurrent.Executor
import kotlin.math.abs
import kotlin.math.roundToInt

/** Lives for one unlocked Home slide. All notification and icon reads run on the cover worker. */
internal class HomeNotificationStack(
    root: View, private val worker: Executor, private val enabled: () -> Boolean,
    private val invalidate: () -> Unit
) {
    private data class App(val name: String, val icon: Bitmap?)
    private data class Item(val app: App, val title: String, val text: String, val time: Long)
    private data class Snapshot(val revision: Long, val count: Int, val items: List<Item>)

    private val owner = WeakReference(root)
    private val main = Handler(Looper.getMainLooper())
    private val d = root.resources.displayMetrics.density
    private val sp = d * root.resources.configuration.fontScale.coerceIn(.9f, 1.35f)
    private val slop = ViewConfiguration.get(root.context).scaledTouchSlop
    private var snapshot: Snapshot? = null
    val hasItems get() = snapshot != null
    private var generation = 0
    private var busy = false
    private var released = false
    private val hit = RectF()
    private var headerEnd = 0f
    private var open = 0f
    private var expanded = false
    private var visibleCount = 0
    private var animation: ValueAnimator? = null

    private fun available(): Boolean {
        val root = owner.get() ?: return false
        if (released || !root.isAttachedToWindow || !root.isShown || !root.hasWindowFocus() || !enabled())
            return false
        return runCatching {
            val km = root.context.getSystemService(KeyguardManager::class.java) ?: return false
            !km.isKeyguardLocked && !km.isDeviceLocked
        }.getOrDefault(false)
    }

    fun refresh() {
        if (!available()) {
            if (snapshot != null || busy) clear()
            return
        }
        if (busy) return
        val context = owner.get()?.context?.applicationContext ?: return
        val previous = snapshot
        val token = generation
        busy = true
        worker.execute {
            val next = runCatching { read(context, previous) }.getOrNull()
            main.post {
                busy = false
                if (released || token != generation) return@post
                if (!available() || next == null || next.items.isEmpty()) {
                    if (snapshot != null) clear()
                } else if (previous !== next) {
                    snapshot = next
                    if (next.items.size == 1) collapse()
                    invalidate()
                }
            }
        }
    }

    private fun read(context: Context, previous: Snapshot?): Snapshot? {
        val data = context.contentResolver.call(PrefsContract.BASE_URI, PrefsContract.METHOD_COVER_STACK,
            previous?.revision?.toString(), null) ?: return null
        if (!data.containsKey("revision")) return null
        val stamp = data.getLong("revision")
        if (stamp == previous?.revision) return previous
        val count = data.getInt("count").coerceAtLeast(0)
        val apps = mutableMapOf<String, App>()
        val items = List(minOf(count, StackGeometry.MAX_CARDS)) { i ->
            val pkg = data.getString("package$i") ?: return null
            val app = apps.getOrPut(pkg) { loadApp(context, pkg) }
            Item(app, data.getString("title$i").orEmpty().ifEmpty { app.name },
                data.getString("body$i").orEmpty().ifEmpty {
                    if (data.containsKey("title$i")) app.name else "Preview hidden"
                }, data.getLong("time$i"))
        }
        return Snapshot(stamp, count, items)
    }

    private fun loadApp(context: Context, pkg: String): App = runCatching {
        val pm = context.packageManager
        val info = pm.getApplicationInfo(pkg, 0)
        val label = CoverNotificationPolicy.text(pm.getApplicationLabel(info), 48)
        val icon = runCatching {
            val size = (40f * d).roundToInt().coerceIn(32, 144)
            Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888).also {
                val drawable = pm.getApplicationIcon(info).mutate()
                drawable.setBounds(0, 0, size, size)
                drawable.draw(Canvas(it))
            }
        }.getOrNull()
        App(label.ifEmpty { "Notification" }, icon)
    }.getOrElse { App("Notification", null) }

    // Preserve a short swipe up to unfold the pile, but let a longer pull
    // or an upward swipe on an already open list close the sheet.
    fun dismisses(dx: Float, dy: Float) = dy < -abs(dx) &&
        -dy >= (if (expanded || visibleCount <= 1) 24f else 88f) * d

    fun contains(x: Float, y: Float) = snapshot != null && hit.contains(x, y)

    /** True asks One UI to open its own shade. No app intents cross the process boundary. */
    fun releaseTouch(startY: Float, dx: Float, dy: Float): Boolean {
        if (snapshot == null || hit.isEmpty || !available()) return false
        if (abs(dy) > slop || abs(dx) > slop) {
            if (abs(dy) > abs(dx) && abs(dy) >= 20f * d && visibleCount > 1) animate(dy < 0)
            return false
        }
        if (expanded && startY < headerEnd) animate(false)
        else if (!expanded && visibleCount > 1) animate(true)
        else return true
        return false
    }

    private fun animate(unfold: Boolean) {
        if (unfold == expanded) return
        expanded = unfold
        animation?.cancel()
        val from = open
        val to = if (unfold) 1f else 0f
        if (!ValueAnimator.areAnimatorsEnabled()) {
            open = to
            invalidate()
            return
        }
        animation = ValueAnimator.ofFloat(from, to).apply {
            duration = 320L
            interpolator = LinearInterpolator()
            addUpdateListener {
                open = from + (to - from) * NotificationSpring.progress(it.animatedFraction)
                invalidate()
            }
            start()
        }
    }

    private fun collapse() {
        animation?.cancel()
        animation = null
        expanded = false
        open = 0f
    }

    private fun clear() {
        generation++
        snapshot = null
        hit.setEmpty()
        collapse()
        if (!released) invalidate()
    }

    fun release() {
        released = true
        clear()
        lens = null
    }

    private val cards = Array(StackGeometry.MAX_CARDS) { GlassNotificationCard() }
    private val surface = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
    private val imageBox = RectF()
    private var lens: BackdropV2Lens? = null
    private var lensFailed = false
    private fun font(size: Float, weight: Int) = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
        typeface = Typeface.create(Typeface.DEFAULT, weight, false)
        textSize = size * sp
        color = Color.WHITE
    }
    private val title = font(15f, 600)
    private val body = font(14f, 400)
    private val meta = font(12f, 500)
    private val header = font(19f, 600).apply { setShadowLayer(4f * d, 0f, d, 0x99000000.toInt()) }
    private val cardHeight = maxOf(76f * d, 38f * d + 33f * sp)

    fun draw(c: Canvas, width: Int, height: Int, topLimit: Float, frame: BackdropFrame?, opacity: Float) {
        hit.setEmpty()
        val data = snapshot ?: return
        if (opacity <= 0f || owner.get()?.hasWindowFocus() != true) return
        val bottom = height - 96f * d
        val gap = StackGeometry.GAP_DP * d
        val space = bottom - topLimit - 16f * d
        val fullWidth = width - 32f * d
        if (space < cardHeight || fullWidth < 200f * d) return
        val n = minOf(data.items.size, maxOf(1, StackGeometry.capacity(space - 46f * d, cardHeight, d)))
        visibleCount = n
        val p = if (n == 1) 1f else open
        val anchor = bottom - cardHeight - StackGeometry.depth(n - 1) * StackGeometry.STEP_DP * d
        val first = bottom - n * (cardHeight + gap) + gap
        val top = StackGeometry.top(0, cardHeight, cardHeight, anchor, first, d, p)
        headerEnd = top
        val headerHeight = if (n == 1) 0f else 46f * d * p
        hit.set(16f * d, top - headerHeight, width - 16f * d, bottom)
        if (n > 1 && p > .25f) drawHeader(c, width, top, data.count, (p - .25f) / .75f * opacity)
        val now = System.currentTimeMillis()
        for (i in n - 1 downTo 0) {
            if (p == 0f && i > StackGeometry.REAR_LAYERS) continue
            val y = StackGeometry.top(i, cardHeight, cardHeight, anchor, first + i * (cardHeight + gap), d, p)
            val w = fullWidth * StackGeometry.scale(i, p)
            val x = (width - w) * .5f
            val card = cards[i]
            card.geometry(x, y, w, cardHeight, 28f * d, d)
            val save = c.save()
            try {
                c.translate(x, y)
                val alpha = opacity * (1f - .16f * StackGeometry.depth(i) * (1f - p))
                drawGlass(c, card, frame, alpha, p)
                val content = if (i == 0) opacity else opacity * ((p - .48f) / .52f).coerceIn(0f, 1f)
                if (content > 0f) {
                    val more = if (i == 0 && p < .5f) data.count - 1 else if (i == n - 1) data.count - n else 0
                    drawItem(c, data.items[i], w, now, content, more)
                }
            } finally { c.restoreToCount(save) }
        }
    }

    private fun drawGlass(c: Canvas, card: GlassNotificationCard, frame: BackdropFrame?, alpha: Float, p: Float) {
        val b = card.bounds
        val a = (255 * alpha).toInt()
        surface.color = Color.argb((32 * alpha).toInt(), 0, 0, 0)
        c.drawRoundRect(0f, 3f*d, b.width(), b.height()+3f*d, 28f*d, 28f*d, surface)
        if (frame != null && frame.blurred != null) {
            val saved = c.save()
            try {
                c.clipPath(card.path)
                imageBox.set(frame.screenRect)
                imageBox.offset(-b.left, -b.top)
                surface.alpha = a
                c.drawBitmap(frame.blurred, null, imageBox, surface)
            } finally { c.restoreToCount(saved) }
        }
        surface.color = Color.argb(((if (frame?.blurred != null) 146 else 186) * alpha).toInt(), 29, 30, 34)
        c.drawPath(card.path, surface)
        card.draw(c, a)
        if (!lensFailed && frame != null && c.isHardwareAccelerated) {
            try {
                val optics = lens ?: BackdropV2Lens().also { lens = it }
                optics.draw(c, card.path, frame, b.left, b.top, b.width(), b.height(), card.radii,
                    9f*d, 4.5f*d, continuousEdge = true, fast = p > 0f && p < 1f,
                    opacity = .82f * alpha, dispersionOverride = .36f, clearCover = true)
            } catch (t: Throwable) {
                lensFailed = true
                lens = null
                Guard.fail("HomeNotificationStack.optics", t)
            }
        }
        card.reflect(c, a, (p - .5f) * .6f)
    }

    private fun drawItem(c: Canvas, item: Item, width: Float, now: Long, alpha: Float, more: Int) {
        val mid = cardHeight * .5f
        val icon = item.app.icon
        imageBox.set(14f*d, mid-20f*d, 54f*d, mid+20f*d)
        surface.color = Color.WHITE
        surface.alpha = (255 * alpha).toInt()
        if (icon != null) c.drawBitmap(icon, null, imageBox, surface) else {
            surface.alpha = (52 * alpha).toInt()
            c.drawOval(imageBox, surface)
            title.alpha = (255 * alpha).toInt()
            c.drawText(item.app.name.take(1), 29f*d, mid + 5f*sp, title)
        }
        val left = 65f * d
        val end = width - 17f * d
        val minutes = ((now - item.time) / 60000L).coerceAtLeast(0)
        val age = when {
            minutes < 1 -> "now"
            minutes < 60 -> "${minutes}m"
            minutes < 1440 -> "${minutes / 60}h"
            else -> "${minutes / 1440}d"
        }
        val label = if (more > 0) "+$more   $age" else age
        val timeX = end - meta.measureText(label)
        title.alpha = (255 * alpha).toInt()
        meta.alpha = (191 * alpha).toInt()
        body.alpha = (239 * alpha).toInt()
        c.drawText(label, timeX, mid - 4f*sp, meta)
        line(c, item.title, left, mid - 4f*sp, timeX - left - 8f*d, title)
        line(c, item.text, left, mid + 15f*sp, end - left, body)
    }

    private fun line(c: Canvas, text: String, x: Float, y: Float, space: Float, paint: TextPaint) {
        if (space <= 0f) return
        val value = if (paint.measureText(text) <= space) text else
            TextUtils.ellipsize(text, paint, space, TextUtils.TruncateAt.END).toString()
        c.drawText(value, x, y, paint)
    }

    private fun drawHeader(c: Canvas, w: Int, top: Float, count: Int, alpha: Float) {
        val end = w - 18f*d
        val start = end - meta.measureText("Show less") - 26f*d
        surface.color = Color.argb((132 * alpha).toInt(), 35, 35, 38)
        c.drawRoundRect(start, top - 40f*d, end, top - 10f*d, 15f*d, 15f*d, surface)
        header.alpha = (255 * alpha).toInt()
        meta.alpha = header.alpha
        line(c, "Notifications  $count", 22f*d, top - 19f*d, start - 32f*d, header)
        c.drawText("Show less", start + 13f*d, top - 25f*d + 4f*sp, meta)
    }
}
