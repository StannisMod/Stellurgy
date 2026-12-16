package dev.stannismod.stellurgy.test.server;

import dev.stannismod.stellurgy.api.FreeFlightPhysics;
import dev.stannismod.stellurgy.test.*;
import org.junit.After;
import org.junit.Test;

import static org.junit.Assert.assertTrue;

/**
 * A pilot seat's mount faces where its SHIP faces.
 *
 * <p>The dummy a pilot rides is bound to a seat block that lives in the ship's subspace while the
 * ship itself flies around the world, and it is snapped onto the seat's live world position every
 * tick. Its POSITION therefore tracks the ship — but position is only half of a mount. Anything that
 * asks the thing the player is riding <em>which way am I pointing</em> reads its ROTATION, and a
 * rotation nobody writes is a constant: it answers "due south" on every ship, on every heading, for
 * ever. That is not a rendering nicety — it is a mount that lies about the ship it is glued to.
 *
 * <p><b>The arrangement has to be able to fail.</b> A freshly assembled ship sits on the axis, where
 * a stuck-at-zero rotation and the true heading are the same number. So the ship is TURNED first and
 * the turn is read back off the ship itself; the assertion only means something after that gate, and
 * the gate is a hard failure rather than a skip.
 *
 * <p>Gated on the server's real VS presence; skips cleanly otherwise.</p>
 */
public class VSSeatDummyFacesTheShipTest extends AbstractSharedServerTest {

    /**
     * How far the ship — and its mount with it — must have turned from the assembled heading, in
     * degrees.
     *
     * <p>The TEST'S OWN sensitivity bar: below a right angle the assertion below could pass on a
     * mount whose rotation never moved, which is the defect it exists for.</p>
     */
    private static final double TURNED_WELL_AWAY_DEG = 45.0;


    private static final int SRC_X = 8800, SRC_Y = FixtureSite.OPEN_AIR_Y, SRC_Z = 8800;

    /** Quaternion for a ~90-degree yaw about world +Y: far from the fixture's own axis-aligned heading. */
    private static final double TURN_QW = 0.70711, TURN_QY = 0.70711;

    /** Degrees. Generous: what is under test is that the mount TURNS WITH the ship, not the controller's
     *  settling error, and a hovering attitude hold parks within a couple of degrees. */
    private static final double YAW_TOLERANCE_DEG = 6.0;

    @Test
    public void theSeatMountTurnsWithItsShip() throws Exception {

        int[] bp = placeFixture(FixtureSite.openAir(0, SRC_X, SRC_Z), "with-pilot-seat");
        long buildMark = events.mark();
        String asm = act("stellurgytest rocket assemble 0 " + bp[0] + " " + bp[1] + " " + bp[2]).raw();
        ShipBirth birth = ShipBirth.ofPress(events, buildMark, 0, bp, asm, USABLE_TICKS,
                "the craft whose seat mount must turn with it");
        builtShip = birth.physicsId;
        assertTrue("the pilot-seat build must route to a ship, not a rocket: " + birth,
                birth.rocketsBorn.isEmpty());

        // The craft this scenario built, by the name its assembler minted, and the physics id that
        // name maps to once its own announcement says it is usable.
        String shipId = ArrangementFailure.arranged(
                () -> birth.awaitUsable(c -> read(c).raw(), events, USABLE_TICKS));

        PilotSeat seat = PilotSeat.byId(c -> read(c).raw(), 0, shipId)
                .requireFound("the pilot seat must be found in the assembled ship, or nothing below is measured");
        int seatX = seat.seatX, seatY = seat.seatY, seatZ = seat.seatZ;

        String mountAt = arrange("stellurgytest vs seat-mount-at 0 " + seatX + " " + seatY + " " + seatZ).raw();
        assertTrue("the seat's mount dummy must spawn: " + mountAt, Reply.of(mountAt).ok());

        // Where the ship points BEFORE the turn, and where its mount thinks it points. Asked by the
        // id resolved above: a lookup at the build site was defended as "the one positional lookup
        // this scenario can defend — the ship has not moved", but not having moved is a fact about
        // THIS craft and says nothing about how many others are standing there.
        double shipYawBefore = shipYawOf(ShipInfo.byId(c -> read(c).raw(), 0, shipId));
        double mountYawBefore = mountYaw(seatX, seatY, seatZ);

        // ── TURN THE SHIP ───────────────────────────────────────────────────────────────────────
        // Commanded on an UNMANNED ship: a seated pilot's own input would overwrite the attitude
        // target every tick. The ship hovers while the controller slews it round — at the rate THIS
        // hull slews (slewTo's computed stretch), not a fixed dose: the premise this test used to
        // carry, that the controller turns a fixed amount per tick, holds only for a hull light
        // enough to follow its command, and the gate below still reads how far the ship actually
        // turned before the mount's agreement is asserted.
        assertTrue("the attitude hold must accept the yaw command",
                Reply.of(arrange("stellurgytest vs point-by-id 0 " + shipId
                        + " " + TURN_QW + " 0.0 " + TURN_QY + " 0.0").raw()).bool("commanded"));

        slewTo(shipId, q -> arcBetween(q, new FreeFlightPhysics.Quat(TURN_QW, 0.0, TURN_QY, 0.0))
                        <= SLEW_ARRIVED_RAD,
                "a probe-held yaw of this ship within " + SLEW_ARRIVED_RAD + " rad of the commanded heading",
                "the yaw onto the commanded heading must be reached");
        double shipYawAfter = shipYawOf(ShipInfo.byId(c -> read(c).raw(), 0, shipId));

        // The gate: unless the SHIP really turned, "the mount agrees with the ship" is a comparison
        // of two zeroes and would be green on a build where nothing writes the mount at all.
        double shipTurned = Math.abs(wrapDegrees(shipYawAfter - shipYawBefore));
        assertTrue("the ship itself must have turned well away from its assembled heading, or the "
                        + "assertion below cannot fail (ship yaw " + shipYawBefore + " -> " + shipYawAfter
                        + ", turned " + shipTurned + " deg)",
                shipTurned > TURNED_WELL_AWAY_DEG);

        // ── THE SUBJECT ─────────────────────────────────────────────────────────────────────────
        double mountYawAfter = mountYaw(seatX, seatY, seatZ);
        assertTrue("the mount must have turned WITH its ship - a mount whose rotation never moves is "
                        + "a mount that reports the wrong heading to everything that asks it (mount yaw "
                        + mountYawBefore + " -> " + mountYawAfter + " while the ship turned " + shipTurned
                        + " deg)",
                Math.abs(wrapDegrees(mountYawAfter - mountYawBefore)) > TURNED_WELL_AWAY_DEG);
        assertTrue("the mount must face where its ship faces (mount yaw " + mountYawAfter
                        + " vs ship yaw " + shipYawAfter + ")",
                Math.abs(wrapDegrees(mountYawAfter - shipYawAfter)) <= YAW_TOLERANCE_DEG);
    }

    /** The physics id of the craft this scenario built; turning it keeps the id. */
    private String builtShip;

    @After
    public void disposeOfTheCraft() throws Exception {
        if (builtShip != null) {
            Disposal.ship(c -> arrange(c).raw(), events, 0, builtShip);
            builtShip = null;
        }
    }

    /** Server ticks for the craft to be named and become usable: one or two ticks away. */
    private static final int USABLE_TICKS = 200;

    /** This class's reader of the server's ordered event log. */
    private final Events events =
            new Events(c -> read(c).raw(), ticks -> GameTicks.advance(client(), GameTicks.server(), ticks), evictionReports());

    // --- observation --------------------------------------------------------------------------------

    /** The mount's own yaw, off the seat block it is bound to. */
    private double mountYaw(int seatX, int seatY, int seatZ) throws Exception {
        String status = read("stellurgytest vs seat-status 0 " + seatX + " " + seatY + " " + seatZ).raw();
        assertTrue("the seat's bound mount must be found for its rotation to be read: " + status,
                Reply.of(status).bool("dummyFound"));
        return extractDouble(status, "dummyYaw");
    }

    /** The ship's own heading, out of the attitude quaternion VS reports for it. */
    private double shipYawOf(ShipInfo ship) {
        FreeFlightPhysics.Quat q = new FreeFlightPhysics.Quat(ship.qw, ship.qx, ship.qy, ship.qz);
        return FreeFlightPhysics.eulerFromQuat(q)[0];
    }

    private static double wrapDegrees(double deg) {
        double d = deg % 360.0;
        if (d >= 180.0) {
            d -= 360.0;
        }
        if (d < -180.0) {
            d += 360.0;
        }
        return d;
    }


    /**
     * WHERE this scenario's craft stands, and the first link that says the volume is empty.
     *
     * <p>What stood here was a pair: a {@code clearArea} that ran a chunk warmup and an air fill
     * over {@code y-2 .. y+12}, and a {@code placeFixture} that laid the blocks. The fill DUG
     * rather than asked, and threw away its own answer — {@code placed}, the count of blocks that
     * were standing in the volume. The shared builder asks instead, and on an open-air site
     * anything found is an arrangement failure that names itself. The warmup went with it: the
     * fill force-loads every chunk in its own box, so the first link was already doing that job.</p>
     *
     * <p>HALO 4 and HEIGHT 12 are the old volume's own numbers, kept rather than re-derived:
     * they are what this scenario's green runs were taken over.</p>
     */
    private int[] placeFixture(FixtureSite site, String variant) throws Exception {
        return RocketFixture.placeAt(site, c -> arrange(c).raw(), variant, 4, 12,
                "the craft this scenario builds stands in this volume");
    }

    private static String extractString(String json, String key) {
        // absence is the answer, and WHICH answer is the CALLER's: this verb is handed a
        // FIELD name, so it cannot know what a missing one means — and the callers here
        // include waits, which read the shape that does not carry the field yet.
        return Reply.of(json).textOr(key, null);
    }

    private static int extractInt(String json, String key) {
        // absence is the answer, and WHICH answer is the CALLER's: this verb is handed a
        // FIELD name, so it cannot know what a missing one means — and the callers here
        // include waits, which read the shape that does not carry the field yet.
        return Reply.of(json).integerOr(key, Integer.MIN_VALUE);
    }

    private static double extractDouble(String json, String key) {
        // absence is the answer, and WHICH answer is the CALLER's: this verb is handed a
        // FIELD name, so it cannot know what a missing one means — and the callers here
        // include waits, which read the shape that does not carry the field yet.
        return Reply.of(json).numberOr(key, 0.0);
    }
}
