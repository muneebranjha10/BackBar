// Adapted for LiquidBar from Glass Cover 1.4 under Apache-2.0. See assets/licenses/GlassCover.txt.
package com.backbar.crystal.center;

import android.content.Context;
import android.graphics.*;
import android.graphics.drawable.GradientDrawable;
import android.view.*;
import android.widget.*;

/** Clock editor: "Font & color" and "Style" tabs. Used in the cover and in the app. */
final class Editor extends LinearLayout {
    interface Listener {
        void change(String key, Object value);
        void pick(boolean image);
    }

    private interface Art { void draw(Canvas c, float s, Paint p); }

    private Cfg cfg;
    private final Listener listener;
    private final float dp;
    private int tab;

    Editor(Context c, Cfg cfg, Listener l) {
        super(c);
        this.cfg = cfg;
        listener = l;
        dp = c.getResources().getDisplayMetrics().density;
        setOrientation(VERTICAL);
        GradientDrawable bg = new GradientDrawable();
        bg.setColor(0xF2262A24);
        bg.setCornerRadius(32 * dp);
        setBackground(bg);
        setPadding(px(12), px(12), px(12), px(16));
        build();
    }

    void update(Cfg c) { cfg = c; build(); }

    private int px(float v) { return (int) (v * dp); }

    private void set(String key, int v) { listener.change(key, v); }

    private void build() {
        removeAllViews();
        LinearLayout tabs = new LinearLayout(getContext());
        String[] names = {"Font & color", "Style"};
        for (int i = 0; i < 2; i++) {
            final int index = i;
            TextView t = label(names[i], 16);
            t.setGravity(Gravity.CENTER);
            t.setPadding(0, px(10), 0, px(10));
            if (i == tab) t.setBackground(pill(0x22FFFFFF));
            t.setOnClickListener(v -> { tab = index; build(); });
            tabs.addView(t, new LayoutParams(0, -2, 1));
        }
        addView(tabs);
        line();
        if (tab == 0) fonts();
        else style();
    }

    private void fonts() {
        LinearLayout row = row();
        for (int i = 0; i < Digits.NAMES.length; i++) {
            final int style = i;
            circle(row, 64, cfg.style == i, 0x18FFFFFF, (c, s, p) -> twelve(c, s, p, style, null), v -> set("style", style));
        }
        for (String name : cfg.fonts) {
            Typeface face = Store.font(getContext(), name);
            if (face == null) continue;
            circle(row, 64, cfg.style == Cfg.CUSTOM && cfg.font.equals(name), 0x18FFFFFF,
                    (c, s, p) -> twelve(c, s, p, Cfg.CUSTOM, face), v -> {
                        listener.change("font", name);
                        set("style", Cfg.CUSTOM);
                    });
        }
        circle(row, 64, false, 0x18FFFFFF, (c, s, p) -> {
            p.setTextSize(s * .28f);
            p.setTextAlign(Paint.Align.CENTER);
            c.drawText("+ TTF", s / 2, s * .6f, p);
        }, v -> listener.pick(false));

        slider(cfg.weight, "weight");
        LinearLayout ends = new LinearLayout(getContext());
        ends.addView(label("Thin", 13), new LayoutParams(0, -2, 1));
        ends.addView(label("Bold", 13));
        addView(ends);
        line();

        LinearLayout colors = row();
        for (int id : new int[]{0, 6, 1, 2, 3, 4, 5, 7}) {
            int fill = id == 0 ? 0xFFA0A0A4 : id == 6 ? 0xFF92E31F : id == 7 ? 0 : CoverView.COLORS[id];
            circle(colors, 42, false, fill, (c, s, p) -> {
                if (id == 7) {
                    p.setShader(new LinearGradient(0, 0, s, s, 0xFF9BF0D0, 0xFFF4B4E8, Shader.TileMode.CLAMP));
                    c.drawCircle(s / 2, s / 2, s / 2, p);
                    p.setShader(null);
                }
                if (id == 0) {
                    Path drop = new Path();
                    drop.moveTo(s / 2, s * .24f);
                    drop.cubicTo(s * .8f, s * .58f, s * .72f, s * .74f, s / 2, s * .74f);
                    drop.cubicTo(s * .28f, s * .74f, s * .2f, s * .58f, s / 2, s * .24f);
                    c.drawPath(drop, p);
                }
                if (id == 6) {
                    p.setColor(0xFF3C4A20);
                    p.setTextAlign(Paint.Align.CENTER);
                    p.setFakeBoldText(true);
                    p.setTextSize(s * .48f);
                    c.drawText("A", s / 2, s * .67f, p);
                }
                if (cfg.color == id) {
                    p.setColor(0xFF555555);
                    p.setStyle(Paint.Style.STROKE);
                    p.setStrokeWidth(s * .07f);
                    c.drawCircle(s / 2, s / 2, s * .45f, p);
                    p.setStyle(Paint.Style.FILL);
                }
            }, v -> set("color", id));
        }
    }

    private void style() {
        addView(label("Clock height", 13));
        slider(cfg.height, "height");
        addView(label("Refraction", 13));
        slider(cfg.refraction, "refraction");
        toggle("Show date", "date", cfg.date);
        toggle("Message previews", "previews", cfg.previews);
        toggle("Messages under the clock", "underClock", cfg.underClock);
        toggle("Flashlight and camera", "buttons", cfg.buttons);
        addView(label("Uses the lock screen photo you added in LiquidBar.", 13));
    }

    private void twelve(Canvas c, float s, Paint p, int style, Typeface face) {
        Path path = Digits.time("12", style, s / 150f, cfg.weight, 0, face);
        RectF b = new RectF();
        path.computeBounds(b, true);
        float k = Math.min(s * .6f / b.width(), s * .5f / b.height());
        Matrix m = new Matrix();
        m.setTranslate(-b.centerX(), -b.centerY());
        m.postScale(k, k);
        m.postTranslate(s / 2, s / 2);
        path.transform(m);
        c.drawPath(path, p);
    }

    private LinearLayout row() {
        HorizontalScrollView h = new HorizontalScrollView(getContext());
        h.setHorizontalScrollBarEnabled(false);
        LinearLayout row = new LinearLayout(getContext());
        row.setPadding(0, px(10), 0, px(10));
        h.addView(row);
        addView(h);
        return row;
    }

    private void circle(LinearLayout row, int size, boolean selected, int fill, Art art, OnClickListener click) {
        View v = new View(getContext()) {
            @Override protected void onDraw(Canvas c) {
                Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);
                float s = getWidth();
                p.setColor(fill);
                c.drawCircle(s / 2, s / 2, s / 2, p);
                if (selected) {
                    p.setColor(0xFFFFFFFF);
                    p.setStyle(Paint.Style.STROKE);
                    p.setStrokeWidth(2 * dp);
                    c.drawCircle(s / 2, s / 2, s / 2 - dp, p);
                    p.setStyle(Paint.Style.FILL);
                }
                p.setColor(0xFFFFFFFF);
                art.draw(c, s, p);
            }
        };
        v.setOnClickListener(click);
        LayoutParams lp = new LayoutParams(px(size), px(size));
        lp.rightMargin = px(10);
        row.addView(v, lp);
    }

    private void slider(int value, String key) {
        View v = new View(getContext()) {
            int now = value;
            @Override protected void onDraw(Canvas c) {
                Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);
                float h = getHeight(), r = h * .3f, x = h / 2 + (getWidth() - h) * now / 100f;
                p.setColor(0x22FFFFFF);
                c.drawRoundRect(0, h / 2 - r, getWidth(), h / 2 + r, r, r, p);
                p.setColor(0xFF666666);
                c.drawCircle(x, h / 2, h * .42f, p);
                p.setColor(0xFF000000);
                c.drawCircle(x, h / 2, h * .33f, p);
            }
            @Override public boolean onTouchEvent(MotionEvent e) {
                getParent().requestDisallowInterceptTouchEvent(true);
                float h = getHeight();
                now = Math.round(100 * Math.max(0, Math.min(1, (e.getX() - h / 2) / (getWidth() - h))));
                invalidate();
                if (e.getActionMasked() == MotionEvent.ACTION_UP) set(key, now);
                return true;
            }
        };
        addView(v, new LayoutParams(-1, px(38)));
    }

    private void toggle(String name, String key, boolean on) {
        TextView t = label((on ? "\u25CF  " : "\u25CB  ") + name, 15);
        t.setPadding(0, px(8), 0, px(8));
        t.setOnClickListener(v -> listener.change(key, !on));
        addView(t);
    }

    private TextView label(String s, int size) {
        TextView t = new TextView(getContext());
        t.setText(s);
        t.setTextSize(size);
        t.setTextColor(0xFFF2F2F2);
        return t;
    }

    private void line() {
        View v = new View(getContext());
        v.setBackgroundColor(0x22FFFFFF);
        LayoutParams lp = new LayoutParams(-1, Math.max(1, px(1)));
        lp.setMargins(0, px(10), 0, px(6));
        addView(v, lp);
    }

    private GradientDrawable pill(int color) {
        GradientDrawable d = new GradientDrawable();
        d.setColor(color);
        d.setCornerRadius(40 * dp);
        return d;
    }
}
