package io.github.offlineglass.hook;
import android.view.ViewGroup;
public final class GlassHostLayout extends android.widget.FrameLayout {
    private GlassHostLayout(android.content.Context c) { super(c); }
    public native int getAdapterSlotCount$app();
    public native boolean getDrawingNavigationForIndicatorOptics$app();
    public native boolean isNavigationSlotInsideIndicator$app(float x, float y);
    public native ViewGroup getNavigationSource$app();
}
