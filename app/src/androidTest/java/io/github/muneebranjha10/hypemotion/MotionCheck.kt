package io.github.muneebranjha10.hypemotion

import android.app.Activity
import android.app.Instrumentation
import android.content.Intent
import android.graphics.RectF
import android.os.Bundle
import android.view.*
import android.widget.Switch
import android.util.Log
import com.honeyspace.transition.anim.floating.PlayerImpl
import com.honeyspace.transition.anim.floating.calculator.*
import com.honeyspace.transition.anim.floating.entity.*
import com.honeyspace.transition.anim.floating.view.ContainerView

class MotionCheck:Instrumentation() {
    override fun onCreate(arguments:Bundle?) { super.onCreate(arguments); start() }
    private fun collect(v:View):List<View> = buildList {
        add(v)
        if(v is ViewGroup) for(i in 0 until v.childCount) addAll(collect(v.getChildAt(i)))
    }
    private fun verify(a:Activity) {
        val toggles=collect(a.window.decorView).filterIsInstance<Switch>()
        check(toggles.size==2)
        val app=a.application as HypeApp
        check(!app.enabled)
        toggles.first().performClick();check(app.enabled)
        var enabled=true
        val adapter=Adapter(javaClass.classLoader!!,{enabled},{true})
        val tile=RectF(497.5f,1384.5f,667.5f,1554.5f)
        val window=RectF(0f,0f,944f,2048f)
        val view=ContainerView(a)
        for(forward in listOf(true,false)) {
            val input=if(forward) FloatingInputData(tile,window,true) else FloatingInputData(window,tile,false)
            val out=FloatingOutputData()
            val icon=IconValueCalculator(input,out)
            val player=PlayerImpl(input,out,view)
            adapter.prepareValue(icon)
            check(icon.positionDuration==(if(forward) 580L else 650L))
            for(i in 0..120){
                val k=i/120f
                icon.positionInterpolator.getInterpolation(k)
                adapter.beforeCrop(icon)
                out.scale=out.width/944f
                adapter.beforeApply(player)
                check(out.width>0 && out.height>0 && out.radius.isFinite())
                check(out.windowAlpha in 0f..1f && out.fgAlpha in 0f..1f)
                check(kotlin.math.abs(out.currentRectF.width()-out.width)<.01f)
                if(i==0) check(out.currentRectF==input.startRect)
            }
            check(out.currentRectF==input.endRect)
            check(out.windowAlpha==(if(forward) 1f else 0f))
            adapter.release(player)
        }
        val close=FloatingInputData(RectF(51f,43f,789f,1645f),tile,false)
        val output=FloatingOutputData()
        val spring=SpringCalculator(close,output,false)
        val player=PlayerImpl(close,output,view)
        val original=RectF(close.startRect)
        output.currentRectF=original
        adapter.beforeCrop(spring)
        check(original==close.startRect && output.currentRectF!==original)
        adapter.beforeApply(player)
        check(output.windowAlpha==1f && output.fgAlpha==0f)
        adapter.release(player)
        fun bypass(i:FloatingInputData,widget:Boolean=false){
            val o=FloatingOutputData()
            adapter.beforeCrop(SpringCalculator(i,o,widget))
            check(o.width==0f && o.currentRectF.isEmpty)
        }
        bypass(close,true)
        bypass(FloatingInputData(window,tile,false).apply{startFromLock=true})
        bypass(FloatingInputData(window,tile,false).apply{isMultiTargets=true})
        bypass(FloatingInputData(window,tile,false).apply{isTranslucent=true})
        enabled=false;bypass(close)
        toggles.first().performClick();check(!app.enabled)
    }
    override fun onStart() {
        try {
            val a=startActivitySync(Intent(targetContext,HypeActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
            waitForIdleSync()
            var failure:Throwable?=null
            runOnMainSync { try{verify(a)} catch(t:Throwable){failure=t} }
            failure?.let {throw it}
            runOnMainSync { a.finish() }
            finish(Activity.RESULT_OK,Bundle().apply { putString("stream","HYPE_CHECK_OK") })
        } catch(t:Throwable) {
            Log.e("MotionCheck","Failed",t)
            finish(Activity.RESULT_CANCELED,Bundle().apply { putString("failure",t.toString()) })
        }
    }
}
