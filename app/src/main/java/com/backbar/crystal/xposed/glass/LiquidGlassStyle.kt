package com.backbar.crystal.xposed.glass

data class LiquidGlassStyle(
    val refraction: Float = 1f,
    val reflection: Float = 1f,
    val rim: Float = 1f,
    val shadow: Float = 1f,
    val overlay: Boolean = false,
    val crystal: Boolean = false,
    val edgeScale: Float = 1f,
    val rimWidthScale: Float = 1f
)
