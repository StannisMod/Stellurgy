package dev.stannismod.stellurgy.satellite;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.Comparator;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

/**
 * Which satellites an orbital registry lists, once its scan has resolved each satellite's figures:
 * the rows ordered by id, the mining mission entries never listed, and a rescan keeping the
 * selection only while the satellite it names is still listed.
 *
 * <p>Pure over the values the registry's scan resolved from its dimension's satellites. The
 * properties read, the type-key fallback chain and the walk of the dimension's list stay with the
 * tile, which is the piece that can reach them; what is decided here is the list a player sees and
 * selects in, so every registry that scans the same satellites shows the same list.</p>
 */
public final class OrbitalRegistryList {

    /**
     * Registry keys never listed: the asteroid-miner and gas-mining mission entries, which ride a
     * planet's satellite list but are nobody's satellite to select or write a chip against.
     */
    private static final Set<String> NEVER_LISTED = Collections.unmodifiableSet(
            new HashSet<>(Arrays.asList(
                    "asteroidMiner",
                    "gasMining"
            )));

    /** One listed satellite, as the registry's scan resolved it. Immutable. */
    public static final class SatelliteRow {
        public final long id;
        public final int dimId;
        /** The satellite's type key, as the scan resolved it. */
        public final String registryKey;
        public final int powerGeneration;
        public final int powerStorage;
        public final long maxData;
        public final boolean generatesData;

        public SatelliteRow(long id, int dimId, String registryKey, int powerGeneration,
                            int powerStorage, long maxData, boolean generatesData) {
            this.id = id;
            this.dimId = dimId;
            this.registryKey = registryKey;
            this.powerGeneration = powerGeneration;
            this.powerStorage = powerStorage;
            this.maxData = maxData;
            this.generatesData = generatesData;
        }
    }

    /** Where a rescan left the selection: the satellite still selected, and its place in the list. */
    public static final class Selection {
        /** The selected satellite's id, or -1 when the rescan left nothing selected. */
        public final long satelliteId;
        /** The selected satellite's index in the listed rows, or -1 when nothing is selected. */
        public final int index;

        Selection(long satelliteId, int index) {
            this.satelliteId = satelliteId;
            this.index = index;
        }
    }

    private OrbitalRegistryList() {
    }

    /**
     * The rows a registry lists for its scan: the scanned rows ordered by id, with the
     * never-listed keys dropped. The scan's own order does not survive.
     */
    public static List<SatelliteRow> listed(List<SatelliteRow> scanned) {
        List<SatelliteRow> byId = new ArrayList<>(scanned);
        byId.sort(Comparator.comparingLong(r -> r.id));
        List<SatelliteRow> out = new ArrayList<>(byId.size());
        for (SatelliteRow row : byId) {
            if (!NEVER_LISTED.contains(row.registryKey)) {
                out.add(row);
            }
        }
        return out;
    }

    /**
     * Where a rescan leaves the selection: kept only while the satellite it names is still listed,
     * at its new place in the list; nothing selected when it is gone or nothing was.
     */
    public static Selection keepSelection(List<SatelliteRow> rows, long previouslySelected) {
        if (previouslySelected >= 0L) {
            for (int i = 0; i < rows.size(); i++) {
                if (rows.get(i).id == previouslySelected) {
                    return new Selection(previouslySelected, i);
                }
            }
        }
        return new Selection(-1L, -1);
    }
}
