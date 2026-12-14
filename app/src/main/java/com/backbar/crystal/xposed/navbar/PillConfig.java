package com.backbar.crystal.xposed.navbar;
import android.content.Context;
import android.content.SharedPreferences;
import android.net.Uri;
import android.os.Bundle;

final class PillConfig {
    static final String[] STYLES={"iOS Adaptive","Fade","Live Blur","Liquid Glass"};
    static final String[] KEYS={"material","contrast","opacity","fade","color1","color2","portrait","landscape","thickness","bottom","hideHome","blur","refraction","rim","glassFps"};
    static final int[] DEFAULTS={0,0,100,1500,0xffa000ff,0xff0055ff,35,52,127,8,1,12,65,35,30};
    final Bundle values;
    PillConfig(Bundle input) {
        values=new Bundle();
        for(int i=0;i<KEYS.length;i++) values.putInt(KEYS[i],input==null?DEFAULTS[i]:input.getInt(KEYS[i],DEFAULTS[i]));
    }
    int get(String key) { return values.getInt(key); }
    int range(String key,int min,int max) { return Math.max(min,Math.min(max,get(key))); }
    int style() { return range("material",0,3); }
    boolean animated() { return style()==1; }
    boolean glass() { return style()>=2; }
    boolean hideHome() { return get("hideHome")!=0; }
}
