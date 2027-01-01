package io.github.muneebranjha10.hypemotion

import android.app.Activity
import android.os.Bundle
import android.graphics.*
import android.graphics.drawable.GradientDrawable
import android.widget.*
import android.view.*
import android.content.Context
import android.animation.ValueAnimator
import android.view.animation.LinearInterpolator
import kotlin.math.*

class HypeActivity:Activity() {
    private val app get()=application as HypeApp
    private val teal=Color.rgb(128,241,211)
    private val muted=Color.rgb(174,190,212)
    private lateinit var demo:Demo
    private fun dp(i:Int)=(i*resources.displayMetrics.density).roundToInt()
    override fun onCreate(state:Bundle?) {
        super.onCreate(state)
        val root=ScrollView(this)
        val col=LinearLayout(this).apply { orientation=LinearLayout.VERTICAL }
        root.addView(col,-1,-2)
        root.setOnApplyWindowInsetsListener { _,i ->
            val inset=i.getInsets(WindowInsets.Type.systemBars() or WindowInsets.Type.displayCutout())
            col.setPadding(dp(20)+inset.left,inset.top+dp(18),dp(20)+inset.right,inset.bottom+dp(24));i
        }
        fun label(title:String,size:Int,color:Int=Color.WHITE,space:Int=0)=TextView(this).apply {
            text=title;textSize=size.toFloat();setTextColor(color);setPadding(0,dp(space),0,dp(7));col.addView(this,-1,-2)
        }
        label("HypeMotion",32).typeface=Typeface.create("sans-serif-medium",Typeface.NORMAL)
        val status=label(app.status,15,teal)
        app.changed={status.text=app.status}
        demo=Demo(this)
        col.addView(demo,-1,dp(234))
        label("Tap the preview to replay V3",13,muted,6).gravity=Gravity.CENTER
        fun option(title:String,initial:Boolean,save:(Boolean)->Unit) {
            val s=Switch(this).apply {
                text=title;textSize=17f;isChecked=initial;setTextColor(Color.WHITE)
                setPadding(dp(16),0,dp(16),0)
                background=GradientDrawable().apply { setColor(Color.rgb(23,33,49));cornerRadius=dp(21).toFloat() }
                setOnCheckedChangeListener { _,v -> save(v) }
            }
            col.addView(s,LinearLayout.LayoutParams(-1,dp(66)).apply { topMargin=dp(9) })
        }
        option("App transitions",app.enabled){app.save(it,app.effects)}
        option("Icon blur and zoom",app.effects){app.save(app.enabled,it)}
        label("Setup",20,Color.WHITE,24)
        label("1. Enable HypeMotion in LSPosed and select only One UI Home.\n2. Restart One UI Home or reboot.\n3. Turn on App transitions, then open a home screen icon and swipe home.",15,muted)
        label("Designed for One UI Home 18.0.07.53. The preview runs independently of the launcher. If Home becomes unstable, disable HypeMotion in LSPosed and restart Home.",14,muted,10)
        label("V3   /   created by s23_hype",13,teal,12)
        setContentView(root)
    }
    override fun onResume(){super.onResume();app.sync();demo.play()}
    override fun onPause(){demo.stop();super.onPause()}
    override fun onDestroy(){app.changed=null;super.onDestroy()}
}

private class Demo(ctx:Context):View(ctx) {
    private val p=Paint(Paint.ANTI_ALIAS_FLAG)
    private val m=Motion()
    private var t=0f
    private val logo=ctx.getDrawable(R.drawable.hype_icon)!!
    private val clock=ValueAnimator.ofFloat(0f,1.76f).apply {
        duration=1760;interpolator=LinearInterpolator()
        addUpdateListener { t=it.animatedValue as Float; invalidate() }
    }
    init { contentDescription="Replay app animation";setOnClickListener{play()} }
    fun play(){clock.cancel();clock.start()}
    fun stop(){clock.cancel()}
    override fun onSizeChanged(w:Int,h:Int,ow:Int,oh:Int){
        background=GradientDrawable(GradientDrawable.Orientation.TL_BR,intArrayOf(0xff264865.toInt(),
            0xff284174.toInt(),0xff13213a.toInt())).apply{ cornerRadius=h*.11f }
    }
    override fun onDraw(c:Canvas){
        val s=height/2310f
        c.save();c.translate(width/2f,height/2f);c.scale(s,s)
        val ix=650f;val iy=598f
        if(t<.87f) m.open(t,ix,iy,350f,350f,0f,0f,1080f,1960f,1f)
        else m.close(t-.87f,.425f,0f,0f,1080f,1960f,ix,iy,350f,350f,1f,-190f,-560f)
        c.translate(m.x,m.y)
        val w=m.w/2;val h=m.h/2;val r=max(m.radius,82f)
        p.color=0xff0f192a.toInt();c.drawRoundRect(-w,-h,w,h,r,r,p)
        if(m.window>0){
            p.color=0xff80f1d3.toInt();p.alpha=(255*m.window).toInt()
            c.drawCircle(0f,-h*.35f,w*.37f,p)
            for(j in 0..2) {
                val y=h*(.24f+j*.19f);p.color=0xff2c3b55.toInt();p.alpha=(255*m.window).toInt()
                c.drawRoundRect(-w*.8f,y,w*.8f,y+h*.14f,42f,42f,p)
            }
        }
        val a=min(w,h).toInt()
        logo.setBounds(-a,-a,a,a);logo.alpha=(m.icon*255).toInt();logo.draw(c)
        c.restore()
    }
}
