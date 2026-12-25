package dev.stannismod.stellurgy.test.unit;

import dev.stannismod.stellurgy.navigation.NavButtonLayout;
import dev.stannismod.stellurgy.test.contract.Pins;
import dev.stannismod.stellurgy.test.contract.RedWitness;
import org.junit.Test;

import java.util.HashSet;
import java.util.List;
import java.util.Set;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

/**
 * INV-IVC-10's fixed button rectangles at the pure layout table the star-map screen consumes:
 * 13 buttons with distinct names and widget tags, positive rectangles wholly inside the window,
 * and no overlapping pair of button rectangles (the Arm / sky-labels overlap hazard).
 */
public class NavButtonLayoutUnitTest {

    @Test
    @Pins("INV-IVC-10")
    @RedWitness(member = "dev.stannismod.stellurgy.navigation.NavButtonLayout#placements",
            note = "omitted the sync button Placement from NavButtonLayout.placements so the layout table carries 12 buttons",
            fails = "java.lang.AssertionError: INV-IVC-10 fixes 13 buttons on the star-map screen expected:<13> but was:<12>",
            on = "2026-12-25", verdict = "button-count-is-thirteen")
    @RedWitness(member = "dev.stannismod.stellurgy.navigation.NavButtonLayout#placements",
            note = "renamed btn_chart Placement name to sky_labels in NavButtonLayout.placements so two rows share one name",
            fails = "java.lang.AssertionError: button layout names are distinct expected:<13> but was:<12>",
            on = "2026-12-25", verdict = "duplicate-button-layout-name")
    @RedWitness(member = "dev.stannismod.stellurgy.navigation.NavButtonLayout#placements",
            note = "changed btn_system widget tag from 21 to 20 in NavButtonLayout.placements so two buttons share tag 20",
            fails = "java.lang.AssertionError: widget tags are distinct so one click names one tag expected:<13> but was:<12>",
            on = "2026-12-25", verdict = "duplicate-widget-tag-in-layout")
    @RedWitness(member = "dev.stannismod.stellurgy.navigation.NavButtonLayout#placements",
            note = "changed arm button width from 202 to 0 in NavButtonLayout.placements",
            fails = "java.lang.AssertionError: button has positive area: arm",
            on = "2026-12-25", verdict = "zero-width-arm-button-accepted")
    @RedWitness(member = "dev.stannismod.stellurgy.navigation.NavButtonLayout#placements",
            note = "changed sky_labels y offset from 2 to 340 in NavButtonLayout.placements so the button extends past the 346 px window bottom",
            fails = "java.lang.AssertionError: button lies wholly inside the window: sky_labels",
            on = "2026-12-25", verdict = "sky-labels-outside-window-bottom")
    @RedWitness(member = "dev.stannismod.stellurgy.navigation.NavButtonLayout#placements",
            note = "moved the arm button y offset from 262 to 10 in NavButtonLayout.placements so arm overlaps sky_labels",
            fails = "java.lang.AssertionError: buttons overlap: sky_labels and arm",
            on = "2026-12-25", verdict = "arm-overlaps-sky-labels")
    public void buttonPlacementsArePairwiseDisjointAndInsideWindow() {
        // Window rectangle and button count come from INV-IVC-10 (616x346 window, 13 buttons).
        int windowWidthPx = 616;
        int windowHeightPx = 346;
        List<NavButtonLayout.Placement> all = NavButtonLayout.placements();
        Set<String> names = new HashSet<>();
        Set<Integer> tags = new HashSet<>();
        for (NavButtonLayout.Placement p : all) {
            names.add(p.name);
            tags.add(p.tag);
        }
        assertEquals("INV-IVC-10 fixes 13 buttons on the star-map screen", 13, all.size());
        assertEquals("button layout names are distinct", 13, names.size());
        assertEquals("widget tags are distinct so one click names one tag", 13, tags.size());
        for (NavButtonLayout.Placement p : all) {
            assertTrue("button has positive area: " + p.name, p.width > 0 && p.height > 0);
        }
        for (NavButtonLayout.Placement p : all) {
            assertTrue("button lies wholly inside the window: " + p.name,
                    p.x >= 0 && p.y >= 0 && p.x + p.width <= windowWidthPx && p.y + p.height <= windowHeightPx);
        }
        for (int i = 0; i < all.size(); i++) {
            for (int j = i + 1; j < all.size(); j++) {
                NavButtonLayout.Placement a = all.get(i);
                NavButtonLayout.Placement b = all.get(j);
                assertFalse("buttons overlap: " + a.name + " and " + b.name, overlaps(a, b));
            }
        }
    }

    /** Half-open rectangle intersection, so touching edges do not count as overlapping. */
    private boolean overlaps(NavButtonLayout.Placement a, NavButtonLayout.Placement b) {
        return a.x < b.x + b.width && b.x < a.x + a.width
                && a.y < b.y + b.height && b.y < a.y + a.height;
    }
}
