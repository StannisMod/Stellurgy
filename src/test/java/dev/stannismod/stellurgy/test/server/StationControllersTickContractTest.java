package dev.stannismod.stellurgy.test.server;

import dev.stannismod.stellurgy.test.Reply;
import dev.stannismod.stellurgy.test.StationInfo;
import dev.stannismod.stellurgy.test.contract.Pins;
import dev.stannismod.stellurgy.test.contract.RedWitness;
import org.junit.Test;

import static dev.stannismod.stellurgy.test.ArrangementFailure.requireArranged;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNotEquals;
import static org.junit.Assert.assertTrue;

/**
 * station-controller tick behaviour contracts.
 *
 * <p>{@link StationControllersSmokeTest} already pins "block places, tile
 * ticks without crashing" for the three station controllers. This suite
 * pins the next layer: the player-visible "set target &rarr; station walks
 * toward target" loop.</p>
 *
 * <p>Setup per test:</p>
 * <ol>
 *   <li>Load the space dim ({@code StellurgyConfiguration.spaceDimId}, default
 *       {@code -2}) — the controllers' update() short-circuits when
 *       {@code world.provider} is not a {@code WorldProviderSpace}.</li>
 *   <li>Create a station orbiting overworld (uses the existing
 *       {@code stellurgytest station create} probe; spawn coords are reported
 *       via {@code stellurgytest station info}).</li>
 *   <li>Place the controller block at the station's spawn coords.</li>
 *   <li>Set the controller's target via the new
 *       {@code stellurgytest station controller-set-target} probe.</li>
 *   <li>Force-tick the controller.</li>
 *   <li>Read the station's actual orbital distance / gravity / rotation
 *       via the extended {@code stellurgytest station info}; assert it has
 *       moved from baseline toward target.</li>
 * </ol>
 *
 * <p>Loose-bound pins — production walks the value at a fixed
 * accel/tick rate. Contract
 * is "moves at all in the right direction", not "moves by exactly
 * 0.02 units/tick".</p>
 */
public class StationControllersTickContractTest extends AbstractSharedServerTest {

    private static final int SPACE_DIM = -2;

    private static final String STATION_ID = "id";

    /**
     * Pin: altitude controller, given a target via the probe and
     * force-ticked, makes the station's actual orbital distance walk
     * toward that target.
     *
     * <p>Production formula (per
     * {@link dev.stannismod.stellurgy.tile.station.TileStationAltitudeController#update}):
     * {@code finalVel = angVel ± min(|difference|, acc)} with
     * {@code acc = 0.02}. Pin doesn't assert exact 0.02/tick — that's
     * impl — only that the walk is non-zero in the right direction.</p>
     * Pins INV-STN-10 (the altitude controller walks the station's orbital distance toward its target).
     */
    @Pins({"INV-STN-10", "INV-STN-14"})
    @RedWitness(verdict = "toward the target", member = "TileStationAltitudeController#update", at = "double next = current +",
            replacedBy = "double next = current -",
            fails = "station's orbitalDistance must move toward the target", on = "2026-10-19")
    @RedWitness(verdict = "ramps", member = "TileStationAltitudeController#update",
            at = "double next = current + (diff < 0 ? Math.max(diff, -acc) : Math.min(diff, acc));",
            replacedBy = "double next = current + diff;",
            fails = "a target change must ramp rather than snap", on = "2026-10-26")
    @Test
    public void altitudeControllerWalksStationOrbitalDistanceTowardTarget()
            throws Exception {
        arrange("stellurgytest dim load " + SPACE_DIM);

        int stationId = createStation();
        int[] origin = stationSpawn(stationId);
        int cx = origin[0], cy = 128, cz = origin[2];

        // Pre-load chunk at the station's coords + place the controller.
        arrange("stellurgytest fill " + SPACE_DIM + " " + (cx - 1) + " " + cy + " " + (cz - 1)
                + " " + (cx + 1) + " " + cy + " " + (cz + 1) + " minecraft:air").raw();
        String place = arrange("stellurgytest place " + SPACE_DIM + " " + cx + " " + cy + " " + cz
                + " stellurgy:altitudeController").raw();
        assertTrue("altitude controller must place: " + place,
                Reply.of(place).bool("placed"));

        // Snapshot pre-tick orbital distance.
        double preDist = station(stationId).orbitalDistance;

        // Set target via the new probe — pick a value definitely
        // different from the current orbital distance.
        int target = (int) (preDist + 50);
        String setTarget = act("stellurgytest station controller-set-target "
                + SPACE_DIM + " " + cx + " " + cy + " " + cz + " 0 " + target).raw();
        assertTrue("controller-set-target must succeed: " + setTarget,
                Reply.of(setTarget).ok());

        // Sanity: station info now reports the target.
        int actualTarget = station(stationId).targetOrbitalDistance();
        assertTrue("station's targetOrbitalDistance must reflect the "
                        + "controller-set-target write; target=" + target
                        + " actualTarget=" + actualTarget,
                actualTarget == target);

        // Force-tick the controller. Production walks 0.02 per tick, so
        // 200 ticks -> ≤4.0 movement. Generous budget so even a slow
        // harness sees a non-zero delta.
        act("stellurgytest tile force-tick " + SPACE_DIM + " " + cx + " " + cy + " " + cz
                + " 200").raw();

        double postDist = station(stationId).orbitalDistance;

        assertNotEquals("station's actual orbitalDistance must have moved "
                        + "from baseline after 200 controller ticks "
                        + "(player-visible 'altitude controller does "
                        + "something' contract); preDist=" + preDist
                        + " postDist=" + postDist + " target=" + target,
                preDist, postDist, 1e-9);
        // Direction check: post moved TOWARD target (preDist < target ->
        // postDist > preDist).
        assertTrue("station's orbitalDistance must move toward the target "
                        + "(not away from it); preDist=" + preDist
                        + " postDist=" + postDist + " target=" + target,
                Math.abs(postDist - target) < Math.abs(preDist - target));
        // A target fifty units away is a RAMP, not a jump: after these ticks the station is on its way
        // and not yet there. A walk that took the whole difference in one step lands on the target
        // exactly (current + difference), which no amount of floating-point drift turns into this.
        assertTrue("a target change must ramp rather than snap: after 200 ticks the station must be on"
                        + " its way and not yet at the target; preDist=" + preDist + " postDist=" + postDist
                        + " target=" + target,
                postDist != target);
    }

    /**
     * Pin: the gravity controller, given a target through its slider, makes the station's actual
     * gravity walk toward that target.
     *
     * <p>The controller's redstone button is set OFF first, as a player does in its screen: with the
     * button ON (its default) and no signal, every tick rewrites the target to the minimum, which is
     * where a fresh station's gravity already stands — so nothing could move, and "gravity is below
     * one" held with no controller at all. The target is read back from the station after the slider
     * write, and the start is read before the ticks, so the verdict compares the walk against a
     * target that differs from where it began.</p>
     * Pins INV-STN-11 (the gravity controller walks the station's gravity toward its target).
     */
    @Pins({"INV-STN-11", "INV-STN-14"})
    @RedWitness(verdict = "toward the target", member = "TileStationGravityController#update",
            at = "spaceObject.getProperties().setGravitationalMultiplier((float) finalVel);", replacedBy = "",
            fails = "station's gravity must move toward the controller's target", on = "2026-10-19")
    @RedWitness(verdict = "ramps", member = "TileStationGravityController#update",
            at = "double finalVel = angVel + (difference < 0 ? Math.max(difference, -acc) : Math.min(difference, acc));",
            replacedBy = "double finalVel = angVel + difference;",
            fails = "a gravity target must be ramped toward rather than snapped to", on = "2026-10-26")
    @Test
    public void gravityControllerWalksStationGravityTowardTarget() throws Exception {
        arrange("stellurgytest dim load " + SPACE_DIM);

        int stationId = createStation();
        int[] origin = stationSpawn(stationId);
        int cx = origin[0], cy = 130, cz = origin[2];

        arrange("stellurgytest fill " + SPACE_DIM + " " + (cx - 1) + " " + cy + " " + (cz - 1)
                + " " + (cx + 1) + " " + cy + " " + (cz + 1) + " minecraft:air");
        String place = arrange("stellurgytest place " + SPACE_DIM + " " + cx + " " + cy + " " + cz
                + " stellurgy:gravityController").raw();
        assertTrue("gravity controller must place: " + place,
                Reply.of(place).bool("placed"));

        Reply redstone = arrange("stellurgytest station controller-set-redstone "
                + SPACE_DIM + " " + cx + " " + cy + " " + cz + " OFF");
        assertTrue("controller-set-redstone OFF must succeed: " + redstone, redstone.ok());
        // The start is read BEFORE the slider moves: the controller ticks with the world between two
        // probe calls, so a start read after the slider would already include whatever the walk did
        // in those ticks — and a walk that snapped would have arrived before it was read.
        double preGravity = station(stationId).gravity();
        Reply setTarget = act("stellurgytest station controller-set-target "
                + SPACE_DIM + " " + cx + " " + cy + " " + cz + " 0 50");
        assertTrue("controller-set-target must succeed: " + setTarget, setTarget.ok());

        StationInfo before = station(stationId);
        double targetGravity = before.targetGravityPercent() / 100D;
        dev.stannismod.stellurgy.test.ArrangementFailure.requireArranged(
                "the slider's target must differ from where the station's gravity starts: "
                        + before.raw(), Math.abs(targetGravity - preGravity) > 0.01);

        act("stellurgytest tile force-tick " + SPACE_DIM + " " + cx + " " + cy + " " + cz
                + " 200").raw();

        StationInfo after = station(stationId);
        double postGravity = after.gravity();
        assertTrue("station's gravity must move toward the controller's target; pre=" + preGravity
                        + " post=" + postGravity + " target=" + targetGravity + " info=" + after.raw(),
                Math.abs(postGravity - targetGravity) < Math.abs(preGravity - targetGravity));
        // The same ramp on gravity. The multiplier is stored as a float, so "arrived" is read to the
        // float's resolution at this magnitude (2^-23 of one, about 1.2e-7) and not to the double's.
        assertTrue("a gravity target must be ramped toward rather than snapped to: after 200 ticks the"
                        + " station must be on its way and not yet at the target; pre=" + preGravity
                        + " post=" + postGravity + " target=" + targetGravity + " info=" + after.raw(),
                Math.abs(postGravity - targetGravity) > FLOAT_RESOLUTION_AT_ONE);
    }

    /** One unit in the last place of a float near 1.0, 2^-23 — the finest "arrived" a float can say. */
    private static final double FLOAT_RESOLUTION_AT_ONE = Math.ulp(1.0f);

    /**
     * Pin: orientation controller writes target rotations-per-hour into
     * the station and tick walks the station's rotation toward it.
     *
     * <p>Production: {@code setProgress(id, val)} writes
     * {@code targetRotationsPerHour[id] = val - 60} (60 = getTotalProgress/2).
     * The update() loop walks {@code deltaRotation} toward
     * {@code targetRPH/72000}.</p>
     * Pins INV-STN-12 (the orientation controller walks the station's rotation toward its target).
     */
    @Pins("INV-STN-12")
    @RedWitness(member = "TileStationOrientationController#update", at = "spaceObject.setDeltaRotation(finalVel, dirs[i]);",
            replacedBy = "", fails = "station's rotation around EAST must move from baseline", on = "2026-10-19")
    @Test
    public void orientationControllerWalksStationRotationTowardTarget()
            throws Exception {
        arrange("stellurgytest dim load " + SPACE_DIM);

        int stationId = createStation();
        int[] origin = stationSpawn(stationId);
        int cx = origin[0], cy = 132, cz = origin[2];

        arrange("stellurgytest fill " + SPACE_DIM + " " + (cx - 1) + " " + cy + " " + (cz - 1)
                + " " + (cx + 1) + " " + cy + " " + (cz + 1) + " minecraft:air");
        String place = arrange("stellurgytest place " + SPACE_DIM + " " + cx + " " + cy + " " + cz
                + " stellurgy:orientationController").raw();
        assertTrue("orientation controller must place: " + place,
                Reply.of(place).bool("placed"));

        double preRotEast = station(stationId).rotationEast();

        // setProgress(0, 100) -> targetRotationsPerHour[0] = 100 - 60 = 40
        // -> angular velocity target = 40/72000 ~ 5.5e-4. Default ~0 ->
        // walk at acc per tick.
        int progress = 100;
        String setTarget = act("stellurgytest station controller-set-target "
                + SPACE_DIM + " " + cx + " " + cy + " " + cz + " 0 " + progress).raw();
        assertTrue("controller-set-target must succeed: " + setTarget,
                Reply.of(setTarget).ok());

        int actualTargetRph0 = station(stationId).targetRotationsPerHour(0);
        // targetRotationsPerHour[0] = progress - 60 = 40.
        assertTrue("station's targetRPH0 must reflect controller-set-target "
                        + "write; progress=" + progress
                        + " actualTargetRph0=" + actualTargetRph0,
                actualTargetRph0 == progress - 60);

        // Force-tick. acc = getMaxRotationalAcceleration() — small but
        // non-zero; 400 ticks should produce a measurable delta.
        act("stellurgytest tile force-tick " + SPACE_DIM + " " + cx + " " + cy + " " + cz
                + " 400").raw();

        double postRotEast = station(stationId).rotationEast();

        assertNotEquals("station's rotation around EAST must move from "
                        + "baseline after 400 controller ticks; preRotEast="
                        + preRotEast + " postRotEast=" + postRotEast,
                preRotEast, postRotEast, 1e-12);
    }

    /**
     * INV-STN-08: an anchored station is not moved by its controllers — the altitude and the spin
     * setters they drive do nothing while the station is anchored.
     *
     * <p>Two stations built alike, each with an altitude controller and an orientation controller
     * standing on it and given the same targets: an altitude far above the station's own, and a spin
     * about the east axis. One station is anchored. Both controllers are ticked the same number of
     * times (their own update, the code a loaded station runs every tick). The free station is the
     * control — its altitude and its spin rate both move — and the anchored one's are exactly where they
     * were, each read once before and once after.</p>
     *
     * <p>What this does not see: a writer of altitude or spin other than these two controllers (the space
     * elevator zeroes spin through the same setter, not staged here); the integrated angle, which a
     * still station does not change either way.</p>
     */
    @Pins("INV-STN-08")
    @RedWitness(verdict = "an anchored station keeps its altitude",
            member = "SpaceStationObject#setOrbitalDistance", at = "if (!isAnchored()) {",
            replacedBy = "if (Boolean.TRUE) {",
            fails = "an anchored station keeps its altitude", on = "2026-10-26")
    @RedWitness(verdict = "an anchored station keeps its spin rate",
            member = "SpaceStationObject#setDeltaRotation", at = "if (!isAnchored()) {",
            replacedBy = "if (Boolean.TRUE) {",
            fails = "an anchored station keeps its spin rate", on = "2026-10-26")
    @Test
    public void anAnchoredStationIsNotMovedByItsControllers() throws Exception {
        int anchored = arrange("stellurgytest station create 0").requireOk().integer("id");
        int free = arrange("stellurgytest station create 0").requireOk().integer("id");
        requireArranged("the first station must be anchored",
                arrange("stellurgytest station set-anchor " + anchored + " true").ok()
                        && StationInfo.byId(c -> read(c).raw(), anchored).anchored);
        int[] anchoredBlocks = standControllersOn(anchored);
        int[] freeBlocks = standControllersOn(free);

        // Read BEFORE the targets are given: the world ticks the controllers between commands too, and the
        // spin rate reaches its target within one of those ticks, so a reading taken after the targets
        // would already be the moved value.
        StationInfo anchoredBefore = StationInfo.byId(c -> read(c).raw(), anchored);
        StationInfo freeBefore = StationInfo.byId(c -> read(c).raw(), free);
        giveTargets(anchoredBlocks);
        giveTargets(freeBlocks);
        tickControllers(anchoredBlocks);
        tickControllers(freeBlocks);
        StationInfo anchoredAfter = StationInfo.byId(c -> read(c).raw(), anchored);
        StationInfo freeAfter = StationInfo.byId(c -> read(c).raw(), free);

        requireArranged("the free station's controllers must move it — its altitude and its spin rate —"
                        + " else the controllers were never driving and the anchored station's stillness says"
                        + " nothing: " + freeBefore + " -> " + freeAfter,
                freeAfter.orbitalDistance != freeBefore.orbitalDistance
                        && freeAfter.rotationEast() != freeBefore.rotationEast());
        assertEquals("an anchored station keeps its altitude while its controller asks for another: "
                        + anchoredBefore + " -> " + anchoredAfter,
                anchoredBefore.orbitalDistance, anchoredAfter.orbitalDistance, 0.0);
        assertEquals("an anchored station keeps its spin rate while its controller asks for another: "
                        + anchoredBefore + " -> " + anchoredAfter,
                anchoredBefore.rotationEast(), anchoredAfter.rotationEast(), 0.0);
    }

    /**
     * Stand an altitude controller on the station's spawn block and an orientation controller beside it.
     * Answers {dim, x, y, z} of the altitude controller; the orientation controller is at x + 1.
     */
    private int[] standControllersOn(int stationId) throws Exception {
        StationInfo info = StationInfo.byId(c -> read(c).raw(), stationId);
        requireArranged("the station must have a spawn point to build on: " + info, info.hasSpawn());
        int dim = Reply.of(info.raw()).integer("stationDim");
        int x = info.spawnX();
        int y = info.spawnY();
        int z = info.spawnZ();
        requireArranged("an altitude controller must stand on the station",
                arrange("stellurgytest place " + dim + " " + x + " " + y + " " + z
                        + " stellurgy:altitudeController").bool("placed"));
        requireArranged("an orientation controller must stand beside it",
                arrange("stellurgytest place " + dim + " " + (x + 1) + " " + y + " " + z
                        + " stellurgy:orientationController").bool("placed"));
        return new int[]{dim, x, y, z};
    }

    /**
     * Give both controllers targets the station is not at: the altitude slider at its top, and the
     * east-axis spin slider ten steps above its middle (its middle is no spin).
     */
    private void giveTargets(int[] blocks) throws Exception {
        Reply altitude = act("stellurgytest station controller-set-target " + blocks[0] + " " + blocks[1] + " "
                + blocks[2] + " " + blocks[3] + " 0 190");
        requireArranged("the altitude controller must take its target: " + altitude, altitude.ok());
        Reply spin = act("stellurgytest station controller-set-target " + blocks[0] + " " + (blocks[1] + 1) + " "
                + blocks[2] + " " + blocks[3] + " 0 70");
        requireArranged("the orientation controller must take its target: " + spin, spin.ok());
    }

    /** Twenty ticks of each controller's own update. */
    private void tickControllers(int[] blocks) throws Exception {
        requireArranged("the altitude controller must tick", act("stellurgytest tile force-tick " + blocks[0] + " "
                + blocks[1] + " " + blocks[2] + " " + blocks[3] + " 20").ok());
        requireArranged("the orientation controller must tick", act("stellurgytest tile force-tick " + blocks[0]
                + " " + (blocks[1] + 1) + " " + blocks[2] + " " + blocks[3] + " 20").ok());
    }

    // ─── helpers ─────────────────────────────────────────────────────────

    private int createStation() throws Exception {
        String create = arrange("stellurgytest station create 0").raw();
        assertTrue("station create failed: " + create,
                Reply.of(create).ok());
        Reply mReply = Reply.of(create);
        assertTrue("no station id in create response: " + create, mReply.has(STATION_ID));
        return Integer.parseInt(mReply.text(STATION_ID));
    }

    /** What the server says about one station. */
    private StationInfo station(int stationId) throws Exception {
        return StationInfo.byId(c -> read(c).raw(), stationId);
    }

    private int[] stationSpawn(int stationId) throws Exception {
        StationInfo info = station(stationId);
        return new int[]{info.spawnX(), 128, info.spawnZ()};
    }
}
