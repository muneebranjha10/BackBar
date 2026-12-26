// Adapted for LiquidBar from Glass Cover 1.4 under Apache-2.0. See assets/licenses/GlassCover.txt.
package com.backbar.crystal.center;

import android.os.Bundle;

/** Settings shared between the app and SystemUI. */
final class Cfg {
    static final String FILE = "cfg";
    static final int CUSTOM = 5;
    boolean enabled = true, previews = false, buttons = true, underClock = false, date = true;
    int style = 0, weight = 55, height = 30, color = 0, zone = 50, refraction = 60, tint = 40, speed = 50, wallSource = 0;
    String font = "";
    String[] fonts = new String[0];

    static Cfg read(Bundle b) {
        Cfg c = new Cfg();
        if (b == null) return c;
        c.enabled = b.getBoolean("enabled", c.enabled);
        c.previews = b.getBoolean("previews", c.previews);
        c.buttons = b.getBoolean("buttons", c.buttons);
        c.underClock = b.getBoolean("underClock", c.underClock);
        c.date = b.getBoolean("date", c.date);
        c.style = b.getInt("style", c.style);
        c.weight = b.getInt("weight", c.weight);
        c.height = b.getInt("height", c.height);
        c.color = b.getInt("color", c.color);
        c.zone = Math.max(15, Math.min(80,b.getInt("zone", c.zone)));
        c.refraction = b.getInt("refraction", c.refraction);
        c.tint = b.getInt("tint", c.tint);
        c.speed = b.getInt("speed", c.speed);
        c.wallSource = b.getInt("wallSource", c.wallSource);
        c.font = b.getString("font", c.font);
        String[] f = b.getStringArray("fonts");
        if (f != null) c.fonts = f;
        return c;
    }
}
