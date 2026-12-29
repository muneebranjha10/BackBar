package tabs;

import java.util.Arrays;

/** Settings adapter for Opt. Menu indices never go into the shared profile. */
public final class Tuning {
    private static final int MID = 2, PERFORMANCE = 3, LOW = 4, FLAT = 5;
    private static final int LITE_RENDERER = 2;
    // In slider order: blur, refraction, animation speed, shadow. Higher speed
    // shortens transitions. Keep some glass even on the lightest device tier.
    private static final int[] MID_EFFECTS = {45, 45, 125, 30};
    private static final int[] LOW_EFFECTS = {12, 15, 150, 5};

    public final int mode;
    public final boolean auto;
    private final int renderer;
    private final int[] effects;

    public static String[] modes() {
        String[] names = Perf.NAMES;
        return new String[] {names[0] + " (High-end)", names[1], "Midrange",
                             names[2], "Low-end", names[3]};
    }

    private Tuning(Perf.Profile p) {
        this(p.mode, new int[] {p.blur, p.lens, p.speed, p.shadow}, p.auto);
    }

    private Tuning(int renderer, int[] values, boolean auto) {
        this.renderer = renderer;
        this.effects = values;
        this.auto = auto;
        // Recreate the selection from the existing profile, including after
        // a restart. Manual edits retain their engine and exact slider values.
        if (renderer == LITE_RENDERER) {
            mode = Arrays.equals(values, MID_EFFECTS) ? MID :
                   Arrays.equals(values, LOW_EFFECTS) ? LOW : PERFORMANCE;
        } else {
            mode = renderer == 3 ? FLAT : renderer;
        }
    }

    public static Tuning defaults() {
        return new Tuning(Perf.Profile.preset(0, false));
    }

    public static Tuning from(String encoded) {
        Perf.Profile p = Perf.Profile.parse(encoded);
        return p == null ? defaults() : new Tuning(p);
    }

    public Tuning choose(int index) {
        switch (index) {
            case 0:
            case 1: return new Tuning(Perf.Profile.preset(index, auto));
            case MID: return new Tuning(LITE_RENDERER, MID_EFFECTS, auto);
            case PERFORMANCE: return new Tuning(Perf.Profile.preset(LITE_RENDERER, auto));
            case LOW: return new Tuning(LITE_RENDERER, LOW_EFFECTS, auto);
            case FLAT: return new Tuning(Perf.Profile.preset(3, auto));
            default: return this;
        }
    }

    public int value(int index) {
        return effects[index];
    }

    public Tuning adjust(int index, float value) {
        if (index < 0 || index >= effects.length || Float.isNaN(value)) return this;
        int min = index == 2 ? 50 : 0;
        int max = index == 2 ? 200 : 100;
        int bounded = Math.max(min, Math.min(max, Math.round(value)));
        if (effects[index] == bounded) return this;
        int[] updated = effects.clone();
        updated[index] = bounded;
        return new Tuning(renderer, updated, auto);
    }

    public Tuning saver(boolean enabled) {
        return enabled == auto ? this : new Tuning(renderer, effects, enabled);
    }

    public String encode() {
        return new Perf.Profile(renderer, effects[0], effects[1], effects[2], effects[3], auto).encode();
    }
}
