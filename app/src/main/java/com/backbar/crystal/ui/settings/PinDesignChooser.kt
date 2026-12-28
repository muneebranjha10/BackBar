package com.backbar.crystal.ui.settings

import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Shader
import android.graphics.Typeface
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.backbar.crystal.xposed.systemui.IosPin
import com.backbar.crystal.xposed.systemui.IosPinLens
import com.backbar.crystal.xposed.systemui.PinKeyFrames
import com.backbar.crystal.xposed.systemui.PinReference
import com.backbar.crystal.xposed.systemui.PinBackgroundPolicy

/** Static sample numeral only. Tapping either tile replays its own motion. */
@Composable
internal fun PinDesignChooser(ios: Boolean, enabled: Boolean, select: (Boolean) -> Unit) {
    val context = LocalContext.current
    Row(Modifier.fillMaxWidth().selectableGroup(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
        for (glass in listOf(false, true)) {
            val selected = ios == glass
            val shape = RoundedCornerShape(16.dp)
            var replay by remember { mutableIntStateOf(0) }
            val clock = remember { Animatable(0f) }
            LaunchedEffect(selected, replay) {
                if (selected) {
                    clock.snapTo(0f)
                    clock.animateTo(1600f, tween(1600, easing = LinearEasing))
                }
            }
            val face = remember {
                val path = if (glass) "eclipse/inter.ttf" else "liquidbar/DMSans_400Regular.ttf"
                runCatching { Typeface.createFromAsset(context.assets, path) }.getOrNull()
            }
            val paint = remember { Paint(Paint.ANTI_ALIAS_FLAG) }
            val shader = remember { if (glass) runCatching { IosPinLens.make() }.getOrNull() else null }
            val tint = if (selected) Color(0xFF92CEFF) else Color(0xFFD4D7E1)
            Column(Modifier.weight(1f).clip(shape).background(Color(0xFF111215))
                .border(if (selected) 2.dp else 1.dp, if (selected) tint else Color(0x29FFFFFF), shape)
                .selectable(selected, enabled = enabled, role = Role.RadioButton) {
                    if (selected) replay++ else select(glass)
                }.padding(bottom = 10.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                Canvas(Modifier.fillMaxWidth().height(96.dp)) {
                    val canvas = drawContext.canvas.nativeCanvas
                    val ms = if (selected) clock.value else 1600f
                    val pose = when {
                        ms < 710f && glass -> IosPin.entrance(0, 1, ms / IosPin.OPEN)
                        ms < 710f -> PinKeyFrames.entrance(ms / PinKeyFrames.ARRIVE_MS)
                        ms < 800f -> PinKeyFrames.rest
                        glass -> IosPin.contact(PinKeyFrames.rest, false, (ms - 800f) / IosPin.UP)
                        else -> PinReference.release(PinKeyFrames.rest, (ms - 800f) / PinKeyFrames.RELEASE_MS, false)
                    }
                    val r = minOf(size.width * .32f, 30.dp.toPx())
                    // Keep the sample behind the lens fixed as the button grows.
                    val backdrop = if (glass) LinearGradient(0f,0f,size.width,size.height,
                        intArrayOf(0xFF0C2121.toInt(),0xFF364D23.toInt(),0xFF112819.toInt(),
                            0xFF789343.toInt(),0xFF152A1B.toInt(),0xFF285857.toInt(),0xFF142125.toInt()),
                        floatArrayOf(0f,.26f,.39f,.48f,.55f,.69f,1f), Shader.TileMode.CLAMP) else null
                    if (backdrop != null) {
                        paint.style = Paint.Style.FILL
                        paint.alpha = 255
                        paint.shader = backdrop
                        canvas.drawRect(0f,0f,size.width,size.height,paint)
                        paint.shader = null
                        canvas.drawColor(android.graphics.Color.argb(
                            PinBackgroundPolicy.shadeAlpha(ms.toLong()), 0, 0, 0))
                        val matrix = android.graphics.Matrix()
                        matrix.setTranslate(-size.width*.5f,-size.height*.5f-pose.shift*r*2f)
                        matrix.postScale(1f/pose.scale,1f/pose.scale)
                        matrix.postTranslate(r,r)
                        backdrop.setLocalMatrix(matrix)
                    }
                    val save = canvas.save()
                    canvas.translate(size.width / 2f, size.height / 2f + pose.shift * r * 2f)
                    canvas.scale(pose.scale + pose.stretch, pose.scale - pose.stretch)
                    canvas.translate(-r, -r)
                    val gradient = LinearGradient(0f, r*.4f, 2f*r, 1.7f*r,
                        intArrayOf(0xFF392839.toInt(), 0xFF663D51.toInt(), 0xFFD98C73.toInt(),
                            0xFF5E324F.toInt(), 0xFFAD6982.toInt(), 0xFF202039.toInt()),
                        null, Shader.TileMode.CLAMP)
                    paint.style = Paint.Style.FILL
                    paint.shader = if (shader != null && canvas.isHardwareAccelerated) {
                        shader.setInputShader("content", backdrop ?: gradient)
                        shader.setFloatUniform("radius", r)
                        shader.setFloatUniform("density", density)
                        shader.setFloatUniform("press", pose.light)
                        shader.setFloatUniform("frost", 1f)
                        shader.setFloatUniform("expansion", IosPin.expansion(pose.scale, IosPin.GROWTH))
                        shader
                    } else backdrop ?: gradient
                    paint.alpha = (255f * pose.alpha).toInt()
                    canvas.drawCircle(r, r, r, paint)
                    paint.shader = null
                    paint.color = android.graphics.Color.WHITE
                    if (shader == null || !canvas.isHardwareAccelerated) {
                        paint.alpha = ((if (glass) 4f else 42f + 150f * pose.light) * pose.alpha).toInt()
                        canvas.drawCircle(r, r, r, paint)
                        paint.style = Paint.Style.STROKE
                        paint.strokeWidth = r * .032f
                        paint.shader = LinearGradient(r, 0f, r, 2f*r, 0xD9FFFFFF.toInt(),
                            if (glass) 0x09FFFFFF else 0x77FFFFFF, Shader.TileMode.CLAMP)
                        paint.alpha = (255f * pose.alpha).toInt()
                        canvas.drawCircle(r, r, r, paint)
                        paint.shader = null
                    }
                    paint.alpha = (255f * pose.alpha).toInt()
                    if (glass) paint.setShadowLayer(r * .036f, 0f, r * .0104f, 0x85000000.toInt())
                    paint.typeface = face
                    paint.style = Paint.Style.FILL
                    paint.textAlign = Paint.Align.CENTER
                    paint.textSize = r * (if (glass) .945f else .87f)
                    paint.letterSpacing = 0f
                    canvas.drawText("2", r, r * (if (glass) 1.145f else 1.31f), paint)
                    if (glass) {
                        paint.setShadowLayer(r * .05f, 0f, r * .016f, 0x66000000)
                        paint.textSize = r * .30f
                        paint.letterSpacing = .115f
                        canvas.drawText("ABC", r, r * 1.475f, paint)
                    }
                    paint.clearShadowLayer()
                    canvas.restoreToCount(save)
                }
                Text(if (glass) "iOS Liquid Glass" else "ColorOS", color = tint, fontSize = 13.sp)
            }
        }
    }
}
