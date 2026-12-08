package com.backbar.crystal.xposed.systemui

import android.animation.ValueAnimator
import android.graphics.Bitmap
import android.graphics.BitmapShader
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.LinearGradient
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import android.graphics.RuntimeShader
import android.graphics.Shader
import android.os.SystemClock
import android.view.View
import com.backbar.crystal.domain.model.GlobalGlassTint
import com.backbar.crystal.xposed.glass.LiquidGlassShader
import com.backbar.crystal.xposed.glass.LiquidGlassStyle
import kotlin.math.abs
import kotlin.math.ceil
import kotlin.math.cos
import kotlin.math.exp
import kotlin.math.roundToInt

/** Material only: the native key view, labels and touch region are not transformed. */
internal class PinCrystalMaterial {
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val lensPaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val path = Path()
    private val rect = RectF()
    private val matrix = Matrix()
    private val loc = IntArray(2)
    private val rootLoc = IntArray(2)
    private val radii = FloatArray(4)
    private var shader: RuntimeShader? = null
    private var image: Bitmap? = null
    private var imageShader: BitmapShader? = null
    private val empty = LinearGradient(0f, 0f, 1f, 0f,
        Color.TRANSPARENT, Color.TRANSPARENT, Shader.TileMode.CLAMP)
    private var last = 0L
    private var progress = 0f
    private var velocity = 0f
    private var session = -1L

    fun draw(canvas: Canvas, view: View, root: View, width: Float, height: Float,
             left: Float, top: Float, alpha: Float, pressed: Boolean, tint: Float): Boolean {
        if (alpha <= 0f || width <= 0f || height <= 0f) return false
        val now = SystemClock.uptimeMillis()
        val animate = ValueAnimator.areAnimatorsEnabled()
        val token = PinWallpaperSource.session
        if (session != token) {
            session = token; progress=0f; velocity=0f; last=0L
        }
        val target = if (pressed) 1f else 0f
        val elapsed = now-last
        val dt = if (last == 0L || elapsed > 48L) 1f/120f
            else (elapsed/1000f).coerceIn(0f,.033f)
        last=now
        if (animate) {
            // Fast attack, elastic release; integrated at 240Hz and rendered
            // on display vsync only while moving. No thread or timer per key.
            val steps = ceil(dt*240f).toInt().coerceAtLeast(1)
            val h = dt/steps
            val k = if (pressed) 520f else 315f
            val damping = if (pressed) 34f else 22f
            repeat(steps) {
                velocity += (k*(target-progress)-damping*velocity)*h
                progress += velocity*h
            }
            if (abs(progress-target) < .0015f && abs(velocity) < .018f) {
                progress=target; velocity=0f
            } else view.postInvalidateOnAnimation()
        } else { progress=target; velocity=0f }
        val p = progress.coerceIn(0f,1.08f)

        // Stagger the material entrance by position, never by key label.
        // Leave the existing Samsung opening animation and native labels intact.
        view.getLocationOnScreen(loc)
        root.getLocationOnScreen(rootLoc)
        val stagger = ((loc[1]-rootLoc[1]).toFloat()/root.height.coerceAtLeast(1)*75f +
            (loc[0]-rootLoc[0]).toFloat()/root.width.coerceAtLeast(1)*22f).coerceIn(0f,100f)
        val t = ((now-PinWallpaperSource.openedAt-stagger)/1000f).coerceAtLeast(0f)
        val entering = animate && t < .52f
        val entrance = if (entering) (1f-.28f*exp(-9f*t)*cos(15f*t)).coerceIn(.72f,1.06f) else 1f
        if (entering) view.postInvalidateOnAnimation()
        val opacity = if (entering) (.70f+t*4f).coerceAtMost(1f) else 1f
        val d = minOf(width,height)*(.94f+.055f*p)*entrance
        val x = left+(width-d)/2f
        val y = top+(height-d)/2f
        val radius = d/2f
        val density = view.resources.displayMetrics.density
        if (d < density*12f) return false
        val optics = shader ?: runCatching { LiquidGlassShader.create() }.getOrNull()?.also { shader=it }
        // Refraction source is exclusively the user-selected static lock
        // wallpaper file, when available. Not a screenshot or secure layer.
        val wallpaper = PinWallpaperSource.image(root)
        val source = if (wallpaper != null) {
            val bs = imageShader?.takeIf { image === wallpaper } ?: BitmapShader(wallpaper,
                Shader.TileMode.CLAMP,Shader.TileMode.CLAMP).apply {
                filterMode=BitmapShader.FILTER_MODE_LINEAR
            }.also { image=wallpaper; imageShader=it }
            val displayRoot = root.rootView
            val sw = displayRoot.width.toFloat().coerceAtLeast(root.width.toFloat())
            val sh = displayRoot.height.toFloat().coerceAtLeast(root.height.toFloat())
            val zoom = maxOf(sw/wallpaper.width,sh/wallpaper.height)
            displayRoot.getLocationOnScreen(rootLoc)
            matrix.setScale(zoom,zoom)
            matrix.postTranslate(rootLoc[0]+(sw-wallpaper.width*zoom)/2f-loc[0]-x,
                rootLoc[1]+(sh-wallpaper.height*zoom)/2f-loc[1]-y)
            bs.setLocalMatrix(matrix)
            bs
        } else { image=null; imageShader=null; empty }
        val save = canvas.save()
        try {
            canvas.translate(x,y)
            rect.set(0f,0f,d,d)
            path.rewind();path.addCircle(radius,radius,radius,Path.Direction.CW)
            radii.fill(radius)
            // Preserve the actual wallpaper/blur visible under the key.
            // Avoid making idle keys into solid white buttons.
            val base = GlobalGlassTint.opacity(.105f,tint)
            paint.shader=null
            paint.color=Color.argb((255*base*alpha*opacity).roundToInt().coerceIn(0,255),235,244,255)
            canvas.drawPath(path,paint)
            if (optics != null) {
                val style = LiquidGlassStyle(
                    refraction=.94f+.50f*p, reflection=1.2f+.80f*p,
                    rim=1.25f+.55f*p, shadow=.55f, crystal=true,
                    edgeScale=.80f, rimWidthScale=1.05f+.18f*p,
                    overlay=wallpaper==null)
                runCatching {
                    optics.setInputShader("image",source)
                    LiquidGlassShader.update(optics,0f,0f,d,d,radii,
                        if (wallpaper!=null) 0x28000000 else 0x00FFFFFF,style)
                    lensPaint.shader=optics
                    // Static wallpaper is a local optical sample, not the
                    // live compositor; blend gently with Samsung's real backdrop.
                    lensPaint.alpha=(255*alpha*opacity*(if(wallpaper!=null) .34f+.12f*p else .86f))
                        .roundToInt().coerceIn(0,255)
                    canvas.drawPath(path,lensPaint)
                }
            }
            if (p > .002f) {
                paint.color=Color.argb((118*p*alpha*opacity).roundToInt().coerceIn(0,255),190,229,255)
                canvas.drawPath(path,paint)
            }
            // Fine highlight provides a usable fallback if AGSL is unavailable.
            paint.style=Paint.Style.STROKE
            paint.strokeWidth=(.65f+.45f*p)*density
            paint.color=Color.argb(((65f+90f*p)*alpha*opacity).roundToInt().coerceIn(0,255),235,248,255)
            rect.inset(paint.strokeWidth/2f,paint.strokeWidth/2f)
            canvas.drawOval(rect,paint)
            paint.style=Paint.Style.FILL
        } finally {
            paint.style=Paint.Style.FILL
            lensPaint.shader=null
            canvas.restoreToCount(save)
        }
        return true
    }
}
