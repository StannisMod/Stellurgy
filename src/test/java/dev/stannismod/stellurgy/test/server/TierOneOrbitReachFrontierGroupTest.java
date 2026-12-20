package dev.stannismod.stellurgy.test.server;

import dev.stannismod.stellurgy.api.StatsRocket;
import dev.stannismod.stellurgy.test.ConfigFlag;
import dev.stannismod.stellurgy.test.Events;
import dev.stannismod.stellurgy.test.FixtureSite;
import dev.stannismod.stellurgy.test.GameTicks;
import dev.stannismod.stellurgy.test.Reply;
import dev.stannismod.stellurgy.test.RocketFixture;
import dev.stannismod.stellurgy.test.ScenarioRockets;
import dev.stannismod.stellurgy.test.contract.Pins;
import dev.stannismod.stellurgy.test.contract.RedWitness;
import dev.stannismod.stellurgy.test.contract.Wait;
import org.junit.After;
import org.junit.Test;

import java.util.List;

import static dev.stannismod.stellurgy.test.ArrangementFailure.requireArranged;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

/**
 * Where the shipped assembler gates bite across the tier-1 arrangements a player can build, and
 * whether the smallest craft that passes them reaches the orbit line on its own fuel (C10 STAT-29,
 * STAT-30, STAT-34, STAT-36; INV-RASM-13; INV-RKT-28).
 *
 * <p>NEW-GROUP: the gate/reach FRONTIER — the sweep of buildable arrangements (fuelled cores a
 * nozzle column x tanks, on the {@code with-nuclear-stack} chassis) plus the two flights that
 * bracket its boundary. The assembly-scan family ({@code NuclearEngineRocketAssemblyTest}) holds
 * one build's gates and one reference ascent; the launch-depth family holds the gate's
 * one-decision shape. Neither holds the frontier: which arrangements the shipped
 * {@code minLaunchTWR = 1.05} refuses, which survivors the scan's forecast blesses, and whether
 * the smallest blessed craft actually arrives.</p>
 *
 * <p><b>The acceptance, stated before any run.</b> Every number below is read from the shipped
 * source, not from a run. A fuelled core gives 1.1 GW; the nozzle's jet efficiency is 0.753 and
 * its rated thrust 1 716 750 N, so a chassis of two nozzles with k fuelled cores a column gives
 * {@code min(3 433 500, 2 x 0.753 x 2k x 1.1e9 / 8500) = 389 788 x k} N — the nozzle cap binds only
 * past 17 cores, so thrust is power-limited everywhere in this sweep (STAT-30, STAT-36). Hydrogen
 * at the 2 700 K core leaves at 8 500 m/s; a tank holds 10 000 mB of it at 70.8 kg/m³ = 708 kg and
 * weighs 7.08 kg dry; a motor weighs 10 t, a core 5 t (iron), the guidance computer 9 t. The
 * shipped {@code minLaunchTWR} is 1.05, inclusive (STAT-29). From those: one core a column can
 * never lift this chassis past the gate — its dry mass alone outweighs what 389 788 N holds at
 * 1.05, at any tank count; two cores a column clear the gate across the whole sweep; the reach
 * boundary sits near 24 tanks at three cores a column. Two points are pinned by the reference
 * ascent's own green run and MUST hold: one core a column with 28 tanks is refused
 * {@code NOENGINES}, and three cores a column with 28 tanks assembles, is blessed by the forecast,
 * and reaches the line. Everything between is the measurement: the sweep prints each arrangement's
 * verdict, thrust, dry mass, full-tank TWR and forecast apex, and the flights measure the ticks to
 * orbit and the propellant left at the line.</p>
 *
 * <p>Does not see: the fuelling station's pull and the burn rate as a drain window (the reference
 * ascent's own contracts), a bipropellant or monopropellant chassis (the ladder's other rungs), a
 * tier-2 ship's climb, or any line but the overworld's own.</p>
 */
public class TierOneOrbitReachFrontierGroupTest extends AbstractSharedServerTest {

    /** mB: one rocket fuel tank's volume (ten cubic metres in millibuckets). */
    private static final int TANK_VOLUME_MB = 10_000;

    /** kg/mB: liquid hydrogen's density, 70.8 kg/m³, over the 1 000 mB a cubic metre holds. */
    private static final double HYDROGEN_KG_PER_MB = 70.8 / 1000.0;

    /** W: a NERVA-class reactor core's rated thermal power. */
    private static final double CORE_POWER_W = 1.1e9;

    /** The nozzle's jet efficiency, from the NERVA XE-Prime anchor. */
    private static final double JET_EFFICIENCY = 0.753;

    /** m/s: hydrogen's exhaust velocity at the 2 700 K core-temperature anchor, cycle fraction 1. */
    private static final double HYDROGEN_EXHAUST_VELOCITY = 8_500;

    /** The shipped minimum thrust-to-weight a craft needs to launch, boundary inclusive. */
    private static final double MIN_LAUNCH_TWR = 1.05;

    /**
     * The boundary craft the success flight flies: the smallest arrangement the sweep's measured
     * frontier blesses. The pre-stated numbers put the boundary near 24 tanks; the measured
     * frontier moved it — 24 tanks tops out at apex 95,583 against the line's 100,112, and 26 is
     * the first arrangement whose forecast reaches — so this pin moved with it, which is the
     * finding the sweep was run to make.
     */
    private static final int BOUNDARY_CORES_PER_COLUMN = 3;
    private static final int BOUNDARY_TANKS = 26;

    /** The failing-side craft: the boundary craft one course of tanks short, measured refusing. */
    private static final int REFUSED_CORES_PER_COLUMN = 3;
    private static final int REFUSED_TANKS = 24;

    /**
     * The arrival link's budget. The pre-stated model puts the boundary craft's flight at about
     * 1 900 ticks (a 1 370-tick burn and a coast), and the reference ascent — a taller craft of
     * the same family — crossed at about 1 800; 3 000 covers the flight once and a half.
     */
    private static final int ARRIVAL_BUDGET_TICKS = 3_000;

    private final ScenarioRockets rockets = ScenarioRockets.of(commands(), evictionReports());

    @After
    public void disposeOfThisScenariosRockets() throws Exception {
        rockets.disposeStanding();
    }

    // ---- the sweep -------------------------------------------------------------------------

    /**
     * The frontier itself: for every buildable arrangement of the two-nozzle nuclear chassis —
     * cores a column 1..3, tanks 4..28 — the scan's verdict, the thrust its cores actually give
     * (STAT-30, STAT-36), the gate's refusal agreeing with the full-tank thrust-to-weight the
     * measured numbers give (STAT-29), and, for every arrangement that builds, the ascent forecast
     * the scan shows its builder (INV-RASM-13). Each row is printed; the two reference-pinned
     * points are asserted.
     *
     * <p>Nothing here waits: a press is synchronous, and every read lands inside the call that
     * made its subject. The stats of a refused press are read off the assembler's own scan (the
     * pad still stands, so the tile holds the failed scan's numbers), and a successful one's off
     * the born entity — assembly empties the pad, which would zero the tile's scan.</p>
     */
    @Test
    @Pins({"STAT-30", "STAT-36", "INV-RASM-13"})
    @RedWitness(member = "StatsRocket#getThrust",
            at = "return (long) Math.min(rated, 2 * nuclearJetEfficiency * coreThermalPower / ve.getAsDouble());",
            replacedBy = "return (long) (rated / 20);",
            fails = "STAT-30 the counted cores' power", on = "2026-12-20")
    @RedWitness(member = "StatsRocket#canLaunch",
            at = "return getThrustToWeightRatio(gravitationalMultiplier) >= StellurgyConfiguration.getCurrentConfig().minLaunchTWR;",
            replacedBy = "return true;",
            fails = "STAT-29 the gate refuses exactly below", on = "2026-12-20")
    @RedWitness(member = "TileRocketAssemblingMachine#forecastFullFromHere",
            at = "return stats.withTanksFull().forecastAscent(this.getPos().getY(), line.getAsInt(), getGravityMultiplier());",
            replacedBy = "return null;",
            fails = "the scan must carry its ascent forecast", on = "2026-12-20")
    public void theGateAndReachFrontierAcrossTheBuildableGrid() throws Exception {
        try (ConfigFlag fuelRequired = ConfigFlag.set(commands(), "rocketRequireFuel", true);
             ConfigFlag weighed = ConfigFlag.set(commands(), "advancedWeightSystem", true)) {
            double gravity = planetFloatField(0, "gravity");
            double lineY = read("stellurgytest planet orbit-line 0").number("line");
            measured("frontier premise", "gravity=" + gravity, "lineY=" + (long) lineY);
            String plotsBase = getClass().getName() + "#" + scenarioName.getMethodName();
            for (int coresPerColumn : new int[]{1, 2, 3}) {
                for (int tanks : new int[]{4, 8, 12, 16, 20, 22, 24, 26, 28}) {
                    sweepOneArrangement(plotsBase, coresPerColumn, tanks, gravity, lineY);
                }
            }
        }
    }

    /** One arrangement of the sweep: lay it, press it, judge the three verdicts, print the row. */
    private void sweepOneArrangement(String plotsBase, int coresPerColumn, int tanks,
                                     double gravity, double lineY) throws Exception {
        String what = "the " + coresPerColumn + "-cores-a-column, " + tanks + "-tank craft and its"
                + " pad stand in this volume";
        FixtureSite site = scope().plot(plotsBase + "/k" + coresPerColumn + "x" + tanks, lane()).site();
        int[] builder = layCraft(site, coresPerColumn, tanks, what);
        long mark = rockets.mark();
        String pressed = RocketFixture.assembleBuilt(site, c -> act(c).raw(), builder);
        Reply press = Reply.of("assemble", pressed);
        List<String> born = rockets.allBornAt(mark, builder);
        boolean assembled = press.ok() && born.size() == 1;
        requireArranged("a press must either build one rocket or name its refusal, but the reply was "
                + pressed + " and it made " + born.size() + " rockets",
                assembled || (!press.ok() && born.isEmpty() && press.text("status") != null));

        double thrustN;
        double dryKg;
        int capacityMb;
        int coresCounted;
        if (assembled) {
            Reply craft = info((int) Events.number(born.get(0), "e"));
            thrustN = craft.number("thrust");
            dryKg = craft.number("dry_mass_kg");
            capacityMb = fluidEntry(craft).integer("capacity");
            coresCounted = craft.elements("cores").length;
        } else {
            // The pad still stands, so the tile holds the failed scan's own numbers.
            Reply state = read("stellurgytest assembler state 0 "
                    + builder[0] + " " + builder[1] + " " + builder[2]);
            thrustN = state.number("thrust");
            dryKg = state.number("mass");
            capacityMb = fluidEntry(state).integer("capacity");
            coresCounted = -1;
        }
        String row = "coresPerColumn=" + coresPerColumn + " tanks=" + tanks;
        double twrFull = thrustN / (StatsRocket.STANDARD_GRAVITY * gravity
                * (dryKg + capacityMb * HYDROGEN_KG_PER_MB));
        String forecastPart;
        Reply forecast = null;
        if (assembled) {
            String forecastJson = press.object("ascentForecast");
            requireArranged("the scan must carry its ascent forecast for a rocket it built (the"
                    + " world has a line and fuel is required) — " + row + ": " + pressed,
                    forecastJson != null);
            forecast = Reply.of(forecastJson);
            forecastPart = "reaches=" + forecast.bool("reaches")
                    + " apexY=" + (long) forecast.number("apexY");
        } else {
            forecastPart = "refused=" + press.text("status");
        }
        // The row prints BEFORE its verdicts, so a red cell still leaves its measurement in the log.
        measured("frontier", row, forecastPart,
                "thrustN=" + (long) thrustN, "dryKg=" + (long) dryKg,
                "twrFull=" + String.format("%.3f", twrFull), "cores=" + coresCounted);

        // STAT-30, STAT-36: k fuelled cores a column give the power-limited thrust, nozzle cap unbought.
        assertEquals("STAT-30 the counted cores' power lifts min(rated, 2*eff*P/ve) — " + row
                        + ": thrust was " + (long) thrustN + " over " + coresCounted + " cores",
                expectedThrustN(coresPerColumn), thrustN, 0.5);
        assertEquals("the craft scanned is the craft laid — " + row + " carries its tanks' capacity"
                        + " (" + tanks + " x " + TANK_VOLUME_MB + " mB), but the capacity read "
                        + capacityMb,
                tanks * TANK_VOLUME_MB, capacityMb);

        // STAT-29: the gate refuses exactly below the shipped minimum, tanks full, at this world's gravity.
        assertEquals("STAT-29 the gate refuses exactly below the shipped 1.05 — " + row
                        + " measures TWR " + String.format("%.3f", twrFull) + " full and was "
                        + (assembled ? "built" : "refused " + press.text("status")),
                thrustN > 0 && twrFull >= MIN_LAUNCH_TWR - 1e-9, assembled);

        if (assembled) {
            assertEquals("the forecast climbs to THIS world's line — " + row + ": " + pressed,
                    lineY, forecast.number("lineY"), 1.0);
            if (coresPerColumn == 3 && tanks == 28) {
                assertTrue("the reference-pinned ascent craft's forecast blesses it — " + row + ": "
                        + pressed, forecast.bool("reaches"));
            }
        } else {
            if (coresPerColumn == 1 && tanks == 28) {
                assertEquals("the reference-pinned refusal — one core a column cannot lift the"
                        + " 28-tank craft past the shipped gate — " + row + ": " + pressed,
                        "NOENGINES", press.text("status"));
            }
        }
    }

    // ---- the flights -----------------------------------------------------------------------

    /**
     * MECH-RKT-02/03, INV-RKT-28: the smallest craft the pre-stated frontier expects the forecast
     * to bless climbs to the world's own orbit line on its own fuel. Ticks to orbit are read off
     * the two records production itself writes — the launch's {@code rocket_flight_set} edge and
     * the arrival's {@code rocket_ascent_arrival}, both carrying the entity's id and its age — and
     * the propellant left aboard is read at the arrival's own tick. The craft is fuelled by the
     * probe's own fill (an arrangement, naming the heaviest accepted fluid exactly as the scan's
     * full-tank judgement does); the fuelling station's pull is the reference ascent's contract,
     * not this one's.
     */
    @Test
    @Pins({"INV-RKT-28", "STAT-34"})
    @RedWitness(member = "EntityRocket#onUpdate",
            at = "this.motionY += stats.getAcceleration(DimensionManager.getInstance().getDimensionProperties(this.world.provider.getDimension()).getGravitationalMultiplier()) * deltaTime;",
            replacedBy = "this.motionY += 0;",
            fails = "INV-RKT-28 the smallest blessed craft reaches the line", on = "2026-12-20")
    public void theSmallestForecastReachingCraftClimbsToTheLineOnItsOwnFuel() throws Exception {
        try (ConfigFlag fuelRequired = ConfigFlag.set(commands(), "rocketRequireFuel", true);
             ConfigFlag weighed = ConfigFlag.set(commands(), "advancedWeightSystem", true)) {
            FixtureSite site = site();
            arrange("stellurgytest chunk forceload 0 " + (site.x >> 4) + " " + (site.z >> 4)).requireOk();
            try {
                int[] builder = layCraft(site, BOUNDARY_CORES_PER_COLUMN, BOUNDARY_TANKS,
                        "the boundary craft, its pad and its climb stand in this volume");
                long mark = rockets.mark();
                String pressed = RocketFixture.assembleBuilt(site, c -> act(c).raw(), builder);
                Reply press = Reply.of("assemble", pressed);
                requireArranged("the boundary craft must build: " + pressed, press.ok());
                int rocket = rockets.bornAt(mark, builder);
                String forecastJson = press.object("ascentForecast");
                requireArranged("the scan must carry its ascent forecast: " + pressed,
                        forecastJson != null);
                Reply forecast = Reply.of(forecastJson);
                assertTrue("STAT-34 the scan's forecast blesses the smallest craft that flies: "
                        + pressed, forecast.bool("reaches"));

                arrange("stellurgytest rocket set-destination " + rocket + " 0").requireOk();
                arrange("stellurgytest rocket fill-fuel " + rocket).requireOk();
                Reply before = info(rocket);
                assertEquals("the craft flies on its own fuel — every tank full: " + before,
                        BOUNDARY_TANKS * TANK_VOLUME_MB, fluidEntry(before).integer("amount"));

                Events ascent = new Events(c -> read(c).raw(),
                        t -> GameTicks.advance(client(), GameTicks.world(0), t), evictionReports());
                long launchMark = ascent.markInstrumented();
                Reply launched = act("stellurgytest rocket launch " + rocket + " false instant").requireOk();
                assertTrue("the shipped launch gate accepts the craft the scan built: " + launched,
                        launched.bool("isInFlight"));
                // The launch edge is synchronous with the act, like the birth record: no wait.
                List<String> launchEdges = Events.recordsWhereAll(
                        ascent.since(launchMark, "rocket_flight_set"),
                        "e", String.valueOf(rocket), "inFlight", "true");
                requireArranged("the launch must write its flight flag exactly once, but the log"
                        + " holds " + launchEdges, launchEdges.size() == 1);
                long launchTick = (long) Events.number(launchEdges.get(0), "ticksExisted");

                String arrivals = ascent.awaitMatching(launchMark, "rocket_ascent_arrival",
                        reply -> Events.countRecords(reply, "e", String.valueOf(rocket)) > 0,
                        "carrying e = " + rocket,
                        "INV-RKT-28 the smallest blessed craft reaches the line",
                        ARRIVAL_BUDGET_TICKS);
                List<String> arrived = Events.recordsWhere(arrivals, "e", String.valueOf(rocket));
                assertEquals("INV-RKT-28 the ascent crosses the world's own orbit line exactly once: "
                        + arrivals, 1, arrived.size());
                long arrivalTick = (long) Events.number(arrived.get(0), "age");
                assertTrue("the arrival's own tick must be after the launch's: " + arrived.get(0),
                        arrivalTick > launchTick);
                assertTrue("the arrival is AT the line, not anywhere high: " + arrived.get(0),
                        Events.number(arrived.get(0), "y") >= forecast.number("lineY") - 1.0);
                Reply after = info(rocket);
                measured("boundary flight",
                        "coresPerColumn=" + BOUNDARY_CORES_PER_COLUMN, "tanks=" + BOUNDARY_TANKS,
                        "ticksToOrbit=" + (arrivalTick - launchTick),
                        "arrivalY=" + Events.number(arrived.get(0), "y"),
                        "fuelLeftMb=" + fluidEntry(after).integer("amount"),
                        // The arrival hands the craft to the orbit dimension, whose fresh entity
                        // clock is not the flight's; the delta names that hand-over, not the lag
                        // of the read.
                        "afterDim=" + after.integer("dim"),
                        "afterPosY=" + (long) after.number("posY"),
                        "afterInOrbit=" + after.bool("isInOrbit"));
            } finally {
                arrange("stellurgytest chunk release 0 " + (site.x >> 4) + " " + (site.z >> 4)).requireOk();
            }
        }
    }

    /**
     * STAT-34, INV-RASM-13: a craft too short of propellant still builds — the fuel verdict at the
     * gate is a forecast told to the builder, never a refusal — and the flight agrees with it: the
     * craft burns out below the line, turns over, and falls back without ever announcing an
     * arrival. The craft is the boundary craft one course of tanks short.
     */
    @Test
    @Pins({"STAT-34", "INV-RASM-13"})
    @Wait(shape = Wait.Shape.EXPERIMENT, at = "GameTicks.advance(client(), GameTicks.world(0), (int) dose);",
            why = "no record announces a burnout or an apex. The dose is derived from the craft's own"
                    + " measured numbers: the burn the drain law prices for its measured thrust, full"
                    + " tanks and exhaust velocity, plus the longest coast its forecast's own apexY"
                    + " bounds (a craft gaining the shared 0.08 blocks/tick² a tick from launch needs"
                    + " at most sqrt(2*(apexY - launchY)/0.08) ticks to turn over), plus 400. The"
                    + " verdict is what those ticks did: the craft fell back without ever announcing"
                    + " an arrival")
    @RedWitness(member = "StatsRocket#forecastAscent",
            at = "getUsablePropellantMass(),", replacedBy = "getUsablePropellantMass() * 2,",
            fails = "STAT-34 the forecast the scan shows the builder", on = "2026-12-20")
    @RedWitness(member = "EntityRocket#onUpdate",
            at = "this.motionY += stats.getAcceleration(DimensionManager.getInstance().getDimensionProperties(this.world.provider.getDimension()).getGravitationalMultiplier()) * deltaTime;",
            replacedBy = "this.motionY += 3 * stats.getAcceleration(DimensionManager.getInstance().getDimensionProperties(this.world.provider.getDimension()).getGravitationalMultiplier()) * deltaTime;",
            fails = "the craft the forecast refused announces no arrival", on = "2026-12-20")
    public void aCraftTheForecastRefusesBurnsOutShortOfTheLineAndFallsBack() throws Exception {
        try (ConfigFlag fuelRequired = ConfigFlag.set(commands(), "rocketRequireFuel", true);
             ConfigFlag weighed = ConfigFlag.set(commands(), "advancedWeightSystem", true)) {
            FixtureSite site = site();
            arrange("stellurgytest chunk forceload 0 " + (site.x >> 4) + " " + (site.z >> 4)).requireOk();
            try {
                int[] builder = layCraft(site, REFUSED_CORES_PER_COLUMN, REFUSED_TANKS,
                        "the forecast-refused craft, its pad and its short climb stand in this volume");
                long mark = rockets.mark();
                String pressed = RocketFixture.assembleBuilt(site, c -> act(c).raw(), builder);
                Reply press = Reply.of("assemble", pressed);
                requireArranged("INV-RASM-13 a craft short of propellant still builds: " + pressed,
                        press.ok());
                int rocket = rockets.bornAt(mark, builder);
                String forecastJson = press.object("ascentForecast");
                requireArranged("the scan must carry its ascent forecast: " + pressed,
                        forecastJson != null);
                Reply forecast = Reply.of(forecastJson);
                double lineY = forecast.number("lineY");
                assertFalse("STAT-34 the forecast the scan shows the builder refuses this craft: "
                        + pressed, forecast.bool("reaches"));
                assertTrue("the refusal names an apex short of the line: " + pressed,
                        forecast.number("apexY") < lineY);

                arrange("stellurgytest rocket set-destination " + rocket + " 0").requireOk();
                arrange("stellurgytest rocket fill-fuel " + rocket).requireOk();
                Reply craft = info(rocket);
                double thrustN = craft.number("thrust");
                double exhaustVelocity = craft.number("exhaustVelocity");
                double propellantKg = fluidEntry(craft).integer("capacity") * HYDROGEN_KG_PER_MB;
                long burnTicks = Math.max(1, Math.round(
                        propellantKg / (thrustN * StatsRocket.TICK_SECONDS / exhaustVelocity)));
                long coastBound = Math.round(Math.sqrt(2 * Math.max(1.0,
                        forecast.number("apexY") - craft.number("posY"))
                        / StatsRocket.GRAVITY_BLOCKS_PER_TICK_SQUARED));
                long dose = burnTicks + coastBound + 400;

                Events ascent = new Events(c -> read(c).raw(),
                        t -> GameTicks.advance(client(), GameTicks.world(0), t), evictionReports());
                long launchMark = ascent.markInstrumented();
                Reply launched = act("stellurgytest rocket launch " + rocket + " false instant").requireOk();
                assertTrue("the shipped launch gate accepts this craft too — the gate lifts, only"
                        + " the forecast refuses: " + launched, launched.bool("isInFlight"));
                GameTicks.advance(client(), GameTicks.world(0), (int) dose);
                Reply after = info(rocket);
                // The primary verdict first: the flight the forecast refused announces no arrival.
                // The falling and height reads corroborate it, and a break that lifts the craft
                // past the line must fail HERE, on the verdict, not on a corollary.
                String arrivals = ascent.since(launchMark, "rocket_ascent_arrival");
                assertEquals("the craft the forecast refused announces no arrival — the flight"
                        + " agrees with the scan's own verdict: " + arrivals,
                        0, Events.countRecords(arrivals, "e", String.valueOf(rocket)));
                assertTrue("the window closed — the craft must be falling at its dose's end, but"
                        + " motionY was " + after.number("motionY") + ": " + after,
                        after.number("motionY") < 0);
                assertTrue("the craft never got to the line — it stands " + (long) after.number("posY")
                        + " against the line's " + (long) lineY + ": " + after,
                        after.number("posY") < lineY);
                measured("forecast-refused flight",
                        "coresPerColumn=" + REFUSED_CORES_PER_COLUMN, "tanks=" + REFUSED_TANKS,
                        "apexShortfallBlocks=" + (long) (lineY - forecast.number("apexY")),
                        "burnTicks=" + burnTicks, "coastBound=" + coastBound, "dose=" + dose,
                        "endY=" + (long) after.number("posY"),
                        "endMotionY=" + after.number("motionY"));
            } finally {
                arrange("stellurgytest chunk release 0 " + (site.x >> 4) + " " + (site.z >> 4)).requireOk();
            }
        }
    }

    // ---- the arrangement -------------------------------------------------------------------

    /**
     * Lay the {@code with-nuclear-stack} chassis grown to {@code coresPerColumn} fuelled cores a
     * nozzle column and {@code tanks} tanks: the fixture's own one-core stack is grown upward
     * (each added core replacing the tank the fixture laid there, exactly as a player stacks a
     * core on a core), the side tank columns are carried to the craft's tanks, and the scan tower
     * rises one course above the craft's top so the assembly scan takes the whole build in. The
     * centre column keeps the fixture's two tanks, guidance computer and seat: nothing grows above
     * a seat. Answers the builder position the fixture reports.
     */
    private int[] layCraft(FixtureSite site, int coresPerColumn, int tanks, String what) throws Exception {
        int sideTanks = (tanks - 2) / 2;
        int craftTop = Math.max(5, 1 + coresPerColumn + sideTanks);
        int[] builder = RocketFixture.placeAt(site, c -> arrange(c).raw(),
                "with-nuclear-stack", 2, craftTop + 5, what);
        // The fixture's stack already holds ONE fuelled core a column at dy2, so k a column means
        // added cores through dy k+1: two a column adds dy3, three adds dy3 and dy4.
        for (int dy = 3; dy <= coresPerColumn + 1; dy++) {
            for (int dx : new int[]{2, 4}) {
                arrange("stellurgytest place 0 " + (site.x + dx) + " " + (site.y + dy) + " "
                        + (site.z + 3) + " stellurgy:nuclearcore")
                        .requireOk("growing each nozzle's core stack to " + coresPerColumn);
                arrange("stellurgytest fixture core fuel 0 " + (site.x + dx) + " " + (site.y + dy)
                        + " " + (site.z + 3))
                        .requireOk("fueling each added core through its own slot, as the fixture fuels its own");
            }
        }
        for (int dy = 2 + coresPerColumn; dy <= 1 + coresPerColumn + sideTanks; dy++) {
            for (int dx : new int[]{2, 4}) {
                arrange("stellurgytest place 0 " + (site.x + dx) + " " + (site.y + dy) + " "
                        + (site.z + 3) + " stellurgy:nuclearfueltank")
                        .requireOk("carrying the side tank columns to the craft's tanks");
            }
        }
        for (int dy = 7; dy <= craftTop + 1; dy++) {
            arrange("stellurgytest place 0 " + (site.x - 1) + " " + (site.y + dy) + " "
                    + (site.z + 2) + " stellurgy:structureTower")
                    .requireOk("raising the scan tower above the craft's top course");
        }
        return builder;
    }

    // ---- the readings ----------------------------------------------------------------------

    /** One read of the rocket: its stats, its flight and every core aboard, in one reply. */
    private Reply info(int id) throws Exception {
        Reply r = read("stellurgytest rocket info " + id);
        requireArranged("the rocket must answer its info: " + r, r.has("cores"));
        return r;
    }

    /** The nuclear working-fluid entry of a reply carrying the {@code fuel} object. */
    private static Reply fluidEntry(Reply reply) {
        return Reply.of(Reply.of(reply.object("fuel")).object("NUCLEAR_WORKING_FLUID"));
    }

    /** The thrust k fuelled cores a column give: the power-limited law over the shipped constants. */
    private static long expectedThrustN(int coresPerColumn) {
        return (long) (2 * JET_EFFICIENCY * (2.0 * coresPerColumn) * CORE_POWER_W
                / HYDROGEN_EXHAUST_VELOCITY);
    }

    /** The readings a band or a dose here was set from, printed on a green run as on a red one. */
    private static void measured(String what, Object... readings) {
        StringBuilder line = new StringBuilder("[measured] ").append(what);
        for (Object reading : readings) {
            line.append(" | ").append(reading);
        }
        System.out.println(line);
    }
}
