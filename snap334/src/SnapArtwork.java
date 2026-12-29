import android.graphics.*;
import android.view.*;
import android.widget.TextView;

/** Cached paths in a 24-unit square. No second pill or selection background is drawn here. */
final class SnapArtwork {
    private final View[] cells = new View[6];
    private final int[] types = new int[6];
    private final String[] badges = new String[6];
    private final Paint icon = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint text = new Paint(Paint.ANTI_ALIAS_FLAG | Paint.SUBPIXEL_TEXT_FLAG);
    private final Path map = new Path(), bubble = new Path(), camera = new Path(),
            shoulders = new Path(), spotlight = new Path();
    private int count;
    private static final String DOT = "";

    SnapArtwork() {
        icon.setStrokeCap(Paint.Cap.ROUND);
        icon.setStrokeJoin(Paint.Join.ROUND);
        text.setTextAlign(Paint.Align.CENTER);
        text.setTypeface(Typeface.create("sans-serif-medium", Typeface.NORMAL));
        map.moveTo(12, 22);
        map.cubicTo(11, 22, 4, 14.7f, 4, 10);
        map.cubicTo(4, -.4f, 20, -.4f, 20, 10);
        map.cubicTo(20, 14.7f, 13, 22, 12, 22);
        map.close();
        map.addCircle(12, 10, 2.9f, Path.Direction.CW);
        map.setFillType(Path.FillType.EVEN_ODD);
        bubble.moveTo(6, 3.4f);
        bubble.lineTo(18, 3.4f);
        bubble.quadTo(21, 3.4f, 21, 6.5f);
        bubble.lineTo(21, 20.7f);
        bubble.quadTo(21, 22, 20, 21.2f);
        bubble.lineTo(15.2f, 17.7f);
        bubble.lineTo(6, 17.7f);
        bubble.quadTo(3, 17.7f, 3, 14.7f);
        bubble.lineTo(3, 6.5f);
        bubble.quadTo(3, 3.4f, 6, 3.4f);
        bubble.close();
        camera.moveTo(5.4f, 6);
        camera.cubicTo(8, 6, 7, 3.3f, 10, 3.3f);
        camera.lineTo(14, 3.3f);
        camera.cubicTo(17, 3.3f, 16, 6, 18.6f, 6);
        camera.quadTo(22.5f, 6, 22.5f, 10);
        camera.lineTo(22.5f, 17);
        camera.quadTo(22.5f, 21, 18.5f, 21);
        camera.lineTo(5.5f, 21);
        camera.quadTo(1.5f, 21, 1.5f, 17);
        camera.lineTo(1.5f, 10);
        camera.quadTo(1.5f, 6, 5.4f, 6);
        camera.close();
        camera.addCircle(12, 13, 4.4f, Path.Direction.CW);
        camera.setFillType(Path.FillType.EVEN_ODD);
        shoulders.moveTo(1.1f, 18.9f);
        shoulders.cubicTo(1.8f, 13.9f, 6.6f, 12.4f, 9.7f, 14.5f);
        shoulders.moveTo(9, 20.6f);
        shoulders.cubicTo(10, 12.2f, 21.8f, 12.2f, 22.9f, 20.6f);
        spotlight.moveTo(5, 4.3f);
        spotlight.quadTo(5, 1.7f, 7.2f, 3.1f);
        spotlight.lineTo(20, 10.7f);
        spotlight.quadTo(22.2f, 12, 20, 13.3f);
        spotlight.lineTo(7.2f, 20.9f);
        spotlight.quadTo(5, 22.3f, 5, 19.7f);
        spotlight.close();
    }

    void clear() {
        for (int i = 0; i < count; i++) {
            cells[i] = null;
            badges[i] = null;
            types[i] = 0;
        }
        count = 0;
    }
    boolean attached() {
        if (count == 0) return false;
        for (int i = 0; i < count; i++)
            if (cells[i] == null || !cells[i].isAttachedToWindow() || !cells[i].isShown()) return false;
        return true;
    }
    void update(SnapRow row) {
        clear();
        count = row.count;
        for (int i = 0; i < count; i++) {
            View cell = cells[i] = row.cells[i];
            types[i] = SlotMetrics.kind(row.kind[i], i, count);
            if (cell != null) {
                budget = 30;
                badges[i] = badge(cell, 0, cell.getResources().getDisplayMetrics().density);
            }
        }
    }

    // Look only inside a validated navigation cell. A count never affects the slot center.
    private int budget;
    private String badge(View v, int depth, float dp) {
        if (--budget < 0 || depth > 5 || v.getVisibility() != View.VISIBLE || v.getAlpha() < .01f) return null;
        if (v instanceof TextView) {
            CharSequence s = ((TextView)v).getText();
            if (SlotMetrics.countText(s)) return s.toString();
        }
        String result = null;
        if (v instanceof ViewGroup) {
            ViewGroup g = (ViewGroup)v;
            for (int i = 0; i < g.getChildCount() && budget > 0; i++) {
                String child = badge(g.getChildAt(i), depth + 1, dp);
                if (child != null && child.length() > 0) return child;
                if (child != null) result = DOT;
            }
        }
        if (depth > 0 && v.getWidth() > 0 && v.getHeight() > 0 && v.getHeight() <= 16 * dp
                && v.getWidth() <= 26 * dp) {
            String name = v.getClass().getSimpleName();
            if (name.contains("Badge") || name.contains("Unread") || name.contains("Dot")
                    || (v.getBackground() != null && v.getWidth() <= 12 * dp
                        && Math.abs(v.getWidth() - v.getHeight()) <= 2 * dp)) result = DOT;
        }
        return result;
    }

    void slot(Canvas c, int i, float x, float middle, float px, float width, boolean selected,
              boolean dark, float label, float sp, float top, int accent) {
        if (i < 0 || i >= count || width <= 0 || px <= 0) return;
        int kind = types[i];
        float y = middle - label * Math.min(middle * .24f, sp * .63f);
        int ink = dark ? 0xfffafbff : 0xff16171b;
        int active = (accent >>> 24) != 0 ? accent : 0xff00cdb5;
        // A custom single-view tab may include its own count or animated image.
        // Render only that cell, never the row or its background.
        View v = cells[i];
        boolean atomic = v != null && (!(v instanceof ViewGroup) || ((ViewGroup)v).getChildCount() == 0);
        boolean nativeIcon = kind == 0 || (atomic && badges[i] == null && (kind == 2 || kind == 5));
        boolean drawn = nativeIcon && nativeCell(c, v, x, y, px, width);
        if (!drawn) {
            int save = c.save();
            try {
                c.translate(x, y);
                c.scale(px / 24f, px / 24f);
                c.translate(-12, -12);
                icon.setColor(selected ? active : ink);
                icon.setStrokeWidth(selected ? 2.1f : 1.85f);
                icon.setStyle(selected || kind == 3 ? Paint.Style.FILL : Paint.Style.STROKE);
                switch (kind) {
                    case 1: c.drawPath(map, icon); break;
                    case 2: c.drawPath(bubble, icon); break;
                    case 3: c.drawPath(camera, icon); break;
                    case 4:
                        c.drawCircle(6.4f, 8.2f, 3.05f, icon);
                        c.drawCircle(16, 7.5f, 3.65f, icon);
                        icon.setStyle(Paint.Style.STROKE);
                        c.drawPath(shoulders, icon);
                        break;
                    case 5: c.drawPath(spotlight, icon); break;
                    default: c.drawCircle(12, 12, 4, icon);
                }
            } finally { c.restoreToCount(save); }
            if (badges[i] != null) drawBadge(c, badges[i], x, y, px, width, top, dark);
        }
        if (label > .02f && kind > 0 && sp > 0) {
            String name = SnapRow.NAMES[kind - 1];
            text.setTextSize(Math.min(sp, middle * .42f));
            float measured = text.measureText(name);
            if (measured > width * .89f) text.setTextSize(text.getTextSize() * width * .89f / measured);
            text.setColor(selected ? active : ink);
            text.setAlpha(Math.round(255 * Math.min(1, label)));
            c.drawText(name, x, Math.min(1.79f * middle - text.descent(), middle + .64f * middle), text);
        }
    }

    private boolean nativeCell(Canvas c, View v, float x, float y, float px, float width) {
        if (v == null || v.getHeight() <= 0 || v.getWidth() <= 0 || v.getBackground() != null) return false;
        float scale = Math.min(px * 1.45f / v.getHeight(), width * .90f / v.getWidth());
        int save = c.save();
        try {
            c.translate(x, y);
            c.scale(scale, scale);
            c.translate(-.5f * v.getWidth(), -.5f * v.getHeight());
            v.draw(c);
            return true;
        } catch (RuntimeException unavailable) {
            return false;
        } finally { c.restoreToCount(save); }
    }

    private void drawBadge(Canvas c, String value, float x, float y, float px, float slot, float top, boolean dark) {
        boolean dot = value.isEmpty();
        float radius = px * (dot ? .135f : .235f);
        text.setTextSize(px * .315f);
        float w = dot ? radius : Math.min(slot * .31f, Math.max(radius, .5f * text.measureText(value) + px * .115f));
        float bx = x + Math.min(px * .385f, slot * .48f - w);
        float by = Math.max(Math.max(top, 0) + radius, y - .31f * px);
        icon.setStyle(Paint.Style.FILL);
        icon.setColor(dark ? 0xff132c2c : 0xfff8fbfc);
        float rim = .042f * px;
        c.drawRoundRect(bx-w-rim, by-radius-rim, bx+w+rim, by+radius+rim, radius+rim, radius+rim, icon);
        icon.setColor(0xff00dfbe);
        c.drawRoundRect(bx-w, by-radius, bx+w, by+radius, radius, radius, icon);
        if (!dot) {
            text.setColor(0xff052725);
            float measured = text.measureText(value);
            if (measured > 1.75f * w) text.setTextSize(text.getTextSize() * 1.75f * w / measured);
            c.drawText(value, bx, by - (text.ascent() + text.descent()) / 2f, text);
        }
    }
}
