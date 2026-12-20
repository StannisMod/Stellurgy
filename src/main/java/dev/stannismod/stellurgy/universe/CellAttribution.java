package dev.stannismod.stellurgy.universe;

import dev.stannismod.stellurgy.space.GalacticCoord;
import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.Logger;

import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;

/**
 * The attribution law (universe-model.md &sect;2 amendment A#1a): WHICH system's neighbourhood a cell
 * sits in, answered over a list of stored anchors and the {@link IGalaxyGenerator} seam — never over
 * the store object itself.
 *
 * <p>Placement is keyed by the ANCHOR cell (one system per anchor). A system is an anchored
 * NEIGHBOURHOOD: the star holds the anchor cell, every planet/belt its own cell — a MEMBER cell
 * attributes back to its system through {@link #anchorForCell} (super-cell partition;
 * derive-don't-store). Authored and pinned anchors win over the procedural generator inside one
 * super-cell, and a procedural seat whose neighbourhood reaches an authored one is not a system at
 * all ({@link #clearOfAuthored}).</p>
 *
 * <p><b>The anchors are a snapshot; the generator and seed are per call.</b> The store hands this law
 * one immutable view of its placements (star id &rarr; anchor cell) and rebuilds it on every store
 * change; the {@link IGalaxyGenerator} and the world seed arrive with each question, because the store
 * may install a new generator mid-life and attribution must always ask the one in force. The
 * super-cell indices are cached HERE, keyed by the generator's spacing, rebuilt lazily exactly as the
 * store rebuilt them — never persisted, so they cannot drift.</p>
 *
 * <p>This class also owns the anchor authoring FORMAT — the {@code "sx,sy,sz"} sector triple a pack
 * file states a {@code <star galacticCoord>} in ({@link #parseAnchor}/{@link #formatAnchor}).</p>
 */
public final class CellAttribution {

    /**
     * The stored anchors (authored, pinned and fallback placements alike), ordered by star id — the
     * order that decides the super-cell collision winner. A snapshot: the store rebuilds the whole law
     * on every placement change, so this list never watches the store mutate.
     */
    private final List<GalacticCoord> anchors;
    /**
     * The cell keys of the PINNED anchors. A pin is stored like an authored placement but is NOT
     * authored — it is what the generator put there, frozen — so it must not clear the field around
     * itself. Kept apart from the anchor list for the same reason the store keeps
     * {@code pinnedSystems} apart from {@code byStar}.
     */
    private final Set<String> pinnedAnchorKeys;
    /**
     * Every anchor's cell key — the forward "is this cell its own anchor" check, DERIVED from the
     * anchor list. The store's forward and reverse placement maps are maintained in lockstep (every
     * writer writes both), so their key sets coincide and this derivation loses nothing.
     */
    private final Set<String> anchorCellKeys;

    // A self-contained logger rather than Stellurgy.logger: loading the mod class triggers Forge
    // bootstrap (FluidRegistry.enableUniversalBucket), which would break pure unit tests of this law.
    // An instance field, not a static one: the channel is shared by name with the store that logs
    // through "Stellurgy|Universe", so a log line this law emits reads exactly as it did before the
    // law left the store.
    private final Logger logger = LogManager.getLogger("Stellurgy|Universe");

    /**
     * Derived super-cell &rarr; stored-anchor index for member-cell attribution (A#1a). Rebuilt lazily
     * from {@link #anchors} when the spacing moves — never persisted, so it cannot drift
     * (derive-don't-store).
     */
    private Map<String, GalacticCoord> anchorsBySuper = null;
    private int anchorsBySuperSpacing = -1;
    /** Super-cell &rarr; the AUTHORED anchors in it; see {@link #authoredBySuperIndex}. */
    private Map<String, List<GalacticCoord>> authoredBySuper = null;
    private int authoredBySuperSpacing = -1;

    private CellAttribution(List<GalacticCoord> anchors, Set<String> pinnedAnchorKeys,
                            Set<String> anchorCellKeys) {
        this.anchors = anchors;
        this.pinnedAnchorKeys = pinnedAnchorKeys;
        this.anchorCellKeys = anchorCellKeys;
    }

    /**
     * The attribution law over one store snapshot.
     *
     * @param placements       the store's reverse placement index (star id &rarr; anchor cell). The ids
     *                         order the anchor list, because the super-cell collision winner is the
     *                         lowest id; a caller whose map iterates in any order still gets the same
     *                         law.
     * @param pinnedAnchorKeys the cell keys of the PINNED placements, excluded from the authored mask
     */
    public static CellAttribution of(Map<Integer, GalacticCoord> placements,
                                     Set<String> pinnedAnchorKeys) {
        List<Integer> ids = new ArrayList<>(placements.keySet());
        Collections.sort(ids); // deterministic winner on collision
        List<GalacticCoord> anchors = new ArrayList<>(ids.size());
        Set<String> keys = new HashSet<>(ids.size() * 2);
        for (Integer id : ids) {
            GalacticCoord anchor = placements.get(id);
            anchors.add(anchor);
            keys.add(anchor.cellKey());
        }
        return new CellAttribution(Collections.unmodifiableList(anchors),
                Collections.unmodifiableSet(new HashSet<>(pinnedAnchorKeys)), keys);
    }

    /**
     * The ANCHOR cell of the system whose neighbourhood contains {@code coord}'s cell, or empty for void
     * space. This is the member&rarr;anchor attribution every system-semantics read goes through (A#1a
     * sub-decision d): authored/pinned anchors win over the procedural generator inside one super-cell.
     */
    public Optional<GalacticCoord> anchorForCell(IGalaxyGenerator generator, long worldSeed,
                                                 GalacticCoord coord) {
        // Attribution is a GALACTIC question: which system's clear space this sits in. A zoned cell —
        // a moon's, or anything named inside a zone's lattice — asks it through the galactic cell its
        // zone is in, because its own triple counts cells thousands of times smaller and would land
        // the query in an unrelated part of the sky while looking perfectly well-formed.
        GalacticCoord cell = coord.galacticCell().cellCentre();
        if (anchorCellKeys.contains(cell.cellKey())) {
            return Optional.of(cell);
        }
        GalacticCoord stored = storedAnchorNear(generator, cell);
        if (stored != null) {
            return Optional.of(stored);
        }
        // A seat whose neighbourhood reaches an authored one is not a system (clearOfAuthored), so the
        // cells it would have owned outside the authored box are void.
        Optional<GalacticCoord> seat = generator.anchorAt(worldSeed, cell);
        return seat.isPresent() && clearOfAuthored(generator, worldSeed, seat.get())
                ? seat : Optional.<GalacticCoord>empty();
    }

    /**
     * The stored anchor whose NEIGHBOURHOOD contains {@code cell}, or {@code null}.
     *
     * <p>A system's neighbourhood is the box CENTRED on its anchor, {@code minSpacing/2} cells to each
     * side — that is where {@code SystemContent} clamps every body, and what {@link IGalaxyGenerator}
     * documents. Attribution has to ask the same question. Looking the cell up in a fixed
     * {@code floorDiv} GRID of super-cells asks a different one, and the two answers differ for every
     * body that sits on the far side of a grid line from its own anchor: the home system's anchor is at
     * sector 0, so the entire negative half of every one of its orbits fell into the neighbouring grid
     * cube and could not be attributed to any system at all. Those bodies then had no {@code bodiesAt},
     * no {@code systemBodiesAt} and no {@code isSystemKnown} — the console offered addresses with
     * nothing at them, the slot sky drew nothing, and a descent could never fire.</p>
     *
     * <p>The index stays keyed by super-cell for speed; only the QUERY widens, to the 27 super-cells
     * around the cell. It cannot need more: a body is at most {@code minSpacing/2} cells from its
     * anchor, so the anchor is never more than one super-cell away on any axis. Ties (anchors closer
     * together than the spacing guarantee — already warned about when the index is built) go to the
     * nearest, then to the lowest cell key, so attribution is deterministic.</p>
     */
    GalacticCoord storedAnchorNear(IGalaxyGenerator generator, GalacticCoord cell) {
        int s = generator.minSpacingCells();
        long reach = neighbourhoodReach(generator);
        Map<String, GalacticCoord> index = anchorsBySuperIndex(generator);
        GalacticCoord best = null;
        double bestDistance = Double.MAX_VALUE;
        for (int dx = -1; dx <= 1; dx++) {
            for (int dy = -1; dy <= 1; dy++) {
                for (int dz = -1; dz <= 1; dz++) {
                    GalacticCoord candidate = index.get(neighbourSuperKey(cell, s, dx, dy, dz));
                    if (candidate == null || !withinNeighbourhood(cell, candidate, reach)) {
                        continue;
                    }
                    double distance = cell.staticFrameDistanceSqTo(candidate);
                    if (best == null || distance < bestDistance
                            || (distance == bestDistance
                                && candidate.cellKey().compareTo(best.cellKey()) < 0)) {
                        best = candidate;
                        bestDistance = distance;
                    }
                }
            }
        }
        return best;
    }

    /**
     * How far a STORED anchor's neighbourhood reaches on each axis, in sectors: half a territory — the
     * box authored bodies are clamped into ({@code SystemContent}) and member cells attribute by.
     */
    static long neighbourhoodReach(IGalaxyGenerator generator) {
        return Math.max(1L, generator.minSpacingCells()) / 2L;
    }

    /**
     * Whether the procedural seat {@code seat} stands as a system: whether its own neighbourhood stays
     * clear of every AUTHORED one.
     *
     * <p>An authored star's pack says what is around it, and procedural content is not part of what it
     * said — a seat whose neighbourhood reaches the authored box is therefore no system at all, for
     * every question: attribution, a survey's territory, a region. The NEIGHBOURHOOD and not the seat
     * alone, because a seat outside the box whose cells cross into it would hand the authored system
     * its bodies.</p>
     *
     * <p>A PINNED procedural system is not authored and does not clear the field around it; it is what
     * the generator put there, frozen.</p>
     *
     * <p>Every seat the generator hands out must be able to say what it owns
     * ({@link IGalaxyGenerator#neighbourhoodOf}); one that cannot is a generator breaking its own
     * contract, and is refused rather than guessed at.</p>
     */
    boolean clearOfAuthored(IGalaxyGenerator generator, long worldSeed, GalacticCoord seat) {
        List<GalacticCoord> near = authoredNear(generator, seat);
        if (near.isEmpty()) {
            return true;
        }
        Optional<SectorBox> owns = generator.neighbourhoodOf(worldSeed, seat);
        if (!owns.isPresent()) {
            throw new IllegalStateException("generator " + generator.getClass().getName() + " handed out the"
                    + " seat " + seat.cellKey() + " and cannot say which cells it owns");
        }
        long reach = neighbourhoodReach(generator);
        for (GalacticCoord authored : near) {
            if (SectorBox.around(authored, reach).intersects(owns.get())) {
                return false;
            }
        }
        return true;
    }

    /**
     * The authored anchors whose neighbourhood could reach {@code seat}'s territory: those in the 27
     * territories around it. A generator's seat owns cells inside its own territory only, and an
     * authored neighbourhood is half a territory to each side, so nothing farther can touch it.
     */
    private List<GalacticCoord> authoredNear(IGalaxyGenerator generator, GalacticCoord seat) {
        int s = generator.minSpacingCells();
        Map<String, List<GalacticCoord>> index = authoredBySuperIndex(generator);
        if (index.isEmpty()) {
            return Collections.emptyList();
        }
        GalacticCoord cell = seat.galacticCell().cellCentre();
        List<GalacticCoord> out = new ArrayList<>();
        for (int dx = -1; dx <= 1; dx++) {
            for (int dy = -1; dy <= 1; dy++) {
                for (int dz = -1; dz <= 1; dz++) {
                    List<GalacticCoord> here = index.get(neighbourSuperKey(cell, s, dx, dy, dz));
                    if (here != null) {
                        out.addAll(here);
                    }
                }
            }
        }
        return out;
    }

    /**
     * Super-cell &rarr; every AUTHORED anchor in it: the stored placements that are not pins. Kept apart
     * from {@link #anchorsBySuperIndex}, which holds one anchor per super-cell and pins as well — a
     * pin sharing an authored anchor's super-cell must not hide the authored neighbourhood from the
     * mask. Rebuilt lazily from the snapshot, never persisted.
     */
    private Map<String, List<GalacticCoord>> authoredBySuperIndex(IGalaxyGenerator generator) {
        int s = generator.minSpacingCells();
        if (authoredBySuper == null || authoredBySuperSpacing != s) {
            Map<String, List<GalacticCoord>> index = new HashMap<>();
            for (GalacticCoord anchor : anchors) {
                if (pinnedAnchorKeys.contains(anchor.cellKey())) {
                    continue;
                }
                String key = superKey(anchor, s);
                List<GalacticCoord> list = index.get(key);
                if (list == null) {
                    list = new ArrayList<>();
                    index.put(key, list);
                }
                list.add(anchor);
            }
            authoredBySuper = index;
            authoredBySuperSpacing = s;
        }
        return authoredBySuper;
    }

    static boolean withinNeighbourhood(GalacticCoord cell, GalacticCoord anchor, long reach) {
        return Math.abs(cell.sectorX() - anchor.sectorX()) <= reach
                && Math.abs(cell.sectorY() - anchor.sectorY()) <= reach
                && Math.abs(cell.sectorZ() - anchor.sectorZ()) <= reach;
    }

    private static String neighbourSuperKey(GalacticCoord cell, int spacing, int dx, int dy, int dz) {
        long s = Math.max(1, spacing);
        return (Math.floorDiv(cell.sectorX(), s) + dx) + "_"
                + (Math.floorDiv(cell.sectorY(), s) + dy) + "_"
                + (Math.floorDiv(cell.sectorZ(), s) + dz);
    }

    /** Lazily (re)build the super-cell &rarr; stored-anchor index; invalidated on spacing change. */
    private Map<String, GalacticCoord> anchorsBySuperIndex(IGalaxyGenerator generator) {
        int s = generator.minSpacingCells();
        if (anchorsBySuper == null || anchorsBySuperSpacing != s) {
            Map<String, GalacticCoord> index = new HashMap<>();
            // The anchor list is in star-id order, so the FIRST anchor into a super-cell is the
            // lowest id — the deterministic winner.
            for (GalacticCoord anchor : anchors) {
                String key = superKey(anchor, s);
                GalacticCoord prev = index.get(key);
                if (prev == null) {
                    index.put(key, anchor);
                } else if (!prev.sameCell(anchor)) {
                    logger.warn("authored anchors {} and {} share one {}-cell super-cell — closer than the "
                            + "spacing guarantee; member cells attribute to the first (fix the XML anchors)",
                            prev, anchor, s);
                }
            }
            anchorsBySuper = index;
            anchorsBySuperSpacing = s;
        }
        return anchorsBySuper;
    }

    private static String superKey(GalacticCoord cell, int spacing) {
        long s = Math.max(1, spacing);
        return Math.floorDiv(cell.sectorX(), s) + "_" + Math.floorDiv(cell.sectorY(), s) + "_"
                + Math.floorDiv(cell.sectorZ(), s);
    }

    // ─── The anchor authoring format (sector triple; anchors sit at cell centre) ──────────────

    /**
     * Parse {@code "sx,sy,sz"} into a cell-centre coord. A blank/absent value defaults silently to the
     * origin (the Sol default); a NON-blank value that fails to parse is a config mistake — it is warned
     * and defaults to the origin rather than silently misplacing the system.
     */
    public static GalacticCoord parseAnchor(String attr) {
        if (attr == null || attr.trim().isEmpty()) {
            return GalacticCoord.ORIGIN;
        }
        String[] parts = attr.split(",");
        if (parts.length == 3) {
            try {
                long sx = Long.parseLong(parts[0].trim());
                long sy = Long.parseLong(parts[1].trim());
                long sz = Long.parseLong(parts[2].trim());
                return GalacticCoord.ofSectorLocal(sx, sy, sz, 0L, 0L, 0L);
            } catch (NumberFormatException e) {
                // fall through to the warn + origin default
            }
        }
        // The channel is looked up here rather than held in a field so this class adds no static
        // state; the name is the one the store logged under, so the line a pack author reads is
        // unchanged.
        LogManager.getLogger("Stellurgy|Universe")
                .warn("malformed galactic anchor \"{}\" (expected \"sectorX,sectorY,sectorZ\"); defaulting to origin",
                        attr);
        return GalacticCoord.ORIGIN;
    }

    /** Format a coord's cell as {@code "sx,sy,sz"} for the {@code <star galacticCoord>} attribute. */
    public static String formatAnchor(GalacticCoord coord) {
        GalacticCoord cell = coord.cellCentre();
        return cell.sectorX() + "," + cell.sectorY() + "," + cell.sectorZ();
    }
}
