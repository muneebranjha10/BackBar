/*
 * Adapted from Glasmio 0.1.7 GlassSearchBar, GlasmioFloatingSearch,
 * GlasmioSearchTransition and NativeGlassRefraction. Copyright 2026 NEORUAA,
 * Apache-2.0. Canvas implementation for the Samsung host window.
 */
package com.backbar.crystal.assistant

import kotlin.math.*

internal class ReplySheet {
    var open = false
        private set
    var started = 0L
        private set
    private var from = 0f
    fun set(next: Boolean, now: Long, animate: Boolean = true) {
        if (next == open && animate) return
        from = if (animate) progress(now) else if (next) 1f else 0f
        started = now
        open = next
    }
    fun progress(now: Long): Float {
        val target = if (open) 1f else 0f
        if (target == from) return target
        val t = (now-started).coerceIn(0L,450L)/1000f
        fun spring(s: Float): Float {
            val x = sqrt(195f)*s
            return 1f-(1f+x)*exp(-x)
        }
        return from+(target-from)*(spring(t)/spring(.45f))
    }
    companion object {
        fun barReveal(p: Float) = ((p-.25f)/.45f).coerceIn(0f,1f)
        fun extent(compact: Int, available: Int, progress: Float) =
            (compact+(available-compact)*progress).roundToInt().coerceAtLeast(1)
    }
}

// Input is the launcher’s local RenderNode. No cross-process pixels.
internal const val FOLLOW_UP_LENS = """
uniform shader content;
uniform float2 center;
uniform float span;
uniform float radius;
uniform float gap;
half4 main(float2 p) {
    float2 q = p-center;
    float side = span-radius;
    float d = side-gap-2.*radius;
    float axis = abs(q.x) > side-radius-gap*.5 ? side : clamp(abs(q.x),0.,max(0.,d));
    float2 n = float2(q.x-sign(q.x)*axis,q.y);
    float len = length(n);
    if (len >= radius) return content.eval(p);
    float u = clamp(1.-len/radius,0.,1.);
    float lip = 1.-sqrt(u*(2.-u));
    float2 normal = n/max(1.,len);
    float2 ray = p-.16*n+normal*(radius*.98*lip);
    float2 fringe = normal*radius*.064*lip;
    half4 c = content.eval(ray);
    half4 r = content.eval(ray+fringe);
    half4 b = content.eval(ray-fringe);
    return half4(min(r.r,c.a),c.g,min(b.b,c.a),c.a);
}
"""

