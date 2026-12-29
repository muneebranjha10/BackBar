import android.content.Context;
import android.view.*;
import io.github.offlineglass.hook.*;
import io.github.offlineglass.hook.adapters.*;
class n83 {}
interface nk0 {}
final class LtTabsFix implements TargetAdapter {
    public static native java.util.List adapters(java.util.List input);
    public native NavigationCandidate findNavigation(View view, n83 spec);
    public native Integer estimateSlotCount(ViewGroup view, n83 spec);
    public native AppNavigationState createNavigationState(Context c, GlassHostLayout host);
    public native AppNavigationState createNavigationState(Context c);
}
final class SnapRow {
    int count;
    View[] cells;
    int[] kind;
    static String[] NAMES;
    native boolean read(ViewGroup source);
}
