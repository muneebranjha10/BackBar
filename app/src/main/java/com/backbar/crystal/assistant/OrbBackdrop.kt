package com.backbar.crystal.assistant

import android.animation.ValueAnimator
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.RenderEffect
import android.graphics.RenderNode
import android.graphics.RuntimeShader
import android.os.SystemClock
import android.view.View
import android.view.ViewGroup
import android.view.ViewTreeObserver

/**
 * Render only the region touched by the optical rays. The recording holds
 * references to the local UI's hardware drawing commands. No pixels are
 * copied out of this window. The overlay is a sibling of the input tree.
 */
internal class OrbBackdrop(
    private val host: View,
    private val root: ViewGroup,
    private val motion: BixbyMotion,
    private val finished: () -> Unit
) : View(host.context), ViewTreeObserver.OnGlobalLayoutListener, ViewTreeObserver.OnScrollChangedListener {
    private val economical = host.context.useLightGlass()
    private val shader = RuntimeShader(if (economical) BixbyShader.LIGHT_LENS else BixbyShader.LENS)
    private val node = RenderNode("LiquidBar lens")
    private val sheetNode = RenderNode("Reply blur")
    private val strip = RenderNode("Follow-up glass")
    private val mask = android.graphics.Path()
    private val hostXY = IntArray(2)
    private val rootXY = IntArray(2)
    private val wallpaperArea = RectF()
    private val wallpaperPaint = Paint(Paint.FILTER_BITMAP_FLAG)
    private var wallpaper: Bitmap? = null
    private var refresh = true
    private var drawing = false
    private var lastLeft = -1
    private var lastX = Int.MIN_VALUE
    private var lastY = Int.MIN_VALUE
    private var lastWidth = 0
    private var lastHeight = 0
    private var applied = false
    private var barBounds: IntArray? = null
    private val sheet = ReplySheet()
    private val barShader by lazy { android.graphics.RuntimeShader(FOLLOW_UP_LENS) }
    private var lastBlur = -1
    private var blur: RenderEffect? = null
    fun followUp(bounds: IntArray?) {
        if (sheet.open == (bounds != null) && barBounds.contentEquals(bounds)) return
        if (bounds != null) barBounds = bounds
        sheet.set(bounds != null,SystemClock.uptimeMillis(),animate)
        invalidate()
    }
    private fun drawSheet(canvas: Canvas, bounds: IntArray, cx: Float, progress: Float, short: Int) {
        record(0,width,height)
        // Keep one unfiltered source. A separate narrow strip samples that
        // source before the sheet blur can erase the shapes under the bar.
        node.setRenderEffect(null)
        node.setAlpha(1f)
        sheetNode.setPosition(0,0,width,height)
        val blurred = sheetNode.beginRecording()
        try { blurred.drawRenderNode(node) } finally { sheetNode.endRecording() }
        val radius = (short*.022f*progress).toInt().coerceAtLeast(1)
        if (radius != lastBlur) {
            lastBlur = radius
            blur = RenderEffect.createBlurEffect(radius.toFloat(),radius.toFloat(),android.graphics.Shader.TileMode.CLAMP)
        }
        val reveal = ReplySheet.barReveal(progress)
        sheetNode.setRenderEffect(blur)
        sheetNode.setAlpha(progress)
        canvas.drawRenderNode(sheetNode)
        if (reveal <= 0f) return
        val y = bounds[0]-rootXY[1]+bounds[2]*(1f-reveal)*.5f
        val top = maxOf(0,(y-bounds[2]*1.3f).toInt())
        val bottom = minOf(height,(y+bounds[2]*1.3f).toInt())
        if (bottom <= top) return
        strip.setPosition(0,top,width,bottom)
        val local = strip.beginRecording()
        try {
            local.translate(0f,-top.toFloat())
            local.drawRenderNode(node)
        } finally { strip.endRecording() }
        barShader.setFloatUniform("center",cx,y-top)
        barShader.setFloatUniform("span",bounds[1]*.5f)
        barShader.setFloatUniform("radius",bounds[2]*.5f*reveal)
        barShader.setFloatUniform("gap",bounds[3].toFloat())
        val softness = maxOf(1f,short*.006f)
        strip.setRenderEffect(RenderEffect.createChainEffect(
            RenderEffect.createRuntimeShaderEffect(barShader,"content"),
            RenderEffect.createBlurEffect(softness,softness,android.graphics.Shader.TileMode.CLAMP)))
        strip.setAlpha(reveal*.86f)
        val r = bounds[2]*.5f*reveal
        val side = bounds[1]*.5f-r
        val half = side-r-bounds[3]
        if (half <= r) return
        mask.rewind()
        mask.addRoundRect(cx-half,y-r,cx+half,y+r,r,r,android.graphics.Path.Direction.CW)
        mask.addCircle(cx-side,y,r,android.graphics.Path.Direction.CW)
        mask.addCircle(cx+side,y,r,android.graphics.Path.Direction.CW)
        val saved = canvas.save()
        try {
            canvas.clipPath(mask)
            canvas.drawRenderNode(strip)
        } finally { canvas.restoreToCount(saved) }
    }
    private var screenCenter: Int? = null
    private var shortSide: Int? = null
    private var anchorTop = 0
    private var cardTop = 0
    private var cardWidth = 0f
    private var cardHeight = 0f
    private val animate = ValueAnimator.areAnimatorsEnabled()
    private val end = Runnable { if (isAttachedToWindow) finished() }

    init {
        require(root !== host && root === host.rootView)
        isClickable = false
        isFocusable = false
        importantForAccessibility = IMPORTANT_FOR_ACCESSIBILITY_NO
        if (animate) requestedFrameRate = GlassTiming.frameRate(economical)
        setWillNotDraw(false)
    }

    fun sync(anchor: Int, reply: Int, replyWidth: Float, replyHeight: Float, centerX: Int?, unit: Int?, image: Bitmap?) {
        screenCenter = centerX
        shortSide = unit
        anchorTop = anchor
        cardTop = reply
        cardWidth = replyWidth
        cardHeight = replyHeight
        if (wallpaper !== image) {
            wallpaper = image
            refresh = true
        }
        removeCallbacks(end)
        invalidate()
    }

    override fun onAttachedToWindow() {
        super.onAttachedToWindow()
        root.viewTreeObserver.addOnGlobalLayoutListener(this)
        root.viewTreeObserver.addOnScrollChangedListener(this)
    }

    override fun onGlobalLayout() {
        if (width != root.width || height != root.height) layout(0,0,root.width,root.height)
        refresh = true
        invalidate()
    }

    override fun onScrollChanged() {
        refresh = true
        invalidate()
    }

    override fun onDetachedFromWindow() {
        removeCallbacks(end)
        if (root.viewTreeObserver.isAlive) {
            root.viewTreeObserver.removeOnGlobalLayoutListener(this)
            root.viewTreeObserver.removeOnScrollChangedListener(this)
        }
        wallpaper = null
        node.setRenderEffect(null)
        sheetNode.discardDisplayList()
        strip.discardDisplayList()
        node.discardDisplayList()
        super.onDetachedFromWindow()
    }

    private fun record(left: Int, w: Int, h: Int) {
        val dx = hostXY[0]-rootXY[0]-left
        val dy = hostXY[1]-rootXY[1]
        if (!refresh && node.hasDisplayList() && lastLeft == left && lastWidth == w && lastHeight == h &&
            dx == lastX && dy == lastY) return
        node.setPosition(left,0,left+w,h)
        val local = node.beginRecording(w,h)
        try {
            // One UI Home draws widgets on a transparent window. When its
            // wallpaper is readable, place the actual photo below those views.
            wallpaper?.takeUnless { it.isRecycled }?.let { image ->
                val z = maxOf(width.toFloat()/image.width,height.toFloat()/image.height)
                val px = (width-image.width*z)*.5f-left
                val py = (height-image.height*z)*.5f
                wallpaperArea.set(px,py,px+image.width*z,py+image.height*z)
                local.drawBitmap(image,null,wallpaperArea,wallpaperPaint)
            }
            local.translate(dx.toFloat(),dy.toFloat())
            host.draw(local)
        } finally {
            node.endRecording()
        }
        lastLeft = left
        lastX = dx
        lastY = dy
        lastWidth = w
        lastHeight = h
        refresh = false
    }

    override fun onDraw(canvas: Canvas) {
        if (drawing) return
        if (!host.isShown || !host.isAttachedToWindow || host.rootView !== root ||
            !canvas.isHardwareAccelerated || width <= 0 || height <= 0) {
            post(end)
            return
        }
        drawing = true
        try {
            val now = GlassTiming.frameTime(drawingTime,SystemClock.uptimeMillis())
            val f = motion.sample(now)
            val moving = motion.moving(now)
            if (motion.stage == Stage.CLOSED && !moving) {
                post(end)
                return
            }
            if (f.opacity > .001f) {
                root.getLocationOnScreen(rootXY)
                host.getLocationOnScreen(hostXY)
                val short = shortSide ?: BixbyMotion.unit(width,height)
                val cx = screenCenter?.let { it.toFloat()-rootXY[0] } ?: (width*.5f)
                val bounds = barBounds
                val progress = sheet.progress(now)
                if (bounds != null && motion.stage == Stage.ANSWER && progress > 0f) {
                    drawSheet(canvas,bounds,cx,progress,short)
                    if (progress < 1f || !sheet.open) postInvalidateOnAnimation()
                    return
                }
                if (sheet.open && motion.stage == Stage.ANSWER) postInvalidateOnAnimation()
                else barBounds = null
                val useCard = f.card > 0f || motion.stage == Stage.ANSWER
                val regionW = GlassTiming.width(short,width,if (useCard) maxOf(f.w,cardWidth) else f.w)
                val left = GlassTiming.left(cx,regionW,width)
                val regionH = GlassTiming.height(short,height,
                    maxOf(0,anchorTop-rootXY[1]) + if (useCard) cardTop else 0,
                    if (useCard) maxOf(f.h,cardHeight*1.03f) else f.h)
                record(left,regionW,regionH)
                shader.bindGlass(f,motion,now,short.toFloat(),cx-left,rootXY[1],anchorTop,cardTop.toFloat())
                node.setRenderEffect(RenderEffect.createRuntimeShaderEffect(shader,"content"))
                node.setAlpha(f.opacity.coerceIn(0f,1f))
                canvas.drawRenderNode(node)
                if (!applied) {
                    applied = true
                    android.util.Log.i("LiquidBarLens","Local refraction active " + regionW + "x" + regionH)
                }
            }
            if (moving || (animate && (motion.stage.isOrb ||
                    (motion.stage == Stage.THINKING && motion.statusProgress(now) < 1f)))) {
                if (economical) postInvalidateDelayed(30L) else postInvalidateOnAnimation()
            }
        } catch (failure: Throwable) {
            android.util.Log.w("LiquidBarLens","Local optics unavailable: "+failure.javaClass.simpleName)
            post(end)
        } finally {
            drawing = false
        }
    }
}
