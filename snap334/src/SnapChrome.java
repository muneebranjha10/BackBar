import android.view.*;
import android.graphics.drawable.Drawable;

/** Only touch bottom-bar views. Never resize the chat list or change navigation insets. */
final class SnapChrome {
    private final Entry[] entries = new Entry[10];
    private int used;
    private ViewParent lastParent;
    private long checkAfter;

    void apply(ViewGroup nav, View host) {
        if (nav == null || nav == host || !nav.isAttachedToWindow()) return;
        if (host != null && (!host.isShown() || host.getWidth() == 0 || host.getHeight() == 0)) {
            restore();
            return;
        }
        if (lastParent != nav.getParent()) restore();
        lastParent = nav.getParent();
        long now = android.os.SystemClock.uptimeMillis();
        if (now >= checkAfter || used == 0) {
            checkAfter = now + 350;
            if (!contains(nav, host)) track(nav, true);
            float density = nav.getResources().getDisplayMetrics().density;
            View child = nav;
            for (int d = 0; d < 3 && child.getParent() instanceof ViewGroup; d++) {
                ViewGroup p = (ViewGroup) child.getParent();
                if (p == host || p == nav.getRootView()) break;
                boolean narrow = p.getHeight() <= 136f * density &&
                        p.getWidth() >= nav.getWidth() * .85f && p.getHeight() > 0;
                if (narrow) {
                    String parentName = p.getClass().getSimpleName();
                    boolean bar = parentName.equals("HovaNavView") || parentName.equals("HovaNavigationView")
                            || parentName.equals("HovaNavBar") || parentName.equals("HovaNavBarView");
                    track(p, bar && !contains(p, host));
                }
                int children = Math.min(20, p.getChildCount());
                for (int j = 0; j < children; j++) {
                    View v = p.getChildAt(j);
                    if (v == child || v == host || v.isClickable() || v.isFocusable()
                            || v.hasOnClickListeners() || v instanceof ViewGroup
                            || v.getWidth() < .65f * nav.getWidth()
                            || v.getHeight() > 136f * density || v.getHeight() < 1
                            || v.getBottom() < child.getTop() - 2 * density
                            || v.getTop() > child.getBottom() + 2 * density) continue;
                    String name = v.getClass().getSimpleName();
                    if ((narrow && v.getClass() == View.class && v.getContentDescription() == null)
                            || (name.startsWith("HovaNav") && (name.contains("Background")
                            || name.contains("Shadow") || name.contains("Divider")))) track(v, true);
                }
                if (!narrow) break;
                child = p;
            }
        }
        for (int i = 0; i < used; i++) entries[i].apply();
    }
    private boolean contains(ViewGroup group, View v) {
        while (v != null) {
            if (v == group) return true;
            if (!(v.getParent() instanceof View)) break;
            v = (View) v.getParent();
        }
        return false;
    }
    private void track(View v, boolean hide) {
        for (int i = 0; i < used; i++) if (entries[i].view == v) return;
        if (used < entries.length) entries[used++] = new Entry(v, hide);
    }
    void restore() {
        while (used > 0) {
            Entry entry = entries[--used];
            entry.restore();
            entries[used] = null;
        }
        lastParent = null;
        checkAfter = 0;
    }

    private static final class Entry {
        final View view;
        final boolean hide;
        float alpha, elevation;
        Drawable bg, fg;
        Entry(View v, boolean hide) {
            view = v;
            this.hide = hide;
            alpha = v.getAlpha();
            elevation = v.getElevation();
        }
        void apply() {
            if (hide) {
                if (view.getAlpha() != 0) {
                    alpha = view.getAlpha();
                    view.setAlpha(0);
                }
                return;
            }
            if (view.getBackground() != null) {
                bg = view.getBackground();
                view.setBackground(null);
            }
            if (view.getForeground() != null) {
                fg = view.getForeground();
                view.setForeground(null);
            }
            if (view.getElevation() != 0) {
                elevation = view.getElevation();
                view.setElevation(0);
            }
        }
        void restore() {
            if (hide) {
                if (view.getAlpha() == 0) view.setAlpha(alpha);
            } else {
                if (bg != null && view.getBackground() == null) view.setBackground(bg);
                if (fg != null && view.getForeground() == null) view.setForeground(fg);
                if (view.getElevation() == 0) view.setElevation(elevation);
            }
        }
    }
}
