package com.faceid.animation;

import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.PathMeasure;
import android.view.animation.OvershootInterpolator;

/**
 * Draws the Face ID glyph and its scan / check animation.
 *
 * <p>The glyph is drawn on a 172 x 172 virtual canvas. {@link FaceIdView} scales that canvas
 * to the requested size before calling {@link #draw(Canvas, float, float)}.</p>
 *
 * <p>No resources, no R class, no third-party libraries.</p>
 */
public final class FaceGlyph {

    /** Virtual canvas edge used by every coordinate in this class. */
    public static final float CANVAS_SIZE = 172f;

    /** Center of the virtual canvas. */
    public static final float CENTER = 86f;

    /** Face color used by the original design. */
    public static final int DEFAULT_FACE_COLOR = 0xFFA2F1A1;

    /** Check color used by the original design. */
    public static final int DEFAULT_CHECK_COLOR = 0xFF34C759;

    private static final OvershootInterpolator CHECK_OVERSHOOT = new OvershootInterpolator(1.7f);

    private final Paint outlinePaint;
    private final Paint eyePaint;
    private final Paint mouthPaint;
    private final Paint checkPaint;

    private final Path faceOutline;
    private final Path faceAndEyes;
    private final Path noseAndMouth;
    private final Path checkShape;
    private final Path checkSegment;
    private final PathMeasure checkMeasure;
    private final float checkLength;

    private int accentColor = DEFAULT_FACE_COLOR;
    private int checkColor = DEFAULT_CHECK_COLOR;
    private float checkStrokeFraction = 0.15f;

    public FaceGlyph() {
        faceOutline = new Path();
        faceAndEyes = new Path();
        noseAndMouth = new Path();
        checkShape = new Path();
        checkSegment = new Path();
        checkMeasure = new PathMeasure();

        outlinePaint = strokePaint(13.0f, accentColor);
        eyePaint = strokePaint(13.0f, accentColor);
        mouthPaint = strokePaint(9.6f, accentColor);
        checkPaint = strokePaint(14.5f, accentColor);

        addFaceCorner(faceOutline, false, false);
        addFaceCorner(faceOutline, true, false);
        addFaceCorner(faceOutline, false, true);
        addFaceCorner(faceOutline, true, true);

        faceAndEyes.addPath(faceOutline);
        faceAndEyes.moveTo(55.98f, 61.53f);
        faceAndEyes.lineTo(55.98f, 80.45f);
        faceAndEyes.moveTo(116.020004f, 61.53f);
        faceAndEyes.lineTo(116.020004f, 80.45f);

        noseAndMouth.moveTo(86.0f, 61.49f);
        noseAndMouth.lineTo(86.0f, 91.72f);
        noseAndMouth.cubicTo(86.0f, 97.85f, 80.75f, 99.56f, 75.06f, 99.56f);
        noseAndMouth.moveTo(61.64f, 118.8f);
        noseAndMouth.cubicTo(78.31f, 132.6f, 93.69f, 132.6f, 110.36f, 118.8f);

        checkShape.moveTo(24.5f, 89.0f);
        checkShape.lineTo(69.5f, 134.0f);
        checkShape.lineTo(147.5f, 38.0f);
        checkMeasure.setPath(checkShape, false);
        checkLength = checkMeasure.getLength();
    }

    private static Paint strokePaint(float width, int color) {
        Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
        paint.setStyle(Paint.Style.STROKE);
        paint.setStrokeCap(Paint.Cap.ROUND);
        paint.setStrokeJoin(Paint.Join.ROUND);
        paint.setStrokeWidth(width);
        paint.setColor(color);
        return paint;
    }

    private static void addFaceCorner(Path path, boolean right, boolean bottom) {
        float startX = right ? 164.95f : 7.05f;
        float startY = bottom ? 116.15f : 55.85f;
        float control1X = right ? 164.95f : 7.05f;
        float control1Y = bottom ? 148.35f : 23.65f;
        float control2X = right ? 148.35f : 23.65f;
        float control2Y = bottom ? 164.95f : 7.05f;
        float endX = right ? 116.15f : 55.85f;
        float endY = bottom ? 164.95f : 7.05f;
        path.moveTo(startX, startY);
        path.cubicTo(control1X, control1Y, control2X, control2Y, endX, endY);
    }

    /** Face outline plus the two short vertical strokes. */
    public void setAccentColor(int color) {
        accentColor = color;
        outlinePaint.setColor(color);
        eyePaint.setColor(color);
        mouthPaint.setColor(color);
        checkPaint.setColor(color);
    }

    /** Color the check mark settles on. */
    public void setCheckColor(int color) {
        checkColor = color;
    }

    /**
     * How far the check mark travels while it fades in, as a fraction of the animation.
     * Default 0.15 (derived from 300 ms alpha / 500 ms scale).
     */
    public void setCheckStrokeFraction(float fraction) {
        checkStrokeFraction = clamp(fraction, 0.03f, 0.4f);
    }

    public int getAccentColor() {
        return accentColor;
    }

    public int getCheckColor() {
        return checkColor;
    }

    /**
     * Draws the glyph.
     *
     * @param canvas     canvas already scaled so the virtual canvas is 172 x 172
     * @param progress   0 = locked face, 1 = completed check
     * @param rotationDeg rotation applied to the check mark
     */
    public void draw(Canvas canvas, float progress, float rotationDeg) {
        float p = clamp(progress, 0.0f, 1.0f);

        if (p <= 0.0f) {
            outlinePaint.setAlpha(255);
            mouthPaint.setAlpha(255);
            canvas.drawPath(faceAndEyes, outlinePaint);
            canvas.drawPath(noseAndMouth, mouthPaint);
            return;
        }

        if (p >= 1.0f) {
            drawCheck(canvas, 1.0f, rotationDeg);
            return;
        }

        // 1. Face outline fades away and shrinks slightly.
        float outlineFade = 1.0f - smoothstep(invLerp(p, 0.22f, 0.64f));
        if (outlineFade > 0.003f) {
            float outlineScale = 1.0f - smoothstep(invLerp(p, 0.0f, 0.6f)) * 0.2f;
            eyePaint.setAlpha(clamp(Math.round(outlineFade * 255.0f), 0, 255));
            int save = canvas.save();
            canvas.scale(outlineScale, outlineScale, CENTER, CENTER);
            canvas.drawPath(faceOutline, eyePaint);
            canvas.restoreToCount(save);
        }

        // 2. The two short vertical strokes collapse toward the center.
        float lineFade = 1.0f - smoothstep(invLerp(p, 0.14f, 0.36f));
        if (lineFade > 0.003f) {
            float t = smoothstep(invLerp(p, 0.0f, 0.36f));
            float halfLength = (1.0f - t) * 9.46f;
            float centerY = 7.505001f * t + 70.99f;
            float leftX = 15.01f * t + 55.98f;
            float rightX = 116.020004f + t * -15.010002f;
            eyePaint.setAlpha(clamp(Math.round(lineFade * 255.0f), 0, 255));
            canvas.drawLine(leftX, centerY - halfLength, leftX, centerY + halfLength, eyePaint);
            canvas.drawLine(rightX, centerY - halfLength, rightX, centerY + halfLength, eyePaint);
        }

        // 3. Nose and mouth fade and shrink.
        float mouthFade = 1.0f - smoothstep(invLerp(p, 0.04f, 0.34f));
        if (mouthFade > 0.003f) {
            float mouthScale = 1.0f - smoothstep(invLerp(p, 0.0f, 0.36f)) * 0.5f;
            mouthPaint.setAlpha(clamp(Math.round(mouthFade * 255.0f), 0, 255));
            int save = canvas.save();
            canvas.scale(mouthScale, mouthScale, CENTER, CENTER);
            canvas.drawPath(noseAndMouth, mouthPaint);
            canvas.restoreToCount(save);
        }

        // 4. Check mark draws itself in.
        drawCheck(canvas, p, rotationDeg);
    }

    private void drawCheck(Canvas canvas, float progress, float rotationDeg) {
        if (progress <= 0.26f) {
            return;
        }

        float segment = smoothstep(invLerp(progress, 0.26f, 0.8f));
        if (segment <= 0.0f) {
            return;
        }

        float alphaProgress = invLerp(progress, 0.26f, checkStrokeFraction + 0.26f);
        float colorProgress = invLerp(progress, 0.26f, 0.8f);
        int argb = mixColor(accentColor, checkColor, colorProgress);
        checkPaint.setColor(argb);
        checkPaint.setAlpha(clamp(Math.round(alphaProgress * Color.alpha(argb)), 0, 255));

        float scale = CHECK_OVERSHOOT.getInterpolation(invLerp(progress, 0.26f, 1.0f)) * 0.4f + 0.6f;

        checkSegment.rewind();
        checkMeasure.getSegment(0.0f, checkLength * segment, checkSegment, true);

        int save = canvas.save();
        canvas.rotate(rotationDeg, CENTER, CENTER);
        canvas.scale(scale, scale, CENTER, CENTER);
        canvas.drawPath(checkSegment, checkPaint);
        canvas.restoreToCount(save);
    }

    private static int mixColor(int from, int to, float t) {
        float f = clamp(t, 0.0f, 1.0f);
        int a = (int) (Color.alpha(from) + (Color.alpha(to) - Color.alpha(from)) * f);
        int r = (int) (Color.red(from) + (Color.red(to) - Color.red(from)) * f);
        int g = (int) (Color.green(from) + (Color.green(to) - Color.green(from)) * f);
        int b = (int) (Color.blue(from) + (Color.blue(to) - Color.blue(from)) * f);
        return Color.argb(a, r, g, b);
    }

    private static float invLerp(float value, float from, float to) {
        return clamp((value - from) / (to - from), 0.0f, 1.0f);
    }

    private static float smoothstep(float value) {
        float f = clamp(value, 0.0f, 1.0f);
        return (3.0f - 2.0f * f) * f * f;
    }

    private static float clamp(float value, float min, float max) {
        return value < min ? min : (value > max ? max : value);
    }

    private static int clamp(int value, int min, int max) {
        return value < min ? min : (value > max ? max : value);
    }

}
