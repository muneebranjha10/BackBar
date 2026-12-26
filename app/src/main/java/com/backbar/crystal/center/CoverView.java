// Adapted for LiquidBar from Glass Cover 1.4 under Apache-2.0. See assets/licenses/GlassCover.txt.
package com.backbar.crystal.center;

import android.animation.*;
import android.content.Context;
import android.graphics.*;
import android.text.TextPaint;
import android.text.TextUtils;
import android.text.format.DateFormat;
import android.view.*;
import android.view.animation.PathInterpolator;
import java.util.*;

/** The whole cover: glass sheet, wallpaper, clock, notifications. Sizes follow a 390-point wide screen. */
final class CoverView extends View {
    static final class Note {
        String app = "Messages", key, title, text, when;
        Bitmap icon;
        Object open, source;
        boolean clearable;
    }

    interface Host {
        void closed();
        default void closingHome() {}
        default void dismissed() { closed(); }
        void open(Note n);
        void dismiss(Note n);
        void torch();
        void camera();
        default void edit() { }
        default void editDone() { }
    }

    static final int[] COLORS = {0x00FFFFFF, 0xFFFFFFFF, 0xFFA8E0FA, 0xFFF9B5B3, 0xFFFAD9AA, 0xFFD9F4BC};

    Cfg cfg = new Cfg();
    Typeface custom;
    boolean editing;
    private int auto = 0xFFFFFFFF;
    private String outlineKey;
    private Path outline;
    private final RectF clockBox = new RectF();
    private boolean held;
    final List<Note> notes = new ArrayList<>();
    private final Typeface headline = Typeface.create(Typeface.DEFAULT,590,false);
    private final Typeface titleFace = Typeface.create(Typeface.DEFAULT,700,false);
    private boolean opened, exiting;
    private final CenterPolicy.Reveal reveal = new CenterPolicy.Reveal();
    private Host host;
    private final Glass wallGlass = new Glass(), shotGlass = new Glass();
    private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG), bmp = new Paint(Paint.FILTER_BITMAP_FLAG);
    private final TextPaint text = new TextPaint(Paint.ANTI_ALIAS_FLAG);
    private Bitmap wall, wallSoft, shot, shotSoft;
    private float y, wallAlpha, u, scroll, downX, downY, lastY, lastX, swipeX;
    private boolean closing, sourcesDirty = true;
    private int drag;              // 0 none, 1 sheet, 2 list, 3 card
    private Note touched;
    private ValueAnimator anim;
    private VelocityTracker velocity;

    private final Runnable longPress = () -> {
        held = true;
        editing = true;
        performHapticFeedback(HapticFeedbackConstants.LONG_PRESS);
        host.edit();
        invalidate();
    };

    CoverView(Context c, Host h) {
        super(c);
        host = h;
        setFocusableInTouchMode(true);
    }

    void images(Bitmap wallpaper, Bitmap screenshot) {
        wall = wallpaper != null ? wallpaper : fallback();
        shot = screenshot;
        wallSoft = Glass.blur(wall);
        shotSoft = shot == null ? null : Glass.blur(shot);
        Bitmap one = Bitmap.createScaledBitmap(wallSoft, 1, 1, true);
        float[] hsv = new float[3];
        Color.colorToHSV(one.getPixel(0, 0), hsv);
        auto = Color.HSVToColor(new float[]{hsv[0], Math.min(.45f, hsv[1]), 1f});
        sourcesDirty = true;
        invalidate();
    }

    @Override protected void onDetachedFromWindow() {
        removeCallbacks(longPress);
        if (anim != null) { anim.removeAllListeners(); anim.cancel(); anim = null; }
        if (velocity != null) { velocity.recycle(); velocity = null; }
        notes.clear();
        super.onDetachedFromWindow();
    }

    @Override protected void onSizeChanged(int w, int h, int ow, int oh) { sourcesDirty = true; }

    static Bitmap fallback() {
        Bitmap b = Bitmap.createBitmap(390, 844, Bitmap.Config.ARGB_8888);
        Canvas c = new Canvas(b);
        Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);
        p.setShader(new LinearGradient(0, 0, 390, 844, 0xFFA9C6CC, 0xFF0D1C6B, Shader.TileMode.CLAMP));
        c.drawPaint(p);
        p.setShader(new LinearGradient(130, 0, 390, 440, 0xFF17307E, 0xFF6F8FE0, Shader.TileMode.CLAMP));
        c.drawOval(125, -90, 385, 450, p);
        p.setShader(new LinearGradient(0, 270, 300, 800, 0xFFB7E8DF, 0xFF2D7C9C, Shader.TileMode.CLAMP));
        c.drawOval(-240, 260, 320, 830, p);
        return b;
    }

    boolean busy() { return velocity != null; }

    /** Finger position while the sheet is being pulled from the status bar. */
    void pull(float bottom) {
        if (anim != null) anim.cancel();
        closing = false;
        y = Math.max(0, Math.min(bottom, getHeight() > 0 ? getHeight() : bottom));
        invalidate();
    }

    void release(float vy) {
        boolean open = CenterPolicy.open(false,y/getHeight(),vy,false);
        settle(open, vy);
    }

    void showOpen() {
        closing = true;
        wallAlpha = 1;
        post(() -> { y = getHeight(); invalidate(); });
    }

    void settle(boolean open, float vy) {
        if (exiting) return;
        if (anim != null) anim.cancel();
        if (!open && opened && !exiting) {
            exiting = true;
            host.closingHome();
        }
        float target = open ? getHeight() : 0;
        anim = ValueAnimator.ofFloat(y, target);
        anim.setDuration(CenterPolicy.duration(cfg.speed,vy));
        anim.setInterpolator(open ? new PathInterpolator(.2f,.9f,.2f,1f)
                : new PathInterpolator(.26f,.12f,.20f,1f));
        anim.addUpdateListener(a -> { y = (float) a.getAnimatedValue(); invalidate(); });
        anim.addListener(new AnimatorListenerAdapter() {
            boolean cancelled;
            @Override public void onAnimationCancel(Animator a) { cancelled = true; }
            @Override public void onAnimationEnd(Animator a) {
                if (cancelled) return;
                if (!open) {
                    if (reveal.dismiss()) host.dismissed(); else host.closed();
                    return;
                }
                opened = true;
                reveal.opened();
                if (wallAlpha >= 1) { closing = true; return; }
                anim = ValueAnimator.ofFloat(wallAlpha, 1);
                anim.setDuration(260);
                anim.addUpdateListener(v -> { wallAlpha = (float) v.getAnimatedValue(); invalidate(); });
                anim.addListener(new AnimatorListenerAdapter() {
                    @Override public void onAnimationEnd(Animator x) { closing = true; }
                });
                anim.start();
            }
        });
        anim.start();
    }

    private static float clamp(float v) { return Math.max(0, Math.min(1, v)); }

    private float listHeight() { return Math.max(1, notes.size()) * 80 * u + 44 * u; }

    private float listTop(float h) {
        float bottomSpace = (cfg.buttons ? 130 : 40) * u;
        float min = Math.max(330 * u, 135 * u + (cfg.style == 2 ? 200 : cfg.style == 1 ? 130 : 88)
                * u * (.8f + cfg.height / 100f * (cfg.style == 2 ? 1.2f : .7f)));
        min = Math.min(min,h - bottomSpace - 124*u);
        if (cfg.underClock) return min - (h - y);
        float top = Math.max(min, h - bottomSpace - listHeight());
        return top - (h - y);
    }

    @Override protected void onDraw(Canvas c) {
        int save = c.save();
        try { render(c); }
        catch (RuntimeException failure) { post(host::closed); }
        finally { c.restoreToCount(save); }
    }
    private void render(Canvas c) {
        int w = getWidth(), h = getHeight();
        if (w == 0 || wall == null) return;
        u = w / 390f;
        if (sourcesDirty) {
            wallGlass.source(wall, wallSoft, w, h);
            if (shot != null) shotGlass.source(shot, shotSoft, w, h);
            sourcesDirty = false;
        }
        float p = clamp(y / h);
        c.drawColor(Color.argb((int) (90 * clamp(p * 2)), 0, 0, 0));
        if (y <= 1) return;

        float rad = CenterPolicy.corners(y,h,u);
        RectF sheet = new RectF(0, -rad - 4, w, y);
        float power = cfg.refraction * u * .48f;
        int tint = Color.argb(Math.round(cfg.tint * 1.55f), 35, 40, 49);
        if (wallAlpha < 1) {
            if (shot != null) shotGlass.draw(c, sheet, rad, 29 * u, power, .76f, tint, 1);
            else { paint.setShader(null); paint.setColor(0x39232A36); c.drawRoundRect(sheet, rad, rad, paint); wallGlass.draw(c,sheet,rad,29*u,power,.82f,tint,.68f); }
        }
        if (wallAlpha > 0) {
            wallGlass.draw(c, sheet, rad, 29 * u, power, .14f, 0x12060A12, wallAlpha);
        }

        c.save();
        Path clip = new Path();
        clip.addRoundRect(sheet, rad, rad, Path.Direction.CW);
        c.clipPath(clip);
        float enter = closing ? 1 : clamp((p - .45f) / .5f);
        float clockShift = closing ? y - h : -(1 - enter) * 190 * u;
        if (enter > 0) drawClock(c, w, clockShift, enter);
        drawList(c, w, h);
        if (cfg.buttons && wallAlpha > 0) drawButtons(c, w, wallAlpha);
        paint.setShader(null);
        paint.setColor(0xFFFFFFFF);
        c.drawRoundRect(w / 2f - 67 * u, y - 13 * u, w / 2f + 67 * u, y - 8 * u, 3 * u, 3 * u, paint);
        c.restore();
    }

    private void drawClock(Canvas c, int w, float shift, float alpha) {
        Calendar now = Calendar.getInstance();
        String t = DateFormat.format(DateFormat.is24HourFormat(getContext()) ? "HH:mm" : "h:mm", now).toString();
        String date = new java.text.SimpleDateFormat("EEE MMM d", Locale.getDefault()).format(now.getTime());
        int base = cfg.color == 6 ? auto : COLORS[Math.max(0, Math.min(cfg.color, COLORS.length - 1))];
        boolean glass = cfg.color == 0;
        text.setTypeface(headline);
        text.setLetterSpacing(-.015f);
        text.setTextAlign(Paint.Align.CENTER);
        text.setTextSize(22 * u);
        text.setColor(Color.argb((int) (230 * alpha), 235, 248, 255));
        if (cfg.date) c.drawText(date, w / 2f, 92 * u + shift, text);

        String key = t + "/" + w + "/" + cfg.style + "/" + cfg.weight + "/" + cfg.height + "/" + System.identityHashCode(custom);
        if (outline == null || !key.equals(outlineKey)) {
            outline = Digits.time(t, cfg.style, u, cfg.weight, cfg.height, custom);
            outlineKey = key;
        }
        Path path = new Path();
        outline.offset(w / 2f, 106 * u + shift,path);
        RectF b = new RectF();
        path.computeBounds(b, true);
        clockBox.set(b);
        clockBox.inset(-18 * u, -18 * u);
        if (editing) {
            paint.setShader(null);
            paint.setStyle(Paint.Style.STROKE);
            paint.setStrokeWidth(1.5f * u);
            paint.setColor(0x99FFFFFF);
            c.drawRoundRect(clockBox, 20 * u, 20 * u, paint);
            paint.setStyle(Paint.Style.FILL);
        }
        if (glass) {
            c.save();
            c.clipPath(path);
            wallGlass.draw(c, b, 0, 1, 0, .55f, 0x70E6F2FF, alpha);
            c.restore();
        } else {
            paint.setShader(null);
            paint.setColor(base);
            paint.setAlpha((int) (225 * alpha));
            if (cfg.color == 7) paint.setShader(new LinearGradient(b.left, b.top, b.right, b.bottom, 0xFF9BF0D0, 0xFFF4B4E8, Shader.TileMode.CLAMP));
            c.drawPath(path, paint);
        }
        paint.setStyle(Paint.Style.STROKE);
        paint.setStrokeWidth(1.4f * u);
        paint.setColor(0xFFFFFFFF);
        paint.setShader(new LinearGradient(b.left, b.top, b.right, b.bottom,
                new int[]{0xF0FFFFFF, 0x30FFFFFF, 0xB0FFFFFF}, null, Shader.TileMode.CLAMP));
        paint.setAlpha((int) (255 * alpha));
        c.drawPath(path, paint);
        paint.setShader(null);
        paint.setStyle(Paint.Style.FILL);
    }

    private void label(Canvas c, String s, float x, float yy, float size, boolean bold, float max, Paint.Align align, int color) {
        text.setTypeface(size >= 22 ? titleFace : bold ? headline : Typeface.DEFAULT);
        text.setLetterSpacing(size >= 22 ? -.012f : size >= 15 ? -.016f : 0f);
        text.setTextSize(size * u);
        text.setTextAlign(align);
        text.setColor(color);
        c.drawText(TextUtils.ellipsize(s == null ? "" : s.replace('\n', ' '), text, max, TextUtils.TruncateAt.END).toString(), x, yy, text);
    }

    private float maxScroll() {
        return Math.max(0, listHeight() - (getHeight() - listTop(getHeight()) - (cfg.buttons ? 110 : 30)*u));
    }

    private void drawList(Canvas c, int w, int h) {
        float top = listTop(h);
        if (closing && y >= h) scroll = Math.min(scroll,maxScroll());
        label(c, "Notification Center", 24 * u, top + 24 * u, 22, false, w, Paint.Align.LEFT, 0xFFFFFFFF);
        RectF x = new RectF(w - 46 * u, top + 2 * u, w - 16 * u, top + 32 * u);
        wallOrShot(c, x, 15 * u);
        label(c, "\u2715", x.centerX(), x.centerY() + 5 * u, 14, true, w, Paint.Align.CENTER, 0xFFFFFFFF);
        c.save();
        c.clipRect(0, top + 40 * u, w, Math.max(top + 40 * u, y - 20 * u - (cfg.buttons ? 90 * u : 0)));
        float cy = top + 44 * u - scroll;
        if (notes.isEmpty()) label(c, "No Notifications", w / 2f, cy + 40 * u, 15, false, w, Paint.Align.CENTER, 0xCCFFFFFF);
        for (Note n : notes) {
            float dx = n == touched && drag == 3 ? swipeX : 0;
            RectF r = new RectF(12 * u + dx, cy, w - 12 * u + dx, cy + 72 * u);
            wallOrShot(c, r, 24 * u);
            if (n.icon != null) c.drawBitmap(n.icon, null, new RectF(r.left + 14 * u, cy + 17 * u, r.left + 52 * u, cy + 55 * u), bmp);
            float tx = r.left + 64 * u;
            label(c, cfg.previews ? n.title : n.app, tx, cy + 29 * u, 15, true, r.right - tx - 70 * u, Paint.Align.LEFT, 0xFFFFFFFF);
            label(c, n.when, r.right - 16 * u, cy + 29 * u, 12, false, 60 * u, Paint.Align.RIGHT, 0xB0FFFFFF);
            label(c, cfg.previews ? n.text : "Notification", tx, cy + 51 * u, 14, false, r.right - tx - 16 * u, Paint.Align.LEFT, 0xE6FFFFFF);
            cy += 80 * u;
        }
        c.restore();
    }

    private void wallOrShot(Canvas c, RectF r, float rad) {
        if (shot != null && wallAlpha < 1)
            shotGlass.draw(c,r,rad,14*u,cfg.refraction*u*.26f,.83f,0x38FFFFFF,1);
        wallGlass.draw(c,r,rad,14*u,cfg.refraction*u*.26f,.83f,0x38FFFFFF,shot==null ? 1 : wallAlpha);
    }

    private void drawButtons(Canvas c, int w, float alpha) {
        for (int i = 0; i < 2; i++) {
            float cx = i == 0 ? 75 * u : w - 75 * u, cy = y - 77 * u;
            wallGlass.draw(c, new RectF(cx - 29 * u, cy - 29 * u, cx + 29 * u, cy + 29 * u), 29 * u, 12 * u, 14 * u, .8f, 0x22000000, alpha);
            paint.setShader(null);
            paint.setColor(0xFFFFFFFF);
            if (i == 0) {
                c.drawRoundRect(cx - 7 * u, cy - 14 * u, cx + 7 * u, cy - 7 * u, 2 * u, 2 * u, paint);
                c.drawRoundRect(cx - 4 * u, cy - 6 * u, cx + 4 * u, cy + 14 * u, 2 * u, 2 * u, paint);
            } else {
                c.drawRoundRect(cx - 14 * u, cy - 8 * u, cx + 14 * u, cy + 11 * u, 4 * u, 4 * u, paint);
                c.drawRoundRect(cx - 6 * u, cy - 12 * u, cx + 6 * u, cy - 6 * u, 2 * u, 2 * u, paint);
                paint.setColor(0xFF33415C);
                c.drawCircle(cx, cy + 1.5f * u, 6 * u, paint);
                paint.setColor(0xFFFFFFFF);
                c.drawCircle(cx, cy + 1.5f * u, 3.5f * u, paint);
            }
        }
    }

    private Note noteAt(float py) {
        float cy = listTop(getHeight()) + 44 * u - scroll;
        for (Note n : notes) {
            if (py > y - (cfg.buttons ? 110 : 20)*u) return null;
            if (py >= cy && py < cy + 72 * u) return n;
            cy += 80 * u;
        }
        return null;
    }

    @Override public boolean performClick() {
        super.performClick();
        return true;
    }

    @Override public boolean onTouchEvent(MotionEvent e) {
        if (!isEnabled()) return false;
        if (exiting) return true;
        float x = e.getX(), py = e.getY();
        int a = e.getActionMasked();
        if (a == MotionEvent.ACTION_DOWN) {
            held = false;
            if (!editing && clockBox.contains(x, py)) postDelayed(longPress, 3000);
        }
        if (a == MotionEvent.ACTION_UP || a == MotionEvent.ACTION_CANCEL
                || (a == MotionEvent.ACTION_MOVE && Math.hypot(x - downX, py - downY) > 10 * u)) removeCallbacks(longPress);
        if (a == MotionEvent.ACTION_CANCEL || a == MotionEvent.ACTION_POINTER_DOWN) {
            removeCallbacks(longPress);
            if (velocity != null) velocity.recycle();
            velocity = null; held = true; drag = 0; swipeX = 0; touched = null;
            settle(true, 0);
            return true;
        }
        if (held) return true;
        if (editing) {
            if (a == MotionEvent.ACTION_UP) {
                editing = false;
                host.editDone();
                invalidate();
            }
            return true;
        }
        if (velocity == null) velocity = VelocityTracker.obtain();
        velocity.addMovement(e);
        switch (e.getActionMasked()) {
            case MotionEvent.ACTION_DOWN:
                if (anim != null && anim.isRunning()) { held = true; removeCallbacks(longPress); velocity.recycle(); velocity = null; return true; }
                closing = true;
                wallAlpha = 1;
                y = getHeight();
                downX = lastX = x; downY = lastY = py;
                drag = 0; swipeX = 0;
                touched = py > listTop(getHeight()) + 40 * u ? noteAt(py) : null;
                break;
            case MotionEvent.ACTION_MOVE: {
                float dx = x - downX, dy = py - downY, slop = 8 * u;
                if (drag == 0 && Math.hypot(dx, dy) > slop) {
                    float room = listHeight() - (getHeight() - listTop(getHeight()) - (cfg.buttons ? 110 : 30) * u);
                    if (touched != null && Math.abs(dx) > Math.abs(dy)) drag = 3;
                    else if (touched != null && room > 0 && (dy < 0 ? scroll < room : scroll > 0)) drag = 2;
                    else drag = 1;
                }
                if (drag == 1) y = Math.min(getHeight(), getHeight() + dy);
                if (drag == 2) scroll = Math.max(0, Math.min(scroll - (py - lastY), maxScroll()));
                if (drag == 3) swipeX = dx;
                lastX = x; lastY = py;
                invalidate();
                break;
            }
            case MotionEvent.ACTION_UP:
            case MotionEvent.ACTION_CANCEL: {
                velocity.computeCurrentVelocity(1000);
                float vy = velocity.getYVelocity();
                velocity.recycle();
                velocity = null;
                if (drag == 1) settle(CenterPolicy.open(true,y/getHeight(),vy,false), vy);
                else if (drag == 3 && touched.clearable && Math.abs(swipeX) > getWidth() * .35f) {
                    host.dismiss(touched);
                    notes.remove(touched);
                } else if (drag == 0 && e.getActionMasked() == MotionEvent.ACTION_UP) { performClick(); tap(x, py); }
                drag = 0; swipeX = 0;
                invalidate();
                break;
            }
        }
        return true;
    }

    private void tap(float x, float py) {
        float top = listTop(getHeight()), by = y - 77 * u;
        if (x > getWidth() - 56 * u && py > top - 6 * u && py < top + 40 * u) {
            for (Note n : new ArrayList<>(notes)) if (n.clearable) { host.dismiss(n); notes.remove(n); }
        } else if (cfg.buttons && Math.hypot(x - 75 * u, py - by) < 36 * u) host.torch();
        else if (cfg.buttons && Math.hypot(x - (getWidth() - 75 * u), py - by) < 36 * u) host.camera();
        else if (touched != null) host.open(touched);
    }

    @Override public boolean dispatchKeyEvent(KeyEvent e) {
        if (e.getKeyCode() == KeyEvent.KEYCODE_BACK) {
            if (e.getAction() == KeyEvent.ACTION_UP) { closing = true; settle(false, 0); }
            return true;
        }
        return super.dispatchKeyEvent(e);
    }
}
