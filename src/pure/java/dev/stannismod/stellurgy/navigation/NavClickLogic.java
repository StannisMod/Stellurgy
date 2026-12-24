package dev.stannismod.stellurgy.navigation;

/**
 * What a release of the mouse over the star map means: nothing, an inspect, or a pick — decided
 * from the gesture's own history, purely.
 *
 * <p>The map cannot tell a click from a drag by looking at the release alone: a hand tremor and a
 * deliberate pan both end with the button up over the plot. The caller therefore accumulates the
 * gesture's travel while it drags and passes it in as {@code clickEligible} (no travel beyond the
 * threshold, released inside the plot); this class decides what such a release does with the click
 * history it is handed.</p>
 *
 * <p>Double-click is a <b>chain</b>, not a pair of clicks: the second press within the window, on
 * the same entry, while that entry is already the selection, picks the target. The pick resets the
 * chain — a third press inside the window is a fresh single click that inspects, never a second
 * pick. An ineligible release (a pan, a release outside the plot) breaks the chain and changes
 * nothing, so a drag across the map never leaves a half-built double-click behind it.</p>
 */
public final class NavClickLogic {

    /** The window inside which a second qualifying press forms a double-click, in milliseconds. */
    public static final long DOUBLE_CLICK_WINDOW_MS = 250L;

    /** Travel from which a gesture is a pan, in pixels — the map moves, nothing is picked. */
    public static final double PAN_TRAVEL_THRESHOLD_PX = 4.0;

    public static final int ACTION_NONE = 0;
    public static final int ACTION_INSPECT = 1;
    public static final int ACTION_PICK = 2;

    private NavClickLogic() {
    }

    /**
     * Whether a gesture whose accumulated path length is {@code travel} is a pan. Travel is the
     * sum of segment lengths, never of their squares — two 3&nbsp;px steps must not cross a
     * 4&nbsp;px threshold the way their squared sum would.
     */
    public static boolean isPanTravel(double travel) {
        return travel >= PAN_TRAVEL_THRESHOLD_PX;
    }

    /**
     * Decide the act for a release over the hit cluster's label entry. {@code hitLabelIndex} names
     * the cluster the release landed on (a hit; the caller resolves empty space itself and never
     * calls this for it), {@code selectedBefore} is the selection the screen holds, and
     * {@code lastClickReleaseMs}/{@code lastClickIndex} are the chain state the screen kept from
     * the previous qualifying release.
     */
    public static Decision decideOnRelease(boolean clickEligible, int selectedBefore, int hitLabelIndex,
                                           long lastClickReleaseMs, int lastClickIndex, long nowMs) {
        if (!clickEligible) {
            return new Decision(ACTION_NONE, selectedBefore, -1L, -1);
        }
        long since = nowMs - lastClickReleaseMs;
        boolean doubleClick = since >= 0L && since <= DOUBLE_CLICK_WINDOW_MS
                && lastClickIndex == hitLabelIndex
                && lastClickIndex == selectedBefore;
        if (doubleClick) {
            return new Decision(ACTION_PICK, hitLabelIndex, -1L, -1);
        }
        return new Decision(ACTION_INSPECT, hitLabelIndex, nowMs, hitLabelIndex);
    }

    /** The act a release performs, and the chain state it leaves behind. Immutable. */
    public static final class Decision {
        /** One of {@link #ACTION_NONE}, {@link #ACTION_INSPECT}, {@link #ACTION_PICK}. */
        public final int action;
        /** The selection after the release; an ineligible release keeps what was selected. */
        public final int newSelectedIndex;
        /** The chain's release timestamp after the act; {@code -1} means no chain is open. */
        public final long newLastClickReleaseMs;
        /** The chain's entry index after the act; {@code -1} means no chain is open. */
        public final int newLastClickIndex;

        Decision(int action, int newSelectedIndex, long newLastClickReleaseMs, int newLastClickIndex) {
            this.action = action;
            this.newSelectedIndex = newSelectedIndex;
            this.newLastClickReleaseMs = newLastClickReleaseMs;
            this.newLastClickIndex = newLastClickIndex;
        }
    }
}
