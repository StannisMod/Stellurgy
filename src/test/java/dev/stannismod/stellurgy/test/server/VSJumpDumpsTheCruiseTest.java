package dev.stannismod.stellurgy.test.server;

import dev.stannismod.stellurgy.test.*;
import dev.stannismod.stellurgy.test.contract.Pins;
import org.junit.FixMethodOrder;
import org.junit.Test;
import org.junit.runners.MethodSorters;

import static dev.stannismod.stellurgy.test.StellurgyTestConstants.DIRECT_JUMP_SPEED;
import static dev.stannismod.stellurgy.test.StellurgyTestConstants.HYPERSPACE_JUMP_SPEED;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

/**
 * E2E: a craft leaves HYPERSPACE at rest, and keeps its cruise across every other kind of crossing.
 *
 * <h2>The rule this pins, and why it needs two legs</h2>
 *
 * <p>A craft keeps the cruise its pilot set — leaving a planet, landing on one, crossing from one
 * cell to the next. Hyperspace is the one exception: speed is lost entering and leaving it, and a
 * craft comes out at rest, by a hyperspace velocity dump.</p>
 *
 * <p>So a single leg asserting "the cruise is zero after the jump" would be satisfied just as well
 * by a regression that zeroed every cruise everywhere — which is the likelier defect of the two,
 * since the retention is the general rule and the dump is the carve-out. The CONTROL is therefore
 * not decoration: the same fixture, the same command, the same acceptance, and only the SPEED
 * different, so that the jump takes the direct cell-to-cell crossing instead of a hyperspace flight.
 * The cruise must survive that one. One variable moves between the two legs and it is the route.</p>
 *
 * <p>The route is asserted rather than inferred — the arrival event names which mechanism carried
 * the ship — so a leg whose jump went the other way fails instead of quietly measuring its sibling's
 * subject.</p>
 *
 * <h2>What this cannot see</h2>
 *
 * <p>The craft's VELOCITY on arrival is zero either way and says nothing: both routes rebuild the
 * physics body, so it starts at rest and then accelerates back toward whatever setpoint survived.
 * That is exactly the observation that made a cell-seam red look like dropped cargo for a day. What
 * is read here is the SETPOINT, through the read-only probe, which is the quantity the rule is
 * about.</p>
 */
@FixMethodOrder(MethodSorters.NAME_ASCENDING)
public class VSJumpDumpsTheCruiseTest extends AbstractSharedServerTest {

    /** How much WORLD an arrival gets, in server ticks — the twenty seconds this tier's siblings use. */
    private static final int ARRIVAL_TICKS = 400;

    /**
     * The cruise this scenario commands, in blocks per SECOND — the flight computer's own unit
     * ({@code commandCruise}), which is not the unit a ship's {@code velY} is reported in. Half of
     * the drive's maximum: unambiguously under way, and nowhere near a clamp that could make a
     * retained value look like a dumped one.
     */
    private static final double COMMANDED_CRUISE = 20.0;

    /** Tolerance on a cruise read back, in blocks per second. The two outcomes are 20 apart. */
    private static final double CRUISE_EPSILON = 1e-9;

    /** Pins HYPER-31 (a craft leaves hyperspace at rest and keeps its cruise across a direct crossing). */
    @Pins("HYPER-31")
    @dev.stannismod.stellurgy.test.contract.RedWitness(verdict = "keeps its cruise", member = "ShipTransitManager#beginTransit",
            at = "boolean crossed = directCrosser.crossDirect(shipId, origin, originSlotDim,",
            replacedBy = "dumpCruiseForHyperspace(originSlotDim, originAnchor, shipId); boolean crossed = directCrosser.crossDirect(shipId, origin, originSlotDim,",
            fails = "a craft keeps its cruise across a cell-to-cell crossing", on = "2026-10-26")
    @Test
    public void aDirectCrossingKeepsTheCruise() throws Exception {
        Arrived arrived = jumpUnderCruise(DIRECT_JUMP_SPEED, "DIRECT");

        String cruise = read("stellurgytest vs ff-cruise-read-by-id " + arrived.dim + " " + arrived.vsId).raw();
        assertTrue("the arrived craft has no flight computer to answer about, so this leg pins "
                + "nothing: " + cruise, Reply.of(cruise).bool("afcResolved"));
        assertEquals("a craft keeps its cruise across a cell-to-cell crossing — if this is zero, the "
                        + "dump is not a hyperspace carve-out but a regression that empties every "
                        + "setpoint everywhere, and its sibling leg would pass on it: " + cruise,
                COMMANDED_CRUISE, extractDouble(cruise, "cruiseUp"), CRUISE_EPSILON);
    }

    /** Pins HYPER-31 (a craft leaves hyperspace at rest and keeps its cruise across a direct crossing). */
    @Pins("HYPER-31")
    @dev.stannismod.stellurgy.test.contract.RedWitness(verdict = "leaves hyperspace at rest", member = "ShipTransitManager#beginTransit",
            at = "dumpCruiseForHyperspace(originSlotDim, originAnchor, shipId);", replacedBy = "",
            fails = "a craft leaves hyperspace at rest", on = "2026-10-26")
    @Test
    public void aHyperspaceJumpLeavesTheCraftAtRest() throws Exception {
        Arrived arrived = jumpUnderCruise(HYPERSPACE_JUMP_SPEED, "HYPERSPACE");

        String cruise = read("stellurgytest vs ff-cruise-read-by-id " + arrived.dim + " " + arrived.vsId).raw();
        assertTrue("the arrived craft has no flight computer to answer about: " + cruise,
                Reply.of(cruise).bool("afcResolved"));
        assertEquals("a craft leaves hyperspace at rest, and this one arrived still carrying the "
                        + "cruise it entered with — so it will accelerate back to it within seconds "
                        + "of dropping out: " + cruise,
                0.0, extractDouble(cruise, "cruiseUp"), CRUISE_EPSILON);
        assertEquals("and the other two axes with it: " + cruise,
                0.0, extractDouble(cruise, "cruiseForward"), CRUISE_EPSILON);
        assertEquals("and the other two axes with it: " + cruise,
                0.0, extractDouble(cruise, "cruiseRight"), CRUISE_EPSILON);
    }

    // ─── the shared arrangement ─────────────────────────────────────────────────

    /** A craft that jumped, named by the identity it arrived under. */
    private static final class Arrived {
        final int dim;
        final String vsId;

        Arrived(int dim, String vsId) {
            this.dim = dim;
            this.vsId = vsId;
        }
    }

    /**
     * Build a piloted craft, put it under a COMMANDED cruise, jump it at {@code speed}, and hand back
     * what arrived. Both legs run this body: two mechanisms with two copies of "did it get there"
     * drift apart, and the copy nobody maintains is the one that breaks silently.
     */
    private Arrived jumpUnderCruise(long speed, String route) throws Exception {

        buildMark = events.mark();
        TransitSetup setup = TransitSetup.piloted(c -> arrange(c).raw());
        builtDurable = setup.requireDurableId();
        int originDim = setup.originDim;

        // The craft the setup built, by the physics id its own reply names — the id the cruise verbs
        // resolve — once its own announcement says it is usable in the origin cell.
        String originVsId = setup.requireShipId();
        ArrangementFailure.arranged(() -> ShipIdentity.awaitPhysicsIdOf(c -> read(c).raw(), events,
                originDim, setup.requireDurableId(), USABLE_TICKS));

        String commanded = arrange("stellurgytest vs ff-cruise-by-id " + originDim + " " + originVsId
                + " 0 0 " + COMMANDED_CRUISE).raw();
        assertTrue("the craft has no flight computer to command, so nothing below is about a cruise: "
                + commanded, Reply.of(commanded).bool("afcResolved"));
        assertEquals("PREMISE: the craft must actually be under way before it jumps, or both legs "
                        + "would be asking about a setpoint that was never there: " + commanded,
                COMMANDED_CRUISE, extractDouble(commanded, "cruiseUp"), CRUISE_EPSILON);

        // Marked BEFORE the command whose effect is awaited.
        long jumpMark = events.mark();
        String begin = act("stellurgytest space transit-begin " + originDim + " 1 64 1 " + speed).raw();
        assertTrue("the jump must begin: " + begin, Reply.of(begin).bool("began"));

        // Narrowed by the CRAFT as well as the route — see the identity note below: the
        // arrival is read for WHICH ship arrived, so the wait must already be that ship's.
        String arrived = events.awaitRecordWithFields(jumpMark, "ship_transit_ended",
                "the ship never reached the target cell by the " + route + " route, so this leg has "
                        + "no arrival to read a cruise off; the durable record now reads "
                        + read("stellurgytest space transit-export").raw(),
                ARRIVAL_TICKS, "ship", setup.requireDurableId(), "route", route);
        int targetDim = extractInt(arrived, "dim");
        assertTrue("the arrival was announced but names no dimension: " + arrived, targetDim >= 0);
        // Identified off the ARRIVAL'S OWN RECORD, and linked on that craft becoming usable in the
        // target cell.
        String durableId = Events.text(arrived, "ship");
        assertTrue("the arrival must name the craft that made it, or the cruise read below is about"
                + " some other hull: " + arrived,
                durableId != null && !durableId.trim().isEmpty());
        return new Arrived(targetDim, ShipIdentity.awaitPhysicsIdOf(c -> read(c).raw(), events, targetDim,
                durableId.trim(), USABLE_TICKS));
    }

    /** Server ticks for a craft to become usable once it is built or has arrived: one or two ticks away. */
    private static final int USABLE_TICKS = 200;

    /** The mark taken before this scenario's setup, and the durable name of the craft it built. */
    private long buildMark;
    private String builtDurable;

    @org.junit.After
    public void disposeOfTheCraft() throws Exception {
        if (builtDurable != null) {
            OwnShip.disposeOf(c -> read(c).raw(), c -> arrange(c).raw(), events, buildMark, builtDurable);
            builtDurable = null;
        }
    }

    // ─── plumbing, mirroring this tier's siblings ───────────────────────────────

    private final Events events =
            new Events(c -> read(c).raw(), ticks -> GameTicks.advanceWorld(client(), 0, ticks), evictionReports());

    private static int extractInt(String json, String key) {
        return Reply.of(json).integer(key);
    }

    private static double extractDouble(String json, String key) {
        return Reply.of(json).number(key);
    }
}
