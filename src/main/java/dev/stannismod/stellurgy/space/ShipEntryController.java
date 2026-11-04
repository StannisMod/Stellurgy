package dev.stannismod.stellurgy.space;

import net.minecraft.util.math.BlockPos;
import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.Logger;

import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.function.LongSupplier;

/**
 * The tier-2 <b>entry on-ramp</b>: how a ship first enters space. Entry is ASCENT — a pilot climbs
 * past the launch dimension's {@code orbitLine()} — a phase distinct from the
 * hyperjump; ascent is the SAFE exit, not the only one. The flight computer's tick detects the
 * crossing and calls {@link #requestEntry}; this controller then:
 *
 * <ol>
 *   <li>resolves the launch planet's galactic address through the universe registry (its OWN zone
 *       cell), falling back to the configured home-system anchor;</li>
 *   <li>places the ship on a spawn RING outside the descent shell — the hysteresis contract with
 *       the descent trigger, so an entry can never immediately re-descend;</li>
 *   <li>materializes the cell (an exhausted pool REFUSES entry — the ship simply stays below the
 *       ceiling), then hands the momentary crossing + async settle to the shared
 *       {@link ShipCrossingService};</li>
 *   <li>on settle, rigid-teleports the pose to the honest-3D realization of the entry coordinate
 *       (the cell is centred on the world origin, so world position = local position on every
 *       axis) and settles the ship in the {@link ShipLedger}.</li>
 * </ol>
 *
 * <p>Crossing + re-assembly are asynchronous, so the settle runs over several ticks with retries
 * inside {@link ShipCrossingService}. World-touching operations go through the shared
 * {@link ShipCrossingService.Ops} seam (production: {@code VSShipCrossingOps}) so the state machine
 * is testable without VS. Server main thread only.</p>
 */
public final class ShipEntryController {

    /** Effectively final, process lifetime: built once at class initialisation. */
    private static final Logger LOGGER = LogManager.getLogger("stellurgy/space");

    /**
     * The proximity radius (chart blocks) of a body that has NO size — a belt, a station slot — and
     * the floor under every body's {@link DescentShell}. A body with a radius is approached at its
     * shell, not here. {@code tunable}.
     */
    public static final long DESCENT_RADIUS_BLOCKS = 512L;

    /**
     * Entry spawn-ring distance from the launch body's POI (blocks, cell-local), for a body with no
     * size of its own. MUST stay strictly greater than {@link #DESCENT_RADIUS_BLOCKS} — the
     * entry&harr;descent hysteresis contract (an entering ship never spawns inside the descent
     * trigger). {@code tunable}.
     *
     * <p>For a body that HAS a radius the ring follows the shell instead of this constant — see
     * {@link #entryRingAround}. The hysteresis is a relation between the two, not a pair of numbers,
     * and it stopped being expressible as a pair the moment the shell started depending on the body.</p>
     */
    public static final long ENTRY_RING_BLOCKS = DESCENT_RADIUS_BLOCKS * 2L;

    /**
     * The ring an entering ship spawns on around {@code body} — always strictly outside that body's
     * descent shell, so a ship that has just entered is never already inside the trigger it is about
     * to fly towards.
     */
    public static long entryRingAround(dev.stannismod.stellurgy.universe.SystemBody body) {
        long shell = dev.stannismod.stellurgy.space.DescentShell.radiusAround(body);
        return Math.max(ENTRY_RING_BLOCKS, shell * 2L);
    }

    /** Ticks a ship waits after a refused/failed entry before the ceiling check may re-trigger. */
    private static final int RETRY_COOLDOWN_TICKS = 100;

    /** Paste-lane geometry inside a slot world: entries paste along their own -Z row so they can
     *  never overlap a transit ARRIVAL lane (those paste along +X at z = 0). */
    private static final int ENTRY_PASTE_Z = -1024;
    private static final int ENTRY_PASTE_Y = 200;
    private static final int ENTRY_LANE_STRIDE = 64;
    private static final int ENTRY_LANE_COUNT = 8;

    /** Resolves a launch dimension id to the launch BODY's full galactic address (cell + local
     *  offset), or {@code null} for "no placement" (the config home anchor is used). Production
     *  wires the universe registry's {@code coordForPlanet} + zone-body match. */
    @FunctionalInterface
    public interface LaunchCoordResolver {
        GalacticCoord launchBodyAddress(int dimId);
    }

    private final SpaceManager space;
    private final ShipLedger ledger;
    private final ShipCrossingService crossing;
    private final LaunchCoordResolver coordResolver;
    private final LongSupplier clock;

    /** shipId -> earliest tick a refused/failed entry may re-trigger. */
    private final Map<UUID, Long> retryAfter = new HashMap<>();
    private int laneCounter;

    /**
     * Why the last {@link #requestEntry} ended where it did. Six of the seven outcomes used to share
     * a single bare {@code false}, and four of those are silent by design — so from outside, a ship
     * that asked to enter and was declined was indistinguishable from one whose ceiling check never
     * fired at all. That is not a diagnostic nicety: those are the two halves of "the ship is still
     * under the line", and they have opposite causes.
     */
    public enum Decision {
        /** The caller had no ship identity to enter with. */
        NO_SHIP_ID,
        /** This ship's own entry crossing is already in flight. */
        ALREADY_ENTERING,
        /** The ledger already holds this ship: it is in space, not below a ceiling. */
        ALREADY_IN_SPACE,
        /** A previous refusal or failure armed the retry cooldown, and it has not run out. */
        COOLDOWN,
        /** No physics ship at the flight computer — it was never on one, or it unloaded mid-check. */
        NO_SHIP_POSITION,
        /** The cell pool is full: entry refused, the crew told, the cooldown armed. */
        REFUSED_POOL_FULL,
        /** The cut produced no paste: the ship stayed put, the crew was re-seated, cooldown armed. */
        CROSSING_FAILED,
        /** The crossing started — the ship has left the launch world. */
        STARTED
    }

    private Decision lastDecision;
    private UUID lastDecisionShip;
    private long lastDecisionTick = Long.MIN_VALUE;
    private int lastDecisionCrew = -1;

    /** The last decision {@link #requestEntry} reached, or {@code null} if it has never been asked —
     *  and "never asked" is exactly the answer a silent ship needs, so it is a value, not a gap. */
    public Decision lastDecision() {
        return lastDecision;
    }

    /** The ship {@link #lastDecision()} was reached for. */
    public UUID lastDecisionShip() {
        return lastDecisionShip;
    }

    /** The tick {@link #lastDecision()} was reached on, or {@link Long#MIN_VALUE} if never. */
    public long lastDecisionTick() {
        return lastDecisionTick;
    }

    /** How many people the last REFUSAL had to tell ({@code -1} if the last decision was not one). */
    public int lastDecisionCrew() {
        return lastDecisionCrew;
    }

    /** Record where this request stopped, and answer the caller. */
    private boolean decided(Decision decision, UUID shipId, long now) {
        lastDecision = decision;
        lastDecisionShip = shipId;
        lastDecisionTick = now;
        if (decision != Decision.REFUSED_POOL_FULL) {
            lastDecisionCrew = -1;
        }
        return decision == Decision.STARTED;
    }

    public ShipEntryController(SpaceManager space, ShipLedger ledger, ShipCrossingService.Ops ops,
                               LaunchCoordResolver coordResolver, LongSupplier clock) {
        this.space = space;
        this.ledger = ledger;
        this.crossing = new ShipCrossingService(ops);
        this.coordResolver = coordResolver;
        this.clock = clock;
    }

    /**
     * Pure trigger predicate for the flight computer's ceiling check: entry fires from a
     * planet-side dimension (never a slot/hyperspace world) once the ship's pose has climbed past
     * the dimension's orbit line.
     *
     * <p><b>It does not ask who is at the controls</b> — see the same note on
     * {@code DescentController.shouldTriggerDescent}. Leaving an atmosphere is as physical as
     * entering one, and the {@code pilotPresent} conjunct this carried until 2026-08-11 was passed
     * as a literal {@code true} by every production call site. The case its call-site gate was
     * documented to protect — an unmanned hulk drifting up and launching itself — is not a state
     * the flight computer produces: with no input a ship falls or is commanded to hold, and the
     * only way it rises is a retained cruise setpoint, which is a ship under way.</p>
     */
    public static boolean shouldTriggerEntry(boolean isSpaceSubsystemWorld,
                                             double shipWorldY, int orbitHeight) {
        return !isSpaceSubsystemWorld && shipWorldY > orbitHeight;
    }

    /**
     * How far below the physics mod's own altitude clamp the entry line is forced. The clamp is a
     * hard per-tick cap on the ship's pose, so a trigger that requires {@code shipY > line} can
     * only ever fire if the line sits comfortably BELOW the clamp - this margin is the room the
     * ship needs to demonstrably cross the line before the clamp stops it.
     */
    public static final int PHYSICS_CLAMP_ENTRY_MARGIN = 16;

    /**
     * The orbit line entry actually fires on: the dimension's configured orbit height, capped
     * below the physics mod's hard altitude clamp by {@link #PHYSICS_CLAMP_ENTRY_MARGIN}. With
     * stock configs both numbers are 1000, which used to make the trigger line physically
     * unreachable - the ship stopped dead at an invisible wall and the branch's headline feature
     * never fired. Deriving the line from the live clamp keeps the two from ever desyncing,
     * whatever either config says. An infinite {@code physicsCeiling} (physics mod absent) leaves
     * the configured orbit height untouched.
     */
    public static int effectiveEntryCeiling(int orbitHeight, double physicsCeiling) {
        if (Double.isInfinite(physicsCeiling)) {
            return orbitHeight;
        }
        return (int) Math.min(orbitHeight, physicsCeiling - PHYSICS_CLAMP_ENTRY_MARGIN);
    }

    /**
     * Begin an entry for the ship whose flight computer sits at {@code afcPos} in dimension
     * {@code launchDimId}: resolve the target coordinate, materialize its cell, run the crossing,
     * and queue the multi-tick settle. Returns {@code true} if the crossing was started (the ship
     * has left the launch world). Refusals (exhausted pool) and failures message the crew and arm
     * a retry cooldown — the ship stays below the ceiling and the check may fire again later.
     */
    public boolean requestEntry(int launchDimId, BlockPos afcPos, UUID shipId) {
        long now = clock.getAsLong();
        if (shipId == null) {
            return decided(Decision.NO_SHIP_ID, null, now);
        }
        if (crossing.isCrossing(shipId)) {
            return decided(Decision.ALREADY_ENTERING, shipId, now);
        }
        if (ledger.get(shipId) != null) {
            return decided(Decision.ALREADY_IN_SPACE, shipId, now);
        }
        Long cooldown = retryAfter.get(shipId);
        if (cooldown != null && now < cooldown) {
            return decided(Decision.COOLDOWN, shipId, now);
        }

        double[] shipPos = crossing.ops().shipWorldPosition(launchDimId, afcPos);
        if (shipPos == null) {
            return decided(Decision.NO_SHIP_POSITION, shipId, now);
        }
        final GalacticCoord entryCoord = resolveEntryCoord(launchDimId, shipId);

        final int slotDim;
        try {
            slotDim = space.materialize(entryCoord);
        } catch (SpaceManager.PoolExhaustedException full) {
            // Refuse entry: a normal, surfaced outcome — the ship stays below the ceiling and the
            // pilot KEEPS HIS SEAT. The crew is only READ here (a capture would dismount it), so a
            // refusal costs the crew nothing but the message.
            // WHO was told, counted where the telling happens. "The pilot never saw the refusal" has
            // two causes — nobody was found to tell, or the message was sent and did not arrive — and
            // they are one silence from outside this method.
            List<CrewTransfer.Crew> told = crossing.ops().peekCrew(launchDimId, afcPos, shipPos);
            lastDecisionCrew = told == null ? 0 : told.size();
            LOGGER.warn("[SPACE] entry refused for ship {}: {} (told {} aboard)",
                    shipId, full.getMessage(), lastDecisionCrew);
            crossing.ops().messageCrew(told, "msg.shipentry.refused");
            retryAfter.put(shipId, now + RETRY_COOLDOWN_TICKS);
            return decided(Decision.REFUSED_POOL_FULL, shipId, now);
        }

        // Capture only now, with the cell GRANTED — the last refusal is behind — and still before
        // the cut: the crossing cuts the seat blocks, and a post-cut capture finds nothing.
        final List<CrewTransfer.Crew> crew = crossing.ops().captureCrew(launchDimId, afcPos, shipPos, shipId);

        int lane = (laneCounter++ % ENTRY_LANE_COUNT);
        double[] pose = CellWorldMapper.poseWorldOf(entryCoord);
        BlockPos anchor = crossing.begin(shipId, launchDimId, shipPos, slotDim,
                lane * ENTRY_LANE_STRIDE, ENTRY_PASTE_Y, ENTRY_PASTE_Z, crew, pose,
                new ShipCrossingService.Completion() {
                    @Override
                    public void settled(UUID id) {
                        ledger.settle(id, entryCoord);
                        crossing.ops().messageCrew(crew, "msg.shipentry.arrived");
                        LOGGER.info("[SPACE] entry settled: ship {} at {} (slot {})",
                                id, entryCoord, slotDim);
                        // The trip is announced once, on completion, and named for its planet side:
                        // the craft LEFT a planet and is now in space. `world` is where it ended up.
                        net.minecraft.world.World arrivedIn = net.minecraftforge.common
                                .DimensionManager.getWorld(slotDim);
                        if (arrivedIn == null) {
                            LOGGER.warn("[SPACE] entry of ship {} not announced: slot dim {} is not"
                                    + " loaded", id, slotDim);
                            return;
                        }
                        net.minecraftforge.common.MinecraftForge.EVENT_BUS.post(
                                new dev.stannismod.stellurgy.api.event.ShipCrossingEvent
                                        .LeftPlanet(arrivedIn, id == null ? null : id.toString(),
                                        CellCrossingController.playersOf(crew),
                                        launchDimId, slotDim, entryCoord));
                    }

                    @Override
                    public void abandoned(UUID id) {
                        // The arrival never finished. The ship is somewhere in the slot world (the
                        // cell is dirty, so it flushes) — which place depends on the half that
                        // stalled, and the crossing's own give-up line names it; do not claim one
                        // here. Keep the destination owned, and report the failed arrival to followers.
                        ledger.markArrivalFailed(id, entryCoord);
                        crossing.ops().messageCrew(crew, "msg.shipentry.failed");
                        LOGGER.error("[SPACE] entry settle never completed for ship {} arriving in "
                                + "slot {} - see the crossing give-up line above for which half "
                                + "stalled", id, slotDim);
                    }
                });
        if (anchor == null) {
            LOGGER.error("[SPACE] entry crossing failed for ship {} from dim {}", shipId, launchDimId);
            space.dematerialize(entryCoord);
            // A null anchor means the cut never produced a paste — the ship is (best-effort) still
            // intact in the launch world, so put the already-captured crew back on their seats
            // before messaging them; a missing seat just leaves that rider standing.
            crossing.ops().reseat(launchDimId,
                    new BlockPos(shipPos[0], shipPos[1], shipPos[2]), crew, shipId, null);
            crossing.ops().messageCrew(crew, "msg.shipentry.failed");
            retryAfter.put(shipId, now + RETRY_COOLDOWN_TICKS);
            return decided(Decision.CROSSING_FAILED, shipId, now);
        }
        // The paste diverged the cell from its procedural seed — eviction must flush, not discard.
        space.markDirty(entryCoord);
        LOGGER.info("[SPACE] entry crossing started: ship {} -> cell {} (slot {})",
                shipId, entryCoord.cellKey(), slotDim);
        return decided(Decision.STARTED, shipId, now);
    }

    /** {@link #entryPoint} for this launch, against the live registry and the space clock. The ring
     *  bearing is derived from the ship id, so simultaneous entries at one body spread out. */
    private GalacticCoord resolveEntryCoord(int launchDimId, UUID shipId) {
        GalacticCoord address = coordResolver.launchBodyAddress(launchDimId);
        if (address == null) {
            address = GalacticCoord.ORIGIN;
        }
        return entryPoint(dev.stannismod.stellurgy.universe.UniverseRegistry.bodiesAtOnServer(address),
                launchDimId, clock.getAsLong(), address, SpaceSubsystem.frames(), shipId.hashCode());
    }

    /**
     * Where an entering ship is put: in the cell its launch body's address names, on that body's OWN
     * entry ring ({@link #entryRingAround(dev.stannismod.stellurgy.universe.SystemBody)}), drawn about
     * where the body stands at {@code tick} in that cell's frame — the same point a {@code GO_TO} its orbit
     * makes the sphere about, so a ship that has just entered is on its body's orbit.
     *
     * <p><b>The address is a name, not a place.</b> Where the body stands comes from its own frame and
     * ephemeris, and it is placed in the cell through the cell's frame ({@link CellFrames#positionInCell}).
     * A cell rides its primary, so a planet that is its cell's primary stands at the cell's centre
     * whatever its orbit has carried it to; its absolute position is not a cell name plus an offset.</p>
     *
     * <p><b>{@code systemBodies} is the whole SYSTEM the address belongs to</b> — its star, every planet,
     * every moon ({@code UniverseRegistry#systemBodiesAt}) — and the ring is the launch body's, never the
     * widest among them: that is the star's, millions of blocks across. Every other body stands elsewhere,
     * so a ring drawn about the launch body clears their shells by the distance between them, not by its
     * own width.</p>
     *
     * <p><b>Matched on the launch DIMENSION.</b> The one a ship is leaving is the body whose dimension it
     * launched from.</p>
     *
     * <p><b>With no system at the address</b> — an unplaced launch, the config home anchor — there is no
     * position better than the name, and the ship is put the flat {@link #ENTRY_RING_BLOCKS} off it.
     * <b>With a system there and the launch body not in it</b> the universe is broken, not configured:
     * the ship is put the same way, and that is REPORTED, because a ship ringed about a name reads as a
     * working arrival until the pilot looks out of a window.</p>
     *
     * <p>The ring lies in the plane of the cell through the body, as every standoff does
     * ({@link StandoffRing}).</p>
     */
    public static GalacticCoord entryPoint(
            java.util.List<dev.stannismod.stellurgy.universe.SystemBody> systemBodies,
            int launchDimId, long tick, GalacticCoord address, CellFrames frames, int seed) {
        for (dev.stannismod.stellurgy.universe.SystemBody b : systemBodies) {
            if (b.dimId() != launchDimId) {
                continue;
            }
            GalacticCoord cell = address.cellCentre();
            BlockDelta there = frames.positionInCell(cell, b.absoluteAt(tick), tick);
            return StandoffRing.pointAround(cell.plusLocalSaturating(there.dx(), there.dy(), there.dz()),
                    entryRingAround(b), seed);
        }
        if (!systemBodies.isEmpty()) {
            LOGGER.warn("[SPACE] launch dimension {} is not a body of the system at its own address {} — {} "
                    + "body(ies) are in that system and none of them is it. Putting the entry {} blocks off the NAME, which is "
                    + "where this body would be only if it never moved; if it orbits, the ship is being put "
                    + "beside a place the planet has left.",
                    launchDimId, address.cellKey(), systemBodies.size(), ENTRY_RING_BLOCKS);
        }
        return StandoffRing.pointAround(address, ENTRY_RING_BLOCKS, seed);
    }

    /** Advance every in-flight entry one tick (the shared crossing settle loop). */
    public void tick() {
        crossing.tick();
    }

    /** Whether {@code shipId} has an entry in flight. */
    public boolean isEntering(UUID shipId) {
        return crossing.isCrossing(shipId);
    }

    /** Number of in-flight entries. */
    public int enteringCount() {
        return crossing.crossingCount();
    }
}
