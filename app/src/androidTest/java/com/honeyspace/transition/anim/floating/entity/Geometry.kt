package com.honeyspace.transition.anim.floating.entity

import android.graphics.RectF

// Synthetic test fixtures. No launcher implementation is linked into the module.
class FloatingInputData(val startRect:RectF, val endRect:RectF, val isForward:Boolean) {
    var needTopWindowOnly=false
    var isTranslucent=false
    var isMultiTargets=false
    var startFromLock=false
    var startFromExtraDisplay=false
    var startRotation=0f
    var endRotation=0f
    var startWindowAlpha=1f
}
class FloatingOutputData {
    var currentRectF=RectF()
    var x=0f
    var y=0f
    var width=0f
    var height=0f
    var scale=1f
    var radius=0f
    var fgAlpha=0f
    var fgScaleOffset=0f
    var windowAlpha=1f
}
