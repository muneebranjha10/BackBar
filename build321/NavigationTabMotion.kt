// Glasmio 0.1.7, Apache-2.0. Modified for Android Views in Liquid Bar Tabs 3.2.1.
// Compose state, gesture and frame callbacks replaced by the existing host's input and draw clock.
package tabs.samsung321
import kotlin.math.*
private data class Offset(val x:Float,val y:Float) {
    companion object { val Zero=Offset(0f,0f) }
}
private fun lerp(a:Float,b:Float,t:Float)=a*(1f-t)+b*t
data class LiquidMenuSpringSpec(val dampingRatio: Float, val response: Float) {
    val omega = (2.0 * PI / response).toFloat()
    val alpha = dampingRatio * omega
    val frequency = if (dampingRatio >= 0.9999f) 0f else omega * sqrt(1f - dampingRatio * dampingRatio)
}

/** Closed-form damped oscillator; integrating a long frame never injects numerical energy. */
class LiquidMenuSpring(
    private val valueTolerance: Float = 0.2f,
    private val velocityTolerance: Float = 3f,
) {
    var value = 0f
        private set
    var velocity = 0f
        private set
    private var destination = 0f
    private var spec = LiquidMenuSpringSpec(1f, 0.3f)
    val isSettled: Boolean get() = abs(value - destination) < valueTolerance && abs(velocity) < velocityTolerance

    fun reset(value: Float) {
        this.value = value
        destination = value
        velocity = 0f
    }

    fun target(value: Float, spec: LiquidMenuSpringSpec) {
        destination = value
        this.spec = spec
    }

    fun target(value: Float, spec: LiquidMenuSpringSpec, retargetImpulse: Float) {
        velocity += (value - destination) * spec.omega * spec.omega * retargetImpulse
        target(value, spec)
    }

    fun finish() {
        value = destination
        velocity = 0f
    }

    internal fun scaleVelocity(pace: Float) {
        velocity *= pace
    }

    fun advance(seconds: Float) = advance(seconds, snapWhenSettled = true)

    internal fun advance(seconds: Float, snapWhenSettled: Boolean) {
        val omega = spec.omega
        val displacement = value - destination
        val alpha = spec.alpha
        val decay = exp(-alpha * seconds)
        if (spec.dampingRatio >= 0.9999f) {
            val coefficient = velocity + omega * displacement
            val nextDisplacement = decay * (displacement + coefficient * seconds)
            velocity = decay * (velocity - omega * coefficient * seconds)
            value = destination + nextDisplacement
        } else {
            val frequency = spec.frequency
            val cosine = cos(frequency * seconds)
            val sine = sin(frequency * seconds)
            val coefficient = (velocity + alpha * displacement) / frequency
            val nextDisplacement = decay * (displacement * cosine + coefficient * sine)
            velocity = decay * (
                -alpha * (displacement * cosine + coefficient * sine) +
                    frequency * (-displacement * sine + coefficient * cosine)
                )
            value = destination + nextDisplacement
        }
        if (snapWhenSettled && isSettled) finish()
    }
}

private const val ReferenceFrameSeconds = 1f / 60f
private const val MaxFrameSeconds = 0.1f
private const val SoftClampSlope = 0.55f
data class GlasmioLoupeFlexMotion(
    /** Lower bound of the compression factor. */
    val minScale: Float = 0.75f,
    /** Upper bound of the stretch factor. */
    val maxScale: Float = 1.15f,
    /** Absolute deformation budget in dp; only constrains views smaller than twice this. */
    val scalePoints: Float = 100f,
    /** Acceleration, in dp/s², that saturates the deformation. */
    val normalization: Float = 2500f,
    /** Damping ratio of the spring that lands the deformation. */
    val dampingRatio: Float = 1f,
    /** Response of the deformation spring, in seconds. */
    val responseSeconds: Float = 0.5f,
    /** Damping ratio used while the drag is still tracking. */
    val trackingDampingRatio: Float = 0.9f,
    /**
     * Peak compression of the motion axis when the interaction activates, as a fraction of the body.
     *
     * UIKit gets this from `scaleSpring.retargetImpulse`, which injects a velocity the first time the
     * interaction targets a new state instead of easing in from rest. The loupe variant leaves
     * `retargetImpulse` at its default and the runtime value is unverified, so the port reproduces the
     * envelope UIKit's impulse produces (a small non-uniform scale that settles in [responseSeconds])
     * instead of the impulse itself.
     */
    val activationSquash: Float = 0.02f,
    /** Peak stretch of the perpendicular axis when the interaction activates. */
    val activationStretch: Float = 0.012f,
    /** Whether the activation pulse runs at all. */
    val activationEnabled: Boolean = true,
    /** Whether the lens deforms at all. */
    val enabled: Boolean = true,
) {
    init {
        require(minScale > 0f && maxScale > 0f) { "Flex scales must be positive." }
        require(scalePoints >= 0f) { "Flex scale points must be non-negative." }
        require(normalization > 0f) { "Flex normalization must be positive." }
        require(dampingRatio > 0f && trackingDampingRatio > 0f) { "Flex damping ratios must be positive." }
        require(responseSeconds > 0f) { "Flex response must be positive." }
        require(activationSquash >= 0f && activationSquash < 1f) { "Activation squash must be in [0, 1)." }
        require(activationStretch >= 0f && activationStretch < 1f) { "Activation stretch must be in [0, 1)." }
    }
}

/** Non-uniform scale and leading-edge drift of the loupe body. Identity when nothing moves. */

private data class GlasmioLoupeFlex(
    val scale: Offset = Offset(1f, 1f),
    val drift: Offset = Offset.Zero,
) {
    val isIdentity: Boolean get() = scale == Offset(1f, 1f) && drift == Offset.Zero
}
internal fun loupeLowPassAlpha(alphaPerFrame: Float, elapsedSeconds: Float): Float {
    val frame = elapsedSeconds.coerceIn(0f, MaxFrameSeconds) / ReferenceFrameSeconds
    return 1f - (1f - alphaPerFrame).pow(frame)
}
internal fun loupeLerp(amount: Float, from: Float, to: Float): Float = (1f - amount) * from + amount * to
internal fun loupeSoftClamp(value: Float, lower: Float, upper: Float): Float {
    val margin = (upper - lower) / 3f
    if (margin <= 0f) return value.coerceIn(lower, upper)
    return when {
        value > upper -> upper + margin * tanh((value - upper) / margin * SoftClampSlope)
        value < lower -> {
            val floor = lower - margin
            floor + margin * (tanh((value - floor) / margin * SoftClampSlope - SoftClampSlope) + 1f)
        }
        else -> value
    }
}

private fun flexLowerBound(dimension: Float, motion: GlasmioLoupeFlexMotion): Float =
    max(motion.minScale, (dimension - motion.scalePoints) / dimension)

private fun flexUpperBound(dimension: Float, motion: GlasmioLoupeFlexMotion): Float =
    min(motion.maxScale, (dimension + motion.scalePoints) / dimension)

/**
 * `_UIFlexInteraction`'s loupe deformation. [acceleration] and [velocity] are in dp per second and
 * dp per second squared; [width] and [height] are the lens body in dp at its resting size, and
 * [bodyScale] is the current opening or closing scale of that body.
 *
 * The normalized acceleration is interpolated as UIKit does, signed: positive acceleration stretches
 * the motion axis towards [GlasmioLoupeFlexMotion.maxScale] and compresses the perpendicular one
 * towards [GlasmioLoupeFlexMotion.minScale], and a negative value interpolates the other way. Each
 * interpolated term then passes through [loupeSoftClamp], which is what keeps the mirrored halves
 * near ±30% instead of letting a hard flick collapse the body.
 *
 * The sign is not the direction of travel. UIKit feeds a directionless acceleration
 * ([loupeDirectionlessAcceleration]), so a positive entry means the finger is speeding up and a
 * negative one means it is slowing down; dragging left and dragging right flatten the same way, and
 * only the drift's `sign(velocity)` mirrors. Callers must not differentiate raw pointer positions:
 * sub-pixel quantisation turns into thousands of dp/s² and would leave the body permanently
 * deformed.
 *
 * `_UIFlexInteraction.update` reads the interaction view's live `bounds` every frame, so both the
 * absolute budget and the drift length follow the body while the opening pass grows it from the
 * caret. [bodyScale] is that live size; passing the resting size during the opening pass makes the
 * drift up to twenty times too large, which reads as the small opening body being flung sideways.
 */
private fun loupeFlex(
    acceleration: Offset,
    velocity: Offset,
    width: Float,
    height: Float,
    motion: GlasmioLoupeFlexMotion,
    bodyScale: Offset = Offset(1f, 1f),
): GlasmioLoupeFlex {
    if (!motion.enabled || acceleration == Offset.Zero) return GlasmioLoupeFlex()
    val liveWidth = (width * bodyScale.x).coerceAtLeast(1f)
    val liveHeight = (height * bodyScale.y).coerceAtLeast(1f)
    val nx = acceleration.x / motion.normalization
    val ny = acceleration.y / motion.normalization
    var scaleX = 1f
    var scaleY = 1f
    var driftX = 0f
    var driftY = 0f
    if (nx != 0f) {
        val widthLower = flexLowerBound(liveWidth, motion)
        val widthUpper = flexUpperBound(liveWidth, motion)
        val stretch = loupeSoftClamp(loupeLerp(nx, 1f, widthUpper), widthLower, widthUpper)
        scaleX += stretch - 1f
        val heightLower = flexLowerBound(liveHeight, motion)
        val heightUpper = flexUpperBound(liveHeight, motion)
        val squeeze = loupeSoftClamp(loupeLerp(nx, 1f, heightLower), heightLower, heightUpper)
        scaleY += squeeze - 1f
        driftX = (1f - stretch) * 0.5f * liveWidth * sign(velocity.x)
    }
    if (ny != 0f) {
        val heightLower = flexLowerBound(liveHeight, motion)
        val heightUpper = flexUpperBound(liveHeight, motion)
        val stretch = loupeSoftClamp(loupeLerp(ny, 1f, heightUpper), heightLower, heightUpper)
        scaleY += stretch - 1f
        driftY = (1f - stretch) * 0.5f * liveHeight * sign(velocity.y)
    }
    return GlasmioLoupeFlex(scale = Offset(scaleX, scaleY), drift = Offset(driftX, driftY))
}

internal fun navigationPlatterPressScale(
    expandedWidth: Float,
    expandedHeight: Float,
    compactSize: Float,
    compactProgress: Float,
    pressProgress: Float,
): Float {
    fun liftPoints(shortDimension: Float, longDimension: Float): Float =
        if (longDimension < 120f) 16f else 16f - 12f * ((shortDimension - 44f) / 116f).coerceIn(0f, 1f)

    val expandedLength = maxOf(expandedWidth, expandedHeight)
    val expandedLift = liftPoints(minOf(expandedWidth, expandedHeight), expandedLength)
    val compactLift = liftPoints(compactSize, compactSize)
    val progress = compactProgress.coerceIn(0f, 1f)
    val liftProgress = progress * progress * (3f - 2f * progress)
    // Normalize against the moving contour, including its overshoot, so the press
    // displacement follows the same geometry on both sides of the endpoint.
    val length = lerp(expandedLength, compactSize, compactProgress)
    return navigationPressScale(length, lerp(expandedLift, compactLift, liftProgress), pressProgress)
}

fun navigationPressScale(width: Float, expansion: Float, press: Float): Float =
    1f + expansion * press / width.coerceAtLeast(1f)

class NavigationTabMotion(private val density: Float,initialCenterPx: Float,
    initialWidthPx: Float,private val heightPx: Float) {
    private val isTopBar=false
    private val center = LiquidMenuSpring(.05f * density, .5f * density).apply { reset(initialCenterPx) }
    private val width = LiquidMenuSpring(.05f * density, .5f * density).apply { reset(initialWidthPx) }
    private val lift = LiquidMenuSpring(.001f, .015f)
    private val horizontalFlex = LiquidMenuSpring(.001f, .015f).apply { reset(1f) }
    private val verticalFlex = LiquidMenuSpring(.001f, .015f).apply { reset(1f) }
    private val flexDrift = LiquidMenuSpring(.05f * density, .5f * density)
    private var targetCenter = initialCenterPx
    private var targetWidth = initialWidthPx
    private var tracking = false
    private var liftRequested = false
    private var releasePending = false
    private var liftedFor = 0f
    private var filteredPosition = initialCenterPx / density
    private var filteredVelocity = 0f
    private var filteredAcceleration = 0f
    private var movementPending = false
    private var flexSizeFraction = -1f
    private var flexSpec = GlasmioLoupeFlexMotion()
    private var trackingFlexSpring = LiquidMenuSpringSpec(.90f, .50f)
    private var restingFlexSpring = LiquidMenuSpringSpec(1f, .50f)


    private val isCenterMoving get() = !center.isSettled
    private val isMoving get() = isCenterMoving || !width.isSettled
    val centerPx get() = center.value + flexDrift.value
    val pressProgress get() = lift.value
    val scaleX get() = horizontalFlex.value
    val scaleY get() = verticalFlex.value
    fun panelScale(w:Float,h:Float) = navigationPlatterPressScale(w/density,h/density,h/density,0f,lift.value)
    fun moveTo(centerPx: Float, widthPx: Float, tracking: Boolean) {
        if (targetCenter == centerPx && targetWidth == widthPx && this.tracking == tracking) return
        targetCenter = centerPx
        targetWidth = widthPx
        this.tracking = tracking
        // Retarget the same oscillators so the release and reversals inherit their momentum.
        val centerSpring = when {
            tracking -> TrackingCenter
            isTopBar -> TopRestingCenter
            else -> BottomRestingCenter
        }
        center.target(centerPx, centerSpring)
        width.target(widthPx, when {
            !tracking -> RestingWidth
            isTopBar -> TopTrackingWidth
            else -> BottomTrackingWidth
        })

    }

    fun press() {
        releasePending = false
        if (!liftRequested) liftedFor = 0f
        liftRequested = true
        lift.target(1f, LensLift)

    }

    fun release() {
        if (!liftRequested) return
        releasePending = true

    }

    val needsFrame: Boolean
        get() = isMoving || !lift.isSettled || releasePending ||
            (liftRequested && liftedFor < MinimumLiftSeconds) ||
            movementPending || !horizontalFlex.isSettled || !verticalFlex.isSettled || !flexDrift.isSettled

    fun advance(seconds: Float) {
        if (seconds <= 0f) return
        val dt = seconds.coerceAtMost(.1f)
        val positionWasMoving = isCenterMoving
        center.advance(dt)
        width.advance(dt)
        lift.advance(dt)
        if (liftRequested) liftedFor = (liftedFor + dt).coerceAtMost(MinimumLiftSeconds)
        if (releasePending && liftedFor >= MinimumLiftSeconds &&
            abs(currentCenter() - targetCenter) <= 8f * density
        ) {
            releasePending = false
            liftRequested = false
            lift.target(0f, LensLift)
        }
        if (positionWasMoving || movementPending) updateFlex(dt)
        horizontalFlex.advance(dt)
        verticalFlex.advance(dt)
        flexDrift.advance(dt)

    }

    private fun currentCenter() = center.value
    private fun updateFlex(dt: Float) {
        val position = currentCenter() / density
        val alpha = loupeLowPassAlpha(.3f, dt)
        val nextPosition = lerp(filteredPosition, position, alpha)
        val nextVelocity = lerp(filteredVelocity, (nextPosition - filteredPosition) / dt, alpha)
        val acceleration = (abs(nextVelocity) - abs(filteredVelocity)) / dt
        filteredAcceleration = lerp(filteredAcceleration, acceleration, alpha)
        filteredPosition = nextPosition
        filteredVelocity = nextVelocity
        movementPending = isCenterMoving || abs(filteredPosition - position) > .01f ||
            abs(filteredVelocity) > .1f || abs(filteredAcceleration) > 2f
        val liveWidth = (width.value / density + 16f * lift.value).coerceAtLeast(1f)
        val liveHeight = heightPx / density + 16f * lift.value
        val sizeFraction = ((minOf(liveWidth, liveHeight) - 37f) / 33f).coerceIn(0f, 1f)
        if (sizeFraction != flexSizeFraction) {
            flexSizeFraction = sizeFraction
            flexSpec = GlasmioLoupeFlexMotion(
                minScale = lerp(.90f, .75f, sizeFraction),
                maxScale = lerp(1.10f, 1.15f, sizeFraction),
                scalePoints = lerp(10f, 100f, sizeFraction),
                normalization = lerp(2000f, 2500f, sizeFraction),
            )
            val response = lerp(.444f, .50f, sizeFraction)
            trackingFlexSpring = LiquidMenuSpringSpec(lerp(.56f, .90f, sizeFraction), response)
            restingFlexSpring = LiquidMenuSpringSpec(lerp(.56f, 1f, sizeFraction), response)
        }
        val spring = if (tracking) trackingFlexSpring else restingFlexSpring
        val flex = if (movementPending) loupeFlex(
            Offset(filteredAcceleration, 0f), Offset(filteredVelocity, 0f),
            liveWidth, liveHeight, flexSpec,
        ) else GlasmioLoupeFlex()
        horizontalFlex.target(flex.scale.x, spring)
        verticalFlex.target(flex.scale.y, spring)
        flexDrift.target(flex.drift.x * density, spring)
    }

    private companion object {
        const val MinimumLiftSeconds = .22f
        val TrackingCenter = LiquidMenuSpringSpec(.85f, .20f)
        val TopRestingCenter = LiquidMenuSpringSpec(.90f, .40f)
        val BottomRestingCenter = LiquidMenuSpringSpec(.85f, .40f)
        val TopTrackingWidth = LiquidMenuSpringSpec(.90f, .30f)
        val BottomTrackingWidth = LiquidMenuSpringSpec(.85f, .30f)
        val RestingWidth = LiquidMenuSpringSpec(.85f, .60f)
        val LensLift = LiquidMenuSpringSpec(1f, .25f)
    }
}
