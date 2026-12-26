package com.backbar.crystal.ui.display

import android.graphics.Bitmap
import android.graphics.Color
import android.graphics.Typeface
import android.os.Bundle
import android.view.Gravity
import android.view.View
import android.view.WindowInsets
import android.widget.*
import androidx.activity.ComponentActivity
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts.PickVisualMedia
import androidx.lifecycle.lifecycleScope
import com.backbar.crystal.data.source.SettingsPhoto
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** Accept a photo only from the system picker, never from launch extras. */
class SettingsPhotoActivity : ComponentActivity() {
    private lateinit var image: ImageView
    private lateinit var pick: Button
    private lateinit var applyPhoto: Button
    private lateinit var remove: Button
    private var selected: Bitmap? = null
    private val picker = registerForActivityResult(PickVisualMedia()) { uri ->
        if (uri == null) {
            if (selected == null && !SettingsPhoto.file(this).isFile) finish()
            return@registerForActivityResult
        }
        lifecycleScope.launch {
            busy(true)
            val photo = withContext(Dispatchers.IO) {
                runCatching { SettingsPhoto.decode(applicationContext, uri) }.getOrNull()
            }
            if (photo != null) {
                selected = photo
                image.setImageBitmap(photo)
            } else message("Couldn’t open this photo. Try a different one.")
            busy(false)
        }
    }

    override fun onCreate(state: Bundle?) {
        super.onCreate(state)
        val box = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER_HORIZONTAL
            setBackgroundColor(Color.rgb(28,30,36))
            setOnApplyWindowInsetsListener { view, insets ->
                val bars = insets.getInsets(WindowInsets.Type.systemBars() or WindowInsets.Type.displayCutout())
                val pad = (resources.displayMetrics.density * 18).toInt()
                view.setPadding(bars.left+pad, bars.top+pad, bars.right+pad, bars.bottom+pad)
                insets
            }
        }
        fun line(label: String, size: Float, color: Int) = TextView(this).apply {
            text = label
            textSize = size
            gravity = Gravity.CENTER
            setTextColor(color)
            box.addView(this, -1, -2)
        }
        line("Settings background", 24f, Color.WHITE).setTypeface(null, Typeface.BOLD)
        line("Photos are cropped to fit. A private copy stays on this phone.", 14f, 0xFFD4D9E7.toInt())
        image = ImageView(this).apply {
            scaleType = ImageView.ScaleType.CENTER_CROP
            contentDescription = "Selected photo"
        }
        box.addView(image, LinearLayout.LayoutParams(-1, 0, 1f))
        fun button(label: String, action: () -> Unit) = Button(this).apply {
            text = label
            isAllCaps = false
            setOnClickListener { action() }
            box.addView(this, -1, -2)
        }
        pick = button("Choose photo") { choose() }
        applyPhoto = button("Apply background") { selected?.let { save(it) } }
        remove = button("Restore original background") { save(null) }
        val exists = SettingsPhoto.file(this).isFile
        remove.visibility = if (exists) View.VISIBLE else View.GONE
        busy(false)
        setContentView(box)
        if (state == null && !exists) choose()
        if (exists) lifecycleScope.launch {
            val current = withContext(Dispatchers.IO) {
                runCatching { android.graphics.BitmapFactory.decodeFile(SettingsPhoto.file(applicationContext).path) }.getOrNull()
            }
            if (selected == null) image.setImageBitmap(current)
        }
    }

    private fun choose() {
        picker.launch(PickVisualMediaRequest(PickVisualMedia.ImageOnly))
    }

    private fun busy(value: Boolean) {
        pick.isEnabled = !value
        applyPhoto.isEnabled = !value && selected != null
        remove.isEnabled = !value
    }

    private fun save(photo: Bitmap?) {
        busy(true)
        lifecycleScope.launch {
            val ok = withContext(Dispatchers.IO) {
                runCatching { SettingsPhoto.replace(applicationContext, photo) }.isSuccess
            }
            if (ok) {
                message(if (photo == null) "Original background restored" else "Settings background saved")
                finish()
            } else {
                message("Couldn’t update the background")
                busy(false)
            }
        }
    }

    private fun message(value: String) = Toast.makeText(this, value, Toast.LENGTH_SHORT).show()
}
