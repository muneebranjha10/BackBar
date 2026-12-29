package io.github.offlineglass.hook.adapters;
import android.view.*;
public interface AppNavigationState {
    Integer resolveSelectedIndex(ViewGroup source, int count);
    boolean performTap(View host, ViewGroup source, int index, int count);
    java.util.List getGlasmioTabLabels();
    void onHostDetached();
    void dispose();
}
