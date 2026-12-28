package com.backbar.crystal.xposed.systemui

import com.backbar.crystal.xposed.notifications.StackGeometry
import kotlin.math.roundToInt

/** Host-local coordinates. Keep the lower edge fixed while cards unfold. */
internal data class StackPlacement(val front: Float, val offset: Float, val bottom: Float) {
    companion object {
        // Cards can sit closer to the fingerprint area than keys that
        // expand and move on press. Keep a gap above the measured artwork.
        fun clearance(height: Int, density: Float, sensorTop: Int?, externalS23: Boolean): Int {
            if (height <= 0 || !density.isFinite() || density <= 0f) return 0
            if (sensorTop != null && sensorTop in (height / 2 + 1) until height)
                return (sensorTop - 6f * density).roundToInt().coerceIn(0, height)
            return if (externalS23) (height * .77f).roundToInt() else height
        }

        fun single(screenHeight: Int, hostY: Int, viewportBottom: Int, safetyLimit: Int,
                   top: Float, height: Int): Float? {
            if (screenHeight <= 0 || viewportBottom <= 0 || safetyLimit <= 0 ||
                !top.isFinite() || top < 0f || height <= 0) return null
            val bottom = minOf(viewportBottom.toFloat(), minOf(screenHeight * .806f,
                safetyLimit.toFloat()) - hostY)
            return (bottom - height).takeIf { it >= top }
        }

        fun fit(screenHeight: Int, hostY: Int, viewportBottom: Int, safetyLimit: Int,
                first: Float, firstHeight: Int, last: Float, count: Int, next: Float?,
                density: Float): StackPlacement? {
            if (screenHeight <= 0 || viewportBottom <= 0 || safetyLimit <= 0 || count < 2 ||
                firstHeight <= 0 || !density.isFinite() || density <= 0f || !first.isFinite() ||
                !last.isFinite() || first < 0f || last <= first || next?.isFinite() == false) return null
            val depth = StackGeometry.depth(count-1) * StackGeometry.STEP_DP * density
            val wanted = minOf(screenHeight * .806f, safetyLimit.toFloat()) - hostY
            val limit = minOf(viewportBottom.toFloat(), next?.minus(4f*density) ?: Float.MAX_VALUE)
            if (wanted <= 0f || limit < first + firstHeight + depth) return null
            val bottom = minOf(wanted, limit)
            val front = bottom - firstHeight - depth
            if (front < first) return null
            return StackPlacement(front, (bottom - last).coerceAtLeast(0f), bottom)
        }

        // An incoming banner can cross the old row positions while the
        // actual folded deck sits much lower on the screen. Keep it native
        // and separate only when there is a clear gap to the visible deck.
        fun separateBanner(entering: Boolean, top: Float, height: Int,
                           front: Float, density: Float): Boolean =
            entering && front.isFinite() && front > 0f && top.isFinite() && height > 0 &&
                density.isFinite() && density > 0f && top + height + 4f * density <= front

        /** Changes in the native view list are committed together on pre-draw. */
        fun needsRebuild(tracked: Int, visible: Int, stale: Boolean, pending: Boolean,
                         animating: Boolean): Boolean =
            stale || tracked != visible || (pending && !animating)
    }
}
