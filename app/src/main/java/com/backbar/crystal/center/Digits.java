// Adapted for LiquidBar from Glass Cover 1.4 under Apache-2.0. See assets/licenses/GlassCover.txt.
package com.backbar.crystal.center;

import android.graphics.*;

/** Stretchable rounded clock digits plus two system-font styles. */
final class Digits {
    static final String[] NAMES = {"Rounded", "Condensed", "Stretch", "Serif", "Light"};

    /** Returns the outline of the time, centred on x = 0 with its top at y = 0. */
    static Path time(String t, int style, float u, int weight, int stretch, Typeface custom) {
        Path out = new Path();
        float h = u * (style == 2 ? 200 : style == 1 ? 130 : 88) * (0.8f + stretch / 100f * (style == 2 ? 1.2f : 0.7f));
        if (style >= 3) {
            Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);
            p.setTypeface(style == Cfg.CUSTOM && custom != null ? custom
                    : Typeface.create(style == 3 ? "serif" : "sans-serif", Typeface.NORMAL));
            boolean variable = p.setFontVariationSettings("'wght' " + (100 + weight * 8));
            p.setTextSize(100);
            Rect zero = new Rect();
            p.getTextBounds("0", 0, 1, zero);
            p.setTextSize(100 * h / Math.max(20, zero.height()));
            float wide = p.measureText(t);
            if (wide > 350 * u) p.setTextSize(p.getTextSize() * 350 * u / wide);
            p.setTextAlign(Paint.Align.CENTER);
            p.getTextPath(t, 0, t.length(), 0, h, out);
            if (!variable && weight > 0) {
                // Static fonts: thicken the outline to follow the Thin-Bold slider.
                p.setStyle(Paint.Style.STROKE);
                p.setStrokeWidth(u * weight * .05f);
                p.setStrokeJoin(Paint.Join.ROUND);
                Path edge = new Path();
                p.getFillPath(out, edge);
                out.op(edge, Path.Op.UNION);
            }
        } else {
            float stroke = u * (6 + weight * (style == 0 ? .2f : .14f));
            float w = u * (style == 0 ? 48 : style == 1 ? 34 : 46) - stroke * .4f;
            float gap = u * 10, colon = stroke + gap;
            float total = 0;
            for (char c : t.toCharArray()) total += c == ':' ? colon : w + stroke + gap;
            float x = -total / 2;
            Paint s = new Paint(Paint.ANTI_ALIAS_FLAG);
            s.setStyle(Paint.Style.STROKE);
            s.setStrokeWidth(stroke);
            s.setStrokeCap(Paint.Cap.ROUND);
            s.setStrokeJoin(Paint.Join.ROUND);
            for (char c : t.toCharArray()) {
                if (c == ':') {
                    out.addCircle(x + colon / 2, h * .32f, stroke * .56f, Path.Direction.CW);
                    out.addCircle(x + colon / 2, h * .70f, stroke * .56f, Path.Direction.CW);
                    x += colon;
                    continue;
                }
                Path line = digit(c - '0', w, h - stroke), fill = new Path();
                s.getFillPath(line, fill);
                fill.offset(x + (stroke + gap) / 2, stroke / 2);
                out.op(fill, Path.Op.UNION);
                x += w + stroke + gap;
            }
        }
        return out;
    }

    private static Path digit(int d, float w, float h) {
        Path p = new Path();
        float r = w / 2, mid = h * .48f;
        switch (d) {
            case 0: p.addRoundRect(0, 0, w, h, r, r, Path.Direction.CW); break;
            case 1: p.moveTo(w * .18f, h * .16f); p.lineTo(w * .68f, 0); p.lineTo(w * .68f, h); break;
            case 2: p.arcTo(0, 0, w, w, 185, 180, true); p.cubicTo(w, w * 1.05f, 0, h - w * .8f, 0, h); p.lineTo(w, h); break;
            case 3: p.arcTo(0, 0, w, mid, 195, 255, true); p.arcTo(0, mid, w, h, 270, 255, false); break;
            case 4: p.moveTo(w * .76f, h); p.lineTo(w * .76f, 0); p.lineTo(0, h * .68f); p.lineTo(w, h * .68f); break;
            case 5: p.moveTo(w * .92f, 0); p.lineTo(w * .12f, 0); p.lineTo(w * .05f, h * .48f);
                p.quadTo(w * .22f, h * .39f, r, h * .39f); p.arcTo(0, h * .39f, w, h, 270, 250, false); break;
            case 6: case 9:
                p.moveTo(w * .9f, h * .05f); p.arcTo(0, 0, w, w, 300, -120, false); p.lineTo(0, h * .7f);
                p.addRoundRect(0, h * .43f, w, h, r, r, Path.Direction.CW);
                if (d == 9) { Matrix m = new Matrix(); m.setRotate(180, w / 2, h / 2); p.transform(m); }
                break;
            case 7: p.moveTo(0, 0); p.lineTo(w, 0); p.lineTo(w * .32f, h); break;
            default:
                p.addRoundRect(w * .06f, 0, w * .94f, mid, r * .88f, r * .88f, Path.Direction.CW);
                p.addRoundRect(0, mid, w, h, r, r, Path.Direction.CW);
        }
        return p;
    }
}
