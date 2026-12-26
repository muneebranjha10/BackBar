package com.backbar.crystal.center;

/** Stable endpoints shared by the initial drag and the open sheet. */
final class CenterPolicy {
    // Each open instance owns a fresh latch. Only a completed dismissal
    // consumes it, not a short pull, an interrupted settle or a window teardown.
    static final class Reveal {
        private boolean opened;
        void opened() { opened = true; }
        boolean dismiss() {
            boolean replay = opened;
            opened = false;
            return replay;
        }
    }

    static float corners(float bottom, float height, float unit) {
        if (!(height > 0 && unit > 0 && bottom > 0 && bottom < height)) return 0;
        float max = 42 * unit;
        float t = Math.min(1f, Math.min(height-bottom, bottom)/(max*1.6f));
        return max*t*t*(3-2*t);
    }

    static boolean open(boolean wasOpen, float fraction, float velocity, boolean cancelled) {
        if (cancelled || !Float.isFinite(fraction) || !Float.isFinite(velocity)) return wasOpen;
        if (wasOpen) return !(velocity < -600 || (velocity < 600 && fraction < .75f));
        return velocity > 600 || (velocity > -600 && fraction > .30f);
    }

    static long duration(int speed, float velocity) {
        float base = 620 - Math.max(0,Math.min(100,speed)) * 4;
        float v = Float.isFinite(velocity) ? Math.abs(velocity) : 0;
        return (long)Math.max(180, base - Math.min(160, v / 40));
    }

    static boolean eligible(boolean enabled, boolean locked, boolean portrait, boolean primary, boolean sameUser) {
        return enabled && !locked && portrait && primary && sameUser;
    }
}
