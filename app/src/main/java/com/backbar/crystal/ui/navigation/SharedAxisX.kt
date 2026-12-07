package com.backbar.crystal.ui.navigation

import androidx.compose.animation.*
import androidx.compose.animation.core.CubicBezierEasing
import androidx.compose.animation.core.tween
import androidx.compose.ui.graphics.TransformOrigin

// iOSVolume AppMotion.enterCurve and exitCurve, adapted to Navigation3.
fun sharedAxisX(forward: Boolean, slideDistance: Int): ContentTransform {
    val enterCurve = CubicBezierEasing(.16f,.86f,.24f,1f)
    val exitCurve = CubicBezierEasing(.4f,0f,.8f,.6f)
    val direction = if (forward) 1 else -1
    val origin = TransformOrigin(.5f,.5f)
    val enter = slideInHorizontally(tween(300, easing = enterCurve)) { direction * slideDistance } +
        slideInVertically(tween(300, easing = enterCurve)) { slideDistance / 5 } +
        scaleIn(tween(300, easing = enterCurve), initialScale = .985f, transformOrigin = origin) +
        fadeIn(tween(300, easing = enterCurve))
    val exit = slideOutHorizontally(tween(120, easing = exitCurve)) { -direction * slideDistance * 5 / 6 } +
        scaleOut(tween(120, easing = exitCurve), targetScale = .985f, transformOrigin = origin) +
        fadeOut(tween(120, easing = exitCurve))
    return (enter togetherWith exit).apply { targetContentZIndex = if (forward) 1f else -1f }
}
