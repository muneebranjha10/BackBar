import android.content.Context;
import android.graphics.Canvas;
import android.os.SystemClock;
import android.view.*;
import io.github.offlineglass.hook.*;
import io.github.offlineglass.hook.adapters.*;
import io.github.offlineglass.hook.adapters.youtube.YouTubeAdapter;
import java.util.List;

/** Instantiated only for the Snapchat registry entry. No YouTube views, resources or hooks. */
public final class SnapGlass implements TargetAdapter {
    private final LtTabsFix base;
    private SnapGlass(LtTabsFix original) { base = original; }

    @SuppressWarnings({"unchecked","rawtypes"})
    public static List adapters(List input) {
        List all = LtTabsFix.adapters(input);
        int last = all.size() - 1;
        if (last >= 0 && all.get(last) instanceof LtTabsFix)
            all.set(last, new SnapGlass((LtTabsFix)all.get(last)));
        return all;
    }

    public String getKey() { return "snapchat"; }
    public NavigationCandidate findNavigation(View root, n83 spec) { return base.findNavigation(root, spec); }
    public Integer estimateSlotCount(ViewGroup source, n83 spec) { return base.estimateSlotCount(source, spec); }
    public boolean getCommitSelectionAfterTap() { return true; }
    public boolean getLiquidMotionEnabled() { return true; }
    public boolean getLogNavigationHierarchy() { return false; }
    public boolean getOwnsNavigationFinding() { return true; }
    public boolean getOwnsNavigationTap() { return true; }
    public boolean getPreserveNativeSourceMetrics() { return true; }
    public boolean getRecheckNavigationBindingOnLayout() { return true; }
    public boolean getRefreshHostGeometryOnRebind() { return true; }
    public boolean getRefreshOpticsOnBarShow() { return true; }
    public boolean getTrackSourceDrawableIdentity() { return true; }

    // The existing GlassHostLayout owns the outer pill and the moving lens.
    // Reuse YouTube's artwork settings without activating its video surface pipeline.
    public boolean getOwnsNavigationDrawing() { return true; }
    public boolean getHideRedrawnNavigationSource() { return true; }
    public boolean getPreserveNativeParentBackground() { return true; }
    public boolean getDrawsNavigationInOptics() { return YouTubeAdapter.INSTANCE.getDrawsNavigationInOptics(); }
    public boolean getUsesNavigationOpticalMix() { return YouTubeAdapter.INSTANCE.getUsesNavigationOpticalMix(); }
    public boolean getSuppressPlatformElevation() { return YouTubeAdapter.INSTANCE.getSuppressPlatformElevation(); }
    public boolean getGlasmioLabelInlineActions() { return YouTubeAdapter.INSTANCE.getGlasmioLabelInlineActions(); }
    public boolean getSkipNavigationSnapshot() { return YouTubeAdapter.INSTANCE.getSkipNavigationSnapshot(); }
    public boolean getKeepsBackdropDuringTapTransition() { return YouTubeAdapter.INSTANCE.getKeepsBackdropDuringTapTransition(); }
    public boolean getUsesContentDarkMode() { return YouTubeAdapter.INSTANCE.getUsesContentDarkMode(); }
    public Integer getAccentColor() { return 0xff00cdb5; }

    public AppNavigationState createNavigationState(Context context) {
        return new State(base.createNavigationState(context), null);
    }
    public AppNavigationState createNavigationState(Context context, GlassHostLayout host) {
        return new State(base.createNavigationState(context, host), host);
    }

    public static final class State implements AppNavigationState {
        private final AppNavigationState original;
        private final GlassHostLayout host;
        private final SnapArtwork art = new SnapArtwork();
        private final SnapChrome chrome = new SnapChrome();
        private SnapRow sample = new SnapRow();
        private ViewGroup source;
        private long nextSample;
        private int count;

        State(AppNavigationState original, GlassHostLayout host) {
            this.original = original;
            this.host = host;
        }

        private void bind(ViewGroup nav) {
            if (nav == null || !nav.isAttachedToWindow() || !nav.isShown()) {
                if (source != null) clear();
                return;
            }
            if (nav != source) {
                clear();
                source = nav;
            }
            long now = SystemClock.uptimeMillis();
            if (now < nextSample && count > 0 && art.attached()) return;
            nextSample = now + 180L;
            if (sample.read(nav) && sample.count >= 3 && sample.count <= 6) {
                count = sample.count;
                art.update(sample);
            } else if (!art.attached()) {
                count = 0;
                art.clear();
                chrome.restore();
            }
        }

        private void clear() {
            chrome.restore();
            art.clear();
            if (source != null) sample = new SnapRow();
            source = null;
            nextSample = 0;
            count = 0;
        }

        public void prepare(ViewGroup nav, nk0 callback) { bind(nav); }
        public boolean getReadyForDrawing() {
            if (host != null) bind(host.getNavigationSource$app());
            return count > 0;
        }
        public boolean drawsNavigationContent() { return getReadyForDrawing(); }
        public boolean beforeHostDraw(View view, ViewGroup nav) {
            bind(nav);
            if (count == 0) return false;
            chrome.apply(source, host);
            return true;
        }
        public void suppressNativeChrome(ViewGroup nav) {
            bind(nav);
            if (count > 0) chrome.apply(source, host);
        }
        // Manage suppression ourselves to allow restoring the exact original views.
        public Boolean suppressRedrawnSource() { return Boolean.FALSE; }
        public Integer resolveSelectedIndex(ViewGroup nav, int slots) {
            bind(nav);
            return original.resolveSelectedIndex(nav, slots);
        }
        public boolean performTap(View view, ViewGroup nav, int index, int slots) {
            nextSample = 0;
            return original.performTap(view, nav, index, slots);
        }
        public List getGlasmioTabLabels() { return original.getGlasmioTabLabels(); }
        public void onHostDetached() { clear(); original.onHostDetached(); }
        public void dispose() { clear(); original.dispose(); }

        public void draw(Canvas c, AdapterNavigationFrame f) {
            if (!getReadyForDrawing()) return;
            final float dp = f.getDensity();
            final float slot = f.getArtworkSlotWidth();
            final float cy = f.getHeight() * .5f;
            final float basePx = f.getGlasmio() ? f.getGlasmioIconPx() : 26f * dp;
            final float scale = (f.getGlasmio() ? 1f : f.getIconScale()) * f.getExtraScale();
            final List<Integer> indices = f.getEnabledIndices();
            final boolean optics = host != null && host.getDrawingNavigationForIndicatorOptics$app();
            for (int position = 0; position < indices.size(); position++) {
                int index = indices.get(position);
                if (index < 0 || index >= count) continue;
                float cx = SlotMetrics.center(position, slot, dp);
                boolean selected = index == f.getSelectedIndex();
                if (optics && !f.getFeedCollapseActive())
                    selected = f.getGlasmio() || host.isNavigationSlotInsideIndicator$app(cx, cy);
                float label = f.getIconOnly() ? 0 : f.labelFraction(index);
                float px = SlotMetrics.size(basePx, scale, slot, f.getHeight(), label);
                int save = f.getFeedCollapseActive() ? f.beginFeedArtwork(c, position, index, cx) : 0;
                if (save < 0) continue;
                try {
                    art.slot(c, index, cx, cy, px, slot, selected, f.getDarkGlass(), label,
                            f.getTextSize() * f.getScaledDensity(), f.getBadgeTopLimit(), f.getAccentColor());
                } finally {
                    if (save > 0) c.restoreToCount(save);
                }
            }
        }

        public boolean drawFixedNavigationSlot(Canvas c, int index, int selected, boolean dark,
                                               float cx, float sourceY, float span) {
            if (!getReadyForDrawing() || index < 0 || index >= count) return false;
            float h = host == null ? sourceY * 2f : host.getHeight();
            if (h <= 0 || span <= 0) return false;
            boolean active = index == selected;
            if (host != null && host.getDrawingNavigationForIndicatorOptics$app())
                active = host.isNavigationSlotInsideIndicator$app(cx, h * .5f);
            art.slot(c, index, cx, h * .5f, Math.min(span * .50f, h * .52f), span,
                    active, dark, 0, 0, 0, 0xff00cdb5);
            return true;
        }
    }
}
