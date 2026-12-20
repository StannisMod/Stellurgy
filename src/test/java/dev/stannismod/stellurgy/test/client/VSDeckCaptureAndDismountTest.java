package dev.stannismod.stellurgy.test.client;

import java.util.Arrays;
import java.util.List;
import dev.stannismod.stellurgy.test.*;
import dev.stannismod.stellurgy.test.contract.Pins;
import dev.stannismod.stellurgy.test.contract.NotYetRed;
import dev.stannismod.stellurgy.test.contract.RedWitness;
import dev.stannismod.stellurgy.test.contract.ServerOnly;
import dev.stannismod.stellurgy.test.contract.Wait;
import org.junit.FixMethodOrder;
import org.junit.Test;
import org.junit.runners.MethodSorters;
import org.lwjgl.input.Keyboard;

import dev.stannismod.stellurgy.test.PlayerShipData;
import dev.stannismod.stellurgy.test.DeckCapture;
import dev.stannismod.stellurgy.test.Events;
import dev.stannismod.stellurgy.test.Reply;
import dev.stannismod.stellurgy.test.PilotSeat;
import dev.stannismod.stellurgy.test.FixtureSite;
import dev.stannismod.stellurgy.test.GameTicks;
import dev.stannismod.stellurgy.test.ShipFrameCheck;
import dev.stannismod.stellurgy.test.ShipIdentity;
import dev.stannismod.stellurgy.test.ShipInfo;
import dev.stannismod.stellurgy.test.ShipReadiness;
import dev.stannismod.stellurgy.test.trace.ShipLoadDecisionHold;
import static org.junit.Assert.assertTrue;

/**
 * The two open tier-2 playtest bugs, pinned against a REAL CLIENT PLAYER on a REAL assembled ship -
 * the subject that can actually exhibit them. Both were reported from a hands-on playtest and neither
 * is reproducible by the earlier suite, which read an armour stand's position through a SERVER probe:
 * a server-only body cannot fall through a deck on the client, and a probe cannot see where the client
 * renders the player. This class drives and observes the client, so it can.
 *
 * <ul>
 *   <li><b>A walking client player on a GROUNDED ship's deck stays on it, not through it.</b> The
 *       maintainer stood on a docked ship and fell through the deck. The subject here is the bot
 *       itself - a walking client whose own client resolves its movement - and the observation is the
 *       Y its client renders, cross-checked against where the server holds it (the honest oracle).</li>
 *   <li><b>Standing up from the pilot seat while hovering keeps the ship up and the pilot aboard.</b>
 *       The maintainer hovered, stood up with Shift, and both fell: the ship dropped and he was left
 *       in the world. The ship's hold is driven by live pilot input, so it dies at dismount, and the
 *       dismounted player is handed to a capture path at the exact moment the deck starts falling.</li>
 * </ul>
 *
 *
 * <h2>One client for all twelve scenarios</h2>
 *
 * <p>Measured 2026-08-07 over the whole ship client tier: these twelve scenarios cost <b>19.4
 * minutes across twelve client boots</b> — 97 s each, of which the body is a small minority. They
 * were the tier's wall-clock floor. Sharing one harness is what removes it, and the base coordinates
 * below are unchanged: the scenarios already stood 100 blocks apart, which is a plot allocator by
 * hand, and each one's ground is the ground its green runs were taken on.</p>
 *
 * <p>Two gates had to become scoped to survive a shared world, both marked at their call sites: the
 * pilot seat is now located INSIDE this scenario's own ship ({@code vs find-seat} at its base)
 * instead of taking the first pilot seat in the world, and "has the ship unloaded?" reads this
 * scenario's own base rather than a whole-dimension ship count that a neighbour's ship answers.</p>
 */
@FixMethodOrder(MethodSorters.NAME_ASCENDING)
public class VSDeckCaptureAndDismountTest extends AbstractSharedVsClientTest {

    @Override
    protected String subsystem() {
        return "vs-deck-capture";
    }

    private static final String PLAYER_Y = "playerY";
    private static final String OBSTACLES = "shipSupportObstacles";
    private static final String DUMMY_ID = "dummyId";

    private static final String VARIANT = "with-pilot-deck";

    /**
     * How long one link of a deck-capture or ship-lifecycle chain may take. A DEADLINE for a
     * discrete event, not a guess at how long a value takes to settle: production either captures a
     * body, releases it, loads a ship or unloads one — 240 ticks is generous against an eight-fork
     * load and still fails a scenario that never gets there rather than waiting out a budget.
     */
    private static final int DECK_LINK_BUDGET_TICKS = 240;

    /**
     * How far east of the site the player arrives while a ship is built, in blocks: past the fixture's pad
     * ({@link FixtureSite#PAD}) and whatever stands on it, so no deck is under him, and well inside the
     * distance at which his client is sent the ship.
     */
    private static final int APPROACH_OFFSET = 12;

    /**
     * Attitude-slew windows, in ticks of the hull's WORLD clock — the same numbers these slews were
     * given in client ticks before, moved onto the clock the hull's world advances on. Nothing
     * publishes "the attitude has arrived" (the hold never decides it has), so each slew is a
     * window whose two ends are read and named by its gate; a short one fails loudly as a hull
     * that did not get there, never as a pass.
     */
    private static final int SLEW_WINDOW_TICKS = 120;
    private static final int SIDE_SLEW_WINDOW_TICKS = 160;
    private static final int LONG_SLEW_WINDOW_TICKS = 200;

    /**
     * The half-turn onto the craft's back: 160 ticks, the most the loop it replaced could spend (forty
     * commands four ticks apart), against a measured ~31 ticks for half a turn at the 2 rad/s the
     * hold reaches. It was a loop only because the command was believed to need re-sending; it does
     * not — {@code commandProbeAttitude} keeps its target until {@code force-clear}, so one command
     * stands for the whole window.
     */
    private static final int INVERT_SLEW_WINDOW_TICKS = 160;

    /** The stretch an inverted craft is left alone after its hold is cut, before it is read again:
     *  forty ticks of its world, the number these scenarios have always used. */
    private static final int INVERTED_HOLD_WINDOW_TICKS = 40;

    /** The window a turn command's answer is read over: readings of the hull's rate this many ticks
     *  of its world apart, the largest of which is the measurement. */
    private static final int TURN_WINDOW_GAP_TICKS = 2;

    /** Client ticks a body put down five blocks over a deck is given to land and be captured there:
     *  about three times the thirteen vanilla gravity needs for the drop. */
    private static final int DECK_LANDING_TICKS = 40;

    /**
     * How far the CLIENT's rendering of a body's height may sit from the SERVER's, in blocks, on a
     * LEVEL deck.
     *
     * <p>The TEST'S OWN — a replication tolerance, not a production threshold: nothing in the mod
     * decides how far apart the two sides may be, and the real contract is "the same place". Two
     * blocks is under the height of a body, so anything past it is the failure this class exists
     * for: the client drawing him below the deck the server is holding him on.</p>
     */
    private static final double CLIENT_SERVER_Y_AGREEMENT_BLOCKS = 2.0;

    /**
     * The same quantity on a TILTED or ROLLED deck, where it is wider.
     *
     * <p>Also the test's own, and it is a separate constant rather than a relaxation of the one
     * above because the reason is different: on a tilt the two sides interpolate a body's position
     * through different poses of the same hull, so their disagreement grows with the angle. Keeping
     * them apart is what stops a later "these are both about 2, merge them" from quietly widening
     * the level case.</p>
     */
    private static final double CLIENT_SERVER_Y_AGREEMENT_TILTED_BLOCKS = 3.0;

    /**
     * How far BELOW the hull's own reported altitude a dismounted pilot may settle and still count
     * as having stayed up ON the ship, in blocks.
     *
     * <p>The TEST'S OWN, and a RELATION rather than an altitude: it is a body's standing height
     * plus the thickness of the deck he is on, which is what "he is on it, not under it" means at
     * any altitude. The bound it replaces was an absolute {@code 66.0} — the old ground level plus
     * a block — and it stopped discriminating anything the day the fixture moved into the band.</p>
     */
    private static final double PILOT_MAY_SETTLE_BELOW_HULL_BLOCKS = 4.0;

    /**
     * The angular rate that separates a ship a turn command MOVED from one it left dead, in rad/s.
     *
     * <p>The TEST'S OWN sensitivity bar. Production's own commanded rate is a full order of
     * magnitude above it (the attitude hold slews at about 2 rad/s), so what this refuses is zero
     * and near-zero — a computer that took the command and did nothing — rather than a slow turn.</p>
     */
    private static final double TURN_COMMAND_OMEGA_RAD_PER_S = 0.1;

    /**
     * How far two independent readings of the SAME ship-up direction may disagree, as a unit-vector
     * component.
     *
     * <p>The TEST'S OWN, and the number is small on purpose: both readings come from the same
     * client tick through two different production paths (the movement rotation and the camera
     * quaternion), so they are the same quantity twice and the only honest allowance is float
     * noise. Four assertions in this class compare such a pair.</p>
     */
    private static final double FRAME_AGREEMENT_EPSILON = 0.02;

    /**
     * How far a HELD body may move vertically between two reads, in blocks.
     *
     * <p>The TEST'S OWN: a body that is held does not sink at all, and a block and a half is under
     * the height of one — so what this refuses is a body going DOWN through the deck, while
     * tolerating the sub-block settle of being re-seated on it. The oscillation bound of a body
     * held on a ROLLED deck is the same quantity and the same number.</p>
     */
    private static final double HELD_BODY_Y_MOVEMENT_BLOCKS = 1.5;

    /**
     * How far a station-keeping hull may SAG when its pilot stands up, in blocks.
     *
     * <p>The TEST'S OWN: the contract is that the hold keeps it where it was, so the honest
     * statement is zero. Two blocks is the correction a hold shows; a hull that is actually falling
     * is metres down inside this window.</p>
     */
    private static final double HOVER_SAG_BLOCKS = 2.0;

    /**
     * The vertical velocity below which a hull counts as having STARTED TO FALL, in blocks/tick.
     *
     * <p>The TEST'S OWN, and a SIGN with slack rather than a rate: vanilla gravity alone passes it
     * within a few ticks, so a hull still above it is one something is holding.</p>
     */
    private static final double STARTED_FALLING_VEL_Y = -0.5;

    /**
     * The client/server agreement for a pilot in the ACT of standing up, in blocks.
     *
     * <p>The TEST'S OWN, and deliberately between {@link #CLIENT_SERVER_Y_AGREEMENT_BLOCKS} and
     * {@link #CLIENT_SERVER_Y_AGREEMENT_TILTED_BLOCKS}: here the two sides interpolate a body that
     * is MOVING as well as a hull that is tilted.</p>
     */
    private static final double CLIENT_SERVER_Y_AGREEMENT_DISMOUNT_BLOCKS = 2.5;

    /**
     * How far a hovering hull may sag ACROSS A RELOAD, in blocks.
     *
     * <p>The TEST'S OWN, and wider than {@link #HOVER_SAG_BLOCKS} for a stated reason: a reload
     * re-creates the hull and its hold from NBT, so it sags while the restored computer takes its
     * first corrective ticks. A hull that fell out of the sky is metres down.</p>
     */
    private static final double RELOAD_SAG_BLOCKS = 3.0;

    /**
     * The band of deck-normal Y in which a craft is STEEP BUT STANDABLE.
     *
     * <p>Both ends are the test's own, and both are premises: under 0.25 the craft is too near
     * vertical for a body to stand on at all, and over 0.80 it is near enough level that the tilt
     * the leg is about barely exists. Production draws neither line — it holds whatever attitude it
     * was pointed at.</p>
     */
    private static final double STANDABLE_TILT_MIN_UP_Y = 0.25;
    /** @see #STANDABLE_TILT_MIN_UP_Y */
    private static final double STANDABLE_TILT_MAX_UP_Y = 0.80;

    /**
     * How far past vertical the craft must be for the INVERTED legs, as read on the server.
     *
     * <p>The TEST'S OWN arrangement fact, and strict because those legs' whole subject is the
     * inverted case: -0.85 is about 150 degrees over, well past the point where world-up and
     * ship-up could be confused.</p>
     */
    private static final double INVERTED_UP_Y = -0.85;

    /**
     * The same premise read off the CLIENT's camera state, which is looser on purpose: the camera
     * lags the hull it draws, so the same attitude reads shallower there.
     */
    private static final double INVERTED_UP_Y_ON_CLIENT = -0.4;

    /**
     * The attitude the controller actually SETTLES at when asked to inverted, as deck-up Y.
     *
     * <p>The TEST'S OWN: axis-angle is singular at a full 180, so the hold converges near 135
     * degrees. This asks for what it can reach — deck-up well below horizontal — which is all the
     * consistency check underneath needs.</p>
     */
    private static final double STRONGLY_INVERTED_UP_Y = -0.5;

    /**
     * How far a hard flight-cursor deflection must move the cursor to have REGISTERED, in the
     * cursor's own normalised units.
     *
     * <p>The TEST'S OWN sensitivity bar: a hard deflection drives the cursor toward 1, so what this
     * refuses is an input that did not arrive.</p>
     */
    private static final double CURSOR_DEFLECTED = 0.2;

    /**
     * How far the levelled camera roll may move while the ship is STATIONARY, in degrees.
     *
     * <p>The TEST'S OWN: the ship is not moving, so the honest statement is that the roll does not
     * change at all. Five degrees is the float noise of recomputing an Euler angle from a
     * quaternion each frame, and the defect it exists for is the pole — where the same attitude
     * yields wildly different angles between frames.</p>
     */
    private static final double LEVELLED_ROLL_JITTER_DEG = 5.0;

    /**
     * How far above the rolled deck, along the deck's own normal, the fly-in point is, in blocks. Not
     * chosen: it is the clearance this scenario's green runs were taken at — 3 blocks of world height
     * over the pose at a 45-degree roll, on a craft whose centre of mass sat 0.91 under the deck top
     * (3 × cos45° − 0.91 = 1.21) — kept when the craft changed under it.
     */
    private static final double FLY_IN_DECK_CLEARANCE = 1.21;

    /** The same green-run geometry across the deck: 3 × sin45° = 2.12 blocks along the deck's +X. */
    private static final double FLY_IN_ACROSS = 2.12;

    /**
     * How far from the ship's pose, on X and on Z, the fly-in leg sends the player before the fly-in,
     * in blocks. Two bounds and this sits between them: FAR enough that he is out of the ship's
     * region — the hull's box is about seven blocks across and production's stay margin is four, so
     * any capture is released — and NEAR enough, two chunks, that his client keeps the ship loaded.
     * It was 200, and measured 2026-10-05 that is past the near bound: on the first tick back the
     * client held no ship at all, and he fell onto the deck while it loaded.
     */
    private static final int FLY_IN_AWAY_BLOCKS = 32;

    /**
     * The double-tap that toggles creative flight, in client ticks: press, gap, press. Three parts
     * of one input, each its own number; their sum must stay inside vanilla's seven-tick
     * {@code EntityPlayerSP.flyToggleTimer} window for the second press to toggle flight.
     */
    private static final int FLIGHT_TOGGLE_FIRST_PRESS_TICKS = 2;
    /** The gap between the two presses of the double-tap, client ticks. */
    private static final int FLIGHT_TOGGLE_GAP_TICKS = 2;
    /** The second press of the double-tap, client ticks. */
    private static final int FLIGHT_TOGGLE_SECOND_PRESS_TICKS = 2;

    // The bugs this class exists for are all CLIENT facts — a player falls through a deck on his OWN
    // client while the server holds him on it, which is exactly why an armour stand read through a
    // server probe could never reproduce them. So every wait below reads the base's
    // {@link #clientEvents()}, not {@link #serverEvents()}.

    /**
     * Wait for a ship-lifecycle record naming THIS scenario's ship, or fail printing every such
     * record that DID arrive.
     *
     * <p>{@link Events#await} filters by type only, and on a shared world every neighbour's ship
     * loads and unloads through the same seam — so a bare await would be answered by somebody else's
     * craft. The physics uuid is the join: {@code ship_loaded} / {@code ship_unloaded} /
     * {@code ship_removed} carry {@code vsShip} = {@code ShipData.getUuid()}, and the id this
     * scenario holds is the {@code vsShip} of its own {@code ship_spawned} record — the same field,
     * written from the same uuid at the registry's add.</p>
     *
     * <p>The filter itself now lives on {@link Events#awaitMatching}, which this delegates to: the
     * only thing local is WHICH field joins, and the failure it raises carries the four-cause
     * triage for an empty log that a hand-rolled loop here never printed.</p>
     */
    private String awaitThisShip(Events events, long mark, String type, String what)
            throws Exception {
        return events.awaitMatching(mark, type,
                reply -> Events.countRecords(reply, "vsShip", scenarioShipId) > 0,
                "naming this scenario's ship (" + scenarioShipId + ")", what,
                DECK_LINK_BUDGET_TICKS);
    }

    /**
     * THIS scenario's ship, by identity — read by {@link #buildShip} off the registry's own
     * {@code ship_spawned} record for the assembly it just queued, and the address every later
     * question uses. A scenario that builds its own ship is TOLD which ship that is; nothing here
     * re-derives that from a position.
     *
     * <p>Every question here used to be "the ship nearest my base, within a radius". That radius is a
     * mitigation and not an identity: these scenarios deliberately tumble, invert and hover their
     * ship, and on a shared client the neighbour built by another scenario is a candidate the whole
     * time. An id has no distance term to be wrong about.</p>
     */
    private String scenarioShipId;

    // ---- Bug: a walking client player on a grounded deck falls through it -----------------------

    @Test
    @Wait(shape = Wait.Shape.WINDOW, at = "advanceServerAndClient(60);",
            why = "overshoot only gives a sinking body longer to sink, so a slow box makes this stricter, never"
                    + " more lenient.")
    public void aRealClientPlayerOnAGroundedDeckStaysOnItInsteadOfFallingThrough() throws Exception {
        final FixtureSite site = site();
        final int bx = site.x, by = site.y, bz = site.z;

        // Grounded on purpose: a freshly assembled ship has physics disabled, so it rests where it was
        // built. Its world AABB spans from the deck down to the keel and overlaps the terrain beneath -
        // the exact overlap the playtest fell through - and the deck sits several blocks above the ground,
        // so a fall-through is an unmistakable multi-block drop, not a one-block ambiguity.
        Events clientEvents = clientEvents();
        long buildMark = clientEvents.mark();
        double[] ship = buildShip(site);

        // The subject is the REAL client player. Drop the bot onto the deck and let its OWN client
        // resolve the landing (this is the thing that breaks; an armour stand read via a server probe
        // is not). The landing is a LINK on the EDGE: the drop has to produce a capture of its own.
        //
        // So he must not already be held when it starts, and buildShip's approach teleport puts him
        // over this deck: a capture opened there can survive the drop below without a release, and
        // then no edge follows the landing mark (measured 2026-10-19 on a sibling scenario, in-suite).
        // The arrangement takes him FLY_IN_AWAY_BLOCKS off the hull — past its stay margin, inside
        // the client's loading distance — and links on his client's own episode being closed, which
        // holds at once for a body nothing took. What this scenario's bug looks like is NO capture on
        // the client at all while the server holds him, and a capture that existed and was then lost
        // shows up in the release absence over the sink window below.
        long awayMark = clientEvents.mark();
        arrange("tp @a " + (ship[0] + FLY_IN_AWAY_BLOCKS) + " " + ship[1] + " "
                + (ship[2] + FLY_IN_AWAY_BLOCKS) + " 0 0");
        awaitClientPlacedNear(awayMark, ship[0] + FLY_IN_AWAY_BLOCKS, ship[2] + FLY_IN_AWAY_BLOCKS,
                "the drop below must start from a body this deck is not holding");
        ArrangementFailure.arranged(() -> ShipIdentity.awaitNotCapturedBy(clientEvents, buildMark,
                scenarioShipId, "the drop below must start from a body this deck is not holding — a"
                        + " capture still open from buildShip would leave the landing no edge of its own",
                DECK_LINK_BUDGET_TICKS));
        long landingMark = clientEvents.mark();
        long serverLandingMark = serverEvents().mark();
        // The SERVER is read below, and it only knows where he is from his client's movement packets:
        // a client capture is taken while he is still falling (measured: 1.5 above the deck), so a
        // server read after it can find him in the air over the deck — once, red, with the server's
        // body 0.52 up and nothing under its feet. So the link is the client's LANDING on this ship
        // after the teleport applied, and then a fence: the server has handled every packet his
        // client sent up to it. The window's budget is one link's — the landing link may take at
        // most DECK_LINK_BUDGET_TICKS, under the log's 256-deep ring.
        String landed = landOnTheDeckUnderGateWatch(landingMark, serverLandingMark, scenarioShipId,
                "the player's OWN client must resolve him on the deck of THIS grounded ship — a"
                        + " fall-through leaves the client with no landing on it at all, which is the"
                        + " fault this scenario exists for", DECK_LINK_BUDGET_TICKS,
                DECK_LINK_BUDGET_TICKS, ship[0], ship[1] + 4, ship[2]);
        // Carrying this scenario's ship: the record names the hull that took the body, and this class
        // shares its world — a type-only wait returns on a sibling scenario's capture and calls the
        // fall-through "resolved". And over the EPISODE rather than the edge alone: an episode that
        // OPENED and was then let go of would satisfy "it happened" while the server read on the
        // next line sees nobody holding him, so the predicate is the chain — the opening, with no
        // later release and no later entry onto another hull.
        String landing = ShipIdentity.awaitCaptureHeldBy(clientEvents, landingMark, scenarioShipId,
                "the player's OWN client must still hold him on the deck of THIS grounded ship after"
                        + " he landed on it", DECK_LINK_BUDGET_TICKS);
        closeDeckGateWindow();
        System.out.println("[deckcap] grounded client landing=" + landed + " capture=" + landing);

        ShipIdentity.awaitNextServerOwnerReceipt(serverEvents(), DeckCapture.read(c -> read(c).raw()).entityId,
                scenarioShipId, "the server must receive the client's grounded-deck ownership",
                DECK_LINK_BUDGET_TICKS);

        // Server oracle: does the server capture the standing player on the deck at all, and is the deck
        // solid under his feet in the ship frame? deck-capture prints the whole handles() decision.
        PlayerShipData server = PlayerShipData.read(c -> read(c).raw());
        DeckCapture capture = deckCaptureOfThisShip(scenarioShipId,
                "the server must resolve him on THIS scenario's grounded ship");
        double serverY = server.playerY;
        System.out.println("[deckcap] grounded server=" + server.raw());
        System.out.println("[deckcap] grounded capture=" + capture.raw());
        assertTrue("server must recognise the client player as aboard the grounded ship: " + server.raw(),
                server.shipLoaded);
        server.requireAboard( scenarioShipId,
                "the server must place him inside THIS scenario's grounded ship");
        assertTrue("server must resolve the player in the ship frame, not hand him to vanilla: " + capture.raw(),
                capture.verdict);
        assertTrue("the deck must be solid under his feet in the ship frame (>0), else he falls "
                + "through: " + capture.raw(), capture.shipSupportObstacles > 0);
        assertTrue("a client player standing on the deck must be on the ground: " + server.raw(),
                server.onGround);

        // Client observation: where does the player's OWN client render him? A client fall-through
        // leaves his client Y well below where the server is holding him on the deck.
        double clientY = bot().reportState().get("playerY").getAsDouble();
        System.out.println("[deckcap] grounded serverY=" + serverY + " clientY=" + clientY);
        assertTrue("the client must render the player ON the deck where the server holds him, not "
                + "fallen through it: serverY=" + serverY + " clientY=" + clientY,
                Math.abs(clientY - serverY) < CLIENT_SERVER_Y_AGREEMENT_BLOCKS);

        // And he must not keep sinking through it over time. The window stays a window — expiry is
        // not the failure — but the client's resolver records EVERY release with the gate that
        // performed it, so "he was not dropped during it" is now an absence in the log rather than
        // an inference from two Y samples. An absence only means something once the instrument has
        // announced itself, which is what assertInstrumentRan is for.
        long sinkMark = clientEvents.mark();
        advanceServerAndClient(60);
        double clientYLater = bot().reportState().get("playerY").getAsDouble();
        String sinkReleases = clientEvents.since(sinkMark, "deck_released");
        Events.assertInstrumentRan(sinkReleases, "deck_capture_events",
                "the client held the player on the deck for the whole window");
        // THE TEST'S OWN: a body that is held does not sink at all, and a block and a half is
        // under the height of one — so what this refuses is a body going DOWN through the deck
        // between two reads, while tolerating the sub-block settle of being re-seated on it.
        assertTrue("the client player must stay on the deck, not sink through it: " + clientY + " -> "
                + clientYLater, clientY - clientYLater < HELD_BODY_Y_MOVEMENT_BLOCKS);
        assertTrue("the client must not let go of a player standing still on a grounded deck; a"
                + " release here names the gate that dropped him: " + sinkReleases,
                Events.countRecordsWithField(sinkReleases, "reason") == 0);
    }

    // ---- A teleport of a held player while his client retires a mispredicted pose ---------------

    /**
     * The error held open in the craft's SHOWN velocity, in hundredths of a block a tick, upward
     * positive. Measured 2026-10-29 in play: a client retiring a mispredicted pose showed 0.74 / -0.80 /
     * 0.26 blocks a tick for a craft resting on the ground; this is that reading's vertical part.
     */
    private static final int SHOWN_ERROR_HUNDREDTHS_PER_TICK_Y = -80;

    /** How far above the deck the held player is teleported, in blocks: in the air over it, so he lands. */
    private static final double TELEPORT_ABOVE_DECK = 2.0;

    /** How far off the craft along X the player is put before he is landed on it, in blocks: clear of its hull. */
    private static final double OFF_THE_CRAFT_BLOCKS = 30.0;

    /**
     * How far above his first held tick after the placement a teleported player may be read, in blocks. The
     * reference is that tick and not the placement point, which no record carries, so a rise already under
     * way in it is not counted. Measured 2026-10-29: 0.0 in 3 of 3 with the velocity read against what the
     * craft declares; 3.17 in 2 of 2 against what his client shows.
     */
    private static final double RISE_AFTER_PLACEMENT_BLOCKS = 0.1;

    /** The deck-frame Y of a {@code deck_carry} record. */
    private static double localY(String deckCarry) {
        return Double.parseDouble(Events.text(deckCarry, "local").split(",")[1]);
    }

    @RedWitness(verdict = "must fall from where he was put, not rise", member = "DeckFrameTick#runInDeckFrame",
            at = "if (resultWrite && (entity.motionX != episode.writtenX",
            replacedBy = "if (false && (entity.motionX != episode.writtenX",
            fails = "a held player teleported over the deck while his client retires a pose error must fall from"
                    + " where he was put, not rise - his velocity relative to the craft is measured against what it"
                    + " declares, not what his client shows: deck-frame Y 129.20222222259423 at the first held tick"
                    + " after he was put, 132.3730401878701 at the highest", on = "2026-10-29")
    @Pins("DECKSYNC-6")
    @Test
    public void aHeldPlayerTeleportedWhileHisClientRetiresAPoseErrorLandsOnTheDeckInsteadOfRisingOffIt()
            throws Exception {
        final FixtureSite site = site();
        Events client = clientEvents();
        double[] ship = buildShip(site);
        // A held player teleported is this scenario's subject, and the build may leave him held, so an
        // arrangement that teleports him onto the deck from there fails WITH the subject (measured 2026-10-29,
        // with the fix out: 2 of 2 red at the arrangement). Taken off the craft first, his landing is a body
        // arriving from the world - admission, which the subject does not touch.
        double offX = ship[0] + OFF_THE_CRAFT_BLOCKS;
        long offMark = client.mark();
        arrange("tp @a " + offX + " " + ship[1] + " " + ship[2] + " 0 0");
        ClientEvents.awaitPlacedNear(client, offMark, offX, ship[2],
                "the player must be put off the craft before he is landed on it", DECK_LINK_BUDGET_TICKS);
        long heldMark = client.mark();
        landOnTheDeckUnderGateWatch(heldMark, serverEvents().mark(), scenarioShipId,
                "the player must first be held on this ship's deck", DECK_LINK_BUDGET_TICKS,
                DECK_LINK_BUDGET_TICKS, ship[0], ship[1] + 4, ship[2]);
        ShipIdentity.awaitCaptureHeldBy(client, heldMark, scenarioShipId,
                "the player must be held on the deck before he is teleported on it", DECK_LINK_BUDGET_TICKS);
        closeDeckGateWindow();

        long skewMark = client.mark();
        ClientWindow skew = ClientWindow.open(bot(), "dev.stannismod.stellurgy.test.trace.ShownVelocitySkew",
                SHOWN_ERROR_HUNDREDTHS_PER_TICK_Y);
        try {
            long teleportMark = client.mark();
            try {
                landOnTheDeckUnderGateWatch(teleportMark, serverEvents().mark(), scenarioShipId,
                        "a held player teleported over the deck while his client's shown motion of the craft"
                                + " is wrong must land on it, not be carried by the error",
                        DECK_LINK_BUDGET_TICKS, DECK_LINK_BUDGET_TICKS, ship[0], ship[1] + TELEPORT_ABOVE_DECK,
                        ship[2]);
            } finally {
                closeDeckGateWindow();
            }
            // The premise: the deck's carry on this client really held the error while he was held, or
            // a landing says nothing about it.
            String carries = client.since(skewMark, "deck_carry");
            double expected = SHOWN_ERROR_HUNDREDTHS_PER_TICK_Y / 100.0;
            boolean erred = Events.recordsWhere(carries, "ship", scenarioShipId).stream()
                    .anyMatch(r -> Math.abs(Double.parseDouble(Events.text(r, "carry").split(",")[1]) - expected)
                            < 0.1);
            scenario().requireArranged("the deck's carry on this client must have carried the shown error ("
                    + expected + " a tick) while he was held: " + carries, erred);

            // From the placement to the landing, read off the deck's own record of every held tick: a teleport
            // gives him no velocity relative to the craft, so he only falls. Measured 2026-10-29 with the
            // velocity read against what his client SHOWS: from deck-frame Y 129.20 at his first held tick he
            // rose to 132.37 before he fell back - the deck's region was tall enough to keep holding him, so a
            // release is not what this can see.
            String placed = client.since(teleportMark, "client_pos_look_applied");
            long placedSeq = (long) Events.number(Events.lastRecord(placed), "seq");
            List<String> afterPlacement = new java.util.ArrayList<>();
            for (String r : Events.recordsWhere(client.since(placedSeq, "deck_carry"), "ship", scenarioShipId)) {
                afterPlacement.add(r);
            }
            scenario().requireArranged("the deck must have held him from the placement to the landing: "
                    + placed, afterPlacement.size() >= 2);
            double placedY = localY(afterPlacement.get(0));
            double highestY = placedY;
            for (String r : afterPlacement) {
                highestY = Math.max(highestY, localY(r));
            }
            assertTrue("a held player teleported over the deck while his client retires a pose error must"
                            + " fall from where he was put, not rise - his velocity relative to the craft is"
                            + " measured against what it declares, not what his client shows: deck-frame Y "
                            + placedY + " at the first held tick after he was put, " + highestY + " at the highest",
                    highestY - placedY <= RISE_AFTER_PLACEMENT_BLOCKS);
        } finally {
            skew.close();
        }
    }

    // ---- Bug: dismounting mid-hover drops the ship and the pilot --------------------------------

    @RedWitness(verdict = "must take him onto THIS ship's deck when he stands up mid-hover",
            member = "DeckFrameTick#admissible",
            at = "entity.world.isRemote && !isLocalPlayer(entity)", replacedBy = "entity.world.isRemote",
            fails = "the ex-pilot's OWN client must take him onto THIS ship's deck when he stands up mid-hover — no"
                    + " `deck_entered` carrying ship", on = "2026-10-29")
    @RedWitness(verdict = "must not start falling", member = "TileAdvancedFlightComputer#update",
            at = "FreeFlightPhysics.shipVelocityCommand(FreeFlightInput.zero(), attitudeReference, true,"
                    + " velocitySetpoint, SHIP_MAX_SPEED)",
            replacedBy = "null",
            fails = "a hovering ship must not start falling when the pilot dismounts", on = "2026-10-06")
    @Test
    @Wait(shape = Wait.Shape.EXPERIMENT, at = "GameTicks.advanceWorld(serverClient(), 0, 10);",
            why = "the sag window opens after the coast. The helper returns the instant it cuts, and the hull then"
                    + " coasts UP past its hold (measured +3.07..+4.75 against a hold to +3.0) — a climb that,"
                    + " left inside the window, would cancel the very sag it measures, which is the silent"
                    + " direction. Its vertical velocity at the window's start is printed with the verdict, so"
                    + " a coast still under way is visible.")
    @ServerOnly(at = "GameTicks.advanceWorld(serverClient(), 0, 10);",
            why = "the coast is the server's physics; the read is the server's ship report at the window's start.")
    @Wait(shape = Wait.Shape.WINDOW, at = "advanceServerAndClient(40);",
            why = "its length is how long a hull whose hold is off needs to fall visibly; overshoot only lets it"
                    + " fall further.")
    public void standingUpWhileHoveringKeepsTheShipUpAndThePilotOnTheDeck() throws Exception {
        final FixtureSite site = site();
        final int bx = site.x, by = site.y, bz = site.z;

        buildAndBoardShip(site);

        // Lift into a real hover with the pilot's own vertical-up key. The delivery link, the window
        // and why the climb is measured rather than awaited all live in the helper.
        hoverOnPilotThrust(scenarioShipId, CLEAR_HOVER_GAIN_BLOCKS);

        GameTicks.advanceWorld(serverClient(), 0, 10);
        // The start of the sag window below, read at the instant before the stimulus it measures.
        ShipInfo atWindowStart = shipInfo();
        double shipYPre = atWindowStart.y;
        double velYAtWindowStart = atWindowStart.velY;

        // Dismount exactly as the maintainer did: the real sneak key. (While seated it also feeds the
        // flight brake, but a held sneak still triggers vanilla's dismount.) The un-seating is recorded
        // where production performs it — at {@code Entity.dismountRidingEntity}, with the CALLER that
        // performed it — so the key is held for exactly as long as it takes that record to appear, and
        // the record's `by` trail names the un-seater. There is no second route: a server dismount
        // standing in for a dead key would let this scenario pass on a path no player has, so a key that
        // un-seats nobody ends the arrangement, naming what the client and the capture then held.
        Events events = serverEvents();
        long dismountMark = events.markInstrumented();
        Events clientEvents = clientEvents();
        long clientDismountMark = clientEvents.mark();
        String dismountRecord;
        bot().holdKey(Keyboard.KEY_LSHIFT);
        try {
            dismountRecord = ArrangementFailure.arranged(() -> events.awaitMatching(dismountMark, "dismount",
                    reply -> Events.countRecordsWithField(reply, "mount") > 0, "an un-seating from a mount",
                    "the pilot's held sneak key must take him out of the seat — the real key route is the one a"
                            + " player has, and the scenario stands up by it",
                    DECK_LINK_BUDGET_TICKS));
        } catch (ArrangementFailure neverDismounted) {
            ArrangementFailure named = new ArrangementFailure(neverDismounted.getMessage()
                    + " | riding=" + bot().reportRidingEntity()
                    + " | capture=" + read("stellurgytest vs deck-capture").raw());
            named.initCause(neverDismounted);
            throw named;
        } finally {
            bot().releaseKey(Keyboard.KEY_LSHIFT);
        }
        System.out.println("[deckcap] dismount unSeatedBy=" + Events.lastField(dismountRecord, "by"));

        // Let the now-unmanned ship reveal whether it holds or falls — waited on the flight
        // computer's OWN decision rather than on 40 ticks. With no pilot input it either commands a
        // hover or returns inert, and until that record existed a 2-block drop could not say
        // "station-keeping was off" apart from "the hold engaged and under-thrust".
        String hold = events.await(dismountMark, "unmanned_hold_decided",
                "the flight computer must take an unmanned decision once the pilot stands up — with"
                        + " no record of one, a ship that then falls cannot be told from a ship whose"
                        + " computer never noticed it was unmanned", DECK_LINK_BUDGET_TICKS);

        // The pilot must stay aboard: resolved on the deck in the ship frame, and rendered there by his
        // own client - not dropped into the world. The client's capture is a link and is awaited as
        // one; a seat dismount seeds it, so a client that never TOOK him since the un-seating is the
        // "left in the world" half of the report, named instead of inferred from two heights.
        // Awaited BEFORE the reads below, because the server's capture and the client's height are
        // both read there and both are only meaningful once his own client has taken him.
        //
        // The EDGE and not the per-tick commit, because the sentence below is "must take him": a
        // RIDING body is excluded from capture (`isExcludedFromCapture`), so it holds none while he
        // is seated and standing up has to produce an entry. Where a body may already be held at the
        // mark, this wait would have nothing to close on and `awaitCaptureHeldBy` is the form.
        clientEvents.awaitField(clientDismountMark, "deck_entered","ship", scenarioShipId,
                "the ex-pilot's OWN client must take him onto THIS ship's deck when he stands up"
                        + " mid-hover", DECK_LINK_BUDGET_TICKS);

        advanceServerAndClient(40);
        ShipInfo info = shipInfo();
        double shipYPost = info.y;
        double velYPost = info.velY;
        PlayerShipData server = PlayerShipData.read(c -> read(c).raw());
        DeckCapture capture = deckCaptureOfThisShip(scenarioShipId,
                "the dismounted pilot must be resolved on the deck of the ship he was flying");
        double serverY = server.playerY;
        double clientY = bot().reportState().get("playerY").getAsDouble();
        System.out.println("[deckcap] dismount shipY " + shipYPre + "->" + shipYPost + " velY "
                + velYAtWindowStart + "->" + velYPost + " serverY=" + serverY + " clientY=" + clientY);
        System.out.println("[deckcap] dismount capture=" + capture.raw());

        // The ship must keep hovering, not drop, when the pilot stands up. The computer's own
        // unmanned decision rides in the message: `held=false` says station-keeping was never on,
        // which is a different defect from a hold that engaged and under-thrust.
        // THE TEST'S OWN. The contract is that the hold keeps the hull where it was, so the honest
        // statement is zero; two blocks is the sag a station-keeping hull shows while it corrects,
        // and a hull that is actually falling is metres down inside this window.
        assertTrue("a hovering ship must not fall when the pilot dismounts: it dropped from " + shipYPre
                + " to " + shipYPost + " (vertical velocity " + velYAtWindowStart + " -> " + velYPost
                + "). The computer's unmanned decision was " + hold,
                shipYPre - shipYPost < HOVER_SAG_BLOCKS);
        // THE TEST'S OWN, and a SIGN with slack rather than a rate: what it refuses is a hull that
        // has begun to accelerate downward. Vanilla gravity alone reaches this within a few ticks,
        // so a hull still above it is one something is holding.
        assertTrue("a hovering ship must not start falling when the pilot dismounts (velY=" + velYPost
                + "). The computer's unmanned decision was " + hold, velYPost > STARTED_FALLING_VEL_Y);

        assertTrue("the dismounted pilot must be resolved on the deck, not handed to vanilla: " + capture.raw(),
                capture.verdict && capture.shipSupportObstacles > 0);
        // THE TEST'S OWN, and deliberately between the level bound and the tilted one: the pilot is
        // in the act of standing UP here, so the two sides are interpolating a body that is moving
        // as well as a hull that is tilted.
        assertTrue("the client must render the dismounted pilot on the deck where the server holds him: "
                + "serverY=" + serverY + " clientY=" + clientY, Math.abs(clientY - serverY) < CLIENT_SERVER_Y_AGREEMENT_DISMOUNT_BLOCKS);

        arrange("stellurgytest player dismount"); // clean state for any following test
    }

    // ---- Bug: a ship reloaded from a save drops a walking client player through its deck ---------

    @Test
    public void aClientPlayerReturningToASavedShipStandsOnItsDeckInsteadOfFallingThrough() throws Exception {
        final FixtureSite site = site();
        final int bx = site.x, by = site.y, bz = site.z;

        // This scenario's SUBJECT is the unload, so it opts out of the server's default for itself.
        // A test server holds its ships permanently loaded; that is right for every scenario whose
        // craft merely has to exist, and fatal for the two here, whose whole path begins with a hull
        // going away. Without the opt-out the arrangement gate refuses — correctly — with "no
        // `ship_unloaded` naming this ship", and it refuses for the WHOLE budget.
        //
        // Scoped to this scenario rather than to the class: eight of the fourteen here pass BECAUSE
        // ships stay loaded, so a class-level opt-out trades these two reds for a different set. The
        // restore is the dangerous half — a `false` left in force turns the default off for
        // everything after it in this JVM — so it is put back in a `finally` at the end.
        ShipReadiness.letShipsUnload(c -> arrange(c).raw(),
                "this scenario's subject IS the unload-and-reload path of a saved ship");
        try {

        // The maintainer's "old ships" are ones from a PRIOR SESSION - assembled, the world saved and
        // unloaded, then loaded again. A freshly assembled ship (the grounded test above) is already
        // loaded and holds him fine; a ship loaded from disk starts in the registry, UNLOADED, until a
        // player brings it back. This drives that path in-harness: build, walk away until the ship's
        // chunks unload (VS saves it to the registry), then return to its deck.
        double[] ship = buildShip(site);
        assertTrue("the ship must be loaded before we unload it", shipIsLoaded());

        // Walk away far enough that nothing tickets the ship's chunks; the harness warmup holds no
        // ticket, so idle chunks unload. Belt and braces: drop any tickets a prior step left.
        Events events = serverEvents();
        long unloadMark = events.markInstrumented();
        arrange("stellurgytest chunk release-all");
        arrange("tp @a " + (bx + 4000) + " 120 " + (bz + 4000) + " 0 0");
        // Scoped to THIS ship: a whole-dimension "no ship is loaded" gate would wait on every
        // neighbour scenario's ship as well, and would answer about theirs rather than ours.
        // ASK for the unload rather than waiting to see whether one happens. Walking away is what a
        // player does; on a headless server with no other observer it is a wait on chance, and this
        // scenario used to SKIP whenever the chance did not come — the "different mechanism" its old
        // skip message asked for is this verb.
        // Waiting for the unload is not waiting on chance, which is what the SKIP this replaced
        // assumed: with nothing holding the craft, the substrate's own loading controller queues an
        // unload every tick for any ship with no player inside its unload distance, and the shared
        // base resets the one affordance that would override that. So the state below is REACHED,
        // not hoped for, and failing to reach it is news.
        //
        // The unload is a COMMIT — the substrate drops the physics object at one seam — so it is
        // awaited as one, keyed on this scenario's own ship. The 80x10 poll it replaces read a
        // by-id state and could only ever say "not yet".
        String unloaded = awaitThisShip(events, unloadMark, "ship_unloaded",
                "arrangement: the ship must actually unload before the RELOAD path can be exercised");
        assertTrue("the by-id state must agree with the unload record " + unloaded, !shipIsLoaded());
        // The registry must not have LOST it: an unloaded ship is a SAVED ship, and the registry
        // removal is a different seam with its own record. This is an absence, so the instrument
        // says out loud that it was listening.
        String removals = events.since(unloadMark, "ship_removed");
        Events.assertInstrumentRan(removals, "ship_registry_events",
                "the unloaded ship survived in the registry rather than being removed from it");
        assertTrue("the unloaded ship must survive in the registry (a saved ship is unloaded, never"
                        + " removed): " + removals,
                Events.countRecords(removals, "vsShip", scenarioShipId) == 0);

        // Return to the ship exactly as re-entering a docked ship from a saved world, and stand on
        // it. Two links, and each one names a different fault: the ship comes back
        // (`ship_loaded` — a new physics object for THIS ship), and his own client then takes him
        // onto its deck (`deck_entered`). 80 ticks used to cover both and could distinguish
        // neither.
        long reloadMark = events.markInstrumented();
        Events clientEvents = clientEvents();
        long landingMark = clientEvents.mark();
        arrange("tp @a " + ship[0] + " " + (ship[1] + 4) + " " + ship[2] + " 0 0");
        String reloaded = awaitThisShip(events, reloadMark, "ship_loaded",
                "a saved ship must come back when the player returns to its deck");
        String landing = ShipIdentity.awaitCaptureHeldBy(clientEvents, landingMark, scenarioShipId,
                "the returning player's OWN client must resolve him on THIS RELOADED deck — the"
                        + " playtest's \"old ships drop me through\" is exactly this link missing",
                DECK_LINK_BUDGET_TICKS);
        System.out.println("[deckcap] reloaded ship=" + reloaded + " clientCapture=" + landing);

        ShipIdentity.awaitNextServerOwnerReceipt(serverEvents(), DeckCapture.read(c -> read(c).raw()).entityId,
                scenarioShipId, "the server must receive ownership of the client's reloaded deck",
                DECK_LINK_BUDGET_TICKS);

        PlayerShipData server = PlayerShipData.read(c -> read(c).raw());
        DeckCapture capture = deckCaptureOfThisShip(scenarioShipId,
                "the returning player must be resolved on the ship this scenario built, which is the"
                        + " one that was saved and reloaded");
        double serverY = server.playerY;
        double clientY = bot().reportState().get("playerY").getAsDouble();
        System.out.println("[deckcap] reloaded server=" + server.raw());
        System.out.println("[deckcap] reloaded capture=" + capture.raw());
        System.out.println("[deckcap] reloaded serverY=" + serverY + " clientY=" + clientY
                + " loadedNow=" + shipIsLoaded());

        assertTrue("a reloaded ship must come back when the player returns to its deck: " + server.raw(),
                server.shipLoaded);
        // "A ship came back" is not the claim — THIS ship coming back is. A sibling scenario's hull
        // standing in the same airspace satisfies `shipLoaded` byte-identically.
        server.requireAboard( scenarioShipId,
                "the ship that came back under him must be the one this scenario saved");
        assertTrue("the player must be resolved on the reloaded deck, not fall through it: " + capture.raw(),
                capture.verdict && capture.shipSupportObstacles > 0);
        assertTrue("the client must render him ON the reloaded deck, not fallen through: serverY="
                + serverY + " clientY=" + clientY, Math.abs(clientY - serverY) < CLIENT_SERVER_Y_AGREEMENT_BLOCKS);

        } finally {
            // In a `finally` and not at the end of the happy path: a scenario that fails here would
            // otherwise leave the default OFF for every scenario that runs after it in this JVM,
            // which turns one red into a class of them and hides the original.
            ShipReadiness.holdShipsLoaded(c -> arrange(c).raw(),
                    "the unload was this scenario's subject; the rest of the class needs the default");
        }
    }

    // ---- Bug: a client that falls behind across an unload and a reload drops the ship ----------

    /**
     * Where the player is sent so the server lets the ship go, as an offset on each of X and Z from the
     * hull: an XZ distance of about 424 blocks. The substrate unloads a ship with no player within its
     * unload distance and stops sending it to a player past its unwatch distance (192 and 160 blocks in
     * its shipped config), so this is past both with room for a config that raises them.
     */
    private static final int WALK_AWAY_BLOCKS = 300;

    /**
     * A client that took the server's UNLOAD of a ship and the RELOAD after it in ONE decision of its
     * ship manager keeps the ship — the reload is the server's later instruction.
     *
     * <p>The server sends the two as separate messages on separate ticks: the player walks out of
     * range, the ship is unloaded, he comes back, it is loaded and its chunks sent again. A client that
     * has fallen behind drains both messages before its manager's next pass. That is the state this
     * scenario puts the client in, with a {@code ShipLoadDecisionHold}: the manager takes no decision
     * while the two arrive, then takes one. Without the hold the scenario above walks the same path,
     * and whether its client fell behind was up to the box — which is how that scenario's red went
     * undiagnosed as intermittent.</p>
     *
     * <p>The verdict is read at the decision: the ships the first pass after the release left loaded.
     * Its consequence for the player — his own client holding him on the deck — is read after it.</p>
     *
     * <p>Each break below was run alone against this method, which is green alone with all of them
     * restored, 2026-10-06.</p>
     *
     * <p>Four checks guard the test's own instruments, so their breaks are in test code and are not
     * production witnesses; each was run alone on 2026-10-06. {@code ShipLoadDecisionHold.deferPass}
     * answering false at {@code return held;}, so the hold never holds: it fails at "the held client
     * must not have decided on either instruction before the release" - the client unloaded the ship on
     * its own pass. {@code ShipLoadDecisionHold.deferPass} without {@code w.deferredPasses++;}: "the hold
     * must actually have skipped the manager's passes", deferredPasses=0.
     * {@code ShipLoadDecisionHold.passRan} never taking {@code if (w.released && !w.resumeReported)}: the
     * {@code ship_load_decisions_resumed} link. {@code MixinPhysicsObjectEvents} without
     * {@code TestTrace.instrumentHere(INSTRUMENT);} in its load and unload handlers: the check that the
     * {@code physics_object_events} observation point executed.</p>
     */
    @RedWitness(verdict = "must keep THIS ship", member = "WorldClientShipManager#queueShipLoad",
            at = "pendingLoadState.put(shipID, true)", replacedBy = "pendingLoadState.putIfAbsent(shipID, true)",
            fails = "a client that decided on the server's unload and the reload after it in ONE pass must keep"
                    + " THIS ship", on = "2026-10-06")
    @RedWitness(verdict = "must hold him on the deck of the ship it kept", member = "WorldClientShipManager#loadShip",
            at = "if (loadedShips.containsKey(toLoadID)) { return; }",
            replacedBy = "if (loadedShips.containsKey(toLoadID)) { unloadShip(toLoadID); }",
            fails = "the returning player's own client must hold him on the deck of the ship it kept",
            on = "2026-10-06")
    @RedWitness(verdict = "the client must have loaded the ship", member = "ShipIndexDataMessageHandler#onMessage",
            at = "physObjectWorld.queueShipLoad(loadID)", replacedBy = "",
            fails = "arrangement: the client must have loaded the ship before it stops deciding", on = "2026-10-06")
    @RedWitness(verdict = "the server must unload the ship", member = "WorldShipLoadingController#determineLoadAndUnload",
            at = "shipManager.queueShipUnload(data.getUuid())", replacedBy = "",
            fails = "arrangement: with the player out of range the server must unload the ship", on = "2026-10-06")
    @RedWitness(verdict = "the server's UNLOAD of the ship must reach the held client",
            member = "ShipIndexDataMessageHandler#onMessage",
            at = "physObjectWorld.queueShipUnload(unloadID)", replacedBy = "",
            fails = "arrangement: the server's UNLOAD of the ship must reach the held client", on = "2026-10-06")
    @NotYetRed(prose = "NOT YET for the server {@code ship_loaded} link after the return. Attempted:"
            + " {@code WorldShipLoadingController#determineLoadAndUnload} at"
            + " {@code shipManager.queueShipLoad(data.getUuid())} removed — it fails earlier, in"
            + " {@link #buildShip}'s {@code ship_usable} link, because the same call loads the ship the first"
            + " time.")
    @NotYetRed(prose = "NOT YET for the link \"the server's RELOAD of the ship must reach the held"
            + " client\". Attempted: {@code ShipIndexDataMessageHandler#onMessage} at"
            + " {@code physObjectWorld.queueShipLoad(loadID)} removed — it fails at the first arrangement link,"
            + " because the same call carries the client's first load.")
    @Pins("PORT-15")
    @Test
    public void aClientThatFellBehindAcrossAnUnloadAndAReloadKeepsTheShip() throws Exception {
        final FixtureSite site = site();
        ShipReadiness.letShipsUnload(c -> arrange(c).raw(),
                "this scenario's subject is the client's answer to the server unloading a ship and"
                        + " loading it again");
        ClientWindow hold = null;
        try {
            Events server = serverEvents();
            Events client = clientEvents();
            long clientBuildMark = client.mark();
            double[] ship = buildShip(site);
            // An unload superseded by a reload is only a question for a client that HAS the ship.
            awaitThisShip(client, clientBuildMark, "ship_loaded",
                    "arrangement: the client must have loaded the ship before it stops deciding");

            // Every link below is waited on with DECK_LINK_BUDGET_TICKS, a deadline: measured
            // 2026-10-06 on one fork, the reload reached the held client 1 client tick after his
            // return was applied, the resumed pass ran 1 tick after the release, and the whole hold
            // lasted 16 passes.
            long heldMark = client.mark();
            hold = ClientWindow.open(bot(), ShipLoadDecisionHold.class.getName());

            long awayMark = server.markInstrumented();
            arrange("tp @a " + (ship[0] + WALK_AWAY_BLOCKS) + " 120 " + (ship[2] + WALK_AWAY_BLOCKS)
                    + " 0 0");
            awaitThisShip(server, awayMark, "ship_unloaded",
                    "arrangement: with the player out of range the server must unload the ship");
            client.awaitRecordWithFields(heldMark, "client_ship_load_queued",
                    "arrangement: the server's UNLOAD of the ship must reach the held client",
                    DECK_LINK_BUDGET_TICKS, "vsShip", scenarioShipId, "load", "false");

            // Above the hull's reported position, so he comes down onto its deck.
            long backMark = server.markInstrumented();
            long landingMark = client.mark();
            arrange("tp @a " + ship[0] + " " + (ship[1] + 4) + " " + ship[2] + " 0 0");
            awaitThisShip(server, backMark, "ship_loaded",
                    "arrangement: the player's return must load the ship on the server again");
            client.awaitRecordWithFields(landingMark, "client_ship_load_queued",
                    "arrangement: the server's RELOAD of the ship must reach the held client",
                    DECK_LINK_BUDGET_TICKS, "vsShip", scenarioShipId, "load", "true");

            // The state under test, read: both instructions are queued and the client has acted on
            // neither. An absence, so the observation point says it was there to see one.
            String unloadsWhileHeld = client.since(heldMark, "ship_unloaded");
            String loadsWhileHeld = client.since(heldMark, "ship_loaded");
            Events.assertInstrumentRan(unloadsWhileHeld, "physics_object_events",
                    "the client neither unloaded nor reloaded the ship while it was held");
            scenario().requireArranged("the held client must not have decided on either instruction"
                            + " before the release: unloads " + unloadsWhileHeld + " | loads " + loadsWhileHeld,
                    Events.countRecords(unloadsWhileHeld, "vsShip", scenarioShipId) == 0
                            && Events.countRecords(loadsWhileHeld, "vsShip", scenarioShipId) == 0);

            long releaseMark = client.mark();
            int deferredPasses = Integer.parseInt(hold.call("release"));
            scenario().requireArranged("the hold must actually have skipped the manager's passes,"
                    + " or the client was never behind: deferredPasses=" + deferredPasses, deferredPasses > 0);
            String decided = Events.lastRecord(client.await(releaseMark, "ship_load_decisions_resumed",
                    "the client's ship manager must decide again once released", DECK_LINK_BUDGET_TICKS));
            List<String> loaded = Arrays.asList(Events.text(decided, "loaded").split(","));
            assertTrue("a client that decided on the server's unload and the reload after it in ONE pass"
                            + " must keep THIS ship (" + scenarioShipId + ") loaded — the reload is the"
                            + " later instruction. The pass: " + decided
                            + "\n  client unloads since the release: "
                            + client.since(releaseMark, "ship_unloaded"),
                    loaded.contains(scenarioShipId));

            ShipIdentity.awaitCaptureHeldBy(client, landingMark, scenarioShipId,
                    "the returning player's own client must hold him on the deck of the ship it kept",
                    DECK_LINK_BUDGET_TICKS);
        } finally {
            if (hold != null) {
                hold.close();
            }
            ShipReadiness.holdShipsLoaded(c -> arrange(c).raw(),
                    "the unload was this scenario's subject; the rest of the class needs the default");
        }
    }

    // ---- Bug: flying into a ship's airspace hijacks a walking player's camera ------------------

    @NotYetRed(prose = "NOT YET. With {@code DeckFrameTick#admissible} at"
            + " {@code (!entity.world.isRemote || isLocalPlayer(entity))} without its local-player disjunct — the client's deck frame"
            + " takes no body — this failed at the ARRANGEMENT (\"the fly-in"
            + " point must be … off any deck block\", the refusal ledgered as a test defect), not at the"
            + " positive leg, 2026-10-06. (A record taken before the 2026-10-06 change needed two more breaks, while the"
            + " travel resolver could also take him on a deck; that code is deleted.)"
            + " 2026-10-07, the fly-in's \"not held on a deck\" verdict (rewritten that day from the hull-stand"
            + " form) — with {@code DeckFrameTick#admissionFor} at {@code candidates.add(0, declared);} followed by"
            + " returning the first containing craft: \"setup: the fly-in point must be inside the ship's AABB,"
            + " off any deck block, and the player must not be held on a deck\"."
            + " 2026-12-20, the fly-in became a HELD HOVER (creative flight started with the double-tap) — the"
            + " fall that let the FIRST sabot redden at the arrangement premise no longer runs, so that sabot"
            + " now bites where its subject lives: the positive leg's camera-on verdict, the client take it"
            + " removes. The SECOND sabot reddens the same \"not held on a deck\" premise as before, and"
            + " deterministically — the hovering body is contained, and an admission that takes by containment"
            + " takes it with nothing to race.")
    @Test
    @Wait(shape = Wait.Shape.EXPERIMENT, at = "bot().waitWorldTicks(DECK_LANDING_TICKS);",
            why = "the reading is DEFINED forty client ticks after the put-down reached the client. He is dropped"
                    + " five blocks, which vanilla gravity covers in about thirteen ticks, and it is the"
                    + " client's own ticks that move him and resolve his capture — so forty of them are a"
                    + " landing and then some, on any box. A camera that has not engaged by then fails below"
                    + " with the capture verdict beside it.")
    @Wait(shape = Wait.Shape.WINDOW, at = "long rolledOver = GameTicks.advanceWorld(serverClient(), 0, SLEW_WINDOW_TICKS);",
            why = "a deck that has not tilted is not \"the airspace you cross flying up to a ship\" this leg"
                    + " describes.")
    @ServerOnly(at = "long rolledOver = GameTicks.advanceWorld(serverClient(), 0, SLEW_WINDOW_TICKS);",
            why = "the slew is a server command to the flight computer; the read is the server's ship report.")
    @Wait(shape = Wait.Shape.WINDOW, at = "long levelledOver = GameTicks.advanceWorld(serverClient(), 0, SLEW_WINDOW_TICKS);",
            why = "the levelling slew; an attitude converges and nothing declares it reached.")
    @ServerOnly(at = "long levelledOver = GameTicks.advanceWorld(serverClient(), 0, SLEW_WINDOW_TICKS);",
            why = "the slew is a server command to the flight computer; the read is the server's ship report.")
    public void flyingIntoAShipsAirspaceWithoutStandingOnItDoesNotHijackTheCamera() throws Exception {
        final FixtureSite site = site();
        final int bx = site.x, by = site.y, bz = site.z;

        double[] ship = buildShip(site);

        // Roll the ship so its world AABB spans a large air volume with a tilted deck - the airspace you
        // cross flying up to a ship. Attitude hold does it with no pilot aboard.
        double h = Math.toRadians(45.0) / 2.0;
        double upBeforeRoll = shipInfo().upY();
        assertTrue("attitude hold must accept the roll",
                Reply.of(arrange("stellurgytest vs point-by-id 0 " + scenarioShipId + " "
                        + Math.cos(h) + " 0.0 0.0 " + Math.sin(h)).raw()).bool("commanded"));
        long rolledOver = GameTicks.advanceWorld(serverClient(), 0, SLEW_WINDOW_TICKS);
        ShipInfo info = shipInfo();
        scenario().requireArranged("the ship must be rolled before the fly-in: upY " + upBeforeRoll
                        + " -> " + info.upY() + " over " + rolledOver + " server ticks",
                info.upY() < Math.cos(Math.toRadians(30.0)));
        double sx = info.x, sy = info.y, sz = info.z;

        // NEGATIVE (the bug): a player who has NEVER stood on this deck flies into its airspace, off the
        // deck. He comes straight from far, so nothing has captured him (his ship-frame movement state is
        // empty). His view must stay his own - not snap to the tilted deck's horizon.
        long awayMark = clientEvents().mark();
        arrange("tp @a " + (sx + FLY_IN_AWAY_BLOCKS) + " " + sy + " " + (sz + FLY_IN_AWAY_BLOCKS) + " 0 0");
        // He must be AWAY on the client, because the claim below is about a body the deck has never
        // touched: a client still standing on the deck is still being captured there.
        awaitClientPlacedNear(awayMark, sx + FLY_IN_AWAY_BLOCKS, sz + FLY_IN_AWAY_BLOCKS,
                "the negative leg needs a body this deck is not holding — buildShip stood him on it,"
                        + " and this distance is past its stay margin");
        // He is IN FLIGHT for the whole negative leg. Creative flight started here, with the
        // double-tap — creative IS the harness default (the shared base restores it before every
        // scenario), so nothing is switched, and no `gamemode` command may follow the toggle: it
        // re-sends abilities with the server's `isFlying=false` and would switch the flight off
        // again. Why flight and not a mere placement: the fly-in point is 1.21 blocks over the deck
        // top, and a body merely placed there falls onto the deck within a handful of ticks — the
        // scenario's own arrangement then legitimately engages the walking camera (the positive
        // control below depends on exactly that landing), and every read of the negative leg raced
        // it (measured twice, 2026-12-19 and 2026-12-20, both at the 3-class boundary: the static
        // reads came back clean, the edge read arrived past the fall's engage). A body the flight
        // HOLDS at the point is the subject this leg's own words name — a player FLYING through the
        // airspace — and it is a STABLE state, not a sprint: production's admission probes
        // SUPPORT_PROBE (0.30) under the feet and grows that reach only by downward motion, so a
        // hovering body 1.21 over an open deck is never taken, and nothing legitimate can engage
        // the camera while he hovers.
        toggleCreativeFlight();
        DeckCapture atTheToggle = DeckCapture.read(c -> read(c).raw());
        scenario().requireArranged("the negative leg needs a body IN FLIGHT at the fly-in point — the"
                + " double-tap must have started creative flight: " + atTheToggle.raw(),
                atTheToggle.flying);
        // THE FLY-IN POINT IS PLACED RELATIVE TO THE DECK, not to the pose. The pose is the centre of
        // mass, and where that sits under the deck is a property of the hull: the with-pilot-deck
        // craft hangs its motors under the deck and has it about 1.6 below the deck top, so 3 blocks
        // of world height over the pose put him 0.4 over the deck, where the deck took him before the
        // first read (measured 2026-10-15: supportedByShip one tick after the placement). So the point
        // is a deck-frame offset - FLY_IN_ACROSS along the deck, FLY_IN_DECK_CLEARANCE over its top -
        // carried into the world through the hull's own attitude. The deck top is the flight
        // computer's floor (it stands on the deck); the centre of mass and the attitude are the ship
        // report's own.
        Reply pose = Reply.of(info.raw());
        double deckTopAboveCom = Reply.of(read("stellurgytest vs flight-model-by-id 0 " + scenarioShipId).raw())
                .integer("afcY") - pose.number("comY");
        double[] flyIn = rotateByShip(pose, FLY_IN_ACROSS, deckTopAboveCom + FLY_IN_DECK_CLEARANCE, 0.0);
        final double fx = sx + flyIn[0], fz = sz + flyIn[2];
        Events clientEvents = clientEvents();
        long flyInMark = clientEvents.mark();
        arrange("tp @a " + fx + " " + (sy + flyIn[1]) + " " + fz + " 0 0");
        // The reads below must describe him AT the off-deck point; the flight holds him there, so
        // they are reads of a state that stays put, and the placement link is the standard one.
        clientEvents.awaitMatching(flyInMark, "client_pos_look_applied",
                reply -> ClientEvents.appliedNear(reply, fx, fz),
                "placing the client at the fly-in point",
                "the fly-in teleport must reach the client before its view there can be read",
                DECK_LINK_BUDGET_TICKS);
        DeckCapture flyInCap = DeckCapture.read(c -> read(c).raw());
        boolean inAABB = flyInCap.aboardByContainment;
        boolean onShipBlock = flyInCap.supportedByShip;
        // What must NOT be true is the thing this leg is about: he must not be held on a deck, since
        // only that engages the deck camera. A body that touches the outer hull is no deck's - the
        // physics substrate collides it, with world gravity, world movement and the WORLD camera.
        boolean aboardOnADeck = flyInCap.alreadyTracked;
        boolean flyInCam = Boolean.parseBoolean(deckCameraText("active"));
        double flyInRoll = deckCamera("roll");
        System.out.println("[deckcap] cam fly-in active=" + flyInCam + " roll=" + flyInRoll + " inAABB="
                + inAABB + " onShipBlock=" + onShipBlock + " heldOnADeck=" + aboardOnADeck
                + " cap=" + flyInCap.raw());
        scenario().requireArranged("the fly-in point must be inside the ship's AABB and off any deck "
                + "block: " + flyInCap.raw(), inAABB && !onShipBlock);
        assertTrue("a player flying into a ship's airspace, off its deck, must not be held on a deck: "
                + flyInCap.raw(), !aboardOnADeck);
        // The negative, as an ABSENCE in the log as well as a static read: the renderer records the
        // camera's ENGAGE edge, so "it did not hijack his view" is "no `deck_camera_changed` with
        // active:true since the mark" — and the instrument says out loud it was listening, or the
        // silence would mean nothing. Both halves are reads of a body the flight holds in place off
        // the deck: nothing legitimate can engage the camera while he hovers there, so neither half
        // races anything.
        String flyInCamEdges = clientEvents.since(flyInMark, "deck_camera_changed");
        Events.assertInstrumentRan(flyInCamEdges, "deck_camera_events",
                "the deck camera stayed out of a fly-in player's view");
        assertTrue("a player flying through a ship's airspace, not standing on its deck, must keep his "
                + "own view; the deck camera must not hijack it (active=" + flyInCam + " roll="
                + flyInRoll + " edges=" + flyInCamEdges + ")",
                !flyInCam && Events.countRecords(flyInCamEdges, "active", "true") == 0);

        // POSITIVE control: level the ship and land him ON the deck. Now the deck camera SHOULD engage -
        // so the negative above is a real on-deck/off-deck discrimination, not the camera never firing.
        double upBeforeLevel = shipInfo().upY();
        assertTrue("attitude hold must accept levelling",
                Reply.of(arrange("stellurgytest vs point-by-id 0 " + scenarioShipId + " 1.0 0.0 0.0 0.0").raw()
                        ).bool("commanded"));
        long levelledOver = GameTicks.advanceWorld(serverClient(), 0, SLEW_WINDOW_TICKS);
        ShipInfo lvl = shipInfo();
        scenario().requireArranged("the ship must be level again before the positive control lands"
                        + " him on its deck: upY " + upBeforeLevel + " -> " + lvl.upY() + " over "
                        + levelledOver + " server ticks",
                lvl.upY() > Math.cos(Math.toRadians(15.0)));
        // The control is the camera's STATE, and not its engage edge. The negative leg above ends
        // with the bot HOVERING off the deck and the camera OFF, so the put-down's landing will
        // record exactly one engage edge — but an edge says the flag FLIPPED, not that it stays
        // flipped, and the subject here is the standing state. The camera is downstream of the
        // capture, so the state alone would blame the renderer for something that usually happened
        // one link earlier: the capture verdict is read below and splits the two.
        long onDeckMark = clientEvents.mark();
        arrange("tp @a " + lvl.x + " " + (lvl.y + 5) + " " + lvl.z + " 0 0");
        clientEvents.awaitMatching(onDeckMark, "client_pos_look_applied",
                reply -> ClientEvents.appliedNear(reply, lvl.x, lvl.z),
                "placing the client over the level deck",
                "the put-down over the level deck must reach the client before its landing can be"
                        + " read", DECK_LINK_BUDGET_TICKS);
        // The same double-tap, toggling flight OFF: he falls the five blocks onto the level deck,
        // and that landing is the capture the control below asserts.
        toggleCreativeFlight();
        DeckCapture atTheLanding = DeckCapture.read(c -> read(c).raw());
        scenario().requireArranged("the positive control needs the flight ENDED before the landing"
                + " can be read — the double-tap must have switched it off: " + atTheLanding.raw(),
                !atTheLanding.flying);
        bot().waitWorldTicks(DECK_LANDING_TICKS);
        String engaged = clientEvents.since(onDeckMark, "deck_camera_changed");
        boolean onDeckCam = Boolean.parseBoolean(deckCameraText("active"));
        DeckCapture camCapture = DeckCapture.read(c -> read(c).raw());
        System.out.println("[deckcap] cam on-deck active=" + onDeckCam
                + " edgesSincePutDown=" + engaged + " cap=" + camCapture.raw());
        // The camera is DOWNSTREAM of the capture, so a bare "no deck camera" blames the renderer
        // for something that usually happened one link earlier. The capture verdict is already read
        // for the stdout line above; putting it in the message is free and it splits the two: a
        // capture that says verdict=false means the body was never resolved on the deck at all and
        // the camera is behaving correctly, while a true capture with no camera is a real render gap.
        assertTrue("a player actually standing on the deck must get the deck camera. If the capture"
                        + " below says the body is NOT on the deck then this is not a camera fault at"
                        + " all - the body never got there. capture="
                        + camCapture.raw().replace('\n', ' ')
                        + " cameraEdgesSincePutDown=" + engaged
                        + " playerY=" + bot().reportState().get("playerY").getAsDouble(),
                onDeckCam);
    }

    /**
     * Toggle creative flight with vanilla's double-tap: press, gap, press, each paced in client
     * ticks. Called twice by the fly-in scenario above — to START the flight its negative leg
     * hovers on, and to END it so the positive control's put-down can land him.
     */
    @Wait(shape = Wait.Shape.STIMULUS, at = "bot().waitWorldTicks(FLIGHT_TOGGLE_FIRST_PRESS_TICKS);",
            why = "the first press of the double-tap that toggles creative flight. Vanilla's"
                    + " `EntityPlayerSP.flyToggleTimer` fires on a second jump press within seven client"
                    + " ticks of the first, so the press/gap/press pacing IS the input and no published"
                    + " record answers it — the toggle's effect is the flight state itself, read at the"
                    + " call site after the whole input has run.")
    @Wait(shape = Wait.Shape.STIMULUS, at = "bot().waitWorldTicks(FLIGHT_TOGGLE_GAP_TICKS);",
            why = "the gap between the two presses of the double-tap")
    @Wait(shape = Wait.Shape.STIMULUS, at = "bot().waitWorldTicks(FLIGHT_TOGGLE_SECOND_PRESS_TICKS);",
            why = "the second press of the double-tap — the one vanilla's `flyToggleTimer` fires on")
    private void toggleCreativeFlight() throws Exception {
        bot().holdKey(Keyboard.KEY_SPACE);
        bot().waitWorldTicks(FLIGHT_TOGGLE_FIRST_PRESS_TICKS);
        bot().releaseKey(Keyboard.KEY_SPACE);
        bot().waitWorldTicks(FLIGHT_TOGGLE_GAP_TICKS);
        bot().holdKey(Keyboard.KEY_SPACE);
        bot().waitWorldTicks(FLIGHT_TOGGLE_SECOND_PRESS_TICKS);
        bot().releaseKey(Keyboard.KEY_SPACE);
    }

    // ---- Bug: a hovering ship falls (and tumbles inverted) after a world reload -----------------

    @NotYetRed(prose = "NOT YET, and the attempts say the method cannot see its subject. GREEN with"
            + " {@code TileAdvancedFlightComputer#readFromNBT} at"
            + " {@code stationKeeping = nbt.getBoolean(NBT_STATION_KEEPING);} forced to false, and GREEN again"
            + " with {@code TileAdvancedFlightComputer#update} at"
            + " {@code FreeFlightPhysics.shipVelocityCommand(FreeFlightInput.zero(), attitudeReference,} replaced"
            + " by a null command in the unmanned branch — which turns the sibling live-dismount scenario red at"
            + " once. The pre-reload hover is read before a hull could have fallen, and after the reload a hull"
            + " nothing holds stays where it was rather than falling, so \"it did not fall\" is true of the"
            + " subject's absence, 2026-10-06.")
    @Test
    @Wait(shape = Wait.Shape.WINDOW, at = "advanceServerAndClient(80);",
            why = "its length is how long a hull whose hold did not come back needs to fall visibly after the"
                    + " reload; overshoot only lets it fall further.")
    public void aHoveringShipKeepsHoveringAcrossAReloadInsteadOfFalling() throws Exception {
        final FixtureSite site = site();
        final int bx = site.x, by = site.y, bz = site.z;

        // Same opt-out and the same reason as the sibling reload scenario above: this one's subject
        // is a hull going away and coming back, which the server's permanently-loaded default makes
        // impossible. Restored in a `finally` so a red here cannot disarm the default for whatever
        // runs next in this JVM.
        ShipReadiness.letShipsUnload(c -> arrange(c).raw(),
                "this scenario's subject IS a hovering craft surviving an unload and reload");
        try {

        buildAndBoardShip(site);

        // Fly it into a hover, then stand up: it is now an unmanned, station-keeping, hovering ship -
        // exactly the state a saved hovering ship is in on disk.
        double startY = shipInfo().y;
        // The delivery link, the window and why the climb is measured rather than awaited all live
        // in the helper; startY is kept because this scenario compares against it after the reload.
        hoverOnPilotThrust(scenarioShipId, CLEAR_HOVER_GAIN_BLOCKS);
        // The hold engaging is the computer's own decision, so the wait is on that record rather
        // than on 40 ticks: the state this whole scenario saves and restores is the one it names.
        Events events = serverEvents();
        long standUpMark = events.markInstrumented();
        arrange("stellurgytest player dismount");
        String holdBefore = events.await(standUpMark, "unmanned_hold_decided",
                "the flight computer must take an unmanned decision when the pilot stands up — the"
                        + " hover this scenario then saves and reloads is that decision's result",
                DECK_LINK_BUDGET_TICKS);
        double hoverY = shipInfo().y;
        assertTrue("the unmanned ship must still be hovering off the ground: " + hoverY
                + " (the computer's unmanned decision was " + holdBefore + ")",
                hoverY - startY > 1.0);

        // Simulate a world reload: unload the ship (its flight-computer tile is written to NBT, its LIVE
        // attitudeReference lost) and load it again. The persisted station-keeping flag must bring the
        // hold back so the ship does NOT fall - the live playtest's "hovering ship survived a restart,
        // then fell and flipped".
        long unloadMark = events.markInstrumented();
        arrange("stellurgytest chunk release-all");
        arrange("tp @a " + (bx + 4000) + " 120 " + (bz + 4000) + " 0 0");
        // Scoped to THIS ship, like the saved-ship scenario above: on a shared world a whole-dimension
        // count answers about whichever neighbour's ship is loaded — and the substrate's own
        // unload/load commits are what is awaited, keyed on this ship's physics uuid.
        // Waiting for the unload is not waiting on chance, which is what the SKIP this replaced
        // assumed: with nothing holding the craft, the substrate's own loading controller queues an
        // unload every tick for any ship with no player inside its unload distance, and the shared
        // base resets the one affordance that would override that. So the state below is REACHED,
        // not hoped for, and failing to reach it is news.
        String unloaded = awaitThisShip(events, unloadMark, "ship_unloaded",
                "arrangement: the ship must actually unload before the RELOAD path can be exercised");
        assertTrue("the by-id state must agree with the unload record " + unloaded, !shipIsLoaded());

        long reloadMark = events.markInstrumented();
        arrange("tp @a " + (bx + 0.5) + " " + (by + 6) + " " + (bz + 0.5) + " 0 0");
        // The reload is a COMMIT — a fresh physics object for this ship — and the poll it replaces
        // discarded its own `satisfied` flag, so a reload that never happened surfaced further down
        // as a regex failure reading like the contract breaking.
        String reloaded = awaitThisShip(events, reloadMark, "ship_loaded",
                "arrangement: the saved ship must come back before its hold can be judged");
        advanceServerAndClient(80);

        // What the flight computer restored from NBT, and what it then decided unmanned. Read, not
        // awaited: the contract below is the ALTITUDE, and these two records are what let its failure
        // say "the persisted flag did not survive the save" apart from "it did and the hold
        // under-thrust" — the question a 3-block drop on its own can never answer.
        String restored = events.since(reloadMark, "station_keeping_restored");
        String heldAfter = events.since(reloadMark, "unmanned_hold_decided");
        double afterY = shipInfo().y;
        System.out.println("[deckcap] reload-hover startY=" + startY + " hoverY=" + hoverY
                + " afterReloadY=" + afterY + " loaded=" + reloaded + " restored=" + restored
                + " unmanned=" + heldAfter);
        // THE TEST'S OWN, and wider than the live-dismount bound above for a stated reason: a
        // reload re-creates the hull and its hold from NBT, so the hull sags while the restored
        // computer takes its first corrective ticks. A hull that fell out of the sky is metres down.
        assertTrue("a hovering ship must KEEP hovering across a reload, not fall out of the sky: it was "
                + "at " + hoverY + " and after reload is at " + afterY
                + ". What the computer restored from NBT: " + restored
                + " | what it then decided unmanned: " + heldAfter, hoverY - afterY < RELOAD_SAG_BLOCKS);

        } finally {
            ShipReadiness.holdShipsLoaded(c -> arrange(c).raw(),
                    "the unload was this scenario's subject; the rest of the class needs the default");
        }
    }

    // ---- Bug: entering / leaving the seat on a truly INVERTED ship (the maintainer's live scenario) --

    private static final String KEY_BINDINGS = "dev.stannismod.stellurgy.client.KeyBindings";

    /** The steep tilt commands up.y = 0.5; at or under this the hull is there, in reach of the target. */
    private static final double STEEP_TILT_REACHED_UP_Y = 0.55;

    /** The deadline on the hull reaching that tilt: the 40 passes of 4 ticks the arrangement always allowed. */
    private static final int STEEP_TILT_TURN_BUDGET_TICKS = 160;

    private double shipUpYFromInfo(ShipInfo info) {
        return info.upY(); // world-Y of the ship's local +Y
    }

    private double[] readShipInfoXYZ(ShipInfo info) {
        return new double[]{info.x, info.y, info.z};
    }

    @NotYetRed(prose = "NOT YET. With {@code DeckFrameTick#admissible} at"
            + " {@code (!entity.world.isRemote || isLocalPlayer(entity))} without its local-player disjunct — the client's deck frame"
            + " takes no body — this stayed GREEN, 2026-10-06: the travel"
            + " resolver's hull-stand first contact took him on the tilted deck instead, and the capture link"
            + " waits for a {@code deck_entered} that does not name the mode. (A record taken before the 2026-10-06 change needed two more breaks, while the"
            + " travel resolver could also take him on a deck; that code is deleted.) The hull-stand that kept it"
            + " green was deleted 2026-10-07, so the same inversion is owed again.")
    @Test
    @Wait(shape = Wait.Shape.WINDOW, at = "advanceServerAndClient(30);",
            why = "releasedUpY (the instant the command is cut) to `tilted`, and the assertion below holds BOTH"
                    + " ends in the envelope and prints both — the craft has to KEEP the tilt it was brought"
                    + " to, not merely pass through it. Overshoot only gives it longer to drift out.")
    @Wait(shape = Wait.Shape.WINDOW, at = "for (int i = 0; i < 22; i++) {",
            why = "the MINIMUM height over the settled tail — a body that dipped and recovered is exactly the"
                    + " failure being looked for, so a last-sample read would miss it, and no record carries a"
                    + " minimum over a stretch of ticks. What this cannot see: a dip inside one 2-tick sample.")
    public void standingUpFromASeatOnASteeplyTiltedShipKeepsThePilotOnTheDeck() throws Exception {
        final FixtureSite site = site();
        final int bx = site.x, by = site.y, bz = site.z;

        buildAndBoardShip(site);

        // Put the craft at a steep but STANDABLE tilt, then stand up FROM the seat while it is
        // tilted — the maintainer's "after leaving, I fall through" is on a non-upright ship, which
        // the upright dismount test never exercised. 60 degrees of roll about X is
        // q = (cos30, sin30, 0, 0), i.e. up.y = 0.5, in the middle of the envelope this scenario
        // needs rather than at either edge of it.
        //
        // Commanded, not mouse-rolled. The roll this replaced was an open loop against a craft that
        // keeps turning after the cursor centres — its own comment says so — so it landed anywhere
        // between no tilt and a vertical wall and SKIPPED whenever it missed. The mouse is not the
        // subject here; standing up on a tilted deck is, and it is still the real client that stands.
        //
        // The hold is commanded ONCE: it stands until it is cleared, and it never decides that it has
        // arrived. So what is awaited is the hull's own attitude, published by its computer on every tick
        // the hold is turning it, closing on the first tick it is in reach of the commanded up.y = 0.5.
        Events tiltLog = serverEvents();
        long tiltMark = tiltLog.markInstrumented();
        String held = arrange("stellurgytest vs point-by-id 0 " + scenarioShipId + " 0.8660254 0.5 0 0").raw();
        scenario().requireArranged("the steep tilt must be commanded on THIS ship's flight computer: " + held,
                Reply.of(held).bool("commanded"));
        ArrangementFailure.arranged(() -> tiltLog.awaitMatching(tiltMark, "afc_attitude",
                reply -> Events.recordsWhereAll(reply, "vsShip", scenarioShipId, "via", "probe").stream()
                        .anyMatch(record -> Events.number(record, "upY") <= STEEP_TILT_REACHED_UP_Y),
                "a probe-held attitude of THIS ship at up.y <= " + STEEP_TILT_REACHED_UP_Y,
                "the commanded 60-degree roll must bring the craft to the steep tilt before he stands up on it",
                STEEP_TILT_TURN_BUDGET_TICKS));
        // The pilot is at the controls, so the tilt is his to keep once the probe lets go — which his
        // computer does only once he has put his hands on the stick (see takeTheStickWhileHeld).
        takeTheStickWhileHeld("at the steep tilt, before the probe hold is cut");
        arrange("stellurgytest vs force-clear-by-id 0 " + scenarioShipId);
        double releasedUpY = shipUpYFromInfo(shipInfo());
        advanceServerAndClient(30);
        double tilted = shipUpYFromInfo(shipInfo());
        // An ASSERT, not an Assume: the tilt is commanded to a value inside the envelope, so failing
        // to be there is news about how a craft holds a commanded attitude — not a dice roll to be
        // stepped over. The client-side capture packet snaps the fresh dismount onto the deck and
        // holds it there, like a crew member who rode in and holds at 90 degrees.
        // BOTH ENDS ARE THE TEST'S OWN, and both are premises: under 0.25 of deck-normal Y the
        // craft is too near vertical for a body to stand on it at all, and over 0.80 it is near
        // enough level that the tilt this leg is about barely exists. Production draws neither
        // line — it holds whatever attitude it was pointed at.
        assertTrue("arrangement: the craft must sit in the steep-but-standable envelope before the"
                + " subject is exercised, and stay there once the command is cut (upY at release="
                + releasedUpY + ", after the window=" + tilted + ")",
                releasedUpY >= STANDABLE_TILT_MIN_UP_Y && releasedUpY < STANDABLE_TILT_MAX_UP_Y
                        && tilted >= STANDABLE_TILT_MIN_UP_Y && tilted < STANDABLE_TILT_MAX_UP_Y);

        double[] seat = readShipInfoXYZ(shipInfo());
        // The seat dismount seeds the ex-pilot's capture on the CLIENT, and that is the link this
        // scenario's report is about ("after leaving, I fall through"). Marked before the stimulus,
        // awaited after it — the settle window below then measures a body that is provably captured
        // rather than one that may never have been.
        Events clientEvents = clientEvents();
        long dismountMark = clientEvents.mark();
        arrange("stellurgytest player dismount");
        String seeded = clientEvents.awaitField(dismountMark, "deck_entered","ship", scenarioShipId,
                "standing up on THIS tilted deck must leave the ex-pilot captured ON THE CLIENT — the"
                        + " seed is what puts him there, and without it the heights below are"
                        + " measuring a body vanilla owns", DECK_LINK_BUDGET_TICKS);
        StringBuilder traj = new StringBuilder();
        double settledMin = Double.MAX_VALUE;
        for (int i = 0; i < 22; i++) {
            advanceServerAndClient(2);
            double y = bot().reportState().get("playerY").getAsDouble();
            traj.append(String.format("%.1f ", y));
            if (i >= 14) { // last ~8 samples, once the dismount motion has settled
                settledMin = Math.min(settledMin, y);
            }
        }
        // Every release in the window, each with the gate that performed it — production's own words
        // for what the cumulative counters this replaced could only report as a number.
        String releases = clientEvents.since(dismountMark, "deck_released");
        DeckCapture capture = DeckCapture.read(c -> read(c).raw());
        double clientY = bot().reportState().get("playerY").getAsDouble();
        double serverY = PlayerShipData.read(c -> read(c).raw()).playerY;
        System.out.println("[deckcap] tilted-dismount upY=" + tilted + " shipPosY=" + seat[1]
                + " settledMinY=" + settledMin + " Ytraj=" + traj);
        System.out.println("[deckcap] tilted-dismount seed=" + seeded + " releases=" + releases);
        System.out.println("[deckcap] tilted-dismount capture=" + capture.raw() + " clientY=" + clientY
                + " serverY=" + serverY);

        // THE BOUND IS THE SHIP'S OWN ALTITUDE, not a number, and this is a literal that had
        // silently stopped meaning what it said. It read `settledMin > 66.0` under a comment about
        // "the by=64 ground (its solid top at y=65)" — true while every fixture stood at y=64, and
        // false the moment the site moved into the open-air band: at a hull near y≈150 a bound of
        // 66 is satisfied by a body four score blocks BELOW the deck, which is the exact outcome
        // the assertion exists to catch. The contract is "he stayed up ON THE SHIP", so the
        // reference is the ship, and the slack below it is a body's own height plus the deck's
        // thickness.
        //
        // A single-instant "aboard" read is unreliable (it can catch him mid-fall while still
        // nominally inside the AABB), so the SETTLED trajectory is what is asserted.
        double stayedUpFloor = seat[1] - PILOT_MAY_SETTLE_BELOW_HULL_BLOCKS;
        assertTrue("standing up on a tilted ship must keep the pilot UP ON IT, not drop him away:"
                + " settledMinY=" + settledMin + " shipPosY=" + seat[1] + " floor=" + stayedUpFloor
                + " Ytraj=" + traj
                + ". The client's releases in this window (each with the gate that performed it): "
                + releases, settledMin > stayedUpFloor);
        assertTrue("the client and server must agree on the ex-pilot's height on the tilted ship: serverY="
                + serverY + " clientY=" + clientY, Math.abs(clientY - serverY) < CLIENT_SERVER_Y_AGREEMENT_TILTED_BLOCKS);
    }

    @Test
    public void aFreshlyDismountedPilotStaysCapturedWhenTheShipThenRollsNinetyDegrees() throws Exception {
        double h = Math.toRadians(90.0) / 2.0; // deck on its side (upY ~ 0)
        assertDismountThenRollHolds(site(),
                Math.cos(h), Math.sin(h), -0.35, 0.35, "90deg");
    }

    @NotYetRed(prose = "NOT YET. With {@code DeckFrameTick#admissible} at"
            + " {@code (!entity.world.isRemote || isLocalPlayer(entity))} without its local-player disjunct — the client's deck frame"
            + " takes no body — this stayed GREEN, 2026-10-06, for the reason"
            + " the steeply tilted stand-up records: a hull-stand capture satisfied a capture link that does not"
            + " name the mode. (A record taken before the 2026-10-06 change needed two more breaks, while the"
            + " travel resolver could also take him on a deck; that code is deleted.) The hull-stand was deleted"
            + " 2026-10-07, so the same inversion is owed again.")
    @Test
    public void aFreshlyDismountedPilotStaysCapturedWhenTheShipThenRollsPastVertical() throws Exception {
        // Command 160deg; the attitude hold settles well PAST vertical on this fixture (measured deck-up
        // ~ -0.93, i.e. ~160deg - nearly inverted, the ex-pilot hanging below the deck). An EXACT 180deg is
        // the axis-angle singularity the controller cannot converge to, and a free spin to it is VS-damped
        // in a headless run - so the last few degrees to full inversion are a manual-playtest item.
        assertDismountThenRollHolds(site(),
                0.17365, 0.98481, -1.01, -0.4, "past-vertical");
    }

    /**
     * The fresh-dismount capture must survive the ship SUBSEQUENTLY rolling to a steep/inverted attitude:
     * stand up from the seat on a LEVEL deck (the client-side {@code PacketDeckCapture} seeds the ex-pilot
     * on the deck), THEN command the ship to a fixed roll about its nose and hold it, and assert the
     * ex-pilot rode the deck over - still resolved on it, held at deck height, client and server agreeing -
     * instead of being dropped through the hull or left behind in the world.
     *
     * <p>Reliable because the roll is a commanded quaternion on an UNMANNED ship ({@code stellurgytest vs point}):
     * a seated pilot's own input overwrites the attitude target every tick, and a free spin is VS-damped,
     * so commanding the attitude after the dismount is the only way to put a walking ex-pilot on a
     * steep/inverted deck in the headless harness. Thresholds are deck-relative (derived from the measured
     * ship Y), never a magic absolute.</p>
     */
    @Wait(shape = Wait.Shape.WINDOW, at = "GameTicks.advanceWorld(serverClient(), 0, LONG_SLEW_WINDOW_TICKS);",
            why = "the slew to the roll; an attitude converges and nothing declares it reached.")
    @ServerOnly(at = "GameTicks.advanceWorld(serverClient(), 0, LONG_SLEW_WINDOW_TICKS);",
            why = "the slew is a server command to the flight computer; the read is the server's ship report.")
    @Wait(shape = Wait.Shape.WINDOW, at = "for (int i = 0; i < 22; i++) {",
            why = "under a roll the claim is that the body stays within a band, a property of the stretch and not"
                    + " of any instant. What this cannot see: an excursion inside one 2-tick sample.")
    private void assertDismountThenRollHolds(FixtureSite site, double qw, double qz,
            double upYLo, double upYHi, String label) throws Exception {
        // The site owns the coordinates; these aliases keep the body below unchanged. It arrives as
        // a SITE rather than as three ints because the two callers used to pass a literal y=64 in
        // the middle of a positional argument list — a staging decision that read as a magic number
        // and that the fixture-site counter cannot see, since the line mentions no fixture at all.
        final int bx = site.x, by = site.y, bz = site.z;

        buildAndBoardShip(site);

        // Stand up on the LEVEL deck: the dismount capture packet seeds the ex-pilot on the deck.
        //
        // Awaited on the CLIENT's own record of THIS dismount. What it replaces could not fail: the
        // gate read `ShipFrameTravel.resolvedTicks`, a counter that is cumulative for the life of
        // the side, and on a shared client an earlier scenario has already resolved somebody on a
        // deck — so "> 0" was true before this dismount ever happened. A mark taken immediately
        // before the stimulus is what turns the same question into one that can come back "no".
        Events clientEvents = clientEvents();
        long dismountMark = clientEvents.mark();
        arrange("stellurgytest player dismount");
        String seeded = clientEvents.awaitField(dismountMark, "deck_entered","ship", scenarioShipId,
                "the fresh dismount must engage the ship-frame capture on THIS ship's level deck",
                DECK_LINK_BUDGET_TICKS);

        // Roll the now-UNMANNED ship (a mounted pilot would overwrite the target) to the commanded attitude.
        double upBeforeTilt = shipUpYFromInfo(shipInfo());
        assertTrue("attitude hold must accept the " + label + " roll command",
                Reply.of(arrange("stellurgytest vs point-by-id 0 " + scenarioShipId + " " + qw + " 0.0 0.0 " + qz).raw()
                        ).bool("commanded"));
        GameTicks.advanceWorld(serverClient(), 0, LONG_SLEW_WINDOW_TICKS);
        double tilted = shipUpYFromInfo(shipInfo());
        // Reliable command -> a HARD assert that the regime was reached (fail loudly, not a silent skip).
        assertTrue("the ship must reach the " + label + " regime for the test to mean anything (upY "
                + upBeforeTilt + " -> " + tilted + " over " + LONG_SLEW_WINDOW_TICKS
                + " server ticks, expected [" + upYLo + "," + upYHi + "])",
                tilted >= upYLo && tilted <= upYHi);

        double shipPosY = readShipInfoXYZ(shipInfo())[1];
        long rollMark = clientEvents.mark();
        StringBuilder traj = new StringBuilder();
        double settledMin = Double.MAX_VALUE, settledMax = -Double.MAX_VALUE;
        for (int i = 0; i < 22; i++) {
            advanceServerAndClient(2);
            double y = bot().reportState().get("playerY").getAsDouble();
            traj.append(String.format("%.1f ", y));
            if (i >= 14) { // last ~8 samples, once the roll has settled
                settledMin = Math.min(settledMin, y);
                settledMax = Math.max(settledMax, y);
            }
        }
        double osc = settledMax - settledMin;
        // What the client's resolver did across the settle, in its own records: how many ticks it
        // committed a capture, and every release with the gate that performed it. This replaces a
        // read of the cumulative `resolvedTicks` static, which counted every body this side ever
        // resolved and so could not be scoped to this window at all.
        String rollCaptures = clientEvents.since(rollMark, "deck_carry");
        String rollReleases = clientEvents.since(rollMark, "deck_released");
        // Read once and proved to be about this scenario's craft: the whole claim below is "the roll
        // did not hand him away", and a capture re-anchored onto a neighbour's hull mid-roll is
        // exactly that failure while reading `verdict:true`.
        DeckCapture capture = deckCaptureOfThisShip(scenarioShipId,
                "the ex-pilot must stay resolved on the ship he was rolled with");
        double clientY = bot().reportState().get("playerY").getAsDouble();
        double serverY = PlayerShipData.read(c -> read(c).raw()).playerY;
        System.out.println("[deckcap] dismount-then-roll " + label + " upY=" + tilted + " shipPosY="
                + shipPosY + " settledMin=" + settledMin + " osc=" + osc + " seed=" + seeded
                + " capturesOnRoll=" + Events.countRecordsWithField(rollCaptures, "ship")
                + " releasesOnRoll=" + rollReleases
                + " capture=" + capture.raw() + " clientY=" + clientY + " serverY=" + serverY + " Ytraj=" + traj);

        // Still captured while the deck is steep/inverted - the ship frame keeps resolving him, not vanilla.
        assertTrue("the ex-pilot must stay resolved on the " + label + " deck, not be handed to vanilla: "
                + capture.raw() + ". The client's releases across the roll: " + rollReleases,
                capture.verdict);
        // Deck-relative hold: he must not slide down toward the ~" + (by + 1) + " ground - his settled
        // height stays within a body of the measured ship, not 2.5+ blocks below it.
        assertTrue("the ex-pilot must ride the " + label + " deck over, not drop to the ground: settledMin="
                + settledMin + " shipPosY=" + shipPosY + " Ytraj=" + traj
                + ". The client's releases across the roll: " + rollReleases,
                settledMin > shipPosY - 2.5);
        // Held, not sliding: a captured body is stationary on the stationary rolled ship (small tail swing);
        // a body sliding off shows a large monotonic settle.
        // THE TEST'S OWN: the quantity is the OSCILLATION of the settled trajectory, so the
        // contract is that it is small and bounded rather than monotonic. A block and a half is
        // under a body's height; a body sliding off a rolled deck shows many blocks of one-way
        // travel.
        assertTrue("the captured ex-pilot must be HELD on the " + label + " deck, not sliding (settled Y "
                + "oscillation=" + osc + "): " + traj, osc < HELD_BODY_Y_MOVEMENT_BLOCKS);
        assertTrue("the client and server must agree on the ex-pilot's height (serverY=" + serverY
                + " clientY=" + clientY + ")", Math.abs(clientY - serverY) < CLIENT_SERVER_Y_AGREEMENT_TILTED_BLOCKS);
    }

    @RedWitness(verdict = "must leave the ex-pilot captured BY IT on his own client", member = "DeckFrameTick#admissible",
            at = "entity.world.isRemote && !isLocalPlayer(entity)", replacedBy = "entity.world.isRemote",
            fails = "leaving the seat on THIS INVERTED ship must leave the ex-pilot captured BY IT on his own client",
            on = "2026-10-29")
    @Test
    @Wait(shape = Wait.Shape.WINDOW, at = "GameTicks.advanceWorld(serverClient(), 0, INVERT_SLEW_WINDOW_TICKS);",
            why = "a slew that did not get there fails in the gate below, loudly.")
    @ServerOnly(at = "GameTicks.advanceWorld(serverClient(), 0, INVERT_SLEW_WINDOW_TICKS);",
            why = "the slew is a server command to the flight computer; the read is the server's ship report.")
    @Wait(shape = Wait.Shape.WINDOW, at = "GameTicks.advanceWorld(serverClient(), 0, INVERTED_HOLD_WINDOW_TICKS);",
            why = "overshoot only gives the craft longer to right itself.")
    @ServerOnly(at = "GameTicks.advanceWorld(serverClient(), 0, INVERTED_HOLD_WINDOW_TICKS);",
            why = "the hold is the server computer's, the pilot's idle input already linked in"
                    + " takeTheStickWhileHeld; the read is the server's ship report.")
    @Wait(shape = Wait.Shape.STIMULUS, at = "for (int i = 0; i < 15; i++) {",
            why = "fifteen raw mouse deltas two ticks apart are the turn command itself; the loop applies the"
                    + " input and reads nothing. What it produced is judged after it — the cursor through its"
                    + " `flight_cursor` link, the hull's answer through the rate window below.")
    @Wait(shape = Wait.Shape.WINDOW, at = "java.util.List<Double> turnRates = new java.util.ArrayList<Double>();",
            why = "the hull's rate over 20 readings two ticks of its world apart — the stretch the poll it"
                    + " replaced could spend — and the verdict below is on the LARGEST of them.")
    @Wait(shape = Wait.Shape.WINDOW, at = "GameTicks.observe(worldAndClient(0), 20, TURN_WINDOW_GAP_TICKS,",
            why = "the hull's angular rate sampled across the turn, and the window's EXTREMUM is the measurement:"
                    + " a hull commanded round passes through every attitude, so a last sample reads as unmoved."
                    + " Nothing decides that a hull turned -- the attitude law integrates a torque every tick --"
                    + " so no record answers.")
    public void enteringAndLeavingTheSeatOnAnInvertedShipWorks() throws Exception {
        final FixtureSite site = site();
        final int bx = site.x, by = site.y, bz = site.z;

        double[] ship = buildShip(site);

        // Put the FRESH (never-piloted) craft into a held inversion by writing the attitude: 180
        // degrees about X is q = (0, 1, 0, 0), so the deck's own +Y points at world −Y — which is
        // also the maintainer's ship, stuck inverted after a tumble. It does NOT stay there on its
        // own once the hold is cut: an unmanned computer holds the reference it was assembled with,
        // and a hull whose actuators can turn it (every fixture since 2026-09-30) slews back to
        // level. So the hold stands until the pilot is seated and has put his hands on the stick,
        // which makes the inverted attitude his computer's own (see takeTheStickWhileHeld).
        //
        // Three arrangements were measured side by side (2026-08-22, server tier, same craft type),
        // and only this one works. Re-applying a raw 5 rad/s spin — what this scenario did until
        // today — never even reached inversion: best up.y = +0.490 over 60 attempts, because the
        // unmanned auto-level torques the deck back to horizontal as fast as the write arrives, and
        // that is why this scenario had been SKIPPING. Commanding the roll through the flight
        // computer does reach it (−0.902) and then loses it: released, the craft rights itself to
        // +0.353 within 60 ticks. Neither can arrange what this test is about.
        // `point-by-id` COMMANDS a target attitude held by torque — it is the attitude-hold
        // interface, not a pose write — so the craft has to slew there, and the command has to stand
        // while it does. Measured cost of getting this wrong: commanded once and read 20 ticks later,
        // the craft was at up.y = +0.038 with omega = 2.0 rad/s, i.e. still on its way round. Half a
        // turn at that rate needs about 31 ticks.
        //
        // NOT a chain: `point-by-id` engages an attitude HOLD, and the computer applies torque toward
        // its target quaternion every tick without ever deciding that it has arrived — there is no
        // "reached" for a record to carry. So the slew is a WINDOW, and the hold is a command that
        // STANDS: set once, it is in force until the force-clear below.
        double upBeforeSlew = shipUpYFromInfo(shipInfo());
        String held = arrange("stellurgytest vs point-by-id 0 " + scenarioShipId + " 0 1 0 0").raw();
        scenario().requireArranged("the attitude hold must be accepted by THIS craft's computer: "
                + held, Reply.of(held).bool("commanded"));
        GameTicks.advanceWorld(serverClient(), 0, INVERT_SLEW_WINDOW_TICKS);
        double reachedUpY = shipUpYFromInfo(shipInfo());

        // ENTER the seat on the inverted ship, with the hold still standing — located inside THIS
        // ship, not "the first seat in the world" (see mountPilotSeatOfShipAt). The mark is taken
        // here rather than inside the helper because the helper's other callers take their own.
        long seatClientMark = clientEvents().mark();
        mountPilotSeatOfShipAt(bx, by, bz);
        awaitClientMount(seatClientMark, "the turn commands below are sent BY THE CLIENT from the"
                + " seat it believes he is in, so the server's own mount receipt is not enough",
                DECK_LINK_BUDGET_TICKS, "");
        takeTheStickWhileHeld("seated on the inverted ship, before the probe hold is cut");

        // Then let go, and let it sit: REACHING an attitude and KEEPING it are different questions,
        // and everything below needs the second one.
        arrange("stellurgytest vs force-clear-by-id 0 " + scenarioShipId).raw();
        GameTicks.advanceWorld(serverClient(), 0, INVERTED_HOLD_WINDOW_TICKS);
        ShipInfo info0 = shipInfo();
        double invertedUpY = shipUpYFromInfo(info0);
        System.out.println("[deckcap] force-invert reachedUpY=" + reachedUpY + " upY=" + invertedUpY
                + " info=" + info0);
        // An ASSERT, not an Assume: the attitude write is deterministic, so a craft that is not
        // inverted here is a real change in how a craft holds an adopted attitude — which is a thing
        // this suite should go red for, not skip over. The skip it replaces hid this scenario for as
        // long as the spin arrangement was failing, and a scenario nobody sees fail is not a test.
        // THE TEST'S OWN arrangement fact, and a strict one because this leg's whole subject is
        // the inverted case: -0.85 of deck-normal Y is about 150 degrees over, well past the
        // point where world-up and ship-up could be confused for one another.
        assertTrue("arrangement: the craft must be INVERTED before the subject is exercised, and"
                + " stay inverted once the hold is cut (upY before the slew=" + upBeforeSlew
                + ", when cut=" + reachedUpY + ", after the window=" + invertedUpY + "): " + info0,
                reachedUpY < INVERTED_UP_Y && invertedUpY < INVERTED_UP_Y);

        // SYMPTOM "after entering, the ship does not react": a turn command must actually move it.
        // Judged ABOVE what the slew left behind, read here before the command: the hull is not
        // still after an inversion (0.27 rad/s measured in the sibling scenario below), and a bare
        // bar would be cleared by that residue with the controls dead.
        double omegaSettled = shipInfo().omega;
        for (int i = 0; i < 15; i++) {
            mouseDelta(60, 0);
            bot().waitWorldTicks(2);
        }
        // NOT a chain, and this is the argument. The link on the way IN exists and is taken: the
        // command reaching the client's flight handler is `flight_cursor`, which is what
        // flightCursorX below reads. What has no link is the hull's ANSWER — no record says "it
        // turned", because nothing DECIDES that: the attitude law integrates a torque every tick and
        // the result is an angular RATE. A rate is measured, and the window's EXTREMUM is the
        // measurement, because a hull commanded round passes through every attitude and a last
        // sample of a completed turn reads as "unmoved".
        java.util.List<Double> turnRates = new java.util.ArrayList<Double>();
        // Both clocks: the client keeps the deflected cursor's turn command going while the hull answers.
        GameTicks.observe(worldAndClient(0), 20, TURN_WINDOW_GAP_TICKS,
                () -> turnRates.add(shipInfo().omega));
        double omegaAfter = java.util.Collections.max(turnRates);
        System.out.println("[deckcap] force-invert control cursor="
                + flightCursorX("at the force-invert leg") + " omegaAfter=" + omegaAfter);

        // SYMPTOM "after leaving, I fall through": dismount, the pilot must stay on the inverted deck.
        // The client's own capture of THIS dismount is the link; a body that fell through has none.
        Events clientEvents = clientEvents();
        long dismountMark = clientEvents.mark();
        arrange("stellurgytest player dismount");
        String seeded = ShipIdentity.awaitCaptureHeldBy(clientEvents, dismountMark, scenarioShipId,
                "leaving the seat on THIS INVERTED ship must leave the ex-pilot captured BY IT on his"
                        + " own client, which is where the reported fall-through happens",
                DECK_LINK_BUDGET_TICKS);
        ShipIdentity.awaitNextServerOwnerReceipt(serverEvents(), DeckCapture.read(c -> read(c).raw()).entityId,
                scenarioShipId, "the server must receive the inverted ex-pilot's deck ownership",
                DECK_LINK_BUDGET_TICKS);
        DeckCapture capture = deckCaptureOfThisShip(scenarioShipId,
                "after leaving the seat on an INVERTED ship the ex-pilot must stay resolved on THAT"
                        + " ship, not on whatever else is in the airspace");
        double clientY = bot().reportState().get("playerY").getAsDouble();
        double serverY = PlayerShipData.read(c -> read(c).raw()).playerY;
        System.out.println("[deckcap] force-invert dismount seed=" + seeded + " capture=" + capture.raw()
                + " clientY=" + clientY + " serverY=" + serverY);

        assertTrue("after ENTERING an inverted ship, a turn command must move it, not leave it dead "
                + "(omega " + omegaSettled + " before the command, largest " + omegaAfter + " after)",
                omegaAfter > omegaSettled + TURN_COMMAND_OMEGA_RAD_PER_S);
        assertTrue("after LEAVING an inverted ship, the pilot must stay resolved on the deck, not fall "
                + "through: " + capture.raw(), capture.verdict);
    }

    @RedWitness(verdict = "a hard flight-cursor deflection must register", member = "KeyBindings#acceptShipPilotMouseDelta",
            at = "pilot.pendingCursorYawDeg += dx * degPerUnit;", replacedBy = "",
            fails = "a hard flight-cursor deflection must register on the client even when inverted (cursor=0.0)",
            on = "2026-10-06")
    @Test
    @Wait(shape = Wait.Shape.WINDOW, at = "advanceWorldAndClient(0, INVERT_SLEW_WINDOW_TICKS);",
            why = "the reading is the client's deck camera, so the client's ticks count too.")
    @Wait(shape = Wait.Shape.WINDOW, at = "advanceWorldAndClient(0, INVERTED_HOLD_WINDOW_TICKS);",
            why = "releasedUpY (the instant the command is cut) to shipUpY, and the assertion holds BOTH ends"
                    + " inverted and prints both. The same ticks let the slew's residual spin decay before the"
                    + " turn below; that spin is printed as omegaSettled and asserted nowhere.")
    @Wait(shape = Wait.Shape.STIMULUS, at = "for (int i = 0; i < 20; i++) {",
            why = "twenty raw mouse deltas two ticks apart are the command; the loop applies the input and reads"
                    + " nothing, and what it produced is judged after it, as in the leg above.")
    @Wait(shape = Wait.Shape.WINDOW, at = "java.util.List<Double> turnRates = new java.util.ArrayList<Double>();",
            why = "30 readings two ticks of the hull's world apart, the stretch the poll it replaced could spend;"
                    + " the verdict below is on the LARGEST.")
    @Wait(shape = Wait.Shape.WINDOW, at = "GameTicks.observe(worldAndClient(0), 30, TURN_WINDOW_GAP_TICKS,",
            why = "the hull's angular rate sampled across the turn, and the window's EXTREMUM is the measurement:"
                    + " a hull commanded round passes through every attitude, so a last sample reads as unmoved."
                    + " Nothing decides that a hull turned -- the attitude law integrates a torque every tick --"
                    + " so no record answers.")
    public void aSeatedPilotCanStillTurnTheShipWhenItIsInverted() throws Exception {
        final FixtureSite site = site();
        final int bx = site.x, by = site.y, bz = site.z;

        buildAndBoardShip(site);

        // Command the craft over to inverted and let it hold there. The subject is what the pilot's
        // controls do ONCE INVERTED — the maintainer's report is that they stop working there — and
        // that subject is still driven below by the real mouse. Only the way IN changed: rolling
        // over by mouse also demonstrated that the controls work on the way, but it arrived at a
        // variable attitude and SKIPPED whenever it undershot, which bought that side observation at
        // the price of the scenario running at all.
        // The same standing hold as the force-invert leg above, and the same argument: one command,
        // in force until the force-clear.
        double upBeforeSlew = deckCamera("shipUpY");
        String held = arrange("stellurgytest vs point-by-id 0 " + scenarioShipId + " 0 1 0 0").raw();
        scenario().requireArranged("the attitude hold must be accepted by THIS craft's computer: "
                + held, Reply.of(held).bool("commanded"));
        advanceWorldAndClient(0, INVERT_SLEW_WINDOW_TICKS);
        double releasedUpY = deckCamera("shipUpY");
        // His hands on the stick while the hold stands, so the inversion is what his computer keeps
        // once it is cut (see takeTheStickWhileHeld); it leaves the cursor centred.
        takeTheStickWhileHeld("at the inversion, before the probe hold is cut");
        arrange("stellurgytest vs force-clear-by-id 0 " + scenarioShipId);
        advanceWorldAndClient(0, INVERTED_HOLD_WINDOW_TICKS);
        double shipUpY = deckCamera("shipUpY");
        // An ASSERT: the attitude is commanded, so not being there is news, not a dice roll. And it
        // is read from the CLIENT's own camera state, which is what the pilot below is looking at.
        // THE TEST'S OWN, and looser than its server-side sibling above on purpose: this one is
        // read off the CLIENT's camera state, which lags the hull it is drawing, so the same
        // attitude reads shallower here. What it asserts is the same premise — past horizontal.
        assertTrue("arrangement: the craft must be inverted ON THE CLIENT before its controls are"
                + " tested there, and stay inverted once the command is cut (shipUpY before the slew="
                + upBeforeSlew + ", when cut=" + releasedUpY + ", after the window=" + shipUpY + ")",
                releasedUpY < INVERTED_UP_Y_ON_CLIENT && shipUpY < INVERTED_UP_Y_ON_CLIENT);
        double omegaSettled = shipInfo().omega;
        System.out.println("[deckcap] inverted-control shipUpY=" + shipUpY + " omegaSettled=" + omegaSettled);
        // The baseline the turn below is judged against. The hull is NOT still here — measured on the
        // 2026-09-23 gate, 0.28 rad/s left over from the slew — so "the turn spun it up" is asked
        // ABOVE that residue: the pilot's command must add the bar to what the slew left.

        // Now, WHILE inverted, command a fresh turn. The ship must respond - its angular velocity must
        // rise - just as it does upright. If it stays at rest, the controls are dead at inversion.
        for (int i = 0; i < 20; i++) {
            mouseDelta(60, 0);
            bot().waitWorldTicks(2);
        }
        double cursor = flightCursorX("after twenty raw mouse deltas while inverted");
        // Same measurement as the force-invert leg above, and the same argument: `flight_cursor` is
        // the link for the command going in — asserted three lines below, not merely printed — and
        // the hull's answer is an angular rate that nothing decides and no record carries. Read the
        // refusal there; it is not repeated here.
        java.util.List<Double> turnRates = new java.util.ArrayList<Double>();
        // Both clocks: the client keeps the deflected cursor's turn command going while the hull answers.
        GameTicks.observe(worldAndClient(0), 30, TURN_WINDOW_GAP_TICKS,
                () -> turnRates.add(shipInfo().omega));
        double omegaTurning = java.util.Collections.max(turnRates);
        System.out.println("[deckcap] inverted-control cursor=" + cursor + " omegaTurning=" + omegaTurning);

        // THE TEST'S OWN sensitivity bar, in the cursor's own normalised units: what it refuses is
        // a deflection that did not register at all. A hard deflection drives the cursor toward 1.
        assertTrue("a hard flight-cursor deflection must register on the client even when inverted "
                + "(cursor=" + cursor + ")", Math.abs(cursor) > CURSOR_DEFLECTED);
        assertTrue("a seated pilot must still be able to TURN the ship when it is inverted - commanding a "
                + "turn must spin it up, not leave it dead (omega " + omegaSettled + " before the command,"
                + " " + omegaTurning + " after)", omegaTurning > omegaSettled + TURN_COMMAND_OMEGA_RAD_PER_S);
    }

    /**
     * The seated pilot takes the stick and lets it centre again, while a probe hold keeps the hull at
     * the attitude it was brought to — so the attitude his computer holds once the probe lets go is
     * the one he is sitting at, not the one it held before.
     *
     * <p>Derived from the flight computer's own rule: while a pilot is at the controls and asks for no
     * rotation, the reference it holds is pinned to where the ship IS
     * ({@code TileAdvancedFlightComputer.update}, the {@code !turning} re-seed), and an unmanned or
     * idle-seated craft keeps holding the last reference it had. A pilot who has never touched the
     * stick has sent no input at all — the client sends on a change ({@code PilotInputCadence}) — so
     * without this his craft still holds the attitude it was assembled at and slews back to it the
     * moment the probe is cleared, which is production doing its job and not the arrangement the
     * scenario needs.</p>
     *
     * <p>The link is the computer's own record of the input arriving ({@code pilot_input_set}, for
     * THIS ship). The centring's last send is the idle input; the scenario's following read of the
     * attitude over a window is what says the hold took.</p>
     */
    @Wait(shape = Wait.Shape.STIMULUS, at = "for (int i = 0; i < 20 && Math.abs(stick) <= CURSOR_DEFLECTED; i++) {",
            why = "each iteration IS a push of the cursor off centre, sized by how far the cursor read short of"
                    + " the dead-zone's edge, and the loop ends on its goal state — a deflection past the"
                    + " dead-zone, which is a CHANGE the client sends.")
    private void takeTheStickWhileHeld(String what) throws Exception {
        double stick = flightCursorX(what + ", before deflecting");
        for (int i = 0; i < 20 && Math.abs(stick) <= CURSOR_DEFLECTED; i++) {
            // Past the dead-zone's edge by as much again: a deflection the client sends, not a graze of it.
            mouseDelta(cursorPush(2 * CURSOR_DEFLECTED, CURSOR_DEFLECTED, stick), 0);
            bot().waitWorldTicks(1);
            stick = flightCursorX(what + ", deflecting, pass " + i);
        }
        long inputMark = serverEvents().mark();
        centreFlightCursor();
        // An ARRANGEMENT, not a verdict: the scenario's subject comes after the hold is cut, and this
        // only establishes that the attitude his computer holds then is the one he is sitting at.
        ArrangementFailure.arranged(() -> serverEvents().awaitRecordWithFields(inputMark, "pilot_input_set",
                what + " — the pilot's hands on the stick must reach THIS ship's flight computer, or"
                        + " the hold it keeps afterwards is still the one it was assembled with",
                DECK_LINK_BUDGET_TICKS, "vsShip", scenarioShipId, "input", "set"));
    }

    /** Feed a raw mouse delta to the client's own ship-pilot handler, as the window's mouse would. */
    private void mouseDelta(int dx, int dy) throws Exception {
        bot().invokeStaticInt(KEY_BINDINGS, "acceptShipPilotMouseDelta", dx, dy);
    }

    /**
     * Bring the client's flight cursor back inside its centre dead-zone.
     *
     * <p>A feedback controller, not a wait, which is why there is no event here to await: each
     * iteration nudges and then reads the cursor back off production's own {@code flight_cursor}
     * record, and the loop's TERMINATION is the goal state rather than something that happens to
     * the game. It stays bounded so a dead input path fails instead of spinning forever, and
     * {@link #flightCursorX} is what makes that failure legible — against a dead path it names the
     * empty window instead of handing back the value the last live tick left behind.</p>
     */
    @Wait(shape = Wait.Shape.STIMULUS, at = "for (int i = 0; i < 200 && Math.abs(cursor) >= 0.03; i++) {",
            why = "each iteration IS a nudge of the cursor, and the loop ends on its goal state; delete it and the"
                    + " centring stops happening, not merely stops being watched.")
    private void centreFlightCursor() throws Exception {
        double cursor = flightCursorX("before centring");
        for (int i = 0; i < 200 && Math.abs(cursor) >= 0.03; i++) {
            int step = Math.abs(cursor) > 0.2 ? 30 : 2;
            mouseDelta(cursor > 0 ? -step : step, 0);
            bot().waitWorldTicks(1);
            cursor = flightCursorX("while centring, nudge " + i);
        }
    }

    /**
     * The flight cursor as the client last RECORDED it, or a failure naming the empty window.
     *
     * <p>Replaces a reflective read of a private production static. The field keeps its last value
     * when the input path stops running, so a poll cannot separate "the cursor is where I left it"
     * from "nothing has updated it since" — and the centring loop above, against a dead input path,
     * would nudge two hundred times and hand back a stale number that reads like a measurement.</p>
     */
    private double flightCursorX(String what) throws Exception {
        // The ship path writes one `flight_cursor` per client tick while a pilot seat is handling
        // input, so the first record after the mark is the next tick's cursor, with every delta
        // accepted before the mark already in it.
        long mark = clientEvents().mark();
        String rec = Events.lastRecord(clientEvents().await(mark, "flight_cursor",
                "a flight_cursor reading " + what + " — the client's flight-input path is not running,"
                        + " so there is no cursor reading to act on", DECK_LINK_BUDGET_TICKS));
        return Events.number(rec, "x");
    }

    // ---- Bug: camera/capture instability on a steeply tilted, HELD deck ------------------------

    @RedWitness(verdict = "must be captured on THIS upright deck before the ship is tilted under him",
            member = "DeckFrameTick#admissible",
            at = "entity.world.isRemote && !isLocalPlayer(entity)", replacedBy = "entity.world.isRemote",
            fails = "the client must be captured on THIS upright deck before the ship is tilted under him — no"
                    + " `deck_entered`", on = "2026-11-28")
    @Test
    @Wait(shape = Wait.Shape.WINDOW, at = "GameTicks.advanceWorld(serverClient(), 0, SIDE_SLEW_WINDOW_TICKS);",
            why = "\"on its side\" is the band this class already holds the same 90-degree command to"
                    + " (aFreshlyDismountedPilotStaysCaptured...Ninety).")
    @ServerOnly(at = "GameTicks.advanceWorld(serverClient(), 0, SIDE_SLEW_WINDOW_TICKS);",
            why = "the slew is a server command to the flight computer; the read is the server's ship report.")
    @Wait(shape = Wait.Shape.WINDOW, at = "for (int i = 0; i < n; i++) {",
            why = "how many samples had the deck camera on, and how far roll and height moved across them, are"
                    + " properties of the observation rather than of a moment, so no record could answer. What"
                    + " this cannot see: a capture or a camera that flipped and returned inside one 4-tick"
                    + " sample.")
    public void aClientPlayerRidingASteeplyTiltedDeckHasStableCaptureAndCamera() throws Exception {
        final FixtureSite site = site();
        final int bx = site.x, by = site.y, bz = site.z;

        // Both marks go BEFORE buildShip: its approach teleport puts him over this deck, and a capture
        // opened there can survive the teleport below without a release, leaving no edge after a
        // later mark. The upright capture is arrangement here — the subject is its stability under
        // the tilt — so whichever teleport opened it serves.
        Events clientEvents = clientEvents();
        long landingMark = clientEvents.mark();
        Events serverEvents = serverEvents();
        long serverLandingMark = serverEvents.markInstrumented();
        double[] ship = buildShip(site);

        // Stand the client player on the UPRIGHT deck first (capture works there), then tilt the ship
        // and hold it. The player rides the deck; the camera and capture must stay STABLE while the ship
        // is stationary at a steep angle - not jitter frame-to-frame (RC-2 Euler pole) nor flicker the
        // capture (which alternates gravity and drags the body "back and forth through the deck").
        arrange("tp @a " + ship[0] + " " + (ship[1] + 4) + " " + ship[2] + " 0 0");
        // Each side's capture is its own resolver's decision and each is linked on its own record:
        // the client takes him while he is still falling, and the server only knows where he is from
        // the movement packets that follow, so a server read right after the client's link can find
        // him in the air over the deck (measured 2026-10-19: anchorShipId null, supportedByShip
        // false, one red in a full VS client gate).
        ShipIdentity.awaitCaptureHeldBy(clientEvents, landingMark, scenarioShipId,
                "the client must be captured on THIS upright deck before the ship is tilted under him",
                DECK_LINK_BUDGET_TICKS);
        ShipIdentity.awaitCaptureHeldBy(serverEvents, serverLandingMark, scenarioShipId,
                "the server must hold him on THIS upright deck too before its capture is read",
                DECK_LINK_BUDGET_TICKS);
        // Read ONCE, and proved to be about THIS ship: the two execs this replaces
        // printed one sample and asserted a second, and neither said which craft
        // held the body.
        DeckCapture deckCapture = deckCaptureOfThisShip(scenarioShipId,
                "the capture this assertion reads must be on this scenario's own ship");
        assertTrue("server must agree the body is on the upright deck first: "
                + deckCapture.raw(),
                deckCapture.verdict);

        double h = Math.toRadians(90.0) / 2.0; // 90deg roll about the nose (+Z): deck on its side
        double upBeforeSide = shipInfo().upY();
        assertTrue("attitude hold must accept the tilt",
                Reply.of(arrange("stellurgytest vs point-by-id 0 " + scenarioShipId + " "
                        + Math.cos(h) + " 0.0 0.0 " + Math.sin(h)).raw()).bool("commanded"));
        GameTicks.advanceWorld(serverClient(), 0, SIDE_SLEW_WINDOW_TICKS);
        double upOnSide = shipInfo().upY();
        scenario().requireArranged("the deck must be on its side before its stability is sampled:"
                        + " upY " + upBeforeSide + " -> " + upOnSide + " over "
                        + SIDE_SLEW_WINDOW_TICKS + " server ticks, band [-0.35, 0.35]",
                upOnSide >= -0.35 && upOnSide <= 0.35);

        // Sample across frames while the ship is stationary. Any variation is instability, not motion.
        // The mark opens BEFORE the sampling: "the capture did not flicker" is an absence, and five
        // 4-tick samples of a server verdict cannot see a release that was recovered between two of
        // them — the client's log records every one, with the gate that performed it.
        long stabilityMark = clientEvents.mark();
        int n = 5;
        double rollMin = Double.MAX_VALUE, rollMax = -Double.MAX_VALUE;
        double yMin = Double.MAX_VALUE, yMax = -Double.MAX_VALUE;
        int captured = 0, camOn = 0;
        StringBuilder trace = new StringBuilder();
        for (int i = 0; i < n; i++) {
            advanceServerAndClient(4);
            boolean active = Boolean.parseBoolean(deckCameraText("active"));
            double roll = deckCamera("roll");
            // Counted as "captured" only while the capture is anchored on THIS scenario's ship: the
            // claim below is that one capture held for the whole window, and a body handed from this
            // hull to a neighbour's and back keeps `verdict:true` at every sample.
            DeckCapture sample = DeckCapture.read(c -> read(c).raw());
            boolean verdict = sample.verdict
                    && sample.anchoredOn(scenarioShipId);
            double y = bot().reportState().get("playerY").getAsDouble();
            if (active) { camOn++; rollMin = Math.min(rollMin, roll); rollMax = Math.max(rollMax, roll); }
            if (verdict) captured++;
            yMin = Math.min(yMin, y); yMax = Math.max(yMax, y);
            trace.append(String.format("[%d act=%b roll=%.1f verd=%b y=%.2f] ", i, active, roll, verdict, y));
        }
        double rollJitter = camOn > 0 ? rollMax - rollMin : 0.0;
        double yOsc = yMax - yMin;
        String flickers = clientEvents.since(stabilityMark, "deck_released");
        Events.assertInstrumentRan(flickers, "deck_capture_events",
                "the client's capture held for the whole stationary window");
        System.out.println("[deckcap] tilted-stability n=" + n + " captured=" + captured + " camOn=" + camOn
                + " rollJitter=" + rollJitter + " yOsc=" + yOsc + " releases=" + flickers
                + " :: " + trace);

        assertTrue("capture must stay STABLE on a held tilted deck, not flicker - the client released"
                + " it, and the record names the gate: " + flickers + " :: " + trace,
                Events.countRecordsWithField(flickers, "reason") == 0);
        assertTrue("capture must stay STABLE on a held tilted deck, not flicker (captured " + captured
                + "/" + n + "): " + trace, captured == n);
        // The camera's DISENGAGE is not recordable — production drops `shipCamActive` directly in the
        // two release branches without passing through the seam the engage edge is taken at, and the
        // mixin says so — so "it stayed engaged" is still read off the client's render flag.
        assertTrue("the deck camera must stay engaged on a held tilted deck (camOn " + camOn + "/" + n
                + "): " + trace, camOn == n);
        // THE TEST'S OWN, in degrees: the ship is STATIONARY, so the honest statement is that the
        // levelled roll does not change at all. Five degrees is the float noise of recomputing an
        // Euler angle from a quaternion each frame; the defect it exists for is the pole, where
        // the same attitude yields wildly different angles between frames.
        assertTrue("the levelled camera roll must be STABLE while the ship is stationary, not jitter at "
                + "the Euler pole (jitter=" + rollJitter + " deg): " + trace, rollJitter < LEVELLED_ROLL_JITTER_DEG);
        assertTrue("the client player must not be dragged through the deck (Y oscillation=" + yOsc
                + "): " + trace, yOsc < 1.0);
    }

    // ---- Bug: coordinate transforms break at extreme (inverted) attitudes ----------------------

    @RedWitness(verdict = "must agree on ship-up", member = "Quat#rotate",
            at = "vy * 2 * (xy - wz)", replacedBy = "vy * 2 * (xy + wz)",
            fails = "movement rotate and camera quaternion must agree on ship-up", on = "2026-10-06")
    @Test
    @Wait(shape = Wait.Shape.WINDOW, at = "GameTicks.advanceWorld(serverClient(), 0, LONG_SLEW_WINDOW_TICKS);",
            why = "the flip; an attitude publishes no record, so the frame check below reads it.")
    @ServerOnly(at = "GameTicks.advanceWorld(serverClient(), 0, LONG_SLEW_WINDOW_TICKS);",
            why = "the slew is a server command to the flight computer; the read is the server's ship report.")
    public void anInvertedShipsMovementAndCameraFramesStayConsistent() throws Exception {
        final FixtureSite site = site();
        final int bx = site.x, by = site.y, bz = site.z;

        double[] ship = buildShip(site);

        // Flip the ship nearly upside-down: a 160-degree roll about its nose (+Z) - past inverted, but
        // shy of the exact 180 axis-angle singularity so the controller converges cleanly. Quaternion
        // (w,x,y,z) = (cos80, 0, 0, sin80). This is the regime the playtest saw break.
        // For these two hundred ticks NOBODY is near the craft — the observer is teleported into its
        // box only after the pose is read — and the substrate drops a physics object no player
        // holds. Measured 2026-09-16 in a full-tier pair: this leg's `ship-info` came back
        // `{"managed":false}`, the hull unloaded under it mid-slew, on the second run of a tree
        // whose first run was green. What keeps it loaded is no longer anything this leg says: a
        // test server holds every ship loaded from the moment the probes register.
        double upBeforeFlip = shipInfo().upY();
        assertTrue("attitude hold must accept the flip",
                Reply.of(arrange("stellurgytest vs point-by-id 0 " + scenarioShipId + " 0.17365 0.0 0.0 0.98481").raw()
                        ).bool("commanded"));
        GameTicks.advanceWorld(serverClient(), 0, LONG_SLEW_WINDOW_TICKS);

        ShipInfo info = shipInfo();
        double sx = info.x, sy = info.y, sz = info.z;
        // Inside the AABB so the probe resolves. No wait: the check is the SERVER's, it resolves the
        // hull from the server player's position, and `tp` has written that before it replies.
        arrange("tp @a " + sx + " " + (sy + 1) + " " + sz + " 0 0").raw();

        ShipFrameCheck tc = ShipFrameCheck.ofFirstPlayer(c -> read(c).raw())
                .requireMeasured("the frame check must run on the player standing on this deck");
        System.out.println("[deckcap] inverted transform-check=" + tc.raw());
        // The attitude controller converges shy of a full 180 (axis-angle is singular there), settling
        // near 135deg - deck-up well past horizontal and pointing downward. That is a strongly non-trivial
        // attitude, which is all the consistency check needs.
        // THE TEST'S OWN arrangement fact. The controller settles shy of a full 180 (axis-angle is
        // singular there), near 135 degrees, so this asks for what it can actually reach: deck-up
        // well below horizontal, which is all the consistency check underneath needs.
        assertTrue("ship must be strongly inverted (deck-up points well below horizontal): upY "
                + upBeforeFlip + " -> " + tc.upQuatY() + " over " + LONG_SLEW_WINDOW_TICKS
                + " server ticks; " + tc.raw(), tc.upQuatY() < STRONGLY_INVERTED_UP_Y);

        // THE decisive check: the MOVEMENT frame (VS vector rotate, used by the deck frame) and the
        // CAMERA/gravity frame (the attitude quaternion) must describe the SAME rotation. A disagreement
        // here is the root of "the inverted ship drags me through the deck while the camera never turns
        // over" - movement resolving in one frame, the camera reading another.
        double upDis = tc.upDisagreement();
        double fwdDis = tc.fwdDisagreement();
        double posRt = tc.posRoundTripError();
        double rotRt = tc.rotRoundTripError();
        System.out.println("[deckcap] inverted upDis=" + upDis + " fwdDis=" + fwdDis
                + " posRt=" + posRt + " rotRt=" + rotRt);
        assertTrue("movement rotate and camera quaternion must agree on ship-up (disagree=" + upDis
                + "): " + tc.raw(), upDis < FRAME_AGREEMENT_EPSILON);
        assertTrue("movement rotate and camera quaternion must agree on ship-forward (disagree=" + fwdDis
                + ")", fwdDis < FRAME_AGREEMENT_EPSILON);
        assertTrue("world<->subspace position round-trip must be exact (err=" + posRt + ")", posRt < FRAME_AGREEMENT_EPSILON);
        assertTrue("world<->subspace rotation round-trip must be exact (err=" + rotRt + ")", rotRt < FRAME_AGREEMENT_EPSILON);
    }

    /**
     * How long the server keeps asking a just-dismounted pilot's client to stand him on the deck,
     * in server ticks — production's {@code EntityDummy#DISMOUNT_HOLD_TICKS}.
     */
    private static final int DISMOUNT_WINDOW_TICKS = 20;

    /**
     * How long a client keeps a deck point it was asked for, in client ticks — production's
     * {@code DeckBoarding#PENDING_SEED_TTL_TICKS}.
     */
    private static final int PENDING_SEED_TICKS = 40;

    /**
     * How far from his ship the pilot is teleported, in blocks: past the deck's stay region (its
     * block box grown by four) many times over, and well inside the client's view of the craft, so a
     * deck point asked for after the teleport can still be applied on a client that holds the craft.
     */
    private static final double TELEPORTED_AWAY_BLOCKS = 30.0;

    /**
     * How far up the teleport also puts him, in blocks: past the 16 blocks of height change below which
     * the server's position recorder ({@code pos_jump}) takes a write for motion, so the teleport is on
     * the server's record with its tick. He is in creative mode, so the fall costs him nothing.
     */
    private static final double TELEPORTED_UP_BLOCKS = 20.0;

    /**
     * A pilot teleported away right after standing up stays where he was teleported — no
     * intent made for him on the deck he left puts him back on it.
     *
     * <p>Standing up opens two intents: the server asks his client for {@link #DISMOUNT_WINDOW_TICKS}
     * to stand him on the seat's deck point, and his client keeps each request for
     * {@link #PENDING_SEED_TICKS}. A teleport made inside that window is a different presence of the
     * body, and both must end with it.</p>
     */
    @NotYetRed(prose = "no single-fragment witness. On 2026-10-07 the verdict went red with two breaks at"
            + " once, and neither is recorded alone: {@code EntityDummy#keepDismountedPilotOnDeck} at"
            + " {@code != dismountTeleports} made {@code != dismountTeleports && false}, and"
            + " {@code PendingSeed#voidedBy} at {@code != teleports} made {@code != teleports && false}:"
            + " \"a pilot teleported away right after standing up must not be put back on the deck he left:"
            + " captures since the teleport\" - his client applied the window's deck point three more times"
            + " after the teleport ({@code ship_frame_seed} outcome {@code applied}).")
    @Pins({"HOLD-2", "HOLD-4"})
    @RedWitness(member = "EntityDummy#keepDismountedPilotOnDeck",
            at = "endWindow(\"void\", \"teleported\");",
            replacedBy = "endWindow(\"expired\", \"teleported\");",
            fails = "a foreign teleport must end its dismount window once as VOID", on = "2026-11-27")
    @RedWitness(member = "EntityDummy#endWindow",
            at = "noteWindowEnded(pilot, dismountCaptureIntentSequence, outcome, how);",
            replacedBy = "noteWindowEnded(pilot, dismountCaptureIntentSequence + 1, outcome, how);",
            fails = "a foreign teleport must end its dismount window once as VOID", on = "2026-11-27")
    @Test
    @Wait(shape = Wait.Shape.STIMULUS, at = "arrange(\"stellurgytest player dismount\");",
            why = "stand up — the server's own dismount, the call a Shift press ends in.")
    @Wait(shape = Wait.Shape.WINDOW, at = "advanceServerAndClient(DISMOUNT_WINDOW_TICKS + PENDING_SEED_TICKS);",
            why = "the longest an intent made before the teleport could still act — the rest of the server's"
                    + " window plus a request's life on the client; overshoot only gives a surviving intent"
                    + " longer to put him back, so it can only turn a green red.")
    public void aPilotTeleportedAwayRightAfterStandingUpIsNotPutBackOnHisDeck() throws Exception {
        double[] ship = buildAndBoardShip(site());
        String who = botName();
        Events server = serverEvents();
        long dismountMark = server.markInstrumented();
        long clientDismountMark = clientEvents().mark();
        arrange("stellurgytest player dismount");
        // The deck must have TAKEN him on his client: that is the state a teleport has to end, and
        // the request that put him there is what keeps coming for the rest of the window.
        clientEvents().awaitRecordWithFields(clientDismountMark, "deck_entered",
                "standing up must put the pilot on his deck on his own client before a teleport can"
                        + " take him off it", DECK_LINK_BUDGET_TICKS, "ship", scenarioShipId, "who", who);

        double awayX = ship[0] + TELEPORTED_AWAY_BLOCKS, awayZ = ship[2] + TELEPORTED_AWAY_BLOCKS;
        long teleportMark = server.mark();
        long clientTeleportMark = clientEvents().mark();
        arrange("tp @a " + awayX + " " + (ship[1] + TELEPORTED_UP_BLOCKS) + " " + awayZ + " 0 0");
        awaitClientPlacedNear(clientTeleportMark, awayX, awayZ,
                "the teleport must reach his client before what happens to him after it can be read");

        // The teleport landed INSIDE the window — or no intent was alive to put him back, and the
        // verdict below would be about nothing. Both ticks are the server's own, on its own records.
        long dismountTick = (long) Events.number(server.awaitRecordWithField(dismountMark, "dismount",
                "who", who, "the dismount must be on the server's record", DECK_LINK_BUDGET_TICKS), "tick");
        long teleportTick = (long) Events.number(server.awaitRecordWithField(teleportMark, "pos_jump",
                "who", who, "the teleport must be on the server's record", DECK_LINK_BUDGET_TICKS), "tick");
        scenario().requireArranged("the teleport must land inside the dismount window (dismount at tick "
                        + dismountTick + ", teleport at " + teleportTick + ", window "
                        + DISMOUNT_WINDOW_TICKS + ")",
                teleportTick - dismountTick < DISMOUNT_WINDOW_TICKS);

        advanceServerAndClient(DISMOUNT_WINDOW_TICKS + PENDING_SEED_TICKS);
        String windowEnds = server.since(dismountMark, "dismount_window_ended");
        Events.assertInstrumentRan(windowEnds, "dismount_window_events", "the dismount window's end");
        scenario().requireArranged("the dismount window history must be complete: " + windowEnds,
                Events.droppedOf(windowEnds, "dismount_window_ended") == 0);
        List<String> endedWindows = Events.recordsWhereAll(windowEnds, "who", who);
        String arrivals = clientEvents().since(clientDismountMark, "deck_seed_arrived");
        Events.assertInstrumentRan(arrivals, "deck_seed_packet_events", "the window's delivered request");
        List<String> requests = Events.recordsWhereAll(arrivals, "ship", scenarioShipId, "restore", "false");
        scenario().requireArranged("the actual dismount request must be visible on its client: " + arrivals,
                !requests.isEmpty() && Events.droppedOf(arrivals, "deck_seed_arrived") == 0);
        long intent = Reply.of(requests.get(0)).longInteger("intent");
        assertTrue("a foreign teleport must end its dismount window once as VOID: " + windowEnds,
                endedWindows.size() == 1 && intent > 0
                        && Reply.of(endedWindows.get(0)).longInteger("intent") == intent
                        && "void".equals(Reply.of(endedWindows.get(0)).text("outcome"))
                        && "teleported".equals(Reply.of(endedWindows.get(0)).text("how")));
        String retaken = clientEvents().since(clientTeleportMark, "deck_entered");
        Events.assertInstrumentRan(retaken, "deck_capture_events",
                "no deck took the teleported pilot back");
        com.google.gson.JsonObject state = bot().reportState();
        double offX = state.get("playerX").getAsDouble() - awayX;
        double offZ = state.get("playerZ").getAsDouble() - awayZ;
        assertTrue("a pilot teleported away right after standing up must not be put back on the deck he"
                        + " left: captures since the teleport " + retaken + "; the window's ends on the"
                        + " server " + server.since(dismountMark, "dismount_window_ended")
                        + "; his client's seeds " + clientEvents().since(clientTeleportMark, "ship_frame_seed"),
                Events.recordsWhereAll(retaken, "ship", scenarioShipId, "who", who).isEmpty());
        assertTrue("...and he must still be where he was teleported (" + Math.hypot(offX, offZ)
                        + " blocks off it, his ship " + TELEPORTED_AWAY_BLOCKS * Math.sqrt(2) + " away)",
                Math.hypot(offX, offZ) < TELEPORTED_AWAY_BLOCKS / 2.0);
    }

    @Pins("HOLD-4")
    @RedWitness(member = "EntityDummy#endWindow", at = "if (pilot == null) { return; }",
            replacedBy = "if (pilot == null || \"removed\".equals(how)"
                    + " || \"removedFromWorld\".equals(how)) { return; }",
            fails = "removing the mount must end its active request once as VOID", on = "2026-11-27")
    @RedWitness(member = "EntityDummy#endWindow", at = "dismountedPilot = null;", replacedBy = "",
            fails = "removing the mount must end its active request once as VOID", on = "2026-11-27")
    @RedWitness(member = "EntityDummy#endWindow",
            at = "noteWindowEnded(pilot, dismountCaptureIntentSequence, outcome, how);",
            replacedBy = "noteWindowEnded(pilot, dismountCaptureIntentSequence + 1, outcome, how);",
            fails = "removing the mount must end its active request once as VOID", on = "2026-11-27")
    @Test
    @Wait(shape = Wait.Shape.STIMULUS, at = "arrange(\"stellurgytest player dismount\");",
            why = "a real dismount opens the window; an armed foreign engine removal follows its first step")
    public void aRemovedMountEndsItsActiveDismountRequestOnce() throws Exception {
        buildAndBoardShip(site());
        String who = botName();
        com.google.gson.JsonObject riding = bot().reportRidingEntity();
        scenario().requireArranged("the client must actually occupy the selected mount: " + riding,
                riding.get("riding").getAsBoolean()
                        && "dev.stannismod.stellurgy.entity.EntityDummy".equals(
                                riding.get("entityClass").getAsString()));
        int dummy = riding.get("entityId").getAsInt();
        String instrument = "stellurgytest invoke-static dev.stannismod.stellurgy.test.trace.DismountWindowInput ";
        Reply armed = Reply.of(read(instrument + "openRemoval 0 " + dummy).raw());
        scenario().requireArranged("the scenario must own its removal input: " + armed, armed.ok());
        int handle = armed.integer("returned");
        Events events = serverEvents();
        long began = events.markInstrumented();
        try {
            arrange("stellurgytest player dismount");
            String input = events.awaitRecordWithFields(began, "dismount_removal_input",
                    "the foreign removal must act on a real active dismount window",
                    DECK_LINK_BUDGET_TICKS, "dummy", String.valueOf(dummy), "dead", "true");
            long intent = Reply.of(input).longInteger("intent");
            events.awaitRecordWithFields(began, "entity_removed",
                    "the engine must finish removing the dead mount from the world",
                    DECK_LINK_BUDGET_TICKS, "e", String.valueOf(dummy), "dead", "true");
            String ends = events.since(began, "dismount_window_ended");
            Events.assertInstrumentRan(ends, "dismount_window_events", "the removed mount's window");
            scenario().requireArranged("the terminal history must be complete: " + ends,
                    Events.droppedOf(ends, "dismount_window_ended") == 0);
            List<String> ended = Events.recordsWhereAll(ends, "who", who, "intent", String.valueOf(intent));
            assertTrue("removing the mount must end its active request once as VOID: " + ends,
                    intent > 0 && ended.size() == 1 && "void".equals(Reply.of(ended.get(0)).text("outcome")));
        } finally {
            read(instrument + "close " + handle);
        }
    }

    @Pins({"HOLD-2", "HOLD-4"})
    @RedWitness(member = "EntityDummy#keepDismountedPilotOnDeck",
            at = "endWindow(\"void\", \"seatOccupied\");", replacedBy = "",
            fails = "reoccupation must close the old dismount window", on = "2026-11-27")
    @RedWitness(member = "EntityDummy#keepDismountedPilotOnDeck",
            at = "endWindow(\"void\", \"seatOccupied\");",
            replacedBy = "endWindow(\"refused\", \"seatOccupied\");",
            fails = "reoccupation must record one VOID for the outgoing request", on = "2026-11-27")
    @RedWitness(member = "EntityDummy#endWindow", at = "dismountedPilot = null;", replacedBy = "",
            fails = "reoccupation must record one VOID for the outgoing request", on = "2026-11-27")
    @RedWitness(member = "EntityDummy#endWindow",
            at = "noteWindowEnded(pilot, dismountCaptureIntentSequence, outcome, how);",
            replacedBy = "noteWindowEnded(pilot, dismountCaptureIntentSequence, outcome, how);"
                    + " if (\"seatOccupied\".equals(how)) { pilot.dismountRidingEntity(); }",
            fails = "the client must remain on the reoccupied mount", on = "2026-11-27")
    @Test
    @Wait(shape = Wait.Shape.STIMULUS, at = "arrange(\"stellurgytest player dismount\");",
            why = "opens the real window before the armed engine remount")
    @Wait(shape = Wait.Shape.WINDOW, at = "advanceServerAndClient(DISMOUNT_WINDOW_TICKS);",
            why = "the old delivery window must not re-end or undo the new mount over its full duration")
    public void reoccupyingTheSeatVoidsItsOldDismountRequestOnce() throws Exception {
        buildAndBoardShip(site());
        com.google.gson.JsonObject occupied = bot().reportRidingEntity();
        scenario().requireArranged("the return must target an occupied pilot mount: " + occupied,
                occupied.get("riding").getAsBoolean()
                        && "dev.stannismod.stellurgy.entity.EntityDummy".equals(
                                occupied.get("entityClass").getAsString()));
        int mount = occupied.get("entityId").getAsInt();
        String inputCalls = "stellurgytest invoke-static dev.stannismod.stellurgy.test.trace.DismountWindowInput ";
        Reply inputHandle = Reply.of(read(inputCalls + "openRemount 0 " + mount).raw());
        scenario().requireArranged("the remount input must be armed: " + inputHandle, inputHandle.ok());
        int handle = inputHandle.integer("returned");
        String pilot = botName();
        Events events = serverEvents();
        long serverStart = events.markInstrumented();
        try {
            arrange("stellurgytest player dismount");
            String applied = events.awaitRecordWithFields(serverStart, "dismount_remount_input",
                    "the engine must remount the pilot during the actual active window",
                    DECK_LINK_BUDGET_TICKS, "dummy", String.valueOf(mount), "mounted", "true");
            long request = Reply.of(applied).longInteger("intent");
            events.awaitRecordWithFields(serverStart, "dismount_window_ended",
                    "reoccupation must close the old dismount window", DECK_LINK_BUDGET_TICKS,
                    "who", pilot, "how", "seatOccupied");
            advanceServerAndClient(DISMOUNT_WINDOW_TICKS);
            String history = events.since(serverStart, "dismount_window_ended");
            Events.assertInstrumentRan(history, "dismount_window_events", "the reoccupied window");
            scenario().requireArranged("the reoccupation history must be complete: " + history,
                    Events.droppedOf(history, "dismount_window_ended") == 0);
            List<String> ended = Events.recordsWhereAll(history, "who", pilot, "intent", String.valueOf(request));
            assertTrue("reoccupation must record one VOID for the outgoing request: " + history,
                    request > 0 && ended.size() == 1 && "void".equals(Reply.of(ended.get(0)).text("outcome")));
            com.google.gson.JsonObject current = bot().reportRidingEntity();
            assertTrue("the client must remain on the reoccupied mount: " + current,
                    current.get("riding").getAsBoolean() && current.get("entityId").getAsInt() == mount);
        } finally {
            read(inputCalls + "close " + handle);
        }
    }

    @Pins("HOLD-4")
    @RedWitness(member = "EntityDummy#keepDismountedPilotOnDeck",
            at = "endWindow(\"void\", \"seatOccupied\");", replacedBy = "",
            fails = "another occupant must close the former pilot's window", on = "2026-11-27")
    @RedWitness(member = "EntityDummy#endWindow", at = "dismountedPilot = null;", replacedBy = "",
            fails = "the former pilot's request must end once as VOID", on = "2026-11-27")
    @RedWitness(member = "EntityDummy#endWindow",
            at = "noteWindowEnded(pilot, dismountCaptureIntentSequence, outcome, how);",
            replacedBy = "noteWindowEnded(pilot, dismountCaptureIntentSequence, outcome, how);"
                    + " if (\"seatOccupied\".equals(how)) { pilot.startRiding(this, true); }",
            fails = "the new occupant must keep the seat without the old pilot returning", on = "2026-11-27")
    @Test
    @Wait(shape = Wait.Shape.STIMULUS, at = "arrange(\"stellurgytest player dismount\");",
            why = "the real dismount opens a window before the armed other occupant takes the seat")
    @Wait(shape = Wait.Shape.WINDOW, at = "advanceServerAndClient(DISMOUNT_WINDOW_TICKS);",
            why = "the outgoing window must neither re-end nor steal the seat over its full delivery duration")
    public void anotherOccupantEndsTheFormerPilotsActiveWindowOnce() throws Exception {
        buildAndBoardShip(site());
        PilotSeat seat = PilotSeat.byId(c -> read(c).raw(), 0, scenarioShipId)
                .requireFound("the occupied seat must belong to this assembled craft");
        com.google.gson.JsonObject original = bot().reportRidingEntity();
        scenario().requireArranged("the outgoing pilot must actually be seated: " + original,
                original.get("riding").getAsBoolean()
                        && "dev.stannismod.stellurgy.entity.EntityDummy".equals(original.get("entityClass").getAsString()));
        int dummy = original.get("entityId").getAsInt();
        String calls = "stellurgytest invoke-static dev.stannismod.stellurgy.test.trace.DismountWindowInput ";
        Reply opened = Reply.of(read(calls + "openOtherOccupant 0 " + dummy).raw());
        scenario().requireArranged("the other-occupant input must be armed: " + opened, opened.ok());
        int handle = opened.integer("returned");
        Events events = serverEvents();
        String formerPilot = botName();
        long mark = events.markInstrumented();
        try {
            arrange("stellurgytest player dismount");
            String input = events.awaitRecordWithFields(mark, "dismount_occupant_input",
                    "another body must actually take the empty seat during the live window",
                    DECK_LINK_BUDGET_TICKS, "dummy", String.valueOf(dummy), "spawned", "true", "mounted", "true");
            Reply applied = Reply.of(input);
            long request = applied.longInteger("intent");
            String occupant = applied.text("occupantUuid");
            events.awaitRecordWithFields(mark, "dismount_window_ended",
                    "another occupant must close the former pilot's window", DECK_LINK_BUDGET_TICKS,
                    "who", formerPilot, "how", "seatOccupied");
            advanceServerAndClient(DISMOUNT_WINDOW_TICKS);
            String ends = events.since(mark, "dismount_window_ended");
            Events.assertInstrumentRan(ends, "dismount_window_events", "the former pilot's ending");
            scenario().requireArranged("the window history must be complete: " + ends,
                    Events.droppedOf(ends, "dismount_window_ended") == 0);
            List<String> formerEnds = Events.recordsWhereAll(ends, "who", formerPilot, "intent", String.valueOf(request));
            assertTrue("the former pilot's request must end once as VOID: " + ends,
                    request > 0 && formerEnds.size() == 1
                            && "void".equals(Reply.of(formerEnds.get(0)).text("outcome")));
            Reply status = Reply.of(read("stellurgytest vs seat-status 0 " + seat.seatX + " "
                    + seat.seatY + " " + seat.seatZ).raw());
            String[] passengers = status.objectArray("passengers");
            com.google.gson.JsonObject client = bot().reportRidingEntity();
            assertTrue("the new occupant must keep the seat without the old pilot returning: seat="
                            + status + " client=" + client,
                    passengers.length == 1 && occupant.equals(Reply.of(passengers[0]).text("uuid"))
                            && !client.get("riding").getAsBoolean());
        } finally {
            int occupant = Reply.of(read(calls + "occupantId " + handle).raw()).integer("returned");
            if (occupant >= 0) {
                arrange("stellurgytest entity remove 0 " + occupant);
            }
            read(calls + "close " + handle);
        }
    }

    @Pins("HOLD-4")
    @RedWitness(member = "EntityDummy#keepDismountedPilotOnDeck",
            at = "dev.stannismod.stellurgy.integration.vs.DeckFrameTick.heldShipId(exit)",
            replacedBy = "null",
            fails = "a successful window must end once as TAKEN on its own craft", on = "2026-11-27")
    @RedWitness(member = "EntityDummy#endWindow", at = "dismountedPilot = null;", replacedBy = "",
            fails = "a successful window must end once as TAKEN on its own craft", on = "2026-11-27")
    @RedWitness(member = "EntityDummy#endWindow",
            at = "noteWindowEnded(pilot, dismountCaptureIntentSequence, outcome, how);",
            replacedBy = "noteWindowEnded(pilot, dismountCaptureIntentSequence + 1, outcome, how);",
            fails = "a successful window must end once as TAKEN on its own craft", on = "2026-11-27")
    @Test
    @Wait(shape = Wait.Shape.STIMULUS, at = "arrange(\"stellurgytest player dismount\");",
            why = "a real dismount opens the ordinary delivery window")
    @Wait(shape = Wait.Shape.WINDOW, at = "advanceServerAndClient(DISMOUNT_WINDOW_TICKS);",
            why = "an ended request must not produce another end during a further full window")
    public void aSuccessfulDismountWindowEndsItsDeliveredRequestOnceAsTaken() throws Exception {
        buildAndBoardShip(site());
        Events events = serverEvents();
        String pilot = botName();
        long start = events.markInstrumented();
        long delivery = clientEvents().mark();
        arrange("stellurgytest player dismount");
        String request = clientEvents().awaitRecordWithFields(delivery, "deck_seed_arrived",
                "the dismount request must reach its actual client", DECK_LINK_BUDGET_TICKS,
                "ship", scenarioShipId, "restore", "false");
        long intent = Reply.of(request).longInteger("intent");
        events.awaitRecordWithFields(start, "dismount_window_ended",
                "the ordinary delivery window must actually finish", DECK_LINK_BUDGET_TICKS, "who", pilot);
        advanceServerAndClient(DISMOUNT_WINDOW_TICKS);
        String history = events.since(start, "dismount_window_ended");
        Events.assertInstrumentRan(history, "dismount_window_events", "the successful window");
        scenario().requireArranged("the successful window history must be complete: " + history,
                Events.droppedOf(history, "dismount_window_ended") == 0);
        List<String> ends = Events.recordsWhereAll(history, "who", pilot);
        assertTrue("a successful window must end once as TAKEN on its own craft: request=" + intent
                        + " ship=" + scenarioShipId + " ends=" + history,
                intent > 0 && ends.size() == 1
                        && Reply.of(ends.get(0)).longInteger("intent") == intent
                        && "taken".equals(Events.text(ends.get(0), "outcome"))
                        && scenarioShipId.equals(Events.text(ends.get(0), "aboard")));
    }

    @Pins("HOLD-4")
    @RedWitness(member = "EntityDummy#keepDismountedPilotOnDeck",
            at = "endWindow(\"refused\", \"excluded\");",
            replacedBy = "endWindow(\"expired\", \"excluded\");",
            fails = "elytra flight must end its delivered dismount request once as REFUSED", on = "2026-11-27")
    @RedWitness(member = "EntityDummy#endWindow", at = "dismountedPilot = null;", replacedBy = "",
            fails = "elytra flight must end its delivered dismount request once as REFUSED", on = "2026-11-27")
    @Test
    @Wait(shape = Wait.Shape.STIMULUS, at = "arrange(\"stellurgytest player dismount\");",
            why = "the real dismount opens a request before the armed external flight-state transition")
    @Wait(shape = Wait.Shape.WINDOW, at = "advanceServerAndClient(DISMOUNT_WINDOW_TICKS);",
            why = "an ended request must stay ended through another full delivery window")
    public void enteringElytraFlightEndsTheActiveDismountRequestOnceAsRefused() throws Exception {
        buildAndBoardShip(site());
        com.google.gson.JsonObject riding = bot().reportRidingEntity();
        scenario().requireArranged("the selected seat must actually carry the client pilot: " + riding,
                riding.get("riding").getAsBoolean()
                        && "dev.stannismod.stellurgy.entity.EntityDummy".equals(riding.get("entityClass").getAsString()));
        int dummy = riding.get("entityId").getAsInt();
        String call = "stellurgytest invoke-static dev.stannismod.stellurgy.test.trace.DismountWindowInput ";
        int input = Reply.of(read(call + "openElytraFlight 0 " + dummy).raw()).integer("returned");
        Events server = serverEvents();
        Events client = clientEvents();
        long began = server.markInstrumented();
        long delivery = client.mark();
        try {
            arrange("stellurgytest player dismount");
            Reply transition = Reply.of(server.awaitRecordWithFields(began, "dismount_elytra_input",
                    "elytra flight must begin during the actual live window", DECK_LINK_BUDGET_TICKS,
                    "dummy", String.valueOf(dummy), "flying", "true"));
            long intent = transition.longInteger("intent");
            client.awaitRecordWithFields(delivery, "deck_seed_arrived",
                    "the outgoing request must have reached its actual client", DECK_LINK_BUDGET_TICKS,
                    "ship", scenarioShipId, "intent", String.valueOf(intent));
            server.awaitRecordWithFields(began, "dismount_window_ended",
                    "the window must decide after seeing the flight transition", DECK_LINK_BUDGET_TICKS,
                    "who", botName(), "intent", String.valueOf(intent));
            advanceServerAndClient(DISMOUNT_WINDOW_TICKS);
            String history = server.since(began, "dismount_window_ended");
            Events.assertInstrumentRan(history, "dismount_window_events", "the refused request's ending");
            scenario().requireArranged("the ending history must be complete: " + history,
                    Events.droppedOf(history, "dismount_window_ended") == 0);
            List<String> ends = Events.recordsWhereAll(history, "who", botName());
            assertTrue("elytra flight must end its delivered dismount request once as REFUSED: " + history,
                    intent > 0 && ends.size() == 1
                            && Reply.of(ends.get(0)).longInteger("intent") == intent
                            && "refused".equals(Events.text(ends.get(0), "outcome"))
                            && "excluded".equals(Events.text(ends.get(0), "how")));
        } finally {
            read(call + "close " + input);
        }
    }

    @Pins("HOLD-4")
    @RedWitness(member = "EntityDummy#keepDismountedPilotOnDeck",
            at = "endWindow(taken ? \"taken\" : \"expired\", \"expired\");",
            replacedBy = "endWindow(\"taken\", \"expired\");",
            fails = "walking off the deck must leave one EXPIRED dismount request", on = "2026-11-27")
    @Test
    @Wait(shape = Wait.Shape.STIMULUS, at = "bot().holdKey(Keyboard.KEY_W);",
            why = "ordinary forward input continues from dismount until the delivery window ends")
    @Wait(shape = Wait.Shape.STIMULUS, at = "arrange(\"stellurgytest player dismount\");",
            why = "a linked seat's real dismount opens the bounded request")
    @Wait(shape = Wait.Shape.WINDOW, at = "advanceServerAndClient(DISMOUNT_WINDOW_TICKS);",
            why = "expiry must stay terminal throughout a further full delivery window")
    public void walkingOffTheDeckLetsTheDismountRequestExpireOnce() throws Exception {
        buildAndBoardShip(site());
        Events server = serverEvents();
        Events client = clientEvents();
        long began = server.markInstrumented();
        long delivery = client.mark();
        String ended;
        bot().holdKey(Keyboard.KEY_W);
        try {
            arrange("stellurgytest player dismount");
            ended = server.awaitRecordWithFields(began, "dismount_window_ended",
                    "the ordinary delivery window must finish while the player walks away",
                    DECK_LINK_BUDGET_TICKS, "who", botName());
        } finally {
            bot().releaseKey(Keyboard.KEY_W);
        }
        Reply terminal = Reply.of(ended);
        long intent = terminal.longInteger("intent");
        client.awaitRecordWithFields(delivery, "deck_seed_arrived",
                "the walking pilot must receive the actual outgoing request", DECK_LINK_BUDGET_TICKS,
                "ship", scenarioShipId, "intent", String.valueOf(intent));
        String entries = client.since(delivery, "deck_entered");
        String releases = client.since(delivery, "deck_released");
        Events.assertInstrumentRan(entries, "deck_capture_events", "the walking pilot's initial deck");
        Events.assertInstrumentRan(releases, "deck_capture_events", "the walking pilot's departure");
        scenario().requireArranged("the pilot must actually take and leave this deck: " + entries + releases,
                !Events.recordsWhereAll(entries, "who", botName(), "ship", scenarioShipId).isEmpty()
                        && !Events.recordsWhereAll(releases, "who", botName()).isEmpty()
                        && Events.droppedOf(entries, "deck_entered") == 0
                        && Events.droppedOf(releases, "deck_released") == 0);
        scenario().requireArranged("the actual server owner must already be WORLD when the window ends: " + ended,
                terminal.textOr("aboard", null) == null);
        advanceServerAndClient(DISMOUNT_WINDOW_TICKS);
        String history = server.since(began, "dismount_window_ended");
        Events.assertInstrumentRan(history, "dismount_window_events", "the expired request's ending");
        scenario().requireArranged("the ending history must be complete: " + history,
                Events.droppedOf(history, "dismount_window_ended") == 0);
        List<String> ends = Events.recordsWhereAll(history, "who", botName());
        assertTrue("walking off the deck must leave one EXPIRED dismount request: " + history,
                intent > 0 && ends.size() == 1
                        && Reply.of(ends.get(0)).longInteger("intent") == intent
                        && "expired".equals(Events.text(ends.get(0), "outcome"))
                        && "expired".equals(Events.text(ends.get(0), "how")));
    }

    // ---- helpers (self-contained, mirroring the other tier-2 e2e classes) ----------------------

    /** Build a ship at this base and wait for it to load with the client present; returns its world pos. */
    private double[] buildShip(FixtureSite site) throws Exception {
        // The site owns the coordinates; these aliases keep the body below unchanged.
        final int bx = site.x, by = site.y, bz = site.z;
        long awayMark = clientEvents().mark();
        arrange("tp @a " + (bx + 600) + " 120 " + (bz + 600) + " 0 0");
        awaitClientPlacedNear(awayMark, bx + 600, bz + 600,
                "the assembly below must run with no observer near it, and the observer is a client");

        // The registry's own addShip, awaited as a LINK since a mark taken BEFORE the assembly is
        // queued — so the record is THIS scenario's ship and names it, where a whole-dimension count
        // that merely went up is answered by any neighbour that assembled one in the same window.
        Events events = serverEvents();
        long spawnMark = events.markInstrumented();
        ShipAssembly assembleBuilt = assembleFixture(site);
        String assemble = assembleBuilt.reply;
        assertTrue("a with-pilot-seat build must route to a ship: " + assembleBuilt,
                assembleBuilt.madeNoRocket());
        scenarioShipId = awaitShipSpawned(events, spawnMark,
                "assembly must create a NEW VS ship in the queryable registry (async spawn)");

        // He arrives BESIDE the ship, on a floor of his own, never over its deck: dropped over the deck
        // he was taken by it here, before any scenario's own teleport onto it — which then opened no
        // episode, and every scenario that waits for its capture EDGE waited for one that had already
        // happened (seen: a parked deck holding him from the first record after the scenario's mark,
        // no entry and no release in the window). Close enough to pull the ship's chunks.
        Reply.of(arrange("stellurgytest fill 0 " + (bx + APPROACH_OFFSET - 1) + " " + by + " " + (bz - 1) + " "
                + (bx + APPROACH_OFFSET + 1) + " " + by + " " + (bz + 1) + " minecraft:stone").raw())
                .requireOk("a floor beside the ship to arrive on");
        standOnFloorTheClientHolds(bx + APPROACH_OFFSET + 0.5, by + 1, bz + 0.5, 0.0F, 0.0F,
                "the client's ARRIVAL is what pulls the ship's chunks, so what is asked of the"
                        + " ship below is only answerable because a client got here");

        // The IDENTITY is already known: this scenario ASSEMBLED the ship, and the registry's own
        // `ship_spawned` record above names it. What still has to be waited for is a different fact
        // — the physics object being USABLE, which a registry add does not prove. That fact is
        // production's own `ShipLifecycleEvent.ShipUsable`, recorded off the bus as `ship_usable`: the
        // conjunction the physics loop selects a ship by, where the old `managed:true` poll read a
        // literal `true` in the probe's reply builder and so waited on nothing. The wait is still
        // keyed BY ID: these scenarios hover, tumble and invert their ship on purpose, and a bounded
        // nearest-ship lookup cannot follow it there — out of the radius it answers about nothing,
        // inside it about a neighbour, and both replies read like a correct one. An id has no
        // distance term to be wrong about. The mark is `spawnMark`, taken BEFORE the assembly above:
        // `ship_usable` fires ONCE per load and is not a state to poll, so a later mark could miss it.
        awaitShipUsable(events, spawnMark, scenarioShipId);
        ShipInfo si = shipInfo();
        double[] where = {si.x, si.y, si.z};
        System.out.println("[deckcap] ship at (" + bx + "," + by + "," + bz + ") -> "
                + java.util.Arrays.toString(where));
        return where;
    }

    /** Build the ship and sit the bot on its pilot seat; returns the ship's world position. */
    private double[] buildAndBoardShip(FixtureSite site) throws Exception {
        double[] ship = buildShip(site);
        long seatClientMark = clientEvents().mark();
        mountPilotSeatOfShipAt(site.x, site.y, site.z);
        awaitClientMount(seatClientMark, "the bot must be seated as HIS OWN CLIENT renders him before"
                + " this helper hands the ship back — every caller drives him as a seated pilot, and"
                + " the pilot keys and mouse are read on the client", DECK_LINK_BUDGET_TICKS, "");
        return ship;
    }

    /**
     * Sit the bot on the pilot seat of the ship this scenario BUILT — the one it holds the id of,
     * not the one nearest a coordinate.
     *
     * <p>{@code stellurgytest vs seat-mount <dim>} takes the first {@code TilePilotSeat} in the world's
     * loaded-tile list, with no position filter — unambiguous when the world holds exactly one ship,
     * and a scenario mounting a NEIGHBOUR's ship once several scenarios share a world. The positional
     * {@code find-seat} was narrower and no cure: it resolves through {@code
     * VSBridge.shipyardBoundsAt}, which answers for the ship NEAREST the anchor — no containment
     * test, no distance bound, over the registry, so an unloaded craft or a blockless crossing
     * remnant is a candidate. Twelve scenarios share dim 0 here.</p>
     *
     * <p>{@code find-seat <dim> id <shipUuid>} resolves the yard from the ship's own name instead, so
     * a wrong craft is unreachable rather than merely unlikely. The base coordinates stay in the
     * signature because the failure message needs them: a reader diagnosing a miss wants to know
     * where the scenario thought its ship was.</p>
     */
    private void mountPilotSeatOfShipAt(int bx, int by, int bz) throws Exception {
        PilotSeat seat = PilotSeat.byId(c -> read(c).raw(), 0, scenarioShipId)
                .requireFound("find-seat must locate the pilot seat inside THIS scenario's ship ("
                        + scenarioShipId + ", built at " + bx + "," + by + "," + bz + ")");
        String mountInfo = arrange("stellurgytest vs seat-mount-at 0 " + seat.seatX + " "
                + seat.seatY + " " + seat.seatZ).raw();
        int dummyId = Reply.of("stellurgytest vs seat-mount-at", mountInfo).integer(DUMMY_ID);
        assertTrue("bot must mount the seat dummy: " + mountInfo,
                Reply.of(arrange("stellurgytest player mount-entity " + dummyId).raw()).bool("mounted"));
    }

    private ShipAssembly assembleFixture(FixtureSite site) throws Exception {
        // The site owns the coordinates; these aliases keep the body below unchanged.
        final int baseX = site.x, baseY = site.y, baseZ = site.z;
        // FIRST link: the volume is EMPTY, measured by the air fill's own `placed`. The site stands
        // in the open-air band, where the craft rests on the launchpad the fixture lays at its own
        // Y — so this ASSERTS rather than digging the ten-block shaft it replaces, whose rim sat
        // above the hull and was read, for weeks, as the deck-capture gate misfiring.
        //
        // HEIGHT 24 is the ENVELOPE, not the hull: ~10 blocks of hull, a deck on top of it, a body
        // standing (~2) and jumping (~1.25) there, and the room the scenarios below dismount, drop
        // and roll in. A check sized to what is BUILT is green in exactly the case that failed.
        return ShipAssembly.at(site, c -> arrange(c).raw(), c -> act(c).raw(), serverEvents(), VARIANT, 2, 24,
                "the hull, the deck a pilot dismounts onto, and the air he jumps into above it");
    }

    /** This scenario's ship, asked by identity, as the probe answered it. */
    private String shipInfoReply() throws Exception {
        assertTrue("shipInfo() before buildShip() captured an identity", scenarioShipId != null);
        return read("stellurgytest vs ship-info 0 id " + scenarioShipId).raw();
    }

    /** The same reading, parsed — it refuses a craft this world does not hold. */
    private ShipInfo shipInfo() throws Exception {
        return ShipInfo.of(shipInfoReply());
    }

    /**
     * Is THIS scenario's ship loaded? Asked BY IDENTITY: with one boot per test a whole-dimension
     * ship count had exactly one ship to report on, and on a shared client it answers with whichever
     * neighbour's ship happens to be loaded.
     *
     * <p>It took three coordinates until today and used none of them, so every failure message built
     * around it printed a position the check had never looked at.</p>
     */
    private boolean shipIsLoaded() throws Exception {
        return ShipInfo.isLoaded(shipInfoReply());
    }

    // ---- A falling deck keeps the body it has taken -----------------------------------------------
    //
    // The two scenarios above hold a hovering deck. This one lets the deck FALL, because that is where
    // a body and its deck part company if anything does: an entity and a VS ship do not fall at the
    // same rate (an entity accumulates -0.08 per game tick against a 0.98 drag; a ship integrates its
    // field at its own step and drag), so a body resolved in the WORLD frame over a falling deck sinks
    // toward it and through it. A body resolved in the SHIP frame cannot — its ship-frame position is
    // authoritative and the deck is static in that frame — and the support probe that keeps it there
    // reaches further the faster the body falls in the ship frame. So the contract is stated on the
    // resolver's own record: taken onto this deck, and still held by it after the deck has fallen.

    /** How long the released deck is let fall, in ticks of the hull's world clock. */
    private static final int DECK_FALL_TICKS = 30;

    /**
     * How far the deck must have fallen for this scenario to be about a FALLING deck, in blocks. A
     * released craft covers 88.7 to 128.3 blocks in 61 ticks on the server tier (four runs,
     * 2026-09-29), so a
     * deck that clears this in thirty has been released; one that does not is still being held.
     */
    private static final double DECK_FELL_MIN = 4.0;

    /**
     * How far above its pad the deck is lifted before it is let fall, in blocks: more than a released
     * craft covers in {@link #DECK_FALL_TICKS} (at most about 31 from rest, scaling the server tier's
     * largest measured fall, 128.3 in 61 ticks, by the square of the time), so
     * the fall ends in the air and not on the pad.
     */
    private static final int DECK_FALL_CLEARANCE_BLOCKS = 60;

    /**
     * A pilot who stands up and is taken onto his deck stays on it while the deck falls.
     */
    @NotYetRed(prose = "NOT YET — three attempts, all GREEN. (1) {@code ShipFrameTravel.FLOOR_PROBE_DEPTH}"
            + " at 0, 2026-09-29: with no floor in reach a body still touching the hull goes to HULL-STAND"
            + " ({@code ShipFrameTravel#handles} at {@code state.hullStand = true;}), which keeps the episode open, so no release is recorded."
            + " (2) {@code ShipFrameTravel#travel} at {@code String shipId = anchored.shipId;} handing every aboard body to vanilla's world-frame travel,"
            + " 2026-09-30. (3) that, plus Valkyrien Skies' own carry off ({@code EntityDraggable#tickAddedVelocityForWorld} at {@code if (!e.isDead)}),"
            + " 2026-09-30. So the body is kept by more than one mechanism — the ship-frame resolver and the"
            + " substrate's world-frame collision — and none of the three drove the resolver to a release, which"
            + " is the only thing this verdict reads. What would turn it red is a release on a falling deck; the"
            + " production line that decides one there is not yet identified.")
    @Test
    @Wait(shape = Wait.Shape.STIMULUS, at = "bot().waitWorldTicks(4);",
            why = "the sneak key held across client ticks, as a player holds it to stand up.")
    @Wait(shape = Wait.Shape.EXPERIMENT, at = "advanceWorldAndClient(0, DECK_FALL_TICKS);",
            why = "the dose is DECK_FALL_TICKS of fall. The gate below is a LOWER bound on the deck's drop, which"
                    + " extra ticks only make easier to meet — for a deck that is falling at all.")
    public void yABodyTakenOntoADeckIsKeptWhileTheDeckFalls() throws Exception {
        buildAndBoardShip(site());
        // Off the pad first: the launchpad is WORLD blocks under the hull, so a deck released where it
        // was built falls one block onto it and stops — measured 2026-09-29, 1.6 blocks in 30 ticks.
        // The rigid lift carries the seated pilot with it.
        liftClearOfThePad(scenarioShipId, DECK_FALL_CLEARANCE_BLOCKS);

        // Stand up the way a player does — the real sneak key — and wait for his OWN client to take
        // him onto THIS ship's deck. A riding body is excluded from capture, so standing up has to
        // produce an entry, and an entry is an edge the mark cannot miss.
        Events clientEvents = clientEvents();
        long clientMark = clientEvents.mark();
        long dismountMark = serverEvents().markInstrumented();
        bot().holdKey(Keyboard.KEY_LSHIFT);
        bot().waitWorldTicks(4);
        bot().releaseKey(Keyboard.KEY_LSHIFT);
        ArrangementFailure.arranged(() -> serverEvents().await(dismountMark, "dismount", "the real sneak key"
                + " must take the pilot out of his seat before anything about the deck can be asked",
                DECK_LINK_BUDGET_TICKS));
        ArrangementFailure.arranged(() -> clientEvents.awaitField(clientMark, "deck_entered", "ship",
                scenarioShipId, "the ex-pilot's OWN client must take him onto THIS ship's deck when he"
                        + " stands up", DECK_LINK_BUDGET_TICKS));

        // Release the craft. Flight Assist is the unmanned mode switch: on, an unpiloted craft holds;
        // off, it is handed to the field.
        scenario().requireArranged("the flight computer of THIS craft must take the release",
                Reply.of(arrange("stellurgytest vs fa-by-id 0 " + scenarioShipId + " false").raw())
                        .bool("afcResolved"));
        double deckFrom = shipInfo().y;
        advanceWorldAndClient(0, DECK_FALL_TICKS);
        double deckTo = shipInfo().y;
        scenario().requireArranged("the released deck must actually FALL, or nothing here is about a"
                + " falling deck: it went from " + deckFrom + " to " + deckTo + " in "
                + DECK_FALL_TICKS + " ticks", deckFrom - deckTo >= DECK_FELL_MIN);

        scenario().asserting("the body taken onto the deck is still held by it after the fall");
        assertTrue("a body taken onto a deck must still be held by it after the deck has fallen "
                        + (deckFrom - deckTo) + " blocks. The releases in the window, with production's"
                        + " own reason for each: " + clientEvents.since(clientMark, "deck_released")
                        + " ||| the episode edges: " + clientEvents.since(clientMark, "deck_entered"),
                ShipIdentity.endsCapturedBy(clientEvents, clientMark, scenarioShipId));
    }

    private int readInt(String json, String field) {
        return Reply.of(json).integer(field);
    }

    /** {@code (x, y, z)} rotated by the attitude quaternion {@code qw/qx/qy/qz} of a ship report. */
    private static double[] rotateByShip(Reply pose, double x, double y, double z) {
        double w = pose.number("qw"), ux = pose.number("qx"), uy = pose.number("qy"), uz = pose.number("qz");
        double cx = uy * z - uz * y, cy = uz * x - ux * z, cz = ux * y - uy * x;
        double ccx = uy * cz - uz * cy, ccy = uz * cx - ux * cz, ccz = ux * cy - uy * cx;
        return new double[]{x + 2 * (w * cx + ccx), y + 2 * (w * cy + ccy), z + 2 * (w * cz + ccz)};
    }
}
