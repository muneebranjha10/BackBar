/** Same 4dp leading inset and artwork space used by the YouTube adapter.
 *  The native tab index and visible position can differ when a tab is disabled.
 */
final class SlotMetrics {
    private SlotMetrics() {}
    static float center(int position, float slotWidth, float density) {
        return 4f * density + (position + 0.5f) * slotWidth;
    }
    static float size(float px, float scale, float slot, float height, float label) {
        float bound = Math.min(slot * .69f, height * (.65f - .16f * label));
        return Math.max(1f, Math.min(px * scale, bound));
    }
    static int kind(int detected, int index, int count) {
        if (detected >= 1 && detected <= 5) return detected;
        return count == 5 && index >= 0 && index < 5 ? index + 1 : 0;
    }
    static boolean countText(CharSequence s) {
        if (s == null || s.length() == 0 || s.length() > 4) return false;
        int n = s.length() - (s.charAt(s.length() - 1) == '+' ? 1 : 0);
        if (n < 1 || n > 3 || Character.digit(s.charAt(0), 10) <= 0) return false;
        for (int i = 1; i < n; i++) if (!Character.isDigit(s.charAt(i))) return false;
        return true;
    }
}
