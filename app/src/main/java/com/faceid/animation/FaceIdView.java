package com.faceid.animation;

import android.animation.ValueAnimator;
import android.content.Context;
import android.graphics.Canvas;
import android.os.Build;
import android.util.AttributeSet;
import android.view.View;
import android.view.animation.LinearInterpolator;

/**
 * A self-contained Face ID unlock animation view.
 *
 * <p>Drop it into any ViewGroup, XML layout, or Compose screen (via AndroidView). It draws a face,
 * plays the scan transition, and finishes on a check mark. Locking plays the same animation in
 * reverse.</p>
 *
 * <p>No resources, no R class, no external dependencies.</p>
 */
public final class FaceIdView extends View {

    /** Optional callbacks for the unlock / lock animation. */
    public interface OnAnimationListener {
        void onFaceIdAnimationStart(boolean unlocking);

        void onFaceIdAnimationEnd(boolean unlocked);
    }

    private static final float DEFAULT_FACE_SIZE_DP = 24.0f;
    private static final float DEFAULT_CHECK_ROTATION_DEG = -5.0f;
    private static final long DEFAULT_UNLOCK_DURATION_MS = 500L;
    private static final long DEFAULT_LOCK_DURATION_MS = 200L;

    private final FaceGlyph glyph = new FaceGlyph();
    private final ValueAnimator animator;
    private final float density;

    private float faceSizeDp = DEFAULT_FACE_SIZE_DP;
    private float checkRotationDeg = DEFAULT_CHECK_ROTATION_DEG;
    private long unlockDurationMs = DEFAULT_UNLOCK_DURATION_MS;
    private long lockDurationMs = DEFAULT_LOCK_DURATION_MS;

    private float progress;
    private float target;
    private OnAnimationListener listener;

    public FaceIdView(Context context) {
        this(context, null);
    }

    public FaceIdView(Context context, AttributeSet attrs) {
        this(context, attrs, 0);
    }

    public FaceIdView(Context context, AttributeSet attrs, int defStyleAttr) {
        super(context, attrs, defStyleAttr);
        density = getResources().getDisplayMetrics().density;

        animator = ValueAnimator.ofFloat(0.0f, 1.0f);
        animator.setInterpolator(new LinearInterpolator());
        animator.addUpdateListener(new ValueAnimator.AnimatorUpdateListener() {
            @Override
            public void onAnimationUpdate(ValueAnimator valueAnimator) {
                progress = (Float) valueAnimator.getAnimatedValue();
                invalidate();
            }
        });
        animator.addListener(new android.animation.AnimatorListenerAdapter() {
            private boolean cancelled;

            @Override
            public void onAnimationCancel(android.animation.Animator animation) {
                cancelled = true;
            }

            @Override
            public void onAnimationEnd(android.animation.Animator animation) {
                boolean wasCancelled = cancelled;
                cancelled = false;
                if (wasCancelled || listener == null) {
                    return;
                }
                listener.onFaceIdAnimationEnd(target >= 0.5f);
            }
        });
    }

    // ------------------------------------------------------------------------------------
    // Configuration
    // ------------------------------------------------------------------------------------

    /** Face diameter in dp. Default 24 dp. The view measures itself as 1.42x this value. */
    public void setFaceSizeDp(float faceSizeDp) {
        float value = Math.max(1.0f, faceSizeDp);
        if (this.faceSizeDp == value) {
            return;
        }
        this.faceSizeDp = value;
        requestLayout();
        invalidate();
    }

    public float getFaceSizeDp() {
        return faceSizeDp;
    }

    /** Rotation of the check mark in degrees. Default -5. */
    public void setCheckRotationDeg(float degrees) {
        checkRotationDeg = degrees;
        invalidate();
    }

    public float getCheckRotationDeg() {
        return checkRotationDeg;
    }

    /** Unlock and lock animation durations. The duration is scaled by the remaining distance. */
    public void setDurations(long unlockDurationMs, long lockDurationMs) {
        this.unlockDurationMs = Math.max(1L, unlockDurationMs);
        this.lockDurationMs = Math.max(1L, lockDurationMs);
    }

    public long getUnlockDurationMs() {
        return unlockDurationMs;
    }

    public long getLockDurationMs() {
        return lockDurationMs;
    }

    /** Color of the face strokes. Default is the original mint green. */
    public void setFaceColor(int color) {
        glyph.setAccentColor(color);
        invalidate();
    }

    /** Color the check mark settles on. Default is the original green. */
    public void setCheckColor(int color) {
        glyph.setCheckColor(color);
        invalidate();
    }

    public void setOnAnimationListener(OnAnimationListener listener) {
        this.listener = listener;
    }

    // ------------------------------------------------------------------------------------
    // State
    // ------------------------------------------------------------------------------------

    /**
     * Sets the animation position directly and stops any running animation.
     *
     * @param progress 0 = locked face, 1 = completed check
     */
    public void setProgress(float progress) {
        float value = clamp(progress, 0.0f, 1.0f);
        animator.cancel();
        this.progress = value;
        this.target = value;
        invalidate();
    }

    public float getProgress() {
        return progress;
    }

    /**
     * Moves to the locked or unlocked state.
     *
     * @param unlocked true to play the unlock animation
     * @param animate  false to jump instantly
     */
    public void setUnlocked(boolean unlocked, boolean animate) {
        float end = unlocked ? 1.0f : 0.0f;

        if (!animate || getWindowToken() == null || !animatorsEnabled()) {
            setProgress(end);
            return;
        }

        boolean running = animator.isRunning();
        if (end == target && (running || progress == end)) {
            return;
        }
        target = end;

        float from = progress;
        float distance = Math.abs(end - from);
        if (distance == 0.0f) {
            return;
        }

        long base = unlocked ? unlockDurationMs : lockDurationMs;
        long duration = Math.max(1L, (long) (base * distance));

        animator.cancel();
        animator.setFloatValues(from, end);
        animator.setDuration(duration);
        animator.start();
        if (listener != null) {
            listener.onFaceIdAnimationStart(unlocked);
        }
    }

    /** Plays the unlock animation. */
    public void unlock() {
        setUnlocked(true, true);
    }

    /** Plays the lock animation. */
    public void lock() {
        setUnlocked(false, true);
    }

    /** Toggles between locked and unlocked. */
    public void toggle() {
        setUnlocked(!isUnlocked(), true);
    }

    /** True when the current target is the unlocked state. */
    public boolean isUnlocked() {
        return target >= 0.5f;
    }

    public boolean isAnimating() {
        return animator.isRunning();
    }

    // ------------------------------------------------------------------------------------
    // View
    // ------------------------------------------------------------------------------------

    @Override
    protected void onMeasure(int widthMeasureSpec, int heightMeasureSpec) {
        int desired = Math.max(1, Math.round(faceSizeDp * density * 1.42f));
        int width = resolveSize(desired, widthMeasureSpec);
        int height = resolveSize(desired, heightMeasureSpec);
        setMeasuredDimension(width, height);
    }

    @Override
    protected void onDraw(Canvas canvas) {
        super.onDraw(canvas);
        float sizePx = faceSizeDp * density;
        if (sizePx <= 0.0f) {
            return;
        }

        float scale = sizePx / FaceGlyph.CANVAS_SIZE;
        float centerX = getWidth() * 0.5f;
        float centerY = getHeight() * 0.5f;

        int save = canvas.save();
        canvas.translate(centerX - sizePx * 0.5f, centerY - sizePx * 0.5f);
        canvas.scale(scale, scale);
        glyph.draw(canvas, progress, checkRotationDeg);
        canvas.restoreToCount(save);
    }

    @Override
    protected void onDetachedFromWindow() {
        super.onDetachedFromWindow();
        jumpToTarget();
    }

    @Override
    protected void onVisibilityChanged(View changedView, int visibility) {
        super.onVisibilityChanged(changedView, visibility);
        if (visibility != VISIBLE) {
            jumpToTarget();
        }
    }

    private void jumpToTarget() {
        animator.cancel();
        progress = target;
        invalidate();
    }

    private boolean animatorsEnabled() {
        if (Build.VERSION.SDK_INT < 26) {
            return true;
        }
        try {
            Object enabled = ValueAnimator.class.getMethod("areAnimatorsEnabled").invoke(null);
            return !(enabled instanceof Boolean) || (Boolean) enabled;
        } catch (Exception ignored) {
            return true;
        }
    }

    private static float clamp(float value, float min, float max) {
        return value < min ? min : (value > max ? max : value);
    }
}
