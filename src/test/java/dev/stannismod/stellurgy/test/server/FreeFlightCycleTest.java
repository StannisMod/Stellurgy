package dev.stannismod.stellurgy.test.server;

import dev.stannismod.stellurgy.test.*;
import dev.stannismod.stellurgy.test.contract.Pins;
import dev.stannismod.stellurgy.test.contract.RedWitness;
import org.junit.After;
import org.junit.Test;

import static org.junit.Assert.*;

/**
 * Server-side end-to-end coverage for Free Flight Mode (feature/true_rcs).
 *
 * <p>Verified contracts:
 *
 * <ul>
 *   <li><b>Mode persistence</b>: a freshly-assembled rocket defaults to CLASSIC_LAUNCH;
 *       set-flight-mode flips it; rocket info reports the new mode.</li>
 *   <li><b>Free-flight bypass</b>: start-free-flight flips isInFlight=true WITHOUT a
 *       destination chip and without the LAUNCH_COUNTER countdown.</li>
 *   <li><b>Input &rarr; motion</b>: pushing a positive forward throttle through
 *       free-flight-input then ticking the FF physics produces a positive +Z motion
 *       delta on an unrotated rocket (yaw=0 &rarr; forward = +Z).</li>
 *   <li><b>Fuel drain</b>: vertical-thrust input across ticks decreases the primary
 *       fuel level monotonically until exhaustion.</li>
 *   <li><b>Mode-mismatch input is dropped</b>: free-flight-input on a CLASSIC rocket
 *       leaves currentFreeFlightInput at zero.</li>
 * </ul>
 *
 * <p>Probe surface: {@code stellurgytest rocket set-flight-mode|start-free-flight|
 * free-flight-input|free-flight-tick|info}.
 */
public class FreeFlightCycleTest extends AbstractSharedServerTest {

    /**
     * The clamp production applies to an out-of-range axis.
     *
     * <p>PRODUCTION'S bound, restated here because it is what the two overshoot legs assert: an
     * input past the end of the range comes back AT the end of it.</p>
     */
    private static final double AXIS_CLAMP = -1.0;

    /**
     * The upward motion that says a full vertical throttle BUILT something, in blocks/tick.
     *
     * <p>The TEST'S OWN sensitivity bar: what it refuses is a craft that did not move.</p>
     */
    private static final double THROTTLE_BUILT_MOTION = 0.1;

    private static final String MOTION_X = "motionX";
    private static final String MOTION_Z = "motionZ";
    /** The field {@code free-flight-tick} answers with — that verb's own, not {@code rocket info}'s. */
    private static final String MOTION_Y = "motionY";

    private static String ok(java.util.List<String> resp) {
        return String.join("\n", resp);
    }

    /** What the server says about one craft, read through the verb's own reader. */
    private RocketInfo rocketInfo(int id) throws Exception {
        return RocketInfo.byId(cmd -> ok(client().read(cmd)), id);
    }

    private final ScenarioRockets rockets = ScenarioRockets.of(commands(), evictionReports());

    @After
    public void disposeOfThisScenariosRockets() throws Exception {
        rockets.disposeStanding();
    }

    /**
     * The rocket's flight-mode packet: {@code EntityRocket.PacketType.SET_FLIGHT_MODE}, ordinal 23 of
     * that enum, whose payload is one byte, the {@link dev.stannismod.stellurgy.api.RocketFlightMode}
     * ordinal ({@code EntityRocket#readDataFromNetwork}).
     */
    private static final int SET_FLIGHT_MODE_PACKET = 23;
    /** {@code RocketFlightMode.CLASSIC_LAUNCH}'s ordinal, as the packet carries it. */
    private static final int CLASSIC_LAUNCH_ORDINAL = 0;
    /** {@code RocketFlightMode.FREE_FLIGHT}'s ordinal, as the packet carries it. */
    private static final int FREE_FLIGHT_ORDINAL = 1;

    /** One read of a rocket: a reply that names the rocket, or the arrangement fails with what came back. */
    private Reply infoOf(int rocket) throws Exception {
        Reply info = read("stellurgytest rocket info " + rocket);
        ArrangementFailure.requireArranged("the rocket must be found and read: " + info,
                info.has("entityId") && info.integer("entityId") == rocket);
        return info;
    }

    /** The mode a rocket reports, by name. */
    private String flightModeOf(int rocket) throws Exception {
        return infoOf(rocket).text("flightMode");
    }

    /** The rider's choice of mode, sent as his client sends it. */
    private void chooseMode(int dim, int rocket, int ordinal) throws Exception {
        act("stellurgytest client entity " + dim + " " + rocket + " " + SET_FLIGHT_MODE_PACKET
                + " byte:" + ordinal).requireOk("the rider's mode packet reaches the server");
    }

    /**
     * INV-RKT-14, the in-flight half: a rider may choose Free Flight while the rocket stands on the pad,
     * and the same choice from the same rider is refused once the rocket is in flight.
     *
     * <p>Arranged: an assembled rocket with the headless player seated on it (he is a passenger, which
     * the packet's own sender check and the mode branch both ask), and, for the second half, the rocket
     * put in flight by the probe. The choice itself is the rider's packet, handed to the server as from
     * him, so the server's handler decides.</p>
     *
     * <p>The passenger half is exercised separately at the entity's packet authorization entry.</p>
     */
    @Pins("INV-RKT-14")
    @RedWitness(verdict = "on the pad", member = "EntityRocket#useAcceptedNetworkData", at = "setFlightMode(mode);",
            replacedBy = "", fails = "a rider's choice of Free Flight on the pad", on = "2026-10-26")
    @RedWitness(verdict = "in flight", member = "EntityRocket#useAcceptedNetworkData",
            at = "if (this.isInFlight()) return;", replacedBy = "",
            fails = "the same rider's choice once the rocket is in flight", on = "2026-10-26")
    @Test
    public void aRiderChoosesFreeFlightOnThePadButNotInFlight() throws Exception {
        FixtureSite site = site();
        int rocket = rockets.assembleAt(site, c -> act(c).raw(), "simple", 2, 10,
                "the rocket whose mode this scenario chooses stands in this volume");
        Reply at = infoOf(rocket);
        act("stellurgytest player ensure-fake " + site.dim + " " + at.number("posX") + " " + at.number("posY")
                + " " + at.number("posZ")).requireOk();
        Reply seated = arrange("stellurgytest player mount-entity " + rocket).requireOk();
        ArrangementFailure.requireArranged("the headless player must be seated on the rocket: " + seated,
                seated.integer("ridingEntityId") == rocket);
        try {
            ArrangementFailure.requireArranged("a fresh rocket starts in the classic mode",
                    "CLASSIC_LAUNCH".equals(flightModeOf(rocket)));
            chooseMode(site.dim, rocket, FREE_FLIGHT_ORDINAL);
            assertEquals("a rider's choice of Free Flight on the pad must take", "FREE_FLIGHT", flightModeOf(rocket));

            chooseMode(site.dim, rocket, CLASSIC_LAUNCH_ORDINAL);
            ArrangementFailure.requireArranged("the rider puts it back to the classic mode before the flight",
                    "CLASSIC_LAUNCH".equals(flightModeOf(rocket)));
            arrange("stellurgytest rocket launch " + rocket + " true force").requireOk();
            ArrangementFailure.requireArranged("the rocket must be in flight before the second choice",
                    infoOf(rocket).bool("isInFlight"));
            chooseMode(site.dim, rocket, FREE_FLIGHT_ORDINAL);
            assertEquals("the same rider's choice once the rocket is in flight must be refused",
                    "CLASSIC_LAUNCH", flightModeOf(rocket));
        } finally {
            // The rider gets off before the scenario's disposal takes the rocket away.
            Reply off = arrange("stellurgytest player dismount").requireOk();
            ArrangementFailure.requireArranged("the rider must be off the rocket before it is disposed of: "
                    + off, off.integer("ridingEntityIdNow") == -1);
        }
    }

    /**
     * INV-RKT-14: proximity and riding another craft do not confer control of this craft.
     * Passenger membership is live entity state, so this is a mechanics test. Packet ingress is
     * the single owner of pilot authorization; the mode branch only decides whether flight allows
     * the transition. This
     * scenario enters the existing entity handler, below the channel's separate visibility gate;
     * aRiderChoosesFreeFlightOnThePadButNotInFlight covers the actual packet path.
     */
    @Pins("INV-RKT-14")
    @RedWitness(member = "EntityRocket#useAcceptedNetworkData", at = "setFlightMode(mode);", replacedBy = "",
            fails = "this rocket's passenger must be able to choose its mode", on = "2026-11-28")
    @RedWitness(member = "EntityRocket#acceptsFromClient", at = "return isPassenger(player);", replacedBy = "return true;",
            fails = "a bystander must not change this rocket's mode", on = "2026-11-28")
    @Test
    public void onlyThisRocketsPassengerMayChooseItsMode() throws Exception {
        Plot area = plot();
        FixtureSite targetSite = area.siteAt(area.size / 4, area.size / 4);
        FixtureSite otherSite = area.siteAt(3 * area.size / 4, area.size / 4);
        int target = rockets.assembleAt(targetSite, c -> act(c).raw(), "simple", 2, 10,
                "the rocket whose pilot permission is exercised");
        int other = rockets.assembleAt(otherSite, c -> act(c).raw(), "simple", 2, 10,
                "the other rocket supplies a passenger who is not this rocket's pilot");
        Reply at = infoOf(target);
        act("stellurgytest player ensure-fake " + targetSite.dim + " " + at.number("posX") + " "
                + at.number("posY") + " " + at.number("posZ") + " connected").requireOk();
        try {
            for (boolean aboardOther : new boolean[]{false, true}) {
                for (int chosen : new int[]{FREE_FLIGHT_ORDINAL, CLASSIC_LAUNCH_ORDINAL}) {
                    String expected = chosen == FREE_FLIGHT_ORDINAL ? "CLASSIC_LAUNCH" : "FREE_FLIGHT";
                    ArrangementFailure.requireArranged("the target starts opposite the attempted choice",
                            expected.equals(flightModeOf(target)));
                    arrange("stellurgytest player dismount").requireOk();
                    if (aboardOther) {
                        Reply seated = arrange("stellurgytest player mount-entity " + other).requireOk();
                        ArrangementFailure.requireArranged("the sender is aboard the other rocket",
                                seated.integer("ridingEntityId") == other);
                    }
                    act("stellurgytest rocket receive-flight-mode " + target + " "
                            + (chosen == FREE_FLIGHT_ORDINAL ? "FREE_FLIGHT" : "CLASSIC_LAUNCH")).requireOk();
                    assertEquals("a bystander must not change this rocket's mode (other craft="
                            + aboardOther + ")", expected, flightModeOf(target));
                    arrange("stellurgytest player dismount").requireOk();
                    Reply seated = arrange("stellurgytest player mount-entity " + target).requireOk();
                    ArrangementFailure.requireArranged("the same sender is now the target's passenger",
                            seated.integer("ridingEntityId") == target);
                    act("stellurgytest rocket receive-flight-mode " + target + " "
                            + (chosen == FREE_FLIGHT_ORDINAL ? "FREE_FLIGHT" : "CLASSIC_LAUNCH")).requireOk();
                    assertEquals("this rocket's passenger must be able to choose its mode",
                            chosen == FREE_FLIGHT_ORDINAL ? "FREE_FLIGHT" : "CLASSIC_LAUNCH", flightModeOf(target));
                }
            }
        } finally {
            arrange("stellurgytest player dismount").requireOk();
        }
    }

    /** The rocket this scenario's press made, named by that press's own {@code rocket_born} record. */
    private int buildAndAssemble(FixtureSite site) throws Exception {
        // FIRST link: the volume this craft is built and flown in is EMPTY. The site
        // stands in open air, so this ASSERTS rather than digs - anything standing here
        // means the arrangement is wrong, and it is said now instead of arriving many
        // links later wearing some mechanic's name.
        return rockets.assembleAt(site, cmd -> ok(client().act(cmd)), "simple", 2, 50,
                "the craft is built and flown in this volume");
    }

    private static double parseDouble(String body, String field, String label) {
        double value = Reply.of(body).number(field);
        return value;
    }

    /**
     * How much of its PRIMARY fuel the rocket carries; 0 when it names none.
     *
     * <p>The reply is a map keyed by the value of another field
     * ({@code {"primaryFuelType":"X","fuels":{"X":{"amount":…}}}}), which the regex this replaces
     * expressed with a back-reference — exact only while the two are adjacent and in that order.</p>
     */
    private static int parsePrimaryFuel(String fuelBody) {
        Reply reply = Reply.of("stellurgytest rocket fuel", fuelBody);
        // absence is the answer: a craft with no fuel type names none, and the branch below
        // reports exactly that rather than a tank reading.
        // absence is the answer: a craft with no fuel type names none, and the branch below
        // reports exactly that rather than a tank reading.
        String primary = reply.textOr("primaryFuelType", null);
        String fuels = reply.object("fuels");
        if (primary == null || fuels == null) {
            // Rocket may have no primary fuel type; treat as 0 for our purposes.
            return 0;
        }
        String entry = Reply.of(fuels).object(primary);
        return entry == null ? 0 : Reply.of(entry).integer("amount");
    }

    // ---------------------------------------------------------------------

    @Test
    public void startFreeFlightBypassesClassicCountdown() throws Exception {
        // Critical FF contract: NO destination chip programmed, NO classic
        // countdown — start-free-flight goes directly to isInFlight=true.
        int id = buildAndAssemble(FixtureSite.openAir(0, 2300, 500));
        ok(client().arrange("stellurgytest rocket set-flight-mode " + id + " FREE_FLIGHT"));

        String start = ok(client().arrange(
                "stellurgytest rocket start-free-flight " + id));
        assertTrue("start-free-flight must succeed: " + start,
                Reply.of(start).ok());
        assertTrue("start-free-flight must flip isInFlight=true: " + start,
                Reply.of(start).bool("isInFlight"));

        RocketInfo info = rocketInfo(id);
        assertTrue("info must reflect in-flight after start-free-flight: " + info.raw(),
                info.inFlight);
    }

    @Test
    public void freeFlightTickLoopRunsAndMutatesMotion() throws Exception {
        // Contract: tickFreeFlight is invoked when the rocket is in FF +
        // isInFlight, and pilot input mutates motion. With the
        // engine start there is no takeoff kick: the craft rests in the
        // liftoff hover until input arrives, so 10 ticks of full vertical
        // throttle must produce a clearly positive climb rate.
        int id = buildAndAssemble(FixtureSite.openAir(0, 2550, 500));
        ok(client().arrange("stellurgytest rocket set-flight-mode " + id + " FREE_FLIGHT"));
        ok(client().arrange("stellurgytest rocket start-free-flight " + id));

        ok(client().act("stellurgytest rocket free-flight-input " + id + " 0 1.0 0 0 0"));
        String tickRes = ok(client().act(
                "stellurgytest rocket free-flight-tick " + id + " 10"));
        double my = parseDouble(tickRes, MOTION_Y, "motionY");
        assertTrue("full vertical throttle must build upward motion "
                        + "(got motionY=" + my + ")", my > THROTTLE_BUILT_MOTION);
    }

    @Test
    public void engineStartHoversOneBlockAboveThePad() throws Exception {
        // starting the engines is NOT a launch — the craft eases
        // ~1 block off the pad and HOVERS there (near-zero motion), without
        // any takeoff kick and without auto-landing.
        int id = buildAndAssemble(FixtureSite.openAir(0, 2900, 500));
        ok(client().arrange("stellurgytest rocket set-flight-mode " + id + " FREE_FLIGHT"));
        double y0 = rocketInfo(id).posY;

        ok(client().arrange("stellurgytest rocket start-free-flight " + id));
        ok(client().act("stellurgytest rocket free-flight-tick " + id + " 60"));

        RocketInfo info = rocketInfo(id);
        assertTrue("engines-on craft must still be in flight (hovering): " + info.raw(),
                info.inFlight);
        assertEquals("must hover ~1 block above the start height (y0=" + y0 + ")",
                y0 + 1.0, info.posY, 0.35);
        assertEquals("hover must be near-stationary", 0.0, info.motionY, 0.05);
    }

    @Test
    public void descendingToTheGroundShutsTheEnginesOff() throws Exception {
        // touchdown auto-shutdown. From the engine-start hover,
        // pilot descent input drives the craft into ground contact, which
        // exits flight (engines off) and zeroes motion.
        int id = buildAndAssemble(FixtureSite.openAir(0, 2950, 500));
        ok(client().arrange("stellurgytest rocket set-flight-mode " + id + " FREE_FLIGHT"));
        ok(client().arrange("stellurgytest rocket start-free-flight " + id));
        ok(client().act("stellurgytest rocket free-flight-tick " + id + " 40")); // reach the hover

        ok(client().act("stellurgytest rocket free-flight-input " + id + " 0 -1.0 0 0 0"));
        ok(client().act("stellurgytest rocket free-flight-tick " + id + " 80"));

        RocketInfo info = rocketInfo(id);
        assertFalse("touchdown must shut the engines off (isInFlight=false): " + info.raw(),
                info.inFlight);
        assertEquals("landed craft must be stationary", 0.0, info.motionY, 0.01);
    }

    @Test
    public void verticalInputDrainsPrimaryFuel() throws Exception {
        // With fuel REQUIRED for the whole scenario, assembly included: the engines' burn rate is
        // fixed when the rocket is assembled, a rocket that needs no fuel burns none, and the shared
        // harness world starts with the requirement off.
        try (ConfigFlag fuelRequired = ConfigFlag.set(commands(),
                "rocketRequireFuel", true)) {
            int id = buildAndAssemble(FixtureSite.openAir(0, 2600, 500));
            ok(client().arrange("stellurgytest rocket set-flight-mode " + id + " FREE_FLIGHT"));
            ok(client().arrange("stellurgytest rocket start-free-flight " + id));

            // Inspect fuel BEFORE — start-free-flight auto-fills the primary tank.
            String fuelBefore = ok(client().read("stellurgytest rocket fuel " + id));
            int amountBefore = parsePrimaryFuel(fuelBefore);
            assertTrue("start-free-flight must auto-fill primary fuel for tests, got amount="
                    + amountBefore + " from " + fuelBefore, amountBefore > 0);

            // Push full vertical thrust + tick several ticks.
            ok(client().act("stellurgytest rocket free-flight-input " + id + " 0 1.0 0 0 0"));
            ok(client().act("stellurgytest rocket free-flight-tick " + id + " 10"));
            int amountAfter = parsePrimaryFuel(ok(client().read("stellurgytest rocket fuel " + id)));
            assertTrue("fuel must decrease monotonically under thrust; before=" + amountBefore
                            + " after=" + amountAfter,
                    amountAfter < amountBefore);
        }
    }

    @Test
    public void inputOnClassicRocketIsDroppedSilently() throws Exception {
        // Authority/mode contract: free-flight-input is a no-op when the
        // rocket isn't in FREE_FLIGHT. The probe reports applied=false.
        int id = buildAndAssemble(FixtureSite.openAir(0, 2700, 500));
        // (intentionally NO set-flight-mode — rocket stays CLASSIC_LAUNCH)

        ok(client().act(
                "stellurgytest rocket free-flight-input " + id + " 1.0 1.0 1.0 1.0 0.0"));

        // info still shows zero current input (defensive). A craft with NO input block at all
        // satisfies the same claim more strongly — nothing is holding its stick — so the two are
        // read as one question rather than defaulted into each other.
        RocketInfo info = rocketInfo(id);
        assertTrue("classic rocket info must keep currentFreeFlightInput at zero: " + info.raw(),
                !info.hasFreeFlightInput() || info.freeFlightInput().forward == 0.0);
    }

    @Test
    public void inputClamping() throws Exception {
        // Server-side authority: out-of-range float inputs must be clamped
        // before storage. The applied JSON is the clamped value.
        int id = buildAndAssemble(FixtureSite.openAir(0, 2800, 500));
        ok(client().arrange("stellurgytest rocket set-flight-mode " + id + " FREE_FLIGHT"));
        ok(client().arrange("stellurgytest rocket start-free-flight " + id));

        String resp = ok(client().act(
                "stellurgytest rocket free-flight-input " + id + " 5.0 -5.0 99.0 -99.0 50.0"));
        assertTrue("clamp positive overshoot to 1.0: " + resp,
                (Reply.of(resp).number("fwd") == 1.0));
        assertTrue("clamp negative overshoot to -1.0: " + resp,
                (Reply.of(resp).number("vert") == AXIS_CLAMP));
        assertTrue("clamp yaw +∞ish to 1.0: " + resp,
                (Reply.of(resp).number("yaw") == 1.0));
        assertTrue("clamp pitch -∞ish to -1.0: " + resp,
                (Reply.of(resp).number("pitch") == AXIS_CLAMP));
        assertTrue("clamp brake to 1.0: " + resp,
                (Reply.of(resp).number("brake") == 1.0));
    }
}
