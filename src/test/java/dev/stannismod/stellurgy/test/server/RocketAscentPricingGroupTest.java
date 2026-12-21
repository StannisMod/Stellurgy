package dev.stannismod.stellurgy.test.server;

import dev.stannismod.stellurgy.test.ConfigFlag;
import dev.stannismod.stellurgy.test.Events;
import dev.stannismod.stellurgy.test.FixtureSite;
import dev.stannismod.stellurgy.test.GameTicks;
import dev.stannismod.stellurgy.test.PlanetCatalogue;
import dev.stannismod.stellurgy.test.Reply;
import dev.stannismod.stellurgy.test.ScenarioRockets;
import dev.stannismod.stellurgy.test.client.GameDirSeed;
import dev.stannismod.stellurgy.test.contract.Pins;
import dev.stannismod.stellurgy.test.contract.RedWitness;
import dev.stannismod.stellurgy.test.contract.Regions;
import org.junit.After;
import org.junit.Test;

import java.util.HashSet;
import java.util.List;
import java.util.Set;

import static dev.stannismod.stellurgy.test.ArrangementFailure.requireArranged;
import static org.junit.Assert.assertTrue;

/**
 * What a tier-1 launch PAYS to leave a body, as the tier-1 rebalance's two acceptance clauses state it:
 * the gravity term (a heavier body at one stated line costs strictly more propellant AND strictly
 * more ticks) and the line term (a higher stated line costs strictly more propellant, up to the tank
 * floor) — plus the classic ascent's per-tick drain, which C10 STAT-33 declares has no test in that
 * wiring.
 *
 * <p>NEW-GROUP: no existing server group holds this cluster, because its premise is a universe the
 * class itself authors — two bodies differing only in bulk (so in surface gravity) under one star,
 * with the orbit line STATED per launch rather than inherited. The tier-1 groups run on the shipped
 * universe, whose Earth and Luna are balance data a pin must not stand on, and no shipped-universe
 * premise offers two bodies under one arranged line.</p>
 *
 * <p>The bodies come from {@link PlanetCatalogue}: {@code Heavy} is the overworld at one gee (bulk
 * 1.0 Earth masses / 1.0 Earth radii), {@code Light} a moon at a sixth of a gee (Luna's bulk —
 * surface gravity is mass over radius squared). The shared seed's {@code rocketsRequireFuel=false}
 * start is flipped on per scenario: with it off there is no price at all and nothing to pin (C10
 * STAT-33).</p>
 */
public class RocketAscentPricingGroupTest extends AbstractSharedServerTest {

    /** The heavy body: the overworld, authored at one gee (bulk 1.0 / 1.0 in Earth units). */
    private static final int HEAVY = 0;

    /** The light body: an authored moon at a sixth of a gee (Luna's bulk), in the dim given it. */
    private static final int LIGHT = 2;

    /**
     * The line both gravity-clause launches climb to: low enough that neither body's tank can be
     * spent reaching it, so the comparison is inside the tank's powered reach and not at its floor.
     */
    private static final int STATED_LINE = 1000;

    /** The higher line the line-height clause compares against, still within the tank's reach. */
    private static final int HIGHER_STATED_LINE = 3000;

    /**
     * The drain figure the tier-1 rebalance stated for the classic ascent — millibuckets of the
     * rocket's primary propellant per POWERED flight tick, body-independent — and the tolerance this
     * pin allows it. BOTH numbers were written here BEFORE any run of this class: the tolerance is
     * wide enough for the fraction the drain carries between ticks (C10 STAT-33: a leftover fraction
     * of a millibucket is carried, never rounded up) and narrow enough that a dead drain (0) or a
     * mis-scaled force (about double) falls outside it.
     */
    private static final double STATED_DRAIN_MILLIBUCKETS_PER_TICK = 196.66;
    private static final double DRAIN_TOLERANCE_MILLIBUCKETS_PER_TICK = 0.5;

    /**
     * The deadline for one ascent's arrival record. The longest flight in this class is the heavy
     * body's own line, which lies beyond the powered climb so the craft coasts much of it; the
     * deadline bounds only how long the link is watched, never what the flight costs.
     */
    private static final int ARRIVAL_DEADLINE_TICKS = 1600;

    /**
     * The craft's working volume: the fixture lays a 6×6 launchpad ({@link FixtureSite#PAD}) and the
     * tier-1 craft stands on it, within the pad's own footprint — so the volume asserted is the
     * craft's column and nothing beside it. The fixture's own infrastructure (its structure tower
     * one block west of the pad, the assembler and its creative plug one block north) stands
     * OUTSIDE this volume by the fixture's own layout, and stays standing between this scenario's
     * successive launches from the same pad; the lane above the open-air band is empty by the
     * band's own property, so nothing above goes unexamined that the band does not already clear.
     */
    private static final int FIXTURE_HALO = 0;
    private static final int FIXTURE_HEIGHT = 20;

    /**
     * The moon has no plot allocator — plots are the overworld's — so each scenario that launches
     * from Light names its own column, kept distinct per method by these constants.
     */
    private static final int GRAVITY_MOON_X = 1000;
    private static final int DRAIN_MOON_X = 2000;
    private static final int MOON_Z = 1000;

    /**
     * The site chunks this scenario has put under a standing ticket, each stored as the release
     * command's own {@code <dim> <cx> <cz>} argument, for this scenario's {@code @After} to
     * release: a ticket outliving its scenario would keep another scenario's chunks
     * entity-ticking.
     */
    private final Set<String> heldSiteChunks = new HashSet<>();

    private final Events flight = new Events(c -> read(c).raw(),
            ticks -> GameTicks.advance(client(), GameTicks.server(), ticks), evictionReports());

    private final ScenarioRockets rockets = ScenarioRockets.of(commands(), evictionReports());

    @Override
    protected void seedGameDirectory(GameDirSeed seed) throws Exception {
        seed.planetDefs(PlanetCatalogue.galaxy()
                .star(new PlanetCatalogue.Star("Sol", 100, 0, 0).at("0,0,0")
                        .planet(PlanetCatalogue.Body.vanillaDimension("Heavy", HEAVY)
                                .bulk(1.0, 1.0).orbit(100)
                                .moon(PlanetCatalogue.Body.of("Light", LIGHT)
                                        .bulk(0.0123, 0.273).orbit(100))))
                .render(), getClass());
    }

    @After
    public void disposeWhatThisScenarioLaunched() throws Exception {
        rockets.disposeStanding();
        for (String chunk : heldSiteChunks) {
            arrange("stellurgytest chunk release " + chunk)
                    .requireOk("releasing the site chunk " + chunk + " this scenario held");
        }
        heldSiteChunks.clear();
    }

    /**
     * GRAVITY, the tier-1 rebalance's first acceptance clause, pinned on C10 STAT-34's per-tick climb law: at ONE
     * stated line the same craft on the heavier body spends strictly more propellant AND strictly
     * more ticks. Gravity reaches the price only through the climb's net acceleration — the drain
     * rate itself is body-independent (STAT-33) — so the ordering breaks exactly when the climb law
     * stops seeing the body it stands on, and that is the failure this pin reddens.
     */
    @Test
    @Pins("STAT-34")
    @RedWitness(member = "StatsRocket#netClimbPerTick",
            at = "effectiveGravityMultiplier(gravitationalMultiplier));",
            replacedBy = "effectiveGravityMultiplier(1f));",
            fails = "the heavier body must spend STRICTLY more propellant AND STRICTLY more ticks",
            on = "2026-12-21")
    public void theHeavierBodyCostsMorePropellantAndTicksAtOneStatedLine() throws Exception {
        try (ConfigFlag priced = ConfigFlag.set(commands(), "rocketRequireFuel", "true")) {
            int heavyLine = stateLine(HEAVY, STATED_LINE, "the heavy body's launch");
            int lightLine = stateLine(LIGHT, STATED_LINE, "the light body's launch");
            requireArranged("GRAVITY premise — both bodies must climb to ONE stated line, and the "
                    + "stating verb's own read-back disagrees: heavy " + heavyLine
                    + " vs light " + lightLine, heavyLine == lightLine);

            Ascent heavy = launchAndRead(site(), HEAVY, "the heavy body's launch at one stated line");
            Ascent light = launchAndRead(FixtureSite.openAir(LIGHT, GRAVITY_MOON_X, MOON_Z), LIGHT,
                    "the light body's launch at one stated line");

            requireArranged("GRAVITY premise, same craft — the thrust the launch gate read differs "
                    + "between the two launches: " + heavy + " vs " + light,
                    Math.abs(heavy.thrustNewtons - light.thrustNewtons) <= 1e-6);
            requireArranged("GRAVITY premise — the two bodies must differ in the gravity the launch "
                    + "gate itself read (heavy " + heavy.gravityAtGate + " vs light "
                    + light.gravityAtGate + "); an equal gravity makes everything below a statement "
                    + "about one body wearing two names",
                    heavy.gravityAtGate > light.gravityAtGate);

            assertTrue("GRAVITY (the tier-1 rebalance's acceptance clause; C10 STAT-34's climb law prices the "
                    + "ascent by the body's gravity): at one stated line (" + heavyLine + " on both "
                    + "bodies) the heavier body must spend STRICTLY more propellant AND STRICTLY "
                    + "more ticks — heavy spent " + heavy.spentMillibuckets + " mB of a "
                    + heavy.capacityMillibuckets + " mB tank over " + heavy.flightTicks + " ticks, "
                    + "light spent " + light.spentMillibuckets + " mB over " + light.flightTicks
                    + " ticks. Equal or reversed spending, or equal time, means the climb no longer "
                    + "sees the body it stands on",
                    heavy.spentMillibuckets > light.spentMillibuckets
                            && heavy.flightTicks > light.flightTicks);
        }
    }

    /**
     * LINE HEIGHT, the tier-1 rebalance's second acceptance clause: on ONE body a higher stated line costs
     * strictly more propellant, and the relation holds to the TANK FLOOR — a line beyond the
     * powered climb costs exactly the whole tank, and the craft still crosses it on momentum. The
     * stated line is the surface MECH-MET-02 names (a stated {@code <orbitHeight>} moves the
     * takeoff boundary with it), and a price that grows with it is C10 STAT-34's rocket equation
     * run through the flight's own climb.
     */
    @Test
    @Pins({"MECH-MET-02", "STAT-34"})
    @RedWitness(member = "EntityRocket#onUpdate",
            at = "if (!isInOrbit() && (this.posY > flightOrbitHeight())) {",
            replacedBy = "if (!isInOrbit() && (this.posY > 100000)) {",
            fails = "the two stated-line launches must stay POWERED to the line", on = "2026-12-21")
    @RedWitness(member = "EntityRocket#onUpdate",
            at = "if (!isInOrbit() && (this.posY > flightOrbitHeight())) {",
            replacedBy = "if (!isInOrbit() && (this.posY > 2000)) {",
            fails = "a higher stated line must cost STRICTLY more propellant AND cross STRICTLY higher",
            on = "2026-12-21")
    @RedWitness(member = "EntityRocket#onUpdate",
            at = "this.motionY = this.motionY - StatsRocket.GRAVITY_BLOCKS_PER_TICK_SQUARED",
            replacedBy = "this.motionY = this.motionY - StatsRocket.GRAVITY_BLOCKS_PER_TICK_SQUARED * 20f",
            fails = "the ascent must announce its arrival", on = "2026-12-21")
    @RedWitness(member = "EntityRocket#burnPropellant",
            at = "drainOwedFuel = draw.owed(0); setFuelAmount(main, Math.max(0, getFuelAmount(main) - draw.millibuckets(0)));",
            replacedBy = "drainOwedFuel = draw.owed(0); setFuelAmount(main, getFuelAmount(main) - draw.millibuckets(0));",
            fails = "must cost EXACTLY the whole tank and still be crossed on the momentum the tank bought",
            on = "2026-12-21")
    public void aHigherStatedLineCostsMorePropellantUpToTheTankFloor() throws Exception {
        try (ConfigFlag priced = ConfigFlag.set(commands(), "rocketRequireFuel", "true")) {
            // Each line is stated immediately before the launch that climbs to it: the launch
            // SNAPS the line current at that moment into the flight's own target (EntityRocket's
            // flightOrbitHeight answers what its launch wrote and never re-reads the stated line
            // mid-flight), so the statement still standing when a launch fires is the line that
            // launch climbs to. Measured: with all three stated up front, the low-line launch
            // snapped the LAST statement — the unset, leaving the body's own natural line — and
            // dried its tank against it.
            int lowLine = stateLine(HEAVY, STATED_LINE, "the low-line launch");
            Ascent atLow = launchAndRead(site(), HEAVY, "the low-line launch");
            int highLine = stateLine(HEAVY, HIGHER_STATED_LINE, "the high-line launch");
            Ascent atHigh = launchAndRead(site(), HEAVY, "the high-line launch");
            int floorLine = clearLine(HEAVY, "the tank-floor launch");
            Ascent atFloor = launchAndRead(site(), HEAVY, "the tank-floor launch");
            requireArranged("LINE HEIGHT premise — the three climbs must face three rising lines (stated "
                    + lowLine + ", stated " + highLine + ", the body's own " + floorLine + "), or "
                    + "the comparisons below are not about line height at all",
                    lowLine < highLine && highLine < floorLine);

            assertTrue("LINE HEIGHT premise — the two stated-line launches must stay POWERED to the "
                    + "line (propellant remaining " + atLow.remainingMillibuckets + " then "
                    + atHigh.remainingMillibuckets + " mB); a launch that ran dry is priced by the "
                    + "tank already and says nothing about the line",
                    atLow.remainingMillibuckets > 0 && atHigh.remainingMillibuckets > 0);
            assertTrue("LINE HEIGHT (the tier-1 rebalance's acceptance clause; MECH-MET-02 moves the boundary, "
                    + "STAT-34 prices the climb to it): a higher stated line must cost STRICTLY more "
                    + "propellant AND cross STRICTLY higher on the same body — " + highLine + " cost "
                    + atHigh.spentMillibuckets + " mB and crossed at Y " + atHigh.arrivalY
                    + " against " + atLow.spentMillibuckets + " mB and Y " + atLow.arrivalY + " at "
                    + lowLine + ". Equal or reversed on either means the climb is no longer aimed at "
                    + "the stated line",
                    atHigh.spentMillibuckets > atLow.spentMillibuckets
                            && atHigh.arrivalY > atLow.arrivalY);
            assertTrue("LINE HEIGHT, the tank floor (the ratified shape is the tank-bound price) — "
                    + "a line beyond the powered climb (the body's own " + floorLine + ") must cost "
                    + "EXACTLY the whole tank and still be crossed on the momentum the tank bought: "
                    + "the floor launch spent " + atFloor.spentMillibuckets + " of a "
                    + atFloor.capacityMillibuckets + " mB tank, " + atFloor.remainingMillibuckets
                    + " mB left, crossing at motionY " + atFloor.arrivalMotionY + " after "
                    + atFloor.flightTicks + " ticks. A price short of the tank, or a craft that "
                    + "stops at the floor, turns the capped price into a ceiling on the line itself",
                    atFloor.spentMillibuckets == atFloor.capacityMillibuckets
                            && atFloor.remainingMillibuckets == 0
                            && atFloor.arrivalMotionY > 0);
        }
    }

    /**
     * The classic ascent's per-tick drain — the wiring C10 STAT-33 declares has no test. The
     * launch's own numbers — the tank the launch filled, what remained at the arrival this scenario
     * links, and the flight ticks between the launch edge and that arrival — must divide to the
     * figure the tier-1 rebalance stated, on EITHER body, because gravity prices the climb and
     * never the drain rate.
     */
    @Test
    @Pins("STAT-33")
    @Regions(of = "STAT-33", value = {"less than a millibucket a tick"})
    @RedWitness(member = "EntityRocket#onUpdate",
            at = "burnPropellant(stats.getThrust(), deltaTime);",
            replacedBy = "burnPropellant(0.0, deltaTime);",
            fails = "the classic ascent's per-tick draw measured 0.0 mB/tick against the stated 196.66",
            on = "2026-12-21")
    @RedWitness(member = "EntityRocket#onUpdate",
            at = "burnPropellant(stats.getThrust(), deltaTime);",
            replacedBy = "burnPropellant(stats.getThrust() * DimensionManager.getInstance()"
                    + ".getDimensionProperties(this.world.provider.getDimension())"
                    + ".getGravitationalMultiplier(), deltaTime);",
            fails = "the light body's launch (rocket ", on = "2026-12-21")
    @RedWitness(member = "EntityRocket#onUpdate",
            at = "if (!isInOrbit() && (this.posY > flightOrbitHeight())) {",
            replacedBy = "if (!isInOrbit() && (this.posY > 100000)) {",
            fails = "DRAIN premise — both flights must stay powered to the line", on = "2026-12-21")
    @RedWitness(member = "EntityRocket#onUpdate",
            at = "burnPropellant(stats.getThrust(), deltaTime);",
            replacedBy = "burnPropellant(stats.getThrust() * (1d + 0.002642d - 0.004020d"
                    + " * DimensionManager.getInstance().getDimensionProperties("
                    + "this.world.provider.getDimension()).getGravitationalMultiplier()), deltaTime);",
            fails = "the two bodies' per-tick draws must agree with each other", on = "2026-12-21")
    public void theClassicAscentDrainsTheStatedFigurePerTickOnEitherBody() throws Exception {
        try (ConfigFlag priced = ConfigFlag.set(commands(), "rocketRequireFuel", "true")) {
            stateLine(HEAVY, STATED_LINE, "the heavy body's drain launch");
            stateLine(LIGHT, STATED_LINE, "the light body's drain launch");
            Ascent heavy = launchAndRead(site(), HEAVY, "the heavy body's drain launch");
            Ascent light = launchAndRead(FixtureSite.openAir(LIGHT, DRAIN_MOON_X, MOON_Z), LIGHT,
                    "the light body's drain launch");

            assertTrue("DRAIN premise — both flights must stay powered to the line (propellant "
                    + "remaining " + heavy.remainingMillibuckets + " and "
                    + light.remainingMillibuckets + " mB): a flight that ran dry divides its tank, "
                    + "not its drain rate, into its ticks",
                    heavy.remainingMillibuckets > 0 && light.remainingMillibuckets > 0);

            assertStatedDrainFigure("the heavy body's launch (" + heavy + ")",
                    heavy.spentMillibuckets / (double) heavy.flightTicks);
            assertStatedDrainFigure("the light body's launch (" + light + ")",
                    light.spentMillibuckets / (double) light.flightTicks);
            assertTrue("DRAIN (C10 STAT-33, body-independence): the two bodies' per-tick draws must "
                    + "agree with each other — heavy "
                    + (heavy.spentMillibuckets / (double) heavy.flightTicks) + " vs light "
                    + (light.spentMillibuckets / (double) light.flightTicks) + " mB/tick (" + heavy
                    + " vs " + light + "). A drain that scales with gravity has the climb's term "
                    + "inside the drain law, which STAT-33 forbids",
                    Math.abs(heavy.spentMillibuckets / (double) heavy.flightTicks
                            - light.spentMillibuckets / (double) light.flightTicks)
                            <= DRAIN_TOLERANCE_MILLIBUCKETS_PER_TICK);
        }
    }

    /**
     * State the line at {@code blocks} on {@code dim} and answer the line production itself read
     * back — the premise's own verification, not a second question.
     */
    private int stateLine(int dim, int blocks, String what) throws Exception {
        return arrange("stellurgytest planet state-orbit-line " + dim + " " + blocks)
                .requireOk(what + " — stating the line at " + blocks + " on dim " + dim)
                .integer("line");
    }

    /** Clear the stated line on {@code dim} and answer the body's own line production falls back to. */
    private int clearLine(int dim, String what) throws Exception {
        return arrange("stellurgytest planet state-orbit-line " + dim + " unset")
                .requireOk(what + " — clearing the stated line on dim " + dim)
                .integer("line");
    }

    /**
     * Put {@code site}'s chunk under a standing ticket, so the craft this scenario builds on it
     * updates every world tick from birth (see {@link #launchAndRead}). Idempotent per chunk — a
     * scenario's later launches from the same site hold it once — and every hold is released by
     * the scenario's {@code @After}.
     */
    private void holdSiteChunk(FixtureSite site, String what) throws Exception {
        String chunk = site.dim + " " + (site.x >> 4) + " " + (site.z >> 4);
        if (!heldSiteChunks.add(chunk)) {
            return;
        }
        arrange("stellurgytest chunk forceload " + chunk)
                .requireOk(what + " — holding the site's chunk (dim " + site.dim + ", chunk "
                        + (site.x >> 4) + "," + (site.z >> 4) + ") under a standing ticket");
    }

    /**
     * Build the tier-1 fixture at {@code site}, launch it against the line {@code dim} states at
     * that moment, and answer the ascent's own numbers. The wait is a LINK on the arrival record
     * ({@code rocket_ascent_arrival}).
     *
     * <p>The flight's length is the AGE distance between the launch edge and the arrival — the
     * entity's own update count — and under this method's standing chunk ticket that count is
     * also exactly what the drain bills. The ticket, held on the site's chunk from before the
     * assembly and released by the scenario's {@code @After}, puts the craft's chunk among the
     * world's persistent chunks, where vanilla updates the entity EVERY tick (an entity outside a
     * persistent chunk updates only while the blocks around it are loaded and skips the rest), so
     * each in-flight {@code onUpdate} bills {@code deltaTime = 1}. Without the ticket the idle
     * ticks skipped before the launch are billed as propellant by the first in-flight update —
     * measured: a 61-update flight billed 66 ticks, the five skipped between the fill and the
     * launch. The age distance is race-free where world-tick stamps are not: whether the launch
     * command lands before or after the same tick's entity update, the updates strictly between
     * the two records are exactly the in-flight ones (the launch wrote the flag before any of
     * them, and the crossing record is taken inside the last), and both records carry the
     * entity's age — {@code rocket_flight_set} at the launch edge, before the flag write,
     * {@code rocket_ascent_arrival} at the crossing, after that update's burn.</p>
     *
     * <p>The propellant is the launch's own fill premise (the launch verb fills every tank to
     * capacity immediately before calling production {@code launch()}, so the tank is full
     * exactly at the launch edge) against the tank's capacity-versus-remainder read at arrival —
     * a read taken once the craft is in orbit, where {@code isBurningFuel()} is false and nothing
     * further drains between the arrival and the read. The gravity and thrust are the launch
     * gate's own numbers. The rocket is disposed before the answer returns, so the next launch
     * on the same pad meets an empty sky.</p>
     */
    private Ascent launchAndRead(FixtureSite site, int dim, String what) throws Exception {
        holdSiteChunk(site, what);
        int entityId = rockets.assembleAt(site, c -> act(c).raw(), "simple", FIXTURE_HALO,
                FIXTURE_HEIGHT, what + " — the tier-1 craft (two motors, six tanks, guidance, seat)");
        arrange("stellurgytest rocket set-destination " + entityId + " " + dim)
                .requireOk(what + " — the launch needs a destination or production refuses it "
                        + "before the gate");
        long mark = flight.markInstrumented();
        Reply launched = act("stellurgytest rocket launch " + entityId + " true instant");
        launched.requireOk(what + " — production's own launch (EntityRocket.launch) is this "
                + "scenario's premise");
        requireArranged(what + " — the launch did not fill the tanks (its reply carries no "
                + "fuelFilled): " + launched, launched.bool("fuelFilled"));
        try {
            String arrivalReply = flight.awaitMatching(mark, "rocket_ascent_arrival",
                    since -> !Events.recordsWhere(since, "e", String.valueOf(entityId)).isEmpty(),
                    "carrying \"e\":" + entityId,
                    what + " — the ascent must announce its arrival", ARRIVAL_DEADLINE_TICKS);
            List<String> arrivals = Events.recordsWhere(arrivalReply, "e", String.valueOf(entityId));
            assertTrue(what + " — the arrival link returned, yet no record of the reply carries "
                    + "\"e\":" + entityId + ". This is a reader fault, not a statement about the "
                    + "world: " + arrivalReply, !arrivals.isEmpty());
            String arrival = arrivals.get(0);
            List<String> flightSets = Events.recordsWhereAll(flight.since(mark, "rocket_flight_set"),
                    "e", String.valueOf(entityId), "inFlight", "true");
            requireArranged(what + " — the launch wrote no in-flight edge for rocket " + entityId
                    + ": " + flight.since(mark, "rocket_flight_set"), !flightSets.isEmpty());
            List<String> gates = Events.recordsWhere(flight.since(mark, "rocket_launch_gate"),
                    "e", String.valueOf(entityId));
            requireArranged(what + " — the launch gate asked nothing of rocket " + entityId + ": "
                    + flight.since(mark, "rocket_launch_gate"), !gates.isEmpty());

            Reply fuel = read("stellurgytest rocket fuel " + entityId);
            String primary = fuel.text("primaryFuelType");
            Reply tank = Reply.of(Reply.of(fuel.object("fuels")).object(primary));

            return new Ascent(entityId,
                    (int) (Events.number(arrival, "age")
                            - Events.number(flightSets.get(0), "ticksExisted")),
                    tank.integer("capacity") - tank.integer("amount"),
                    tank.integer("amount"), tank.integer("capacity"),
                    Events.number(gates.get(0), "gravity"), Events.number(gates.get(0), "thrust"),
                    Events.number(arrival, "y"), Events.number(arrival, "motionY"));
        } finally {
            rockets.disposeStanding();
        }
    }

    /**
     * The per-tick draw against the figure the tier-1 rebalance stated, within the tolerance
     * this class declared before any of its runs. A rate of 0 is the drain wiring never firing; a
     * rate near double is a force counted twice; anything inside is the law's own arithmetic.
     */
    private static void assertStatedDrainFigure(String what, double rateMillibucketsPerTick) {
        assertTrue(what + " — the classic ascent's per-tick draw measured " + rateMillibucketsPerTick
                + " mB/tick against the stated " + STATED_DRAIN_MILLIBUCKETS_PER_TICK + " ± "
                + DRAIN_TOLERANCE_MILLIBUCKETS_PER_TICK + " (C10 STAT-33: a burning engine ejects "
                + "F·τ/v_e kilograms per tick at the force it applied, the classic ascent at its "
                + "rated thrust)",
                Math.abs(rateMillibucketsPerTick - STATED_DRAIN_MILLIBUCKETS_PER_TICK)
                        <= DRAIN_TOLERANCE_MILLIBUCKETS_PER_TICK);
    }

    /** One launch's own numbers, as the records and replies above wrote them. */
    private static final class Ascent {
        final int entityId;
        final int flightTicks;
        final int spentMillibuckets;
        final int remainingMillibuckets;
        final int capacityMillibuckets;
        final double gravityAtGate;
        final double thrustNewtons;
        final double arrivalY;
        final double arrivalMotionY;

        Ascent(int entityId, int flightTicks, int spentMillibuckets, int remainingMillibuckets,
               int capacityMillibuckets, double gravityAtGate, double thrustNewtons,
               double arrivalY, double arrivalMotionY) {
            this.entityId = entityId;
            this.flightTicks = flightTicks;
            this.spentMillibuckets = spentMillibuckets;
            this.remainingMillibuckets = remainingMillibuckets;
            this.capacityMillibuckets = capacityMillibuckets;
            this.gravityAtGate = gravityAtGate;
            this.thrustNewtons = thrustNewtons;
            this.arrivalY = arrivalY;
            this.arrivalMotionY = arrivalMotionY;
        }

        @Override
        public String toString() {
            return "rocket " + entityId + " (flight " + flightTicks + " ticks, spent "
                    + spentMillibuckets + " of " + capacityMillibuckets + " mB, gate gravity "
                    + gravityAtGate + ", gate thrust " + thrustNewtons + ", arrived at Y "
                    + arrivalY + " moving " + arrivalMotionY + ")";
        }
    }
}
