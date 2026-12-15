package dev.stannismod.stellurgy.space;

import java.util.HashMap;
import java.util.Map;
import java.util.UUID;

/**
 * The authoritative server-side record of every tier-2 ship known to the space subsystem:
 * {@code shipId -> (galactic coordinate, cell, lifecycle state)}.
 *
 * <p><b>Where a ship is, not which world it is in.</b> The ledger deliberately holds no slot
 * dimension id. A slot id is minted per boot and re-used as cells come and go, so a copy of one
 * stored here would be a cache of {@link SpaceManager}'s cell&rarr;slot map — and a cache that
 * nothing refreshes, since the coordinate can be updated without the binding changing and the
 * binding can change without the coordinate moving. Ask {@link SpaceManager#slotDimOf} for the
 * dimension; it is derived from the coordinate this ledger owns.</p>
 *
 * <p><b>Key discipline:</b> the key is the ship's DURABLE id — the UUID minted at tier-2 assembly
 * and persisted in the Advanced Flight Computer's tile NBT (crossings carry tile NBT verbatim, so
 * it survives every jump). The physics mod's own ship UUID is re-minted on every re-assembly and
 * must never key an entry here.</p>
 *
 * <p><b>Refcount ownership:</b> a {@link State#SETTLED} entry owns ONE occupant refcount on its
 * cell (the {@link SpaceManager#materialize} the settling performed). Whoever moves the ship out
 * of the cell (a transit departure, a descent) releases that refcount and updates the entry —
 * terminal destruction returns that owned claim through the same manager.</p>
 *
 * <p>In-memory only (rebuilt as ships re-enter); NBT persistence is a follow-up concern. This is
 * the fix for transit-arrival amnesia: an arrived ship's coordinate now lives here instead of
 * being dropped with the finished transit. Server main thread only.</p>
 */
public final class ShipLedger {

    /** A ledgered ship's lifecycle state. */
    public enum State {
        /** Occupying a cell (owns one occupant refcount on it). */
        SETTLED,
        /** Parked in the shared hyperspace world while its coordinate advances logically. */
        IN_TRANSIT
    }

    /** One ship's ledger record. Immutable value — updates replace the entry. */
    public static final class Entry {
        public final GalacticCoord coord;
        public final State state;
        /**
         * Whether the SHIP knows where it is. The server always does — this is the ship's own fix,
         * which a misjump can lose. A ship that has lost it cannot aim a jump until it re-localizes,
         * and re-localization always succeeds eventually, so this can never strand a ship forever.
         */
        public final boolean positionKnown;
        /**
         * The radius of the smallest sphere about the ship's position that holds its whole hull, blocks, as
         * the ship last measured it in its own world ({@link #updatePosition}); NaN while it has not measured
         * itself since it came into space. Carried unchanged through a crossing and a jump: they move the
         * hull, they do not change it. What lets a ship whose world is not loaded be approached outside its
         * hull.
         */
        public final double hullRadius;
        /** The arrival crossing gave up before a healthy position report superseded it. */
        public final boolean arrivalFailed;

        Entry(GalacticCoord coord, State state, boolean positionKnown, double hullRadius, boolean arrivalFailed) {
            this.coord = coord;
            this.state = state;
            this.positionKnown = positionKnown;
            this.hullRadius = hullRadius;
            this.arrivalFailed = arrivalFailed;
        }

        public String cellKey() {
            return coord.cellKey();
        }
    }

    /**
     * Told every time a ship is recorded as settled in a cell — the one moment every way into a cell
     * (a seam or zone crossing, a jump arrival, an entry from a planet, a restore) passes through.
     */
    @FunctionalInterface
    public interface SettleObserver {
        void settled(UUID shipId, GalacticCoord coord);
    }

    private final Map<UUID, Entry> ships = new HashMap<>();
    private final SettleObserver settleObserver;

    /**
     * @param settleObserver told of every {@link #settle}, after the entry is written; production
     *                       hangs on it what becoming a place costs a body whose zone a craft has
     *                       just entered
     */
    public ShipLedger(SettleObserver settleObserver) {
        this.settleObserver = settleObserver;
    }

    /**
     * Record {@code shipId} as settled at {@code coord}. The caller has just materialized that cell
     * (or handed over an existing refcount); the entry now owns it. The slot the cell landed in is
     * not recorded — {@link SpaceManager#slotDimOf} answers that from the binding it already keeps,
     * and is right even after the pool has re-shuffled its ids.
     */
    public void settle(UUID shipId, GalacticCoord coord) {
        ships.put(shipId, new Entry(coord, State.SETTLED, true, hullRadiusOf(shipId), false));
        settleObserver.settled(shipId, coord);
    }

    /**
     * Record {@code shipId} as settled at {@code coord} with its arrival marked failed — the crossing
     * gave up before a healthy position report superseded it. The ship is IN the cell, so the observer
     * fires for it as for any settle; what the flag costs a reader is {@link Entry#arrivalFailed}.
     */
    public void markArrivalFailed(UUID shipId, GalacticCoord coord) {
        ships.put(shipId, new Entry(coord, State.SETTLED, true, hullRadiusOf(shipId), true));
        settleObserver.settled(shipId, coord);
    }

    /**
     * Mark {@code shipId} in transit toward {@code target} (its origin refcount has been released
     * by the departure). The recorded coordinate is the TARGET — the logical integration detail
     * stays with the transit machinery; the ledger answers "where is/will be this ship".
     */
    public void beginTransit(UUID shipId, GalacticCoord target) {
        ships.put(shipId, new Entry(target, State.IN_TRANSIT, true, hullRadiusOf(shipId), false));
    }

    /**
     * Refresh a SETTLED ship's coordinate from its live pose, and its hull's radius from the measurement
     * taken with it (the flight computer's per-tick self-report). A no-op for a ship that is not settled —
     * a parked ship's coordinate is owned by the transit integrator, not by a stale pose. A NaN
     * {@code hullRadius} — a tick on which the hull's record held no blocks to measure, between a
     * crossing's cut and its settle — keeps the radius last measured.
     */
    public void updatePosition(UUID shipId, GalacticCoord coord, double hullRadius) {
        Entry e = ships.get(shipId);
        if (e == null || e.state != State.SETTLED) {
            return;
        }
        ships.put(shipId, new Entry(coord, State.SETTLED, true,
                Double.isNaN(hullRadius) ? e.hullRadius : hullRadius,
                Double.isNaN(hullRadius) && e.arrivalFailed));
    }

    /**
     * Put back a SETTLED ship as a save recorded it — where it was and the hull it last measured. The
     * restart's one writer ({@link ShipLedgerData#loadInto}); the observer fires as for any settle,
     * because a restart must realize the zone a saved ship still occupies.
     */
    void restoreSettled(UUID shipId, GalacticCoord coord, double hullRadius, boolean arrivalFailed) {
        ships.put(shipId, new Entry(coord, State.SETTLED, true, hullRadius, arrivalFailed));
        settleObserver.settled(shipId, coord);
    }

    /** The hull radius {@code shipId} last measured, NaN when it is unknown here or never measured. */
    private double hullRadiusOf(UUID shipId) {
        Entry e = ships.get(shipId);
        return e == null ? Double.NaN : e.hullRadius;
    }

    /**
     * Record whether {@code shipId} knows where it is. Set false by a misjump, true again by a
     * re-localization; unknown ships are ignored rather than invented.
     */
    public void setPositionKnown(UUID shipId, boolean known) {
        Entry entry = ships.get(shipId);
        if (entry != null) {
            ships.put(shipId, new Entry(entry.coord, entry.state, known, entry.hullRadius, entry.arrivalFailed));
        }
    }

    /** Whether {@code shipId} knows where it is; an unknown ship is not lost, it is simply unknown. */
    public boolean isPositionKnown(UUID shipId) {
        Entry entry = ships.get(shipId);
        return entry == null || entry.positionKnown;
    }

    /** The ledger record for {@code shipId}, or {@code null} if unknown. */
    public Entry get(UUID shipId) {
        return ships.get(shipId);
    }

    /** Remove {@code shipId} (left the subsystem entirely, e.g. descended onto a planet). */
    public void remove(UUID shipId) {
        ships.remove(shipId);
    }

    /** Terminal loss returns a settled vessel's one cell claim; crossings own their own transfers. */
    public void onShipUnnamed(UUID shipId, dev.stannismod.stellurgy.api.event.ShipLifecycleEvent.Cause cause,
                              SpaceManager space) {
        if (cause != dev.stannismod.stellurgy.api.event.ShipLifecycleEvent.Cause.DESTROYED) return;
        Entry entry = ships.get(shipId);
        if (entry == null || entry.state != State.SETTLED) return;
        ships.remove(shipId);
        space.markDirty(entry.coord);
        space.dematerialize(entry.coord);
    }

    /** Number of ledgered ships. */
    public int size() {
        return ships.size();
    }

    /**
     * Whether any settled ship occupies the cell {@code cellKey}. This is what makes a cell
     * "claimed": the protection follows the thing the player actually owns, so it needs no separate
     * flag of its own that could drift out of step with the ledger or fail to survive a restart.
     */
    public boolean holdsShipIn(String cellKey) {
        if (cellKey == null) {
            return false;
        }
        for (Entry e : ships.values()) {
            if (e.state == State.SETTLED && cellKey.equals(e.cellKey())) {
                return true;
            }
        }
        return false;
    }

    /** A read-only copy of the ledger (probe/diagnostic surface). */
    public Map<UUID, Entry> snapshot() {
        return new HashMap<>(ships);
    }
}
