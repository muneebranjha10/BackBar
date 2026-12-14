package com.backbar.crystal.xposed.navbar.face

import androidx.compose.foundation.Canvas
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathMeasure
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.TileMode
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sin

object FaceIdTimeline {
    const val APPEAR_MS = 400f
    const val PULSE_PERIOD_MS = 867f
    const val PULSE_PEAK_AT_MS = 467f
    const val PULSE_MIN = 0.655f
    const val APPEAR_SCALE_START = 0.93f
    const val BREATH_SCALE_MIN = 0.955f

    const val FACE_HOLD_BEFORE_MORPH_MS = 267L

    const val MORPH_MS = 108f
    const val FEATURE_FADE_MS = 72f
    const val RING_SPLIT_START_MS = 72f
    const val TUMBLE_MS = 533f
    const val CIRCLE_HOLD_MS = 92f
    const val CHECK_DOT_HOLD_MS = 30f
    const val CHECK_MS = 300f
    const val SUCCESS_DRAW_MS = MORPH_MS + TUMBLE_MS + CIRCLE_HOLD_MS + CHECK_MS
    const val FINISH_HOLD_MS = 567L

    const val SUCCESS_TOTAL_MS = 1533L

    const val FAIL_FORM_MS = 100f
    const val FAIL_ORB_MS = 195f
    const val FAIL_RELAX_MS = 140f
    const val FAIL_MS = FAIL_FORM_MS + FAIL_ORB_MS + FAIL_RELAX_MS
    const val FAIL_FEATURE_GRAY_MS = 200f
    const val FAIL_GRAY_HOLD_MS = 1000f
    const val FAIL_WAKE_MS = 180f
    const val FAIL_SHAKE_AT_MS = 300L
}

private object FaceIdGlyphDrawer {
    const val GRID = 172f
    private const val C = GRID / 2f

    val GREEN = Color(0xFF82FF80)
    private val GREEN_TROUGH = Color(0xFF399639)
    private val GREEN_HALO = Color(0xFF45E845)
    val GRAY = Color(0xFF545454)

    private const val BRACKET_STROKE = 10.6f
    private const val EYE_STROKE = 13.4f
    private const val FEATURE_STROKE = 10.4f
    private const val RING_STROKE = 10.4f
    private const val CHECK_STROKE = 10.2f
    private const val RING_RADIUS = 80.9f
    private const val ARC_K = 0.5523f

    private const val EYE_LEFT_X = 51.2f
    private const val EYE_RIGHT_X = GRID - EYE_LEFT_X
    private const val EYE_CENTER_Y = 70.6f
    private const val EYE_HALF_LEN = 6.25f

    private const val CHECK_X0 = 56.2f
    private const val CHECK_Y0 = 89.2f
    private const val CHECK_X1 = 76.8f
    private const val CHECK_Y1 = 115.8f
    private const val CHECK_X2 = 116.5f
    private const val CHECK_Y2 = 61.5f

    private const val ORB_GLOW_RADIUS = RING_RADIUS * 1.15f

    private val ANG_A = floatArrayOf(
        -15f, 40f, -25f, -12f, -38f, -50f, -72f, -90f, -108f,
        -130f, -138f, -155f, -174f, -218f, -225f, -230f, -235f
    )
    private val NZ_A = floatArrayOf(
        0.96f, 0.88f, 0.48f, 0.14f, -0.42f, -0.52f, -0.68f, -0.24f, 0.08f,
        0.04f, 0.16f, 0.18f, 0.24f, 0.02f, 0.02f, 0.02f, 0.02f
    )
    private val ANG_B = floatArrayOf(
        -30f, -45f, -115f, -86f, -62f, -50f, -70f, -95f, -105f,
        -130f, -145f, -160f, -188f, -224f, -232f, -242f, -250f
    )
    private val NZ_B = floatArrayOf(
        0.96f, 0.88f, 0.78f, 0.16f, -0.26f, -0.45f, -0.78f, -0.94f, -0.95f,
        -0.96f, -0.90f, -0.82f, -0.42f, -0.65f, -0.72f, -0.92f, -1.00f
    )

    private val ORB_DX = floatArrayOf(
        -2.5f, -2.2f, -1.5f, 0.6f, 4.0f, 7.5f, 9.0f, 7.2f, 3.8f, 2.0f,
        0.2f, -0.2f, -1.2f, 3.2f, 7.2f, 6.8f, 4.8f, 2.8f, 1.5f, 0.4f, 0f
    )
    private val ORB_DY = floatArrayOf(
        0.2f, 2.0f, 3.5f, 2.2f, 4.2f, 5.2f, 3.8f, 1.8f, 1.8f, -1.2f,
        -5.5f, -7.2f, -7.0f, 0.6f, 9.8f, 6.5f, 3.8f, 2.0f, 0.8f, 0.2f, 0f
    )
    private val ORB_SCALE = floatArrayOf(
        0.985f, 0.97f, 0.96f, 0.95f, 0.93f, 0.91f, 0.92f, 0.93f, 0.94f, 0.95f,
        0.95f, 0.94f, 0.92f, 0.91f, 0.91f, 0.925f, 0.945f, 0.965f, 0.985f, 0.996f, 1f
    )

    fun smooth(t: Float): Float {
        val x = t.coerceIn(0f, 1f)
        return x * x * (3f - 2f * x)
    }

    fun easeOut(t: Float): Float {
        val x = 1f - t.coerceIn(0f, 1f)
        return 1f - x * x * x
    }

    fun lerp(a: Float, b: Float, t: Float): Float = a + (b - a) * t

    private fun lerpColor(from: Color, to: Color, t: Float): Color {
        if (t <= 0f) return from
        if (t >= 1f) return to
        val inv = 1f - t
        return Color(
            red = from.red * inv + to.red * t,
            green = from.green * inv + to.green * t,
            blue = from.blue * inv + to.blue * t,
            alpha = 1f
        )
    }

    private fun catmull(values: FloatArray, pos: Float): Float {
        if (pos <= 0f) return values[0]
        val n = values.size
        val i = pos.toInt()
        if (i >= n - 1) return values[n - 1]
        val f = pos - i
        val p0 = values[if (i > 0) i - 1 else 0]
        val p1 = values[i]
        val p2 = values[i + 1]
        val p3 = values[if (i + 2 < n) i + 2 else n - 1]
        val f2 = f * f
        val f3 = f2 * f
        return 0.5f * (2f * p1 + (p2 - p0) * f +
            (2f * p0 - 5f * p1 + 4f * p2 - p3) * f2 +
            (3f * (p1 - p2) + p3 - p0) * f3)
    }

    private fun createBracketsPath(morph: Float): Path {
        val path = Path()
        val p0x = lerp(5.1f, C - RING_RADIUS, morph)
        val p0y = lerp(46.0f, C, morph)
        val c1y = lerp(19.2f, C - ARC_K * RING_RADIUS, morph)
        val c2x = lerp(19.2f, C - ARC_K * RING_RADIUS, morph)
        val c2y = lerp(5.1f, C - RING_RADIUS, morph)
        val p3x = lerp(46.0f, C, morph)
        for (corner in 0..3) {
            val mx = (corner and 1) != 0
            val my = (corner and 2) != 0
            val sx0 = if (mx) GRID - p0x else p0x
            val sc2x = if (mx) GRID - c2x else c2x
            val sx3 = if (mx) GRID - p3x else p3x
            val sy0 = if (my) GRID - p0y else p0y
            val sc1y = if (my) GRID - c1y else c1y
            val sy3 = if (my) GRID - c2y else c2y
            path.moveTo(sx0, sy0)
            path.cubicTo(sx0, sc1y, sc2x, sy3, sx3, sy3)
        }
        return path
    }

    private fun createFeaturePath(): Path {
        return Path().apply {
            moveTo(89.30f, 64.60f)
            lineTo(89.30f, 90.50f)
            cubicTo(89.30f, 97.50f, 84.40f, 102.00f, 78.40f, 102.00f)
            moveTo(61.50f, 124.50f)
            cubicTo(76.70f, 135.90f, 97.00f, 135.90f, 112.20f, 124.50f)
        }
    }

    fun DrawScope.drawFace(
        alpha: Float,
        scaleValue: Float,
        featureAlpha: Float,
        morph: Float,
        greenLevel: Float,
        bracketGray: Float,
        featureGray: Float = bracketGray
    ) {
        if (alpha <= 0.003f) return
        val liveGreen = lerpColor(GREEN_TROUGH, GREEN, greenLevel)
        val bracketColor = lerpColor(liveGreen, GRAY, bracketGray)

        scale(scaleX = scaleValue, scaleY = scaleValue, pivot = Offset(C, C)) {
            val bracketsPath = createBracketsPath(morph)
            val strokeWidth = if (morph <= 0.001f) {
                BRACKET_STROKE
            } else {
                lerp(BRACKET_STROKE, RING_STROKE, morph) + 2.4f * sin(PI.toFloat() * morph)
            }
            drawPath(
                path = bracketsPath,
                color = bracketColor,
                alpha = alpha.coerceIn(0f, 1f),
                style = Stroke(width = strokeWidth, cap = StrokeCap.Round, join = StrokeJoin.Round)
            )

            val fa = (alpha * featureAlpha).coerceIn(0f, 1f)
            if (fa > 0.003f) {
                val featureColor = lerpColor(liveGreen, GRAY, featureGray)
                drawLine(
                    color = featureColor,
                    start = Offset(EYE_LEFT_X, EYE_CENTER_Y - EYE_HALF_LEN),
                    end = Offset(EYE_LEFT_X, EYE_CENTER_Y + EYE_HALF_LEN),
                    strokeWidth = EYE_STROKE,
                    cap = StrokeCap.Round,
                    alpha = fa
                )
                drawLine(
                    color = featureColor,
                    start = Offset(EYE_RIGHT_X, EYE_CENTER_Y - EYE_HALF_LEN),
                    end = Offset(EYE_RIGHT_X, EYE_CENTER_Y + EYE_HALF_LEN),
                    strokeWidth = EYE_STROKE,
                    cap = StrokeCap.Round,
                    alpha = fa
                )
                drawPath(
                    path = createFeaturePath(),
                    color = featureColor,
                    alpha = fa,
                    style = Stroke(width = FEATURE_STROKE, cap = StrokeCap.Round, join = StrokeJoin.Round)
                )
            }
        }
    }

    fun DrawScope.drawDualRingOrb(
        pos: Float,
        orbGlow: Float,
        ringFadeA: Float,
        overallAlpha: Float,
        scaleMul: Float = 1f
    ) {
        if (overallAlpha <= 0.003f) return
        val clampedPos = pos.coerceIn(0f, 20f)
        val cx = C + catmull(ORB_DX, clampedPos) * scaleMul
        val cy = C + catmull(ORB_DY, clampedPos) * scaleMul
        val sc = catmull(ORB_SCALE, clampedPos) * scaleMul
        val rad = RING_RADIUS * sc

        if (orbGlow > 0.004f) {
            val glowRadius = ORB_GLOW_RADIUS * sc
            val glowBrush = Brush.radialGradient(
                colorStops = arrayOf(
                    0f to Color(0x2236D636),
                    0.45f to Color(0x3E46EC46),
                    0.78f to Color(0x7A5CFF5C),
                    0.90f to Color(0x423AE03A),
                    1f to Color(0x003AE03A)
                ),
                center = Offset(cx, cy),
                radius = glowRadius.coerceAtLeast(0.001f),
                tileMode = TileMode.Clamp
            )
            drawCircle(
                brush = glowBrush,
                radius = glowRadius,
                center = Offset(cx, cy),
                alpha = (orbGlow * overallAlpha).coerceIn(0f, 1f)
            )
        }

        if (clampedPos <= 16f) {
            val haloFactor = orbGlow * overallAlpha
            val pk = clampedPos - 0.35f
            if (pk >= 0f && haloFactor > 0.02f) {
                val fadeAk = (1f - smooth((pk - 12.2f) / 2.2f)) * ringFadeA
                if (fadeAk > 0.02f) {
                    drawEllipticalRing(
                        cx, cy, rad,
                        catmull(ANG_A, pk), catmull(NZ_A, pk),
                        RING_STROKE * 1.55f, GREEN_HALO, 0.14f * haloFactor * fadeAk
                    )
                }
                drawEllipticalRing(
                    cx, cy, rad,
                    catmull(ANG_B, pk), catmull(NZ_B, pk),
                    RING_STROKE * 1.55f, GREEN_HALO, 0.14f * haloFactor
                )
            }

            val alphaA = ringFadeA * overallAlpha
            if (alphaA > 0.01f) {
                if (haloFactor > 0.02f) {
                    drawEllipticalRing(
                        cx, cy, rad,
                        catmull(ANG_A, clampedPos), catmull(NZ_A, clampedPos),
                        RING_STROKE * 1.95f, GREEN_HALO, 0.19f * haloFactor * ringFadeA
                    )
                }
                drawEllipticalRing(
                    cx, cy, rad,
                    catmull(ANG_A, clampedPos), catmull(NZ_A, clampedPos),
                    RING_STROKE * 0.96f, GREEN, 0.95f * alphaA
                )
            }

            if (haloFactor > 0.02f) {
                drawEllipticalRing(
                    cx, cy, rad,
                    catmull(ANG_B, clampedPos), catmull(NZ_B, clampedPos),
                    RING_STROKE * 1.95f, GREEN_HALO, 0.19f * haloFactor
                )
            }
            drawEllipticalRing(
                cx, cy, rad,
                catmull(ANG_B, clampedPos), catmull(NZ_B, clampedPos),
                RING_STROKE * 0.96f, GREEN, overallAlpha
            )
        } else {
            val ghost = 1f - smooth((clampedPos - 16f) / 1.8f)
            if (ghost > 0.02f) {
                drawEllipticalRing(
                    cx - 1.5f, cy, rad, -60f, 0.93f,
                    RING_STROKE * 1.15f, GREEN_HALO, 0.20f * ghost * overallAlpha
                )
            }
            drawCircle(
                color = GREEN,
                radius = rad,
                center = Offset(cx, cy),
                alpha = overallAlpha.coerceIn(0f, 1f),
                style = Stroke(width = RING_STROKE, cap = StrokeCap.Round, join = StrokeJoin.Round)
            )
        }
    }

    private fun DrawScope.drawEllipticalRing(
        cx: Float,
        cy: Float,
        rad: Float,
        axisDeg: Float,
        nz: Float,
        width: Float,
        color: Color,
        alpha: Float
    ) {
        if (alpha <= 0.003f) return
        val minor = max(rad * abs(nz), 1.35f)
        rotate(degrees = axisDeg, pivot = Offset(cx, cy)) {
            drawOval(
                color = color,
                topLeft = Offset(cx - rad, cy - minor),
                size = Size(rad * 2f, minor * 2f),
                alpha = alpha.coerceIn(0f, 1f),
                style = Stroke(width = width, cap = StrokeCap.Round, join = StrokeJoin.Round)
            )
        }
    }

    fun DrawScope.drawCheckStage(check: Float) {
        drawCircle(
            color = GREEN,
            radius = RING_RADIUS,
            center = Offset(C, C),
            style = Stroke(width = RING_STROKE, cap = StrokeCap.Round, join = StrokeJoin.Round)
        )
        if (check < 0f) return

        if (check <= 0.002f) {
            drawCircle(
                color = GREEN,
                radius = CHECK_STROKE / 2f,
                center = Offset(CHECK_X0, CHECK_Y0)
            )
            return
        }

        val fullCheckPath = Path().apply {
            moveTo(CHECK_X0, CHECK_Y0)
            lineTo(CHECK_X1, CHECK_Y1)
            lineTo(CHECK_X2, CHECK_Y2)
        }
        val pathMeasure = PathMeasure()
        pathMeasure.setPath(fullCheckPath, false)
        val segmentPath = Path()
        pathMeasure.getSegment(
            startDistance = 0f,
            stopDistance = pathMeasure.length * min(check, 1f),
            destination = segmentPath,
            startWithMoveTo = true
        )
        drawPath(
            path = segmentPath,
            color = GREEN,
            style = Stroke(width = CHECK_STROKE, cap = StrokeCap.Round, join = StrokeJoin.Round)
        )
    }

    fun DrawScope.drawCompactProgress(
        cx: Float,
        cy: Float,
        sizePx: Float,
        progress: Float,
        startScale: Float = 1f,
        startGreen: Float = 1f
    ) {
        if (sizePx <= 0f) return
        val p = progress.coerceIn(0f, 1f)
        val s = sizePx / GRID
        translate(left = cx - sizePx * 0.5f, top = cy - sizePx * 0.5f) {
            scale(scaleX = s, scaleY = s, pivot = Offset.Zero) {
                if (p <= 0f) {
                    drawFace(
                        alpha = 1f,
                        scaleValue = startScale,
                        featureAlpha = 1f,
                        morph = 0f,
                        greenLevel = startGreen,
                        bracketGray = 0f
                    )
                } else if (p >= 1f) {
                    drawCheckStage(1f)
                } else {
                    val tS = p * FaceIdTimeline.SUCCESS_DRAW_MS
                    val morphMs = FaceIdTimeline.MORPH_MS
                    val settleEnd = morphMs + FaceIdTimeline.TUMBLE_MS + FaceIdTimeline.CIRCLE_HOLD_MS
                    when {
                        tS < morphMs -> {
                            val u = smooth(tS / morphMs)
                            val morph = u * 0.965f
                            val scaleVal = lerp(startScale, 1f, easeOut(tS / morphMs))
                            val green = lerp(startGreen, 1f, easeOut(tS / 90f))
                            val features = 1f - smooth(tS / FaceIdTimeline.FEATURE_FADE_MS)
                            val split = smooth((tS - FaceIdTimeline.RING_SPLIT_START_MS) / (morphMs - FaceIdTimeline.RING_SPLIT_START_MS))
                            val morphFade = 1f - smooth((tS - 78f) / 30f)

                            drawFace(
                                alpha = morphFade,
                                scaleValue = scaleVal,
                                featureAlpha = features,
                                morph = morph,
                                greenLevel = green,
                                bracketGray = 0f
                            )
                            if (split > 0.01f) {
                                drawDualRingOrb(0f, 0f, 1f, split)
                            }
                        }
                        tS < settleEnd -> {
                            val tumbleElapsed = tS - morphMs
                            val pos = if (tumbleElapsed < FaceIdTimeline.TUMBLE_MS) {
                                tumbleElapsed / (FaceIdTimeline.TUMBLE_MS / 16f)
                            } else {
                                16f + 4f * smooth((tumbleElapsed - FaceIdTimeline.TUMBLE_MS) / FaceIdTimeline.CIRCLE_HOLD_MS)
                            }
                            val glowIn = smooth((pos - 0.5f) / 2.2f)
                            val glowOut = 1f - smooth((pos - 12.2f) / 3.5f)
                            val ringFadeA = 1f - smooth((pos - 12.2f) / 2.2f)
                            drawDualRingOrb(pos, glowIn * glowOut, ringFadeA, 1f)
                        }
                        else -> {
                            val checkElapsed = tS - settleEnd - FaceIdTimeline.CHECK_DOT_HOLD_MS
                            val check = if (checkElapsed < 0f) {
                                0f
                            } else {
                                smooth(checkElapsed / (FaceIdTimeline.CHECK_MS - FaceIdTimeline.CHECK_DOT_HOLD_MS))
                            }
                            drawCheckStage(check)
                        }
                    }
                }
            }
        }
    }
}

@Stable
class FaceIdScanState {
    internal var appearStart by mutableLongStateOf(-1L)
    internal var successStart by mutableLongStateOf(-1L)
    internal var failStart by mutableLongStateOf(-1L)
    internal var frameTimeMs by mutableLongStateOf(currentTimeMs())

    internal var alphaAtStart = 1f
    internal var scaleAtStart = 1f
    internal var greenAtStart = 1f
    internal var grayAtStart = 0f
    internal var failGrayAtStart = 0f

    val isFaceVisible: Boolean
        get() = appearStart >= 0L &&
            (currentTimeMs() - appearStart) >= FaceIdTimeline.APPEAR_MS

    fun reset() {
        appearStart = -1L
        successStart = -1L
        failStart = -1L
        alphaAtStart = 1f
        scaleAtStart = 1f
        greenAtStart = 1f
        grayAtStart = 0f
        failGrayAtStart = 0f
        frameTimeMs = currentTimeMs()
    }

    fun beginSession(appearDelayMs: Long = 0L) {
        val now = currentTimeMs()
        successStart = -1L
        failStart = -1L
        alphaAtStart = 1f
        scaleAtStart = 1f
        greenAtStart = 1f
        grayAtStart = 0f
        failGrayAtStart = 0f
        appearStart = now + appearDelayMs
        frameTimeMs = now
    }

    fun startSuccess(delayMs: Long = 0L): Long {
        val now = currentTimeMs()
        if (appearStart < 0L) beginSession(0L)

        val failing = failStart >= 0L
        var begin = now + delayMs
        if (failing) {
            begin = max(begin, failStart + FaceIdTimeline.FAIL_MS.toLong())
            val tF = (begin - failStart).toFloat()
            alphaAtStart = 1f
            scaleAtStart = 1f
            grayAtStart = failGrayAt(tF)
            greenAtStart = if (grayAtStart < 1f) breathWaveAt((begin - appearStart).toFloat()) else 1f
        } else {
            val earliest = appearStart + FaceIdTimeline.APPEAR_MS.toLong() + FaceIdTimeline.FACE_HOLD_BEFORE_MORPH_MS
            if (begin < earliest) begin = earliest
            val tA = (begin - appearStart).toFloat()
            alphaAtStart = scanAlphaAt(tA)
            scaleAtStart = scanScaleAt(tA)
            greenAtStart = breathWaveAt(tA)
            grayAtStart = 0f
        }
        failStart = -1L
        successStart = begin
        frameTimeMs = now
        return (begin - now) + FaceIdTimeline.SUCCESS_TOTAL_MS
    }

    fun startFail() {
        if (successStart >= 0L || appearStart < 0L) return
        val now = currentTimeMs()
        if (failStart >= 0L) {
            val elapsedFail = (now - failStart).toFloat()
            if (elapsedFail < FaceIdTimeline.FAIL_MS) return
            val tA = (now - appearStart).toFloat()
            val wakeEnd = FaceIdTimeline.FAIL_MS + FaceIdTimeline.FAIL_GRAY_HOLD_MS + FaceIdTimeline.FAIL_WAKE_MS
            alphaAtStart = if (elapsedFail >= wakeEnd) scanAlphaAt(tA) else 1f
            scaleAtStart = scanScaleAt(tA)
            failGrayAtStart = failGrayAt(elapsedFail)
        } else {
            val tA = (now - appearStart).toFloat()
            alphaAtStart = scanAlphaAt(tA)
            scaleAtStart = scanScaleAt(tA)
            failGrayAtStart = 0f
        }
        failStart = now
        frameTimeMs = now
    }

    internal fun breathWaveAt(tMs: Float): Float {
        if (tMs <= FaceIdTimeline.PULSE_PEAK_AT_MS) return 1f
        val phase = 2f * PI.toFloat() * (tMs - FaceIdTimeline.PULSE_PEAK_AT_MS) / FaceIdTimeline.PULSE_PERIOD_MS
        return 0.5f + 0.5f * cos(phase)
    }

    internal fun scanAlphaAt(tMs: Float): Float {
        if (tMs <= 0f) return 0f
        val fade = FaceIdGlyphDrawer.easeOut(tMs / FaceIdTimeline.APPEAR_MS)
        if (tMs <= FaceIdTimeline.PULSE_PEAK_AT_MS) return fade
        return fade * FaceIdGlyphDrawer.lerp(0.86f, 1f, breathWaveAt(tMs))
    }

    internal fun scanScaleAt(tMs: Float): Float {
        if (tMs <= 0f) return FaceIdTimeline.APPEAR_SCALE_START
        if (tMs < FaceIdTimeline.APPEAR_MS) {
            return FaceIdGlyphDrawer.lerp(
                FaceIdTimeline.APPEAR_SCALE_START,
                1f,
                FaceIdGlyphDrawer.easeOut(tMs / FaceIdTimeline.APPEAR_MS)
            )
        }
        return FaceIdGlyphDrawer.lerp(FaceIdTimeline.BREATH_SCALE_MIN, 1f, breathWaveAt(tMs))
    }

    internal fun failGrayAt(tF: Float): Float {
        val holdEnd = FaceIdTimeline.FAIL_MS + FaceIdTimeline.FAIL_GRAY_HOLD_MS
        val wakeEnd = holdEnd + FaceIdTimeline.FAIL_WAKE_MS
        return when {
            tF < FaceIdTimeline.FAIL_FORM_MS + FaceIdTimeline.FAIL_ORB_MS -> 0f
            tF < FaceIdTimeline.FAIL_MS -> FaceIdGlyphDrawer.smooth(
                (tF - (FaceIdTimeline.FAIL_FORM_MS + FaceIdTimeline.FAIL_ORB_MS)) / FaceIdTimeline.FAIL_RELAX_MS
            )
            tF < holdEnd -> 1f
            tF < wakeEnd -> 1f - FaceIdGlyphDrawer.smooth((tF - holdEnd) / FaceIdTimeline.FAIL_WAKE_MS)
            else -> 0f
        }
    }

    internal fun currentTimeMs(): Long = System.nanoTime() / 1_000_000L
}

@Composable
fun rememberFaceIdScanState(): FaceIdScanState {
    return remember { FaceIdScanState() }
}

@Composable
fun FaceIdScan(
    state: FaceIdScanState,
    modifier: Modifier = Modifier,
    glyphSize: Dp = Dp.Unspecified,
    glyphYOffset: Dp = 0.dp
) {
    LaunchedEffect(state) {
        while (true) {
            withFrameNanos {
                state.frameTimeMs = state.currentTimeMs()
            }
        }
    }

    Canvas(modifier = modifier) {
        val appearStart = state.appearStart
        if (appearStart < 0L) return@Canvas

        val glyphSizePx = if (glyphSize != Dp.Unspecified) {
            glyphSize.toPx()
        } else {
            min(size.width, size.height)
        }
        if (glyphSizePx <= 0f) return@Canvas

        val glyphYOffsetPx = glyphYOffset.toPx()
        val now = state.frameTimeMs
        val s = glyphSizePx / FaceIdGlyphDrawer.GRID

        translate(
            left = size.width / 2f - glyphSizePx / 2f,
            top = size.height / 2f + glyphYOffsetPx - glyphSizePx / 2f
        ) {
            scale(scaleX = s, scaleY = s, pivot = Offset.Zero) {
                val successStart = state.successStart
                val failStart = state.failStart
                when {
                    successStart >= 0L && now >= successStart -> {
                        drawSuccess(state, (now - successStart).toFloat())
                    }
                    failStart >= 0L -> {
                        drawFail(state, (now - failStart).toFloat(), (now - appearStart).toFloat())
                    }
                    else -> {
                        drawScanning(state, (now - appearStart).toFloat())
                    }
                }
            }
        }
    }
}

@Composable
fun FaceIdScanProgress(
    progress: Float,
    modifier: Modifier = Modifier,
    glyphSize: Dp = Dp.Unspecified,
    startScale: Float = 1f,
    startGreen: Float = 1f
) {
    Canvas(modifier = modifier) {
        val glyphSizePx = if (glyphSize != Dp.Unspecified) {
            glyphSize.toPx()
        } else {
            min(size.width, size.height)
        }
        with(FaceIdGlyphDrawer) {
            drawCompactProgress(
                cx = size.width / 2f,
                cy = size.height / 2f,
                sizePx = glyphSizePx,
                progress = progress,
                startScale = startScale,
                startGreen = startGreen
            )
        }
    }
}

private fun DrawScope.drawScanning(state: FaceIdScanState, tA: Float) {
    if (tA < 0f) return
    val wave = state.breathWaveAt(tA)
    with(FaceIdGlyphDrawer) {
        drawFace(
            alpha = state.scanAlphaAt(tA),
            scaleValue = state.scanScaleAt(tA),
            featureAlpha = 1f,
            morph = 0f,
            greenLevel = wave,
            bracketGray = 0f
        )
    }
}

private fun DrawScope.drawSuccess(state: FaceIdScanState, tS: Float) {
    val morphMs = FaceIdTimeline.MORPH_MS
    val settleEnd = morphMs + FaceIdTimeline.TUMBLE_MS + FaceIdTimeline.CIRCLE_HOLD_MS

    with(FaceIdGlyphDrawer) {
        when {
            tS < morphMs -> {
                val u = smooth(tS / morphMs)
                val morph = u * 0.965f
                val alpha = lerp(state.alphaAtStart, 1f, u)
                val scaleValue = lerp(state.scaleAtStart, 1f, easeOut(tS / morphMs))
                val green = lerp(state.greenAtStart, 1f, easeOut(tS / 90f))
                val features = 1f - smooth(tS / FaceIdTimeline.FEATURE_FADE_MS)
                val split = smooth((tS - FaceIdTimeline.RING_SPLIT_START_MS) / (morphMs - FaceIdTimeline.RING_SPLIT_START_MS))
                val morphFade = 1f - smooth((tS - 78f) / 30f)

                drawFace(
                    alpha = alpha * morphFade,
                    scaleValue = scaleValue,
                    featureAlpha = features,
                    morph = morph,
                    greenLevel = green,
                    bracketGray = state.grayAtStart * (1f - u)
                )
                if (split > 0.01f) {
                    drawDualRingOrb(0f, 0f, 1f, split * alpha)
                }
            }
            tS < settleEnd -> {
                val tumbleElapsed = tS - morphMs
                val pos = if (tumbleElapsed < FaceIdTimeline.TUMBLE_MS) {
                    tumbleElapsed / (FaceIdTimeline.TUMBLE_MS / 16f)
                } else {
                    16f + 4f * smooth((tumbleElapsed - FaceIdTimeline.TUMBLE_MS) / FaceIdTimeline.CIRCLE_HOLD_MS)
                }
                val glowIn = smooth((pos - 0.5f) / 2.2f)
                val glowOut = 1f - smooth((pos - 12.2f) / 3.5f)
                val ringFadeA = 1f - smooth((pos - 12.2f) / 2.2f)
                drawDualRingOrb(pos, glowIn * glowOut, ringFadeA, 1f)
            }
            else -> {
                val checkElapsed = tS - settleEnd - FaceIdTimeline.CHECK_DOT_HOLD_MS
                val check = if (checkElapsed < 0f) {
                    0f
                } else {
                    smooth(checkElapsed / (FaceIdTimeline.CHECK_MS - FaceIdTimeline.CHECK_DOT_HOLD_MS))
                }
                drawCheckStage(check)
            }
        }
    }
}

private fun DrawScope.drawFail(state: FaceIdScanState, tF: Float, tA: Float) {
    val formMs = FaceIdTimeline.FAIL_FORM_MS
    val orbEnd = formMs + FaceIdTimeline.FAIL_ORB_MS
    val failEnd = FaceIdTimeline.FAIL_MS
    val featureGrayEnd = orbEnd + FaceIdTimeline.FAIL_FEATURE_GRAY_MS
    val holdEnd = failEnd + FaceIdTimeline.FAIL_GRAY_HOLD_MS
    val wakeEnd = holdEnd + FaceIdTimeline.FAIL_WAKE_MS

    with(FaceIdGlyphDrawer) {
        when {
            tF < formMs -> {
                val u = easeOut(tF / formMs)
                val alpha = lerp(state.alphaAtStart, 1f, u)
                val scaleValue = lerp(state.scaleAtStart, 1f, u)
                val features = 1f - smooth(tF / FaceIdTimeline.FEATURE_FADE_MS)
                val gray = state.failGrayAtStart * (1f - easeOut(tF / 90f))
                val split = smooth((tF - 66f) / 34f)
                val morphFade = 1f - smooth((tF - 74f) / 26f)

                drawFace(alpha * morphFade, scaleValue, features, u * 0.96f, 1f, gray)
                if (split > 0.01f) {
                    drawDualRingOrb(0f, 0f, 1f, split * alpha)
                }
            }
            tF < orbEnd -> {
                val u = (tF - formMs) / FaceIdTimeline.FAIL_ORB_MS
                val pos = 7.2f * u
                val glow = smooth(u * 3.2f) * (1f - smooth((u - 0.78f) / 0.22f))
                drawDualRingOrb(pos, glow, 1f, 1f)
            }
            tF < failEnd -> {
                val dt = tF - orbEnd
                val r = smooth(dt / FaceIdTimeline.FAIL_RELAX_MS)

                val orbAlpha = 1f - smooth(dt / 55f)
                if (orbAlpha > 0.01f) {
                    drawDualRingOrb(7.2f + 1.0f * (dt / 55f), 0.15f * orbAlpha, 1f, orbAlpha)
                }

                val faceAlpha = smooth(dt / 42f)
                val morph = 0.78f * (1f - r)
                val features = smooth((dt - 12f) / (FaceIdTimeline.FAIL_RELAX_MS - 12f))
                val bracketGray = smooth(dt / 115f)
                val featureGray = smooth(dt / FaceIdTimeline.FAIL_FEATURE_GRAY_MS)
                val snapScale = lerp(1.035f, 1f, r)
                drawFace(faceAlpha, snapScale, features, morph, 1f, bracketGray, featureGray)
            }
            tF < featureGrayEnd -> {
                val featureGray = smooth((tF - orbEnd) / FaceIdTimeline.FAIL_FEATURE_GRAY_MS)
                drawFace(1f, 1f, 1f, 0f, 1f, 1f, featureGray)
            }
            tF < holdEnd -> {
                drawFace(1f, 1f, 1f, 0f, 1f, 1f)
            }
            tF < wakeEnd -> {
                val w = smooth((tF - holdEnd) / FaceIdTimeline.FAIL_WAKE_MS)
                val wave = state.breathWaveAt(tA)
                val wakeScale = lerp(1f, state.scanScaleAt(tA), w)
                drawFace(1f, wakeScale, 1f, 0f, wave, 1f - w)
            }
            else -> {
                drawScanning(state, tA)
            }
        }
    }
}

/** Draw the supplied animation directly into the native SystemUI canvas.
 * No ComposeView, lifecycle owner, or extra credential window is needed.
 * All original glyph geometry, states and timing remain unchanged.
 */
internal class NativeFaceAnimation {
    private val state = FaceIdScanState()
    private val scope = androidx.compose.ui.graphics.drawscope.CanvasDrawScope()
    fun begin() = state.beginSession()
    fun success(): Long = state.startSuccess()
    fun fail() = state.startFail()
    fun reset() = state.reset()
    fun draw(canvas: android.graphics.Canvas, cx: Float, cy: Float, pixels: Float) {
        if (state.appearStart < 0L || pixels <= 0f) return
        val now = state.currentTimeMs()
        val saved = canvas.save()
        try {
            canvas.translate(cx-pixels/2f, cy-pixels/2f)
            canvas.scale(pixels/FaceIdGlyphDrawer.GRID, pixels/FaceIdGlyphDrawer.GRID)
            scope.draw(
                density = androidx.compose.ui.unit.Density(1f),
                layoutDirection = androidx.compose.ui.unit.LayoutDirection.Ltr,
                canvas = androidx.compose.ui.graphics.Canvas(canvas),
                size = Size(FaceIdGlyphDrawer.GRID, FaceIdGlyphDrawer.GRID)
            ) {
                val success = state.successStart
                val failure = state.failStart
                when {
                    success >= 0L && now >= success -> drawSuccess(state,(now-success).toFloat())
                    failure >= 0L -> drawFail(state,(now-failure).toFloat(),(now-state.appearStart).toFloat())
                    else -> drawScanning(state,(now-state.appearStart).toFloat())
                }
            }
        } finally { canvas.restoreToCount(saved) }
    }
}
