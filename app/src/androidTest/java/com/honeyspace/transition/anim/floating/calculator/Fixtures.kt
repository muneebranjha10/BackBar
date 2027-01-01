package com.honeyspace.transition.anim.floating.calculator

import android.graphics.RectF
import android.view.animation.Interpolator
import android.view.animation.LinearInterpolator
import com.honeyspace.transition.anim.floating.entity.*

open class BaseCalculator(val output:FloatingOutputData) {
    val screenSize=intArrayOf(944,2048)
    fun calculateCropRect(inset:RectF) {}
}
open class ValueBaseCalculator(val input:FloatingInputData,o:FloatingOutputData):BaseCalculator(o) {
    val positionDuration=400L
    val positionInterpolator:Interpolator=LinearInterpolator()
}
class IconValueCalculator(i:FloatingInputData,o:FloatingOutputData):ValueBaseCalculator(i,o) {
    fun calculate() {}
}
open class RectBaseCalculator(val input:FloatingInputData,o:FloatingOutputData):BaseCalculator(o)
class SpringCalculator(i:FloatingInputData,o:FloatingOutputData,val isWidget:Boolean):RectBaseCalculator(i,o)
