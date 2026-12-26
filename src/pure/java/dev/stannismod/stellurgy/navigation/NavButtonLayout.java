package dev.stannismod.stellurgy.navigation;

import java.util.Arrays;
import java.util.Collections;
import java.util.List;

/**
 * The navigation console's 13 button rectangles, stated purely as offsets from the window's top-left
 * corner ({@code guiLeft}, {@code guiTop}) in window-local pixels of the 616x346 window. Keeping the
 * rectangles in a pure value table lets the non-overlap and window-containment law be checked without
 * a game client; the screen turns each entry into a {@code NavButton} in its own widget order.
 */
public final class NavButtonLayout {

    private NavButtonLayout() {
    }

    /**
     * One button's fixed rectangle and widget tag, relative to the window origin. A tag is not a
     * wire id: which packets (if any) a tag sends is decided separately by {@link NavWireMap}.
     */
    public static final class Placement {
        /** Widget name in the gext layout tree, matching the screen's button name. */
        public final String name;
        /** Widget tag passed to the button and read back on click. */
        public final int tag;
        /** Left edge offset from the window's left edge, in pixels. */
        public final int x;
        /** Top edge offset from the window's top edge, in pixels. */
        public final int y;
        /** Button width in pixels. */
        public final int width;
        /** Button height in pixels. */
        public final int height;

        public Placement(String name, int tag, int x, int y, int width, int height) {
            this.name = name;
            this.tag = tag;
            this.x = x;
            this.y = y;
            this.width = width;
            this.height = height;
        }

        @Override
        public String toString() {
            return "Placement[" + name + " tag=" + tag + " " + x + "," + y + " " + width + "x" + height + "]";
        }
    }

    /**
     * All 13 buttons' window-relative placements, in widget-tree insertion order. A fresh unmodifiable
     * list is returned per call so no caller can mutate another caller's table.
     */
    public static List<Placement> placements() {
        return Collections.unmodifiableList(Arrays.asList(
                new Placement("sky_labels", 6, 504, 2, 100, 18),
                new Placement("btn_chart", 20, 8, 236, 48, 18),
                new Placement("btn_system", 21, 60, 236, 58, 18),
                new Placement("btn_ship", 22, 122, 236, 56, 18),
                new Placement("btn_plane", 23, 182, 236, 70, 18),
                new Placement("btn_find", 24, 160, 258, 50, 18),
                new Placement("btn_aim", 3, 236, 280, 48, 18),
                new Placement("btn_set_target", 25, 404, 142, 120, 18),
                new Placement("btn_clear_target", 2, 530, 142, 76, 18),
                new Placement("arm", 5, 404, 262, 202, 20),
                new Placement("copy", 0, 38, 320, 58, 18),
                new Placement("erase_source", 1, 131, 320, 58, 18),
                new Placement("sync", 4, 283, 320, 90, 18)));
    }
}
