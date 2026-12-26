package com.backbar.crystal.xposed.systemui

/** Keep the small side-swipe lens independent of the blur on large panels. */
internal object BackGestureMaterial {
    fun resolve(surface: SurfaceStyle, liveBlur: Boolean, density: Float): SurfaceStyle {
        val base = surface.style
        if (liveBlur) return SurfaceStyle(
            maxOf(surface.blurRadiusPx, 12f * density),
            base.copy(crystal = true, overlay = false, refraction = 0f, reflection = 0f, rim = .12f)
        )
        // Zero selects the sharp capture in ComposeLiquidGlass.paint. A blurred
        // input loses the small features needed to see edge displacement.
        return SurfaceStyle(
            0f,
            base.copy(
                crystal = true, overlay = false,
                refraction = (base.refraction * 1.25f).coerceIn(1f, 2f),
                reflection = base.reflection.coerceIn(.6f, 2f),
                rim = base.rim.coerceIn(.65f, 2f),
                rimWidthScale = (density * .52f).coerceIn(1f, 1.85f)
            )
        )
    }
}
