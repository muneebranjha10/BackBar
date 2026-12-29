package io.github.offlineglass.hook.adapters;
import android.graphics.Canvas;
public final class AdapterNavigationFrame {
    public native float getDensity();
    public native float getScaledDensity();
    public native float getBadgeTopLimit();
    public native float getArtworkSlotWidth();
    public native int getHeight();
    public native int getSelectedIndex();
    public native int getSlotCount();
    public native int getAccentColor();
    public native float getIconScale();
    public native float getExtraScale();
    public native float getGlasmioIconPx();
    public native float getTextSize();
    public native boolean getDarkGlass();
    public native boolean getGlasmio();
    public native boolean getIconOnly();
    public native boolean getFeedCollapseActive();
    public native float labelFraction(int index);
    public native int beginFeedArtwork(Canvas canvas,int slot,int index,float center);
    public native java.util.List<Integer> getEnabledIndices();
}
