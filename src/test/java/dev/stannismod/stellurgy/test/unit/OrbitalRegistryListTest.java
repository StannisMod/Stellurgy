package dev.stannismod.stellurgy.test.unit;

import dev.stannismod.stellurgy.satellite.OrbitalRegistryList;
import dev.stannismod.stellurgy.satellite.OrbitalRegistryList.SatelliteRow;
import dev.stannismod.stellurgy.satellite.OrbitalRegistryList.Selection;
import dev.stannismod.stellurgy.test.contract.Pins;
import dev.stannismod.stellurgy.test.contract.RedWitness;
import org.junit.Test;

import java.util.ArrayList;
import java.util.List;

import static org.junit.Assert.assertEquals;

/**
 * The orbital registry's list rule: which satellites a registry lists is ONE decision, not each
 * registry's own, so every registry that scans the same dimension shows the same list — and a rescan
 * cannot quietly move a player's selection onto another satellite or keep it on a mission entry.
 */
public class OrbitalRegistryListTest {

    /** A row as the tile's scan resolves one: only the id and the type key matter to the list rule. */
    private static SatelliteRow row(long id, String registryKey) {
        return new SatelliteRow(id, 0, registryKey, 0, 0, 0L, false);
    }

    /**
     * Pins INV-STN-29 (rows ordered by satellite id whatever order the scan visited them in).
     */
    @Pins("INV-STN-29")
    @RedWitness(verdict = "scan order survives", member = "OrbitalRegistryList#listed",
            at = "byId.sort(Comparator.comparingLong(r -> r.id));",
            replacedBy = "byId.sort(Comparator.comparingLong(r -> -r.id));",
            fails = "the list runs smallest id first, not scan-first expected:<3> but was:<12>", on = "2026-12-14")
    @Test
    public void theListIsOrderedByIdWhateverOrderTheScanVisitedIn() {
        List<SatelliteRow> scanned = new ArrayList<>();
        scanned.add(row(12L, "optical"));
        scanned.add(row(3L, "composition"));
        scanned.add(row(7L, "mass"));

        List<SatelliteRow> listed = OrbitalRegistryList.listed(scanned);

        assertEquals("every scanned satellite is listed", 3, listed.size());
        assertEquals("the list runs smallest id first, not scan-first", 3L, listed.get(0).id);
        assertEquals(7L, listed.get(1).id);
        assertEquals(12L, listed.get(2).id);
    }

    /**
     * Pins INV-STN-29 (the mining-mission entries never listed).
     */
    @Pins("INV-STN-29")
    @RedWitness(verdict = "missions listed", member = "OrbitalRegistryList#listed",
            at = "if (!NEVER_LISTED.contains(row.registryKey)) {",
            replacedBy = "if (Boolean.TRUE) {",
            fails = "missions ride the scan but are nobody's satellite to select expected:<2> but was:<4>", on = "2026-12-14")
    @Test
    public void miningMissionsAreNeverListed() {
        List<SatelliteRow> scanned = new ArrayList<>();
        scanned.add(row(2L, "asteroidMiner"));
        scanned.add(row(5L, "optical"));
        scanned.add(row(8L, "gasMining"));
        scanned.add(row(11L, "composition"));

        List<SatelliteRow> listed = OrbitalRegistryList.listed(scanned);

        assertEquals("missions ride the scan but are nobody's satellite to select", 2, listed.size());
        assertEquals(5L, listed.get(0).id);
        assertEquals(11L, listed.get(1).id);
    }

    /**
     * Pins INV-STN-29 (a rescan keeps the selection only while its satellite is still listed).
     */
    @Pins("INV-STN-29")
    @RedWitness(verdict = "the wrong row keeps the selection", member = "OrbitalRegistryList#keepSelection",
            at = "if (rows.get(i).id == previouslySelected) {",
            replacedBy = "if (rows.get(i).id != previouslySelected) {",
            fails = "at its place in the listed order, not the scan's expected:<0> but was:<1>", on = "2026-12-14")
    @Test
    public void aRescanKeepsTheSelectionOnlyWhileItsSatelliteIsStillListed() {
        List<SatelliteRow> scanned = new ArrayList<>();
        scanned.add(row(12L, "optical"));
        scanned.add(row(7L, "gasMining"));
        scanned.add(row(3L, "composition"));
        List<SatelliteRow> listed = OrbitalRegistryList.listed(scanned);

        Selection kept = OrbitalRegistryList.keepSelection(listed, 3L);
        assertEquals("the satellite is still selected", 3L, kept.satelliteId);
        assertEquals("at its place in the listed order, not the scan's", 0, kept.index);

        Selection gone = OrbitalRegistryList.keepSelection(listed, 7L);
        assertEquals("a mission entry cannot hold a selection", -1L, gone.satelliteId);
        assertEquals(-1, gone.index);

        Selection none = OrbitalRegistryList.keepSelection(listed, -1L);
        assertEquals("nothing selected stays nothing", -1L, none.satelliteId);
        assertEquals(-1, none.index);
    }
}
