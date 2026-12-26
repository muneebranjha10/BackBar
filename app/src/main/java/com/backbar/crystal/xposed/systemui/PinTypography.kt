package com.backbar.crystal.xposed.systemui

import android.content.Context
import android.graphics.Paint
import android.graphics.Typeface
import android.graphics.fonts.Font
import android.graphics.fonts.FontFamily
import android.util.TypedValue
import android.widget.TextView
import com.backbar.crystal.xposed.hook.HookEnv
import java.nio.ByteBuffer

/** Cache the bundled faces independently across design changes. */
internal object PinTypography {
    private const val ASSET = "liquidbar/DMSans_400Regular.ttf"
    private val loaded = mutableMapOf<String, Typeface>()

    fun load(context: Context, ios: Boolean = false): Typeface? {
        val asset = if (ios) "eclipse/inter.ttf" else ASSET
        loaded[asset]?.let { return it }
        val direct = runCatching {
            val pkg = HookEnv.module.moduleApplicationInfo.packageName
            val resources = context.createPackageContext(pkg, 0).assets
            Typeface.createFromAsset(resources, asset)
        }.getOrNull()
        // A host can lack package visibility while the module's own class
        // loader still exposes its packaged assets.
        val face = direct ?: runCatching {
            val bytes = PinTypography::class.java.getResourceAsStream("/assets/$asset")
                ?.use { it.readBytes() } ?: return@runCatching null
            val buffer = ByteBuffer.allocateDirect(bytes.size)
            buffer.put(bytes)
            buffer.flip()
            val font = Font.Builder(buffer).build()
            Typeface.CustomFallbackBuilder(FontFamily.Builder(font).build())
                .setSystemFallback("sans-serif").build()
        }.getOrNull()
        if (face != null) loaded[asset] = face
        return face
    }
}

/** Change style only. System UI continues to own all messages and translations. */
internal class PinTypeStyle(
    private val label: TextView, private val face: Typeface, private val pixels: Float,
    private val stroke: Float = 0f
) {
    private val original = label.typeface
    private val size = label.textSize
    private val style = label.paint.style
    private val width = label.paint.strokeWidth
    private var applied = false

    fun apply() {
        if (applied) return
        applied = true
        label.typeface = face
        label.setTextSize(TypedValue.COMPLEX_UNIT_PX, pixels)
        if (stroke > 0f) {
            label.paint.style = Paint.Style.FILL_AND_STROKE
            label.paint.strokeWidth = stroke
            label.invalidate()
        }
    }

    fun restore() {
        if (!applied) return
        applied = false
        if (label.typeface == face) label.typeface = original
        if (label.textSize == pixels) label.setTextSize(TypedValue.COMPLEX_UNIT_PX, size)
        if (stroke > 0f && label.paint.strokeWidth == stroke) {
            label.paint.style = style
            label.paint.strokeWidth = width
            label.invalidate()
        }
    }
}
