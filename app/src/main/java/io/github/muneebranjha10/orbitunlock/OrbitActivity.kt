package io.github.muneebranjha10.orbitunlock

import android.app.Activity
import android.content.res.ColorStateList
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.os.Bundle
import android.view.Gravity
import android.view.View
import android.view.WindowInsets
import android.widget.Button
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.SeekBar
import android.widget.Switch
import android.widget.TextView
import kotlin.math.roundToInt

class OrbitActivity : Activity() {
    private val app get() = application as OrbitApp
    private val accent = Color.rgb(145, 234, 255)
    private val quiet = Color.rgb(171, 186, 212)
    private val night = Color.rgb(8, 13, 25)
    private lateinit var preview: OrbitPreview
    private val initialReplay = Runnable { preview.play(app.speed) }
    private lateinit var status: TextView
    private lateinit var guide: TextView
    private lateinit var readout: TextView
    private val density get() = resources.displayMetrics.density
    private fun dp(value: Int) = (value * density).roundToInt()
    private fun text(label: String, size: Float, color: Int = Color.WHITE, bold: Boolean = false) =
        TextView(this).apply {
            text = label
            textSize = size
            setTextColor(color)
            if (bold) typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)
        }

    private fun panel(color: Int, radius: Int) = GradientDrawable().apply {
        setColor(color)
        cornerRadius = dp(radius).toFloat()
    }

    private fun row() = LinearLayout(this).apply {
        orientation = LinearLayout.HORIZONTAL
        gravity = Gravity.CENTER_VERTICAL
    }

    private fun column() = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
    private fun fill() = LinearLayout.LayoutParams(0, -2, 1f)

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val scroll = ScrollView(this).apply {
            setBackgroundColor(night)
            isFillViewport = true
            setOnApplyWindowInsetsListener { view, insets ->
                val bars = insets.getInsets(WindowInsets.Type.systemBars() or WindowInsets.Type.displayCutout())
                view.setPadding(bars.left, bars.top, bars.right, bars.bottom)
                insets
            }
        }
        val stack = column().apply { setPadding(dp(18), dp(12), dp(18), dp(18)) }
        scroll.addView(stack)
        val heading = row()
        heading.addView(ImageView(this).apply { setImageResource(R.drawable.orbit_icon) }, dp(48), dp(48))
        val title = column().apply { setPadding(dp(12), 0, 0, 0) }
        title.addView(text("Orbit Unlock", 25f, bold = true))
        status = text("", 13f, quiet)
        title.addView(status)
        heading.addView(title, fill())
        stack.addView(heading)
        preview = OrbitPreview(this).apply {
            contentDescription = "Replay unlock animation"
            setOnClickListener { play(app.speed) }
        }
        val screenHeight = resources.configuration.screenHeightDp
        stack.addView(preview, -1, dp((screenHeight - 488).coerceIn(260, 488)))

        val controls = column().apply {
            background = panel(Color.rgb(20, 29, 49), 24)
            setPadding(dp(19), dp(12), dp(19), dp(12))
        }
        val toggle = Switch(this).apply {
            text = "Unlock animation"
            textSize = 17f
            minHeight = dp(50)
            isChecked = app.enabled
            setTextColor(Color.WHITE)
            setOnCheckedChangeListener { _, on -> app.save(on, app.speed) }
        }
        controls.addView(toggle, -1, -2)
        controls.addView(View(this).apply { setBackgroundColor(0x20FFFFFF) }, -1, dp(1))
        val line = row().apply { setPadding(0, dp(14), 0, 0) }
        line.addView(text("Duration", 16f, bold = true), fill())
        readout = text("${app.speed} ms", 17f, accent, true)
        line.addView(readout)
        controls.addView(line)
        val slider = SeekBar(this).apply {
            contentDescription = "Unlock duration in milliseconds"
            max = (UnlockFlight.MAX_MS - UnlockFlight.MIN_MS) / UnlockFlight.STEP_MS
            progress = (app.speed - UnlockFlight.MIN_MS) / UnlockFlight.STEP_MS
            progressTintList = ColorStateList.valueOf(accent)
            thumbTintList = ColorStateList.valueOf(accent)
        }
        var dragging = false
        fun setDuration(ms: Int) {
            app.save(toggle.isChecked, ms)
            preview.play(ms)
        }
        controls.addView(slider, -1, dp(48))
        val presets = row()
        val chips = listOf("Quick" to 450, "Classic" to 650, "Cinema" to 900).map { (label, ms) ->
            val chip = text(label, 14f, bold = true).apply {
                gravity = Gravity.CENTER
                minHeight = dp(48)
                contentDescription = "$label, $ms milliseconds"
                setOnClickListener {
                    slider.progress = (ms - UnlockFlight.MIN_MS) / UnlockFlight.STEP_MS
                    setDuration(ms)
                }
            }
            presets.addView(chip, fill().apply { setMargins(dp(2), 0, dp(2), 0) })
            chip to ms
        }
        fun highlight(ms: Int) {
            chips.forEach { (chip, value) ->
                chip.isSelected = value == ms
                chip.background = panel(if (chip.isSelected) accent else Color.rgb(34, 47, 72), 18)
                chip.setTextColor(if (chip.isSelected) night else Color.WHITE)
            }
        }
        highlight(app.speed)
        slider.setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
            override fun onProgressChanged(view: SeekBar, progress: Int, fromUser: Boolean) {
                val ms = UnlockFlight.MIN_MS + progress * UnlockFlight.STEP_MS
                highlight(ms)
                readout.text = "$ms ms"
                if (fromUser && !dragging) setDuration(ms)
            }
            override fun onStartTrackingTouch(view: SeekBar) { dragging = true }
            override fun onStopTrackingTouch(view: SeekBar) {
                dragging = false
                setDuration(UnlockFlight.MIN_MS + view.progress * UnlockFlight.STEP_MS)
            }
        })
        controls.addView(presets)
        val marks = row()
        marks.addView(text("Faster", 13f, quiet))
        marks.addView(text("Reset  ·  650 ms", 14f, accent, true).apply {
            gravity = Gravity.CENTER
            minHeight = dp(46)
            setOnClickListener {
                slider.progress = (UnlockFlight.DEFAULT_MS - UnlockFlight.MIN_MS) / UnlockFlight.STEP_MS
                setDuration(UnlockFlight.DEFAULT_MS)
            }
        }, fill())
        marks.addView(text("Slower", 13f, quiet))
        controls.addView(marks)
        controls.addView(Switch(this).apply {
            text = "Motion trails"
            textSize = 16f
            minHeight = dp(48)
            setTextColor(Color.WHITE)
            isChecked = app.trails
            setOnCheckedChangeListener { _, on ->
                app.save(toggle.isChecked, app.speed, on)
                preview.play(app.speed)
            }
        }, -1, -2)
        stack.addView(controls, -1, -2)
        val replay = Button(this).apply {
            text = "Replay preview"
            textSize = 16f
            isAllCaps = false
            setTextColor(night)
            background = panel(accent, 28)
            setOnClickListener { preview.play(app.speed) }
        }
        stack.addView(replay, LinearLayout.LayoutParams(-1, dp(54)).apply { topMargin = dp(14) })
        guide = text("", 13f, quiet).apply {
            gravity = Gravity.CENTER
            setPadding(dp(5), dp(12), dp(5), 0)
        }
        stack.addView(guide)
        setContentView(scroll)
        preview.post(initialReplay)
    }

    private fun showStatus() {
        status.text = app.status
        status.setTextColor(if (app.ready) accent else quiet)
        guide.text = when {
            !app.ready -> "Enable Orbit Unlock in LSPosed, select One UI Home and restart the launcher."
            !app.enabled -> "Preview works while the live animation is off."
            else -> "Restart One UI Home once after enabling the module. Unlock to your home screen to see it."
        }
    }

    override fun onResume() {
        super.onResume()
        app.changed = ::showStatus
        app.sync()
    }

    override fun onPause() {
        preview.removeCallbacks(initialReplay)
        preview.cancelReplay()
        app.changed = null
        super.onPause()
    }
}
