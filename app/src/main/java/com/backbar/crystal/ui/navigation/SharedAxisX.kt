package com.backbar.crystal.ui.navigation

import androidx.compose.animation.ContentTransform
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.animation.togetherWith
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.ui.graphics.TransformOrigin

/** Floating depth transition: new pages lift forward; back reveals the previous page. */
fun sharedAxisX(forward: Boolean, slideDistance: Int): ContentTransform {
    val origin = TransformOrigin(.5f, .55f)
    val enter = if (forward) {
        slideInVertically(spring(dampingRatio = .82f, stiffness = 360f)) { slideDistance } +
            scaleIn(spring(dampingRatio = .76f, stiffness = 340f), initialScale = .91f, transformOrigin = origin) +
            fadeIn(tween(220))
    } else {
        slideInHorizontally(spring(dampingRatio = .82f, stiffness = 340f)) { -slideDistance / 2 } +
            scaleIn(spring(dampingRatio = .75f, stiffness = 330f), initialScale = .94f, transformOrigin = origin) +
            fadeIn(tween(210))
    }
    val exit = if (forward) {
        scaleOut(tween(280), targetScale = .94f, transformOrigin = origin) + fadeOut(tween(230))
    } else {
        slideOutVertically(spring(dampingRatio = .90f, stiffness = 400f)) { slideDistance } +
            scaleOut(tween(280), targetScale = .90f, transformOrigin = origin) + fadeOut(tween(230))
    }
    return (enter togetherWith exit).apply { targetContentZIndex = if (forward) 1f else -1f }
}
