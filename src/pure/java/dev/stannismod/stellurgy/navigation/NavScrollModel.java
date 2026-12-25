package dev.stannismod.stellurgy.navigation;

/**
 * The forecast panel's scroll state as a pure reducer: the screen holds a {@link State}, the wheel
 * hands it a direction, and the next state is computed here.
 *
 * <p>The one non-obvious law is <b>bottom pinning</b>. The verdict is the last line, and a pilot
 * who has scrolled up to read the middle of a long forecast must not miss a fresh verdict when new
 * data arrives: while the scroll is pinned to the bottom, a re-wrapped panel with more lines
 * follows the new bottom automatically, and the pin is only released by scrolling up on purpose.
 * Reaching the bottom again re-pins.</p>
 */
public final class NavScrollModel {

    private NavScrollModel() {
    }

    /**
     * One scroll state: a stored offset and whether it is pinned to the bottom. The effective
     * offset a draw uses is {@link #effectiveOffset(int)} — pinned means the bottom, unpinned
     * means the stored offset clamped into range.
     */
    public static final class State {
        /** The stored scroll offset, in wrapped lines from the top. */
        public final int offset;
        /** Whether the view is pinned to the bottom. */
        public final boolean bottomPinned;

        public State(int offset, boolean bottomPinned) {
            this.offset = offset;
            this.bottomPinned = bottomPinned;
        }

        /** The offset a draw shows: the bottom when pinned, else the stored offset in range. */
        public int effectiveOffset(int maxScroll) {
            int m = Math.max(0, maxScroll);
            return bottomPinned ? m : Math.max(0, Math.min(m, offset));
        }
    }

    /**
     * One wheel notch. Up unpins and moves one line toward the top from wherever the view is now;
     * down moves one line toward the bottom and re-pins when it arrives.
     */
    public static State scroll(boolean up, State current, int maxScroll) {
        int m = Math.max(0, maxScroll);
        if (up) {
            int base = current.bottomPinned ? m : current.offset;
            return new State(Math.max(0, base - 1), false);
        }
        int base = current.bottomPinned ? m : current.offset;
        int next = Math.min(m, Math.max(0, base + 1));
        return new State(next, next >= m);
    }
}
