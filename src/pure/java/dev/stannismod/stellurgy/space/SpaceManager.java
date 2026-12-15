package dev.stannismod.stellurgy.space;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.function.LongSupplier;

/**
 * Server-side controller for the movable-ship space subsystem: it resolves absolute
 * {@link GalacticCoord}s to logical cells, keeps a fixed pool of physical slot worlds bound to the
 * hottest cells (refcount + lazy LRU eviction), and garbage-collects the on-disk cell store.
 *
 * <p>Two tiers, decoupled:</p>
 * <ul>
 *   <li><b>Slot pool</b> - the {@link SlotBinder#slotDims() N} pre-registered worlds that actually
 *       tick. A cell is <i>materialized</i> by binding it to a slot; only materialized cells are
 *       live. N is the direct performance knob.</li>
 *   <li><b>Cell store</b> - a sparse, coord-keyed on-disk record of <i>modified</i> cells only. A
 *       clean (never-diverged, regenerable) cell is discarded on eviction; a dirty one is flushed to
 *       the store and kept until GC removes it.</li>
 * </ul>
 *
 * <p>This class holds only the pure bookkeeping and policy; every world-touching action goes through
 * the injected {@link SlotBinder}. Time (for last-visit / GC age) comes from the injected
 * {@link LongSupplier} clock (server tick count in production). Single-threaded: all methods run on
 * the server main thread.</p>
 */
public final class SpaceManager {

    /** Garbage-collection policy over the on-disk cell store. */
    public enum GcPolicy { AGE, COUNT, BOTH, NEVER }

    /** Tunables (from {@code StellurgyConfiguration} in production; constructed directly in tests). */
    public static final class Config {
        public final GcPolicy gcPolicy;
        /** Max ticks since last visit before an {@code AGE}/{@code BOTH} GC deletes a stored cell. */
        public final long maxAgeTicks;
        /** Max stored-cell count a {@code COUNT}/{@code BOTH} GC trims down to (LRU first). */
        public final int maxStoredCells;

        public Config(GcPolicy gcPolicy, long maxAgeTicks, int maxStoredCells) {
            this.gcPolicy = gcPolicy;
            this.maxAgeTicks = maxAgeTicks;
            this.maxStoredCells = maxStoredCells;
        }
    }

    /** Raised when a cell must be materialized but every slot is bound to an in-use (refcount&gt;0) cell. */
    public static final class PoolExhaustedException extends RuntimeException {
        public PoolExhaustedException(String message) {
            super(message);
        }
    }

    /**
     * Notified when the pool is full and a live (loaded, idle) cell has to be evicted to free a slot -
     * i.e. the working set is saturated. This is the tier-1 pool-pressure overload signal; production
     * wires it to a WARN log (see {@code SpaceSubsystem}). Kept pure: {@link SpaceManager} takes no
     * logger, it only surfaces the event. {@code wasDirty} = the victim was flushed to the store (true)
     * vs. discarded as regenerable (false).
     */
    @FunctionalInterface
    public interface EvictionListener {
        void onForcedEviction(String cellKey, boolean wasDirty);
    }

    /** Effectively final, process lifetime: built once at class initialisation. */
    private static final EvictionListener NO_EVICTION_LISTENER = (cellKey, wasDirty) -> { };

    /**
     * Per-cell metadata that outlives a single load (drives eviction flush/discard and GC).
     *
     * <p>Only the two genuinely in-memory facts live here. {@code stored} and {@code claimed} are
     * NOT fields: they are DERIVED on demand (from the on-disk store and from the ship ledger
     * respectively), because a field would silently read {@code false} for every cell after a
     * restart. That false answer is destructive rather than merely stale — {@link #evict} would
     * classify a cell a player had built in as regenerable and delete its folder.</p>
     */
    private static final class CellMeta {
        long lastVisitTick;
        boolean dirty;   // diverged from its procedural seed since it was last flushed
    }

    /** Cell keys the ledger reports as occupied by a parked ship — never GC'd. Derived, never stored. */
    private java.util.function.Predicate<String> claimedCells = key -> false;

    /**
     * Install the claimed-cell predicate. A cell is claimed while something the player owns is parked
     * in it, which the ship ledger already knows — so the protection is derived from the ledger
     * rather than tracked as a second, separately-persisted flag that could drift out of step with it.
     */
    public void setClaimedCells(java.util.function.Predicate<String> predicate) {
        this.claimedCells = predicate == null ? key -> false : predicate;
    }

    /** Whether {@code cellKey} has persisted content — asked of the store, never remembered. */
    private boolean isStored(String cellKey) {
        return binder.hasStored(cellKey);
    }

    /** Whether {@code cellKey} is protected from GC — asked of the ledger, never remembered. */
    private boolean isClaimed(String cellKey) {
        return claimedCells.test(cellKey);
    }

    private final SlotBinder binder;
    private final LongSupplier clock;
    private final Config config;
    private final EvictionListener evictionListener;

    /**
     * A materialized cell: which slot holds it, and WHICH CELL IT IS.
     *
     * <p>The coordinate is kept beside the slot because the map's key cannot carry it. A key names a
     * cell; a zoned lattice's width is {@code ZoneScale.cellBlocks(body, primary, tick)} — a property
     * of the zone AT A TICK — so a reader handed only the key cannot put the width back, and any that
     * tries attaches the width of a different moment. Everything that renders or reports per-cell
     * content reads {@link #loadedCells()}, and all of it does arithmetic.</p>
     */
    private static final class Bound {
        final int slot;
        final GalacticCoord coord;

        Bound(int slot, GalacticCoord coord) {
            this.slot = slot;
            this.coord = coord;
        }
    }

    /** cellKey &rarr; the slot it is materialized in, and the cell itself. */
    private final Map<String, Bound> loadedCellToSlot = new HashMap<>();
    /** cellKey &rarr; number of occupants keeping it live. 0 = evict-eligible, still loaded (lazy). */
    private final Map<String, Integer> refCount = new HashMap<>();
    /** cellKey &rarr; persistent metadata. Present for any cell seen since startup. */
    private final Map<String, CellMeta> meta = new HashMap<>();

    public SpaceManager(SlotBinder binder, LongSupplier clock, Config config) {
        this(binder, clock, config, NO_EVICTION_LISTENER);
    }

    public SpaceManager(SlotBinder binder, LongSupplier clock, Config config,
                        EvictionListener evictionListener) {
        this.binder = binder;
        this.clock = clock;
        this.config = config;
        this.evictionListener = evictionListener;
    }

    private CellMeta metaOf(String cellKey) {
        return meta.computeIfAbsent(cellKey, k -> new CellMeta());
    }

    /**
     * Resolve {@code coord} to its cell, ensure that cell is live in a slot, and add one occupant.
     * Returns the slot dim id the cell is bound to.
     *
     * @throws PoolExhaustedException if no slot is free and no loaded cell is evict-eligible.
     */
    public int materialize(GalacticCoord coord) {
        String cellKey = coord.cellKey();
        CellMeta m = metaOf(cellKey);
        m.lastVisitTick = clock.getAsLong();

        Bound already = loadedCellToSlot.get(cellKey);
        Integer slot = already == null ? null : already.slot;
        if (slot != null) {
            // A binding this controller still holds is not a promise that a world is behind it: Forge
            // removes a player-less, chunk-less dimension at tick end without going through the binder,
            // which is precisely the state a cell sits in between its last occupant leaving and its
            // eviction. Re-initialise the slot against the SAME cell rather than hand out a dimension id
            // with nothing behind it — every consumer resolves a ship's world through this binding, and
            // a dead one reads downstream as "the ship is not there".
            if (!binder.isLive(slot)) {
                binder.load(slot, coord);
            }
            refCount.merge(cellKey, 1, Integer::sum);
            return slot;
        }

        int dimId = acquireSlot(cellKey);
        // THE COORDINATE, not the key this method derived from it. The key is this controller's own
        // map identity and stays one; the slot needs the cell itself, because a zoned lattice's width
        // is not recoverable from a name (see SlotBinder.load).
        binder.load(dimId, coord);
        loadedCellToSlot.put(cellKey, new Bound(dimId, coord));
        refCount.put(cellKey, 1);
        return dimId;
    }

    /**
     * Whether {@link #materialize} would succeed for {@code coord} right now — the cell is already
     * live, a slot is free, or an idle cell could be evicted for it. Binds, evicts and counts nothing.
     *
     * <p>A snapshot, not a reservation: the pool can fill between this answer and the materialize it
     * forecasts, so a caller still handles {@link PoolExhaustedException}.</p>
     */
    public boolean canMaterialize(GalacticCoord coord) {
        return loadedCellToSlot.containsKey(coord.cellKey()) || firstFreeSlot() >= 0
                || lruEvictableCell() != null;
    }

    /**
     * Remove one occupant from {@code coord}'s cell. At zero occupants the cell stays loaded but
     * becomes eligible for LRU eviction the next time a slot is needed.
     */
    public void dematerialize(GalacticCoord coord) {
        String cellKey = coord.cellKey();
        Integer count = refCount.get(cellKey);
        if (count == null) {
            return;
        }
        metaOf(cellKey).lastVisitTick = clock.getAsLong();
        if (count <= 1) {
            refCount.put(cellKey, 0);
        } else {
            refCount.put(cellKey, count - 1);
        }
    }

    /** Mark {@code coord}'s cell as diverged from its seed, so eviction flushes it to the store. */
    public void markDirty(GalacticCoord coord) {
        metaOf(coord.cellKey()).dirty = true;
    }

    /** {@code true} iff {@code coord}'s cell has diverged from its seed (an eviction will flush it). */
    public boolean isDirty(GalacticCoord coord) {
        CellMeta m = meta.get(coord.cellKey());
        return m != null && m.dirty;
    }

    /** Number of cells currently bound to a slot (live). */
    public int loadedCellCount() {
        return loadedCellToSlot.size();
    }

    /** Number of reclaimable cell stores, including addon caches without saved region data. */
    public int storedCellCount() {
        return binder.storedCells().size();
    }

    /**
     * Export each known cell's last-visit tick so it can be persisted alongside the ship ledger.
     * Visit times drive age-based GC; without persistence every cell would look freshly visited
     * after a restart and the store would never age out.
     */
    public java.util.Map<String, Long> exportVisits() {
        java.util.Map<String, Long> out = new HashMap<>();
        for (Map.Entry<String, CellMeta> e : meta.entrySet()) {
            out.put(e.getKey(), e.getValue().lastVisitTick);
        }
        return out;
    }

    /** Restore previously exported last-visit ticks. Cells not mentioned keep their current value. */
    public void importVisits(java.util.Map<String, Long> visits) {
        if (visits == null) {
            return;
        }
        for (Map.Entry<String, Long> e : visits.entrySet()) {
            metaOf(e.getKey()).lastVisitTick = e.getValue();
        }
    }

    /** {@code true} iff {@code coord}'s cell is currently materialized in a slot. */
    public boolean isLoaded(GalacticCoord coord) {
        return loadedCellToSlot.containsKey(coord.cellKey());
    }

    /** Answer for a cell bound to no slot: there is no world to name, and saying so beats naming one
     *  at random. Chosen to be a dimension id nothing can ever register. */
    public static final int UNBOUND_SLOT = Integer.MIN_VALUE;

    /**
     * The slot dim {@code coord}'s cell is materialized in right now, or {@link #UNBOUND_SLOT} if it
     * is bound to no slot.
     *
     * <p>This is the ONE place the cell&rarr;slot binding is decided, and every consumer that needs a
     * ship's dimension reads it from here. Slot ids are minted per boot and re-used as cells come and
     * go, so a copy of one kept anywhere else — in a ledger entry, in a tile, on disk — is a cache
     * that goes stale the first time the pool hands that id to a different cell. What survives is the
     * {@link GalacticCoord}; the dimension is DERIVED from it, never carried alongside it.</p>
     */
    public int slotDimOf(GalacticCoord coord) {
        if (coord == null) {
            return UNBOUND_SLOT;
        }
        Bound bound = loadedCellToSlot.get(coord.cellKey());
        return bound == null ? UNBOUND_SLOT : bound.slot;
    }

    /**
     * Every cell materialized right now, as {@code cellKey -> slot dim id} (snapshot copy).
     *
     * <p>This is the set of worlds that ARE cells, and it is the only honest answer to "whose sky is
     * being looked at": a slot world is live because a cell was bound to it, and everyone inside it
     * sees that cell's surroundings regardless of what any ship in it happens to be doing. Anything
     * that renders or reports per-cell content derives its keys from here rather than from the ship
     * ledger &mdash; a ship's lifecycle state says where the SHIP is in its journey, not whether the
     * world it is sitting in exists.</p>
     */
    public Map<GalacticCoord, Integer> loadedCells() {
        // Keyed by the CELL, not by its name. Every consumer of this snapshot goes on to do
        // arithmetic — an observer position, a body bearing, a nebula direction — and a cell rebuilt
        // from a key carries no lattice width, so the old `Map<String,Integer>` handed each of them a
        // coordinate that refuses to answer. The coordinate's own `equals` ignores the width
        // deliberately, so this map behaves exactly as the key-ed one did for lookup and identity.
        Map<GalacticCoord, Integer> out = new HashMap<>();
        for (Bound bound : loadedCellToSlot.values()) {
            out.put(bound.coord, bound.slot);
        }
        return out;
    }

    /** Pick a free slot, else LRU-evict a refcount-0 loaded cell to free one. */
    private int acquireSlot(String incomingCellKey) {
        int free = firstFreeSlot();
        if (free >= 0) {
            return free;
        }
        // All slots bound: evict the least-recently-visited cell with no occupants.
        String victim = lruEvictableCell();
        if (victim == null) {
            throw new PoolExhaustedException(
                    "no free slot and no evict-eligible cell for " + incomingCellKey
                            + " (all " + binder.slotDims().length + " slots in use)");
        }
        // Pool pressure: a live (but idle) bubble is being dropped to make room. Surface it before the
        // eviction resets the dirty flag, so a listener can log the true flush-vs-discard outcome.
        evictionListener.onForcedEviction(victim, metaOf(victim).dirty);
        evict(victim);
        int freed = firstFreeSlot();
        if (freed < 0) {
            throw new IllegalStateException("eviction did not free a slot");
        }
        return freed;
    }

    /** A slot dim id not currently bound to any cell, or {@code -1} if the pool is full. */
    private int firstFreeSlot() {
        List<Integer> boundSlots = new ArrayList<>();
        for (Bound bound : loadedCellToSlot.values()) {
            boundSlots.add(bound.slot);
        }
        for (int dimId : binder.slotDims()) {
            if (!boundSlots.contains(dimId)) {
                return dimId;
            }
        }
        return -1;
    }

    /**
     * The least-recently-visited loaded cell with no occupants, or {@code null} if none is idle.
     *
     * <p>"No occupants" is two questions, not one: nobody holds a CLAIM on the cell (refcount zero),
     * and nobody is standing IN it. The second is asked of the world itself, because a body can be in
     * a cell with no claim behind it — a crew member carried in aboard a ship, or a jump's crew,
     * dismounted into the origin cell one line before that cell's own count is released. Evicting
     * under them unbinds or discards the world they are standing in.</p>
     */
    private String lruEvictableCell() {
        String victim = null;
        long oldest = Long.MAX_VALUE;
        for (Map.Entry<String, Integer> e : refCount.entrySet()) {
            if (e.getValue() != 0 || !loadedCellToSlot.containsKey(e.getKey())) {
                continue;
            }
            if (binder.hasOccupants(loadedCellToSlot.get(e.getKey()).slot)) {
                continue; // somebody is in there; a zero refcount is not permission
            }
            long visit = metaOf(e.getKey()).lastVisitTick;
            if (visit < oldest) {
                oldest = visit;
                victim = e.getKey();
            }
        }
        return victim;
    }

    /** Unbind a loaded cell: dirty &rarr; flush to store; clean &rarr; discard its scratch world. */
    private void evict(String cellKey) {
        int dimId = loadedCellToSlot.get(cellKey).slot;
        CellMeta m = metaOf(cellKey);
        if (m.dirty) {
            binder.unload(dimId);   // saves chunks to the cell's store folder
            m.dirty = false;
        } else if (isStored(cellKey)) {
            binder.unload(dimId);   // unchanged since a prior flush; keep the on-disk copy
        } else {
            binder.discard(dimId);  // regenerable, nothing to persist
        }
        loadedCellToSlot.remove(cellKey);
        refCount.remove(cellKey);
    }

    /**
     * Garbage-collect the on-disk cell store per {@link Config#gcPolicy}. Never touches a loaded or
     * claimed cell. Returns the cell keys deleted from the store.
     */
    public List<String> gc() {
        List<String> deleted = new ArrayList<>();
        if (config.gcPolicy == GcPolicy.NEVER) {
            return deleted;
        }
        long now = clock.getAsLong();
        boolean byAge = config.gcPolicy == GcPolicy.AGE || config.gcPolicy == GcPolicy.BOTH;
        boolean byCount = config.gcPolicy == GcPolicy.COUNT || config.gcPolicy == GcPolicy.BOTH;
        java.util.Set<String> stores = new java.util.LinkedHashSet<>(binder.storedCells());
        java.util.Set<String> attempted = new java.util.HashSet<>();

        if (byAge) {
            List<String> aged = new ArrayList<>();
            for (String key : gcKnownCells(stores)) {
                if (isGcCandidate(key, stores) && now - metaOf(key).lastVisitTick > config.maxAgeTicks) {
                    aged.add(key);
                }
            }
            for (String key : aged) {
                if (vetoed(key, dev.stannismod.stellurgy.api.event.SpaceCellEvent.Reason.AGE,
                        now - metaOf(key).lastVisitTick)) {
                    continue;
                }
                attempted.add(key);
                if (deleteFromStore(key)) {
                    deleted.add(key);
                    stores.remove(key);
                }
            }
        }

        if (byCount) {
            // The loop condition is now answered by the STORE, not by an in-memory counter, so a
            // delete that silently fails (a file still held open, a permission problem) would leave
            // the count unchanged and the same victim chosen again - an endless loop on the server
            // main thread, i.e. a hung server. Each victim therefore gets exactly one attempt.
            while (stores.size() > config.maxStoredCells) {
                String victim = oldestGcCandidate(attempted, stores);
                if (victim == null) {
                    break; // nothing collectable left that this pass has not already tried
                }
                attempted.add(victim);
                if (vetoed(victim, dev.stannismod.stellurgy.api.event.SpaceCellEvent.Reason.COUNT,
                        Long.MIN_VALUE)) {
                    // Marked attempted above, so the next turn of the loop picks the NEXT oldest
                    // rather than offering this one again forever. A listener that vetoes every
                    // candidate holds the store over its ceiling, which is its choice to make.
                    continue;
                }
                if (deleteFromStore(victim)) {
                    deleted.add(victim);
                    stores.remove(victim);
                }
            }
        }
        return deleted;
    }


    /**
     * Offer a cell to anything that would rather keep it, and answer whether it was kept.
     *
     * <p>The collector refuses loaded and claimed cells before it gets here, so what it is about to
     * delete is a cell it believes nobody is using. This is where something that knows better says
     * so.</p>
     */
    private static boolean vetoed(String cellKey,
                                  dev.stannismod.stellurgy.api.event.SpaceCellEvent.Reason reason,
                                  long ticksSinceVisit) {
        return net.minecraftforge.common.MinecraftForge.EVENT_BUS.post(
                new dev.stannismod.stellurgy.api.event.SpaceCellEvent.CollectPre(
                        cellKey, reason, ticksSinceVisit));
    }

    /**
     * Every cell GC must consider: those seen since startup PLUS everything still in the on-disk
     * store. The union matters after a restart — an earlier session's cells are absent from the
     * in-memory map, and without the store half they would never be collected at all.
     */
    private java.util.Set<String> gcKnownCells(java.util.Set<String> stores) {
        java.util.Set<String> keys = new java.util.LinkedHashSet<>(meta.keySet());
        for (String stored : stores) {
            if (!meta.containsKey(stored)) {
                // First sight of a cell this session with no surviving visit record — an older save,
                // or one whose record did not persist. Treat it as seen NOW rather than at tick zero:
                // an unseeded entry reads as infinitely old and would be deleted by the very next
                // age sweep, destroying content purely because we had forgotten about it.
                metaOf(stored).lastVisitTick = clock.getAsLong();
            }
            keys.add(stored);
        }
        return keys;
    }

    private boolean isGcCandidate(String cellKey, java.util.Set<String> stores) {
        return stores.contains(cellKey) && !isClaimed(cellKey) && !loadedCellToSlot.containsKey(cellKey);
    }

    /** The least recently visited collectable cell that is not in {@code skip}, or {@code null}. */
    private String oldestGcCandidate(java.util.Set<String> skip, java.util.Set<String> stores) {
        String victim = null;
        long oldest = Long.MAX_VALUE;
        for (String key : gcKnownCells(stores)) {
            if (skip.contains(key)) {
                continue;
            }
            long visit = metaOf(key).lastVisitTick;
            if (isGcCandidate(key, stores) && visit < oldest) {
                oldest = visit;
                victim = key;
            }
        }
        return victim;
    }

    private boolean deleteFromStore(String cellKey) {
        try {
            binder.deleteStore(cellKey);
        } catch (CellStoreDeletionException failed) {
            return false;
        }
        meta.remove(cellKey);
        return true;
    }
}
