package io.github.muneebranjha10.orbitunlock

import android.animation.ValueAnimator
import android.content.Context
import android.graphics.Color
import android.graphics.Outline
import android.util.TypedValue
import android.view.Gravity
import android.view.View
import android.view.ViewOutlineProvider
import android.view.animation.LinearInterpolator
import android.widget.FrameLayout
import android.widget.TextView
import kotlin.math.min
import kotlin.math.roundToInt

/** Replay contains native Android tiles and runs the same workspace as Home. */
internal class OrbitPreview(context: Context) : FrameLayout(context) {
    internal class Grid(context: Context) : FrameLayout(context)
    internal val screen = FrameLayout(context)
    internal val sky = DemoSky(context)
    private var workspace: UnlockWorkspace? = null
    private var animator: ValueAnimator? = null
    private var size = 0f
    private val names = listOf("Play 商店","应用商店","相册","微博","支付宝","Good Lock","微信","WhatsApp",
        "小红书","ChatGPT","X","我的文件","地图","浏览器","YouTube","美团外卖")

    init {
        // Reference positions are physical coordinates even on RTL devices.
        screen.layoutDirection = View.LAYOUT_DIRECTION_LTR
        screen.clipToOutline = true
        screen.outlineProvider = object : ViewOutlineProvider() {
            override fun getOutline(v: View, o: Outline) { o.setRoundRect(0,0,v.width,v.height,40f*size) }
        }
        addView(screen, LayoutParams(1,1,Gravity.CENTER))
    }
    private fun px(f: Float)=(size*f).roundToInt()
    private fun FrameLayout.place(v:View,x:Float,y:Float,w:Float,h:Float) {
        addView(v,LayoutParams(px(w),px(h)).apply { leftMargin=px(x); topMargin=px(y) })
    }

    override fun onMeasure(w:Int,h:Int) {
        val scale = min(MeasureSpec.getSize(h)/866f,MeasureSpec.getSize(w)/414f)
        if(scale>0 && scale!=size) {
            stop()
            size=scale
            screen.layoutParams.width=px(360f)
            screen.layoutParams.height=px(792f)
            screen.removeAllViews()
            screen.addView(sky,-1,-1)
            val dock=Grid(context)
            val grid=Grid(context)
            screen.place(dock,0f,684f,360f,108f)
            screen.place(grid,0f,0f,360f,646f)
            screen.place(PageIndicatorView(context),0f,651f,360f,16f)
            for(i in 0..21) {
                val track=UnlockTracks.tracks[i]
                val x=track[400]
                val y=track[401]
                val art=DemoArt(context,i)
                when(i) {
                    in 0..3 -> dock.place(art,x-28f,y-684f-28f,56f,56f)
                    in 4..19 -> {
                        val item=FrameLayout(context)
                        item.place(art,12f,0f,56f,56f)
                        val label=TextView(context).apply {
                            text=names[i-4]
                            includeFontPadding=false
                            setSingleLine()
                            gravity=Gravity.CENTER
                            setTextColor(Color.WHITE)
                            setTextSize(TypedValue.COMPLEX_UNIT_PX,10.5f*scale)
                            setShadowLayer(1.3f*scale,0f,.4f*scale,0x99000928.toInt())
                        }
                        item.place(label,0f,57f,80f,16f)
                        grid.place(item,x-40f,y-28f,80f,80f)
                    }
                    else -> grid.place(art,x-72f,y-84f,144f,168f)
                }
            }
        }
        super.onMeasure(w,h)
    }
    private fun stop() {
        sky.position=1f
        animator?.removeAllUpdateListeners()
        animator?.removeAllListeners()
        animator?.cancel()
        animator=null
        workspace?.restore()
        workspace=null
    }
    internal fun prepare() {
        stop()
        sky.position=0f
        val scene=UnlockWorkspace(screen,Grid::class.java,includeOffscreen=true, motionTrails=(context.applicationContext as OrbitApp).trails)
        workspace=scene
        check(scene.prepare())
        scene.start()
    }
    internal fun seek(u:Float) {
        sky.position=u
        workspace?.frame(u)
    }
    private val launch=Runnable {
        if(!isAttachedToWindow || screen.width<=0) return@Runnable
        runCatching {
            prepare()
            val next=ValueAnimator.ofFloat(0f,1f).apply {
                duration=UnlockFlight.duration(speed.toFloat())
                startDelay=0L
                interpolator=LinearInterpolator()
                addUpdateListener { a -> runCatching { seek(a.animatedFraction) }.onFailure { stop() } }
                addListener(object : android.animation.AnimatorListenerAdapter() {
                    override fun onAnimationEnd(animation:android.animation.Animator) { stop() }
                })
            }
            animator=next
            next.start()
        }.onFailure { stop() }
    }
    private var speed=UnlockFlight.DEFAULT_MS
    fun play(ms:Int) {
        speed=ms
        removeCallbacks(launch)
        if(isLaidOut) launch.run() else post(launch)
    }
    fun cancelReplay() {
        removeCallbacks(launch)
        stop()
    }
    override fun onDetachedFromWindow() {
        removeCallbacks(launch)
        stop()
        super.onDetachedFromWindow()
    }
}
