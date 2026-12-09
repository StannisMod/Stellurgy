package dev.stannismod.stellurgy.test.unit;

import dev.stannismod.stellurgy.atmosphere.AirState;
import dev.stannismod.stellurgy.atmosphere.AtmosphereHandler;
import dev.stannismod.stellurgy.atmosphere.gas.Gas;
import dev.stannismod.stellurgy.atmosphere.gas.GasRegistry;
import dev.stannismod.stellurgy.atmosphere.gas.GasRole;
import dev.stannismod.stellurgy.dimension.DimensionManager;
import dev.stannismod.stellurgy.dimension.DimensionProperties;
import dev.stannismod.stellurgy.test.MinecraftBootstrap;
import dev.stannismod.stellurgy.test.contract.Pins;
import dev.stannismod.stellurgy.test.contract.RedWitness;
import dev.stannismod.stellurgy.util.XMLPlanetLoader;
import org.junit.BeforeClass;
import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;

import java.io.File;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;

import static dev.stannismod.stellurgy.test.ArrangementFailure.arrangementFailed;
import static dev.stannismod.stellurgy.test.ArrangementFailure.requireArranged;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;
import static org.junit.Assert.fail;

/**
 * The laws of the atmosphere model contract (C21) that a test can enter without a running game: what an
 * atmosphere IS, as an {@link AirState}; how often a player is told about it; and how a planet file
 * authors a body's air once.
 *
 * <p>Pins CON-C21-04 (the floor is honest), CON-C21-11b (authoring happens once, a copy is a copy, and a
 * bad copy refuses the load), CON-C21-13 (the routine sync is cheap and phased by the player) and
 * CON-C21-18 (a gas is a registry row: everything the predicates conclude about it follows from the
 * roles and limit its row declares).</p>
 *
 * <p><b>What this class does not see.</b> No configuration is loaded, so every config-banded predicate
 * (breathable, combustible, the oxygen rungs) sits at its unconfigured answer; the laws here are chosen
 * so that none of their verdicts rests on a band. The WIRING is not here either: that the server calls
 * {@link AtmosphereHandler#isSyncTick} with the player's own age rather than a world clock, and that the
 * full composition crosses only on request, needs a booted server and client. The planet file is read
 * through the production loader into a manager this class builds; the server's own galaxy is never
 * touched.</p>
 */
public class AtmosphereModelContractTest {

    /**
     * A constant: Minecraft's fixed tick rate. The contract's "cheap" is the status row's "once a second
     * per player", and a second is this many ticks on every server.
     */
    private static final int TICKS_PER_SECOND = 20;

    /**
     * A constant: the temperature every air in the floor law is held at, in milli-kelvin. An input of
     * the experiment — any temperature works; holding it fixed keeps the comparison about gas only.
     */
    private static final int CABIN_MILLI_K = 293_000;

    /**
     * A constant: the relative tolerance on a toxicity or corrosion index compared between two airs of
     * one composition. Both are sums over a hash map, and two maps holding the same entries may add them
     * in a different order; re-association of at most eleven terms moves a double by a few ulp (~1e-15
     * relative), and every threshold either index is judged against is 1.0, so 1e-12 hides nothing the
     * contract cares about.
     */
    private static final double INDEX_REASSOCIATION = 1e-12;

    /** How many body definitions the scenario's galaxy XML declares: Heavy, Weak and Authored.
     * Count in bodies. Source: BodyAirDefinitions#galaxy, the XML this test writes. */
    private static final int AUTHORED_BODY_DEFINITIONS = 3;

    /** Floor on how many gas rows must declare a poison limit: the toxic-index verdicts need each
     * role judged on more than one row. Count in gas rows. Source: the clause's own arrival note
     * (each role the verdicts judge is carried by at least two rows). */
    private static final int MIN_POISON_ROWS_WITH_LIMIT = 2;

    /** Floor on how many gas rows must declare a corrosion limit: same reason as the poison floor.
     * Count in gas rows. Source: the same arrival note. */
    private static final int MIN_CORROSIVE_ROWS_WITH_LIMIT = 2;

    @Rule
    public final TemporaryFolder files = new TemporaryFolder();

    @BeforeClass
    public static void bootstrap() {
        MinecraftBootstrap.ensure();
    }

    @Pins("CON-C21-11")
    @RedWitness(member = "DimensionProperties#realizeAtmosphere",
            at = "getAverageTemp(), isGasGiant, oxygenated,", replacedBy = "288, isGasGiant, oxygenated,",
            fails = "warming the same body changes which unauthored gases it can retain", on = "2026-11-27")
    @RedWitness(member = "DimensionProperties#realizeAtmosphere",
            at = "BodyAtmosphere.derive(mass, radius, getAverageTemp(), isGasGiant, oxygenated,",
            replacedBy = "BodyAtmosphere.derive(radius, mass, getAverageTemp(), isGasGiant, oxygenated,",
            fails = "shrinking the same mass strengthens retention", on = "2026-11-27")
    @RedWitness(member = "DimensionProperties#realizeAtmosphere",
            at = "statedDensity * CENTI_ATM);", replacedBy = "0L);",
            fails = "a temperate massive rocky body keeps its outgassed atmosphere", on = "2026-11-27")
    @Test
    public void bodyRealizationUsesItsOwnTemperatureAndRadius() {
        DimensionProperties body = new DimensionProperties(4104);
        body.setBulk(1.0, 1.0);
        body.setAverageTemp(288);
        body.realizeAtmosphere(false, 100);
        assertTrue("a temperate massive rocky body keeps its outgassed atmosphere", body.getAir().getTotalPressure() > 0);
        body.setAverageTemp(20000);
        body.realizeAtmosphere(false, 100);
        assertEquals("warming the same body changes which unauthored gases it can retain", 0L, body.getAir().getTotalPressure());
        // At 4000 K and M/R=1 even CO2 escapes (288/4000 * 44 < 4.6); reducing R tenfold
        // makes every outgassed species retainable. Only the body's radius changes in this pair.
        body.setAverageTemp(4000);
        body.realizeAtmosphere(false, 100);
        requireArranged("the larger body is in the gas-escape region", body.getAir().getTotalPressure() == 0L);
        body.setBulk(1.0, 0.1);
        body.realizeAtmosphere(false, 100);
        assertTrue("shrinking the same mass strengthens retention", body.getAir().getTotalPressure() > 0);
    }

    @Pins("CON-C21-11")
    @RedWitness(member = "XMLPlanetLoader#readPlanetFromNode",
            at = "properties.realizeAtmosphere(oxygenated, statedDensity);", replacedBy = "properties.realizeAtmosphere(true, statedDensity);",
            fails = "the loaded rocky body retains outgassed heavy gases, not an oxygen default", on = "2026-11-27")
    @RedWitness(member = "DimensionProperties#realizeAtmosphere",
            at = "BodyAtmosphere.derive(mass, radius, getAverageTemp(), isGasGiant, oxygenated,",
            replacedBy = "BodyAtmosphere.derive(1.0, 1.0, getAverageTemp(), isGasGiant, oxygenated,",
            fails = "the loaded low-mass body's unauthored gas escapes", on = "2026-11-27")
    @RedWitness(member = "XMLPlanetLoader#readPlanetFromNode",
            at = "properties.authorAtmosphere(statedAir);", replacedBy = "properties.realizeAtmosphere(false, 100);",
            fails = "authored hydrogen survives even on the low-mass body", on = "2026-11-27")
    @Test
    public void planetFileDerivesFromEachBodyAndKeepsAnExplicitComposition() throws Exception {
        // The two derived bodies share a Sun-like star and one AU orbit. Their mass/radius ratio
        // differs by twenty: at their measured temperatures heavy outgassed gases stay on one and
        // escape from the other. Explicit hydrogen on a third, equally weak body must win over that.
        String xml = new dev.stannismod.stellurgy.test.BodyAirDefinitions().galaxy();
        File definition = files.newFile("body-air.xml");
        Files.write(definition.toPath(), xml.getBytes(StandardCharsets.UTF_8));
        XMLPlanetLoader.DimensionPropertyCoupling loaded = new XMLPlanetLoader().loadPlanetsOrThrow(definition, new DimensionManager(4101));
        requireArranged("all three definitions were accepted", loaded.dims.size() == AUTHORED_BODY_DEFINITIONS);
        java.util.Map<String, DimensionProperties> bodies = new java.util.HashMap<>();
        for (DimensionProperties body : loaded.dims) bodies.put(body.getName(), body);
        requireArranged("the loader preserved all declared identities", bodies.keySet().equals(
                new java.util.HashSet<>(java.util.Arrays.asList("Heavy", "Weak", "Authored"))));
        DimensionProperties heavy = bodies.get("Heavy");
        DimensionProperties weak = bodies.get("Weak");
        // At 200..400 K, CO2 and N2 are gaseous; the strong body's retention exceeds their escape
        // boundary and the weak body's does not. This is a premise, never the expected gas answer.
        requireArranged("the loaded bodies are in the stated thermal-escape regions: "
                + heavy.getAverageTemp() + ", " + weak.getAverageTemp(),
                heavy.getAverageTemp() >= 200 && heavy.getAverageTemp() <= 400
                        && weak.getAverageTemp() >= 200 && weak.getAverageTemp() <= 400);
        assertTrue("the loaded rocky body retains outgassed heavy gases, not an oxygen default",
                heavy.getAir().composition().containsKey(GasRegistry.CARBON_DIOXIDE)
                        && heavy.getAir().composition().containsKey(GasRegistry.NITROGEN)
                        && !heavy.getAir().composition().containsKey(GasRegistry.OXYGEN));
        assertEquals("the loaded low-mass body's unauthored gas escapes", 0L, weak.getAir().getTotalPressure());
        assertEquals("authored hydrogen survives even on the low-mass body",
                java.util.Collections.singletonMap(GasRegistry.HYDROGEN, 250000L * AirState.PER_PPM),
                bodies.get("Authored").getAir().composition());
    }

    // ------------------------------------------------------------------ CON-C21-04

    /**
     * CON-C21-04: what is gone is absent EVERYWHERE — an air that held a gas and lost all of it answers
     * every question exactly as an air that never held it — and the smallest representable trace is
     * present everywhere, so the floor is the unit and nothing above it is secretly dropped.
     *
     * <p>Regions visited, per gas of the registry: drawn exactly to nothing; overdrawn past nothing;
     * oxygen respired past nothing; carbon dioxide regenerated past nothing; a non-positive amount
     * added; and a one-unit trace. Each removal is judged against an air built WITHOUT the gas through the
     * same constructor, with every other gas of the registry present, so a kept zero or a kept null key
     * shows up in the composition and in every readout derived from it.</p>
     */
    @Pins("CON-C21-04")
    @RedWitness(verdict = "absence", member = "AirState#set", at = "composition.remove(gas);",
            replacedBy = "composition.put(gas, 0L);",
            fails = "CON-C21-04 absence:", on = "2026-10-21")
    @RedWitness(verdict = "trace", member = "AirState#set", at = "if (clamped == 0L)",
            replacedBy = "if (clamped <= 1L)",
            fails = "CON-C21-04 trace:", on = "2026-10-21")
    @Test
    public void whatIsGoneIsAbsentEverywhereAndTheSmallestTraceIsPresentEverywhere() {
        int removalsFromAHeldGas = 0;
        int trivialAdds = 0;
        int traces = 0;

        // The act and the absence verdict, gas by gas.
        for (Gas gas : GasRegistry.all()) {
            AirState never = backgroundWithout(gas);
            long held = 4_321L * AirState.PER_PPM;

            AirState drawnExactly = holding(never, gas, held);
            removalsFromAHeldGas += heldBefore(drawnExactly, gas);
            drawnExactly.draw(gas, held);
            assertSameAnswers("drawn exactly, " + gas, never, drawnExactly);

            AirState overdrawn = holding(never, gas, held);
            removalsFromAHeldGas += heldBefore(overdrawn, gas);
            overdrawn.draw(gas, held * 2 + 1);
            assertSameAnswers("overdrawn, " + gas, never, overdrawn);

            if (gas == GasRegistry.OXYGEN) {
                // Breathing turns the oxygen into carbon dioxide, so the air it must equal is the one
                // that never held oxygen and holds that much more carbon dioxide.
                AirState respired = holding(never, gas, held);
                removalsFromAHeldGas += heldBefore(respired, gas);
                respired.respire(held + 7);
                AirState expected = holding(never, GasRegistry.CARBON_DIOXIDE,
                        never.partialPressure(GasRegistry.CARBON_DIOXIDE) + held);
                assertSameAnswers("respired past nothing, " + gas, expected, respired);
            }
            if (gas == GasRegistry.CARBON_DIOXIDE) {
                AirState regenerated = holding(never, gas, held);
                removalsFromAHeldGas += heldBefore(regenerated, gas);
                regenerated.regenerate(held + 7);
                AirState expected = holding(never, GasRegistry.OXYGEN,
                        never.partialPressure(GasRegistry.OXYGEN) + held);
                assertSameAnswers("regenerated past nothing, " + gas, expected, regenerated);
            }

            AirState nothingAdded = never.copy();
            nothingAdded.add(gas, 0L, CABIN_MILLI_K / 1000.0D);
            nothingAdded.add(gas, -held, CABIN_MILLI_K / 1000.0D);
            trivialAdds++;
            assertSameAnswers("a non-positive amount added, " + gas, never, nothingAdded);
        }

        // The liveness verdict: one unit, the floor itself, is a gas that is there.
        for (Gas gas : GasRegistry.all()) {
            AirState never = backgroundWithout(gas);
            AirState trace = never.copy();
            trace.add(gas, 1L, CABIN_MILLI_K / 1000.0D);
            traces++;
            assertTracePresent(gas, never, trace);
        }

        // Arrival: every gas of the registry passed through every removal path that applies to it.
        int gases = GasRegistry.all().size();
        requireArranged("the registry has gases to remove", gases > 0);
        requireArranged("every removal started from an air that really held the gas: " + removalsFromAHeldGas
                + " of " + (gases * 2 + 2), gases * 2 + 2 == removalsFromAHeldGas);
        requireArranged("every gas was added in a non-positive amount: " + trivialAdds + " of " + gases,
                gases == trivialAdds);
        requireArranged("every gas was traced at one unit: " + traces + " of " + gases, gases == traces);
    }

    /** Every gas of the registry except {@code missing}, each in its own amount, at the cabin temperature. */
    private static AirState backgroundWithout(Gas missing) {
        AirState air = new AirState(0L, 0L, 0L, CABIN_MILLI_K);
        long amount = 10_000L * AirState.PER_PPM;
        for (Gas gas : GasRegistry.all()) {
            if (gas != missing) {
                air.add(gas, amount, CABIN_MILLI_K / 1000.0D);
                amount += 1_000L * AirState.PER_PPM;
            }
        }
        return air;
    }

    /** {@code base} plus {@code amount} more of {@code gas}, added at the air's own temperature. */
    private static AirState holding(AirState base, Gas gas, long amount) {
        AirState air = base.copy();
        air.add(gas, amount - base.partialPressure(gas), CABIN_MILLI_K / 1000.0D);
        return air;
    }

    private static int heldBefore(AirState air, Gas gas) {
        return air.partialPressure(gas) > 0L && air.composition().containsKey(gas) ? 1 : 0;
    }

    /** The verifier of the absence law: every answer the model gives is the same for both airs. */
    private static void assertSameAnswers(String context, AirState expected, AirState actual) {
        String where = "CON-C21-04 absence: " + context + " — expected " + expected + ", got " + actual;
        assertEquals(where + " (composition)", expected.composition(), actual.composition());
        assertEquals(where + " (total pressure)", expected.getTotalPressure(), actual.getTotalPressure());
        assertEquals(where + " (pressure readout)", expected.getPressureCentiAtm(), actual.getPressureCentiAtm());
        assertEquals(where + " (temperature)", expected.getTemperatureMilliK(), actual.getTemperatureMilliK());
        for (Gas gas : GasRegistry.all()) {
            assertEquals(where + " (partial pressure of " + gas + ")",
                    expected.partialPressure(gas), actual.partialPressure(gas));
        }
        for (GasRole role : GasRole.values()) {
            assertEquals(where + " (role total " + role + ")", expected.roleTotal(role), actual.roleTotal(role));
        }
        assertEquals(where + " (toxic index)", expected.toxicIndex(), actual.toxicIndex(),
                INDEX_REASSOCIATION * Math.max(1.0D, expected.toxicIndex()));
        assertEquals(where + " (corrosion index)", expected.corrosionIndex(), actual.corrosionIndex(),
                INDEX_REASSOCIATION * Math.max(1.0D, expected.corrosionIndex()));
        assertEquals(where + " (toxic)", expected.isToxic(), actual.isToxic());
        assertEquals(where + " (breathable)", expected.isBreathableAir(), actual.isBreathableAir());
        assertEquals(where + " (combustion)", expected.allowsCombustion(), actual.allowsCombustion());
        assertEquals(where + " (derived atmosphere)", expected.deriveAtmosphere(), actual.deriveAtmosphere());
    }

    /** The verifier of the liveness law: one unit of {@code gas} is present to every reader. */
    private static void assertTracePresent(Gas gas, AirState without, AirState trace) {
        String where = "CON-C21-04 trace: one unit of " + gas + " in " + trace;
        assertEquals(where + " (partial pressure)", 1L, trace.partialPressure(gas));
        assertEquals(where + " (composition entry)", Long.valueOf(1L), trace.composition().get(gas));
        assertEquals(where + " (total pressure)", without.getTotalPressure() + 1L, trace.getTotalPressure());
        for (GasRole role : gas.roles()) {
            assertEquals(where + " (role total " + role + ")", without.roleTotal(role) + 1L, trace.roleTotal(role));
        }
        if (gas.roles().contains(GasRole.TOXIC) && gas.hazardThreshold() > 0L) {
            assertTrue(where + " (toxic index rises)", trace.toxicIndex() > without.toxicIndex());
        }
    }

    // ------------------------------------------------------------------ CON-C21-13

    /**
     * CON-C21-13, the rate: in every second of every player's life he is told about the air exactly once —
     * never more (the sync is cheap) and never less (phasing never turns into "never").
     *
     * <p>Regions: forty players, twenty whose ages start one tick apart through a whole second and twenty
     * more a million ticks older; every window of one second starting anywhere in three seconds of play.
     * The decision is asked of the player's age alone, which is the only argument it takes.</p>
     */
    @Pins("CON-C21-13")
    @RedWitness(verdict = "never more", member = "AtmosphereHandler#isSyncTick",
            at = "ticksExisted % SYNC_PERIOD_TICKS == 0", replacedBy = "ticksExisted % SYNC_PERIOD_TICKS != 0",
            fails = "CON-C21-13 never more:", on = "2026-10-21")
    @RedWitness(verdict = "never less", member = "AtmosphereHandler#isSyncTick",
            at = "ticksExisted % SYNC_PERIOD_TICKS == 0", replacedBy = "Boolean.FALSE",
            fails = "CON-C21-13 never less:", on = "2026-10-21")
    @Test
    public void everyPlayerIsToldOnceASecondNeverMoreAndNeverLess() {
        int windows = 0;
        int[] firstAges = new int[2 * TICKS_PER_SECOND];
        for (int i = 0; i < TICKS_PER_SECOND; i++) {
            firstAges[i] = i;
            firstAges[TICKS_PER_SECOND + i] = 1_000_000 + i;
        }
        int[][] toldPerWindow = new int[firstAges.length][2 * TICKS_PER_SECOND];
        for (int p = 0; p < firstAges.length; p++) {
            for (int start = 0; start < 2 * TICKS_PER_SECOND; start++) {
                int told = 0;
                for (int t = start; t < start + TICKS_PER_SECOND; t++) {
                    if (AtmosphereHandler.isSyncTick(firstAges[p] + t)) {
                        told++;
                    }
                }
                toldPerWindow[p][start] = told;
                windows++;
            }
        }
        requireArranged("every player was watched through every window: " + windows,
                firstAges.length * 2 * TICKS_PER_SECOND == windows);

        for (int p = 0; p < firstAges.length; p++) {
            for (int start = 0; start < toldPerWindow[p].length; start++) {
                assertTrue("CON-C21-13 never more: a player whose age starts at " + firstAges[p]
                                + " was told " + toldPerWindow[p][start] + " times in the second from tick " + start,
                        toldPerWindow[p][start] <= 1);
            }
        }
        for (int p = 0; p < firstAges.length; p++) {
            for (int start = 0; start < toldPerWindow[p].length; start++) {
                assertTrue("CON-C21-13 never less: a player whose age starts at " + firstAges[p]
                                + " was told nothing in the second from tick " + start,
                        toldPerWindow[p][start] >= 1);
            }
        }
    }

    /**
     * CON-C21-13, the phase: no shared clock stacks two players onto one tick. Players who joined at
     * different moments of a second carry ages that differ within it, and two of them are never told on
     * the same tick.
     *
     * <p>Regions: twenty players, one per tick of a second, so every pair of distinct phases is present,
     * watched through three seconds of play.</p>
     */
    @Pins("CON-C21-13")
    @RedWitness(member = "AtmosphereHandler#isSyncTick",
            at = "ticksExisted % SYNC_PERIOD_TICKS == 0", replacedBy = "Boolean.TRUE",
            fails = "CON-C21-13 phase:", on = "2026-10-21")
    @Test
    public void playersWhoJoinedAtDifferentMomentsAreNeverToldOnOneTick() {
        int totalTold = 0;
        int[] toldAtTick = new int[3 * TICKS_PER_SECOND];
        for (int t = 0; t < toldAtTick.length; t++) {
            for (int joined = 0; joined < TICKS_PER_SECOND; joined++) {
                if (AtmosphereHandler.isSyncTick(t + joined)) {
                    toldAtTick[t]++;
                }
            }
            totalTold += toldAtTick[t];
        }
        assertTrue("arrangement: the players were told something in three seconds", totalTold > 0);

        for (int t = 0; t < toldAtTick.length; t++) {
            assertTrue("CON-C21-13 phase: " + toldAtTick[t] + " players of distinct phases were told on tick " + t,
                    toldAtTick[t] <= 1);
        }
    }

    // ------------------------------------------------------------------ CON-C21-18

    /**
     * CON-C21-18: adding a gas is a registry row plus a limit, and nothing else — because everything the
     * model concludes about a gas is read from the roles and the limit its row declares, never from
     * which gas it is. Swept over every row: an air of that gas alone, at one atmosphere, totals exactly
     * the roles the row declares, is toxic exactly when the row declares a poison with a limit, and
     * corrodes exactly when it declares a corrosive with a limit.
     *
     * <p>The expectations read the row through {@link Gas#roles()} and {@link Gas#hazardThreshold()} —
     * the declared data, the experiment's input. Not seen: that no lang key or wire field is per gas.</p>
     */
    @Pins("CON-C21-18")
    @RedWitness(verdict = "roles", member = "AirState#roleTotal", at = "entry.getKey().is(role)",
            replacedBy = "entry.getKey() == GasRegistry.OXYGEN",
            fails = "CON-C21-18 roles:", on = "2026-10-21")
    @RedWitness(verdict = "poison", member = "AirState#toxicIndex", at = "gas.is(GasRole.TOXIC)",
            replacedBy = "gas == GasRegistry.CARBON_DIOXIDE",
            fails = "CON-C21-18 poison:", on = "2026-10-21")
    @RedWitness(verdict = "corrosive", member = "AirState#corrosionIndex", at = "gas.is(GasRole.CORROSIVE)",
            replacedBy = "gas == GasRegistry.SULFUR_DIOXIDE",
            fails = "CON-C21-18 corrosive:", on = "2026-10-21")
    @Test
    public void eachGasIsJudgedByTheRolesAndLimitItsRowDeclares() {
        int poisonRows = 0;
        int corrosiveRows = 0;
        int rowsWithARole = 0;

        for (Gas gas : GasRegistry.all()) {
            AirState pure = new AirState(0L, 0L, 0L, CABIN_MILLI_K);
            pure.add(gas, AirState.ONE_ATM, CABIN_MILLI_K / 1000.0D);
            boolean poison = gas.roles().contains(GasRole.TOXIC) && gas.hazardThreshold() > 0L;
            boolean corrosive = gas.roles().contains(GasRole.CORROSIVE) && gas.hazardThreshold() > 0L;
            poisonRows += poison ? 1 : 0;
            corrosiveRows += corrosive ? 1 : 0;
            rowsWithARole += gas.roles().isEmpty() ? 0 : 1;

            for (GasRole role : GasRole.values()) {
                long expected = gas.roles().contains(role) ? AirState.ONE_ATM : 0L;
                assertEquals("CON-C21-18 roles: an air of " + gas + " alone totals " + pure.roleTotal(role)
                        + " for " + role, expected, pure.roleTotal(role));
            }
            assertEquals("CON-C21-18 poison: an air of " + gas + " alone has toxic index " + pure.toxicIndex(),
                    poison, pure.toxicIndex() > 0.0);
            assertEquals("CON-C21-18 corrosive: an air of " + gas + " alone has corrosion index "
                    + pure.corrosionIndex(), corrosive, pure.corrosionIndex() > 0.0);
        }

        // Arrival: a predicate that named one gas instead of asking a role meets a second row of that
        // role, so each role the verdicts judge is carried by at least two rows.
        requireArranged("every row declares a role: " + rowsWithARole + " of " + GasRegistry.all().size(),
                GasRegistry.all().size() == rowsWithARole);
        requireArranged("at least two poison rows with a limit, got " + poisonRows, poisonRows >= MIN_POISON_ROWS_WITH_LIMIT);
        requireArranged("at least two corrosive rows with a limit, got " + corrosiveRows, corrosiveRows >= MIN_CORROSIVE_ROWS_WITH_LIMIT);
    }

    // ------------------------------------------------------------------ CON-C21-11b

    /**
     * CON-C21-11b: after creation the body's own saved state is the authority. When a world is re-read
     * from its planet file, the saved properties are carried onto the freshly read ones, and the air
     * carried is the SAVED air, not the file's.
     */
    @Pins("CON-C21-11b")
    @RedWitness(member = "DimensionProperties#copyData", at = "this.air = props.air.copy();", replacedBy = "",
            fails = "CON-C21-11b saved air:", on = "2026-10-21")
    @Test
    public void aSavedWorldsAirOutlivesTheFileItIsReReadFrom() {
        DimensionProperties saved = new DimensionProperties(7);
        AirState changedSinceCreation = new AirState(0L, 0L, 0L, CABIN_MILLI_K);
        changedSinceCreation.add(GasRegistry.METHANE, 50_000L * AirState.PER_PPM, CABIN_MILLI_K / 1000.0D);
        changedSinceCreation.add(GasRegistry.NITROGEN, 900_000L * AirState.PER_PPM, CABIN_MILLI_K / 1000.0D);
        saved.authorAtmosphere(changedSinceCreation);

        DimensionProperties reread = new DimensionProperties(7);
        reread.authorAtmosphere(AirState.earthLike());
        requireArranged("the file's air and the saved air differ: both " + saved.getAir(),
                !saved.getAir().composition().equals(reread.getAir().composition()));

        reread.copyData(saved);

        assertEquals("CON-C21-11b saved air: the re-read world carries " + reread.getAir()
                        + " instead of the saved " + saved.getAir(),
                saved.getAir().composition(), reread.getAir().composition());
    }

    /**
     * CON-C21-11b: a body that names another body of the same file takes that body's WHOLE composition —
     * here through a forward reference and a chain of two copies, so the name is resolved after the whole
     * file is read and through another copy.
     */
    @Pins("CON-C21-11b")
    @RedWitness(member = "XMLPlanetLoader#resolveCopy", at = "copy.body.authorAtmosphere(air);", replacedBy = "",
            fails = "CON-C21-11b copy:", on = "2026-10-21")
    @Test
    public void aBodyNamingAnotherTakesItsWholeComposition() throws IOException {
        XMLPlanetLoader.DimensionPropertyCoupling loaded = load(file(
                planet("Copier", 3, "<atmosphere copyOf=\"Middle\"/>")
                        + planet("Middle", 4, "<atmosphere copyOf=\"Source\"/>")
                        + planet("Source", 5, VENUS_LIKE)));

        DimensionProperties source = body(loaded, "Source");
        requireArranged("the exemplar holds the gases its file states, got " + source.getAir(),
                source.getAir().partialPressure(GasRegistry.SULFUR_DIOXIDE) > 0L
                        && source.getAir().partialPressure(GasRegistry.CARBON_DIOXIDE) > 0L);
        for (String copier : new String[]{"Middle", "Copier"}) {
            assertEquals("CON-C21-11b copy: " + copier + " holds " + body(loaded, copier).getAir()
                            + " instead of the exemplar's " + source.getAir(),
                    source.getAir().composition(), body(loaded, copier).getAir().composition());
        }
    }

    /** CON-C21-11b: copies that lead back to themselves are a load error, never a silent default. */
    @Pins("CON-C21-11b")
    @RedWitness(member = "XMLPlanetLoader#resolveCopy",
            at = "throw new RuntimeException(\"planetDefs: <\" + ELEMENT_ATMOSPHERE + \" \" + ATTR_COPY_OF"
                    + " + \"> runs in a circle: \" + String.join(\" -> \", chain));",
            replacedBy = "return;",
            fails = "CON-C21-11b cycle:", on = "2026-10-21")
    @Test
    public void copiesThatRunInACircleRefuseTheLoad() throws IOException {
        requireLoads("the same bodies with the circle broken load",
                planet("Copier", 3, "<atmosphere copyOf=\"Other\"/>")
                        + planet("Other", 4, VENUS_LIKE));

        assertRefused("CON-C21-11b cycle:", "Copier",
                planet("Copier", 3, "<atmosphere copyOf=\"Other\"/>")
                        + planet("Other", 4, "<atmosphere copyOf=\"Copier\"/>"));
    }

    /** CON-C21-11b: a copy naming no body of the file is a load error, never a silent default. */
    @Pins("CON-C21-11b")
    @RedWitness(member = "XMLPlanetLoader#resolveCopy",
            at = "throw new RuntimeException(\"planetDefs: planet '\" + self + \"' copies the air of '\""
                    + " + copy.exemplar + \"', and no body in the file has that name\");",
            replacedBy = "return;",
            fails = "CON-C21-11b dangling:", on = "2026-10-21")
    @Test
    public void aCopyNamingNoBodyRefusesTheLoad() throws IOException {
        requireLoads("the same copy naming a body that exists loads",
                planet("Copier", 3, "<atmosphere copyOf=\"Other\"/>")
                        + planet("Other", 4, VENUS_LIKE));

        assertRefused("CON-C21-11b dangling:", "Copier",
                planet("Copier", 3, "<atmosphere copyOf=\"Nobody\"/>")
                        + planet("Other", 4, VENUS_LIKE));
    }

    /** CON-C21-11b: a copy whose name fits two bodies is a load error, never a pick of one of them. */
    @Pins("CON-C21-11b")
    @RedWitness(member = "XMLPlanetLoader#resolveCopy", at = "if (named.size() > 1)",
            replacedBy = "if (Boolean.FALSE)",
            fails = "CON-C21-11b ambiguous:", on = "2026-10-21")
    @Test
    public void aCopyNamingTwoBodiesRefusesTheLoad() throws IOException {
        requireLoads("the same copy naming one of the two bodies by a name of its own loads",
                planet("Copier", 3, "<atmosphere copyOf=\"Twin\"/>")
                        + planet("Twin", 4, VENUS_LIKE)
                        + planet("Sibling", 5, VENUS_LIKE));

        assertRefused("CON-C21-11b ambiguous:", "Copier",
                planet("Copier", 3, "<atmosphere copyOf=\"Twin\"/>")
                        + planet("Twin", 4, VENUS_LIKE)
                        + planet("Twin", 5, VENUS_LIKE));
    }

    /**
     * CON-C21-11b: there is no partial override. A body that names an exemplar AND states gases of its own
     * is refused — it does not load as the exemplar's air with some gases changed.
     */
    @Pins("CON-C21-11b")
    @RedWitness(member = "XMLPlanetLoader#readPlanetFromNode",
            at = "if (airCopyOf.isEmpty() || hasElementChildren(planetPropertyNode))",
            replacedBy = "if (airCopyOf.isEmpty())",
            fails = "CON-C21-11b partial:", on = "2026-10-21")
    @Test
    public void aCopyThatAlsoStatesGasesIsNotLoaded() throws IOException {
        XMLPlanetLoader.DimensionPropertyCoupling whole = load(file(
                planet("Copier", 3, "<atmosphere copyOf=\"Other\"/>")
                        + planet("Other", 4, VENUS_LIKE)));
        requireArranged("the copy stated whole loads", find(whole, "Copier") != null);

        XMLPlanetLoader.DimensionPropertyCoupling partial = load(file(
                planet("Copier", 3, "<atmosphere copyOf=\"Other\"><gas name=\"oxygen\" ppm=\"210000\"/></atmosphere>")
                        + planet("Other", 4, VENUS_LIKE)));
        requireArranged("the exemplar itself still loads", find(partial, "Other") != null);
        DimensionProperties copier = find(partial, "Copier");
        assertTrue("CON-C21-11b partial: a copy that also states a gas loaded, holding "
                + (copier == null ? null : copier.getAir()), copier == null);
    }

    /**
     * A constant: a carbon-dioxide world with sulfur dioxide in it, as a planet file states it — an input
     * of the experiment, chosen because no derived or default composition holds sulfur dioxide.
     */
    private static final String VENUS_LIKE = "<atmosphere>"
            + "<gas name=\"carbondioxide\" ppm=\"965000\"/>"
            + "<gas name=\"nitrogen\" ppm=\"35000\"/>"
            + "<gas name=\"sulfurdioxide\" ppm=\"150\"/>"
            + "</atmosphere>";

    /** One body of the test file: a name, a stated id, its bulk, and what it says about its air. */
    private static String planet(String name, int dimId, String atmosphere) {
        return "<planet name=\"" + name + "\" DIMID=\"" + dimId + "\">"
                + "<mass>1</mass><radius>1</radius>"
                + atmosphere
                + "</planet>";
    }

    private File file(String planets) throws IOException {
        File xml = files.newFile();
        String text = "<galaxy><star name=\"Sun\" temp=\"100\" x=\"0\" y=\"0\" numPlanets=\"0\" numGasGiants=\"0\">"
                + planets + "</star></galaxy>";
        Files.write(xml.toPath(), text.getBytes(StandardCharsets.UTF_8));
        return xml;
    }

    /** Read a file through the production loader into a galaxy of the test's own. */
    private static XMLPlanetLoader.DimensionPropertyCoupling load(File xml) {
        return new XMLPlanetLoader().loadPlanetsOrThrow(xml, new DimensionManager(2));
    }

    /**
     * The control of a refusal: the same file with the defect removed loads, so a refusal of the defective
     * file is a refusal of the defect and of nothing else in it.
     */
    private void requireLoads(String why, String planets) throws IOException {
        XMLPlanetLoader.DimensionPropertyCoupling loaded;
        try {
            loaded = load(file(planets));
        } catch (RuntimeException refused) {
            arrangementFailed(why + ": the load was refused: " + refused);
            return;
        }
        requireArranged(why + ": no body named Copier", find(loaded, "Copier") != null);
    }

    /**
     * The file is refused: the load throws. Which words the refusal uses is the loader's to choose; that
     * it is a refusal of the defect and of nothing else is what {@link #requireLoads} on the same file
     * without the defect establishes.
     */
    private void assertRefused(String verdict, String copier, String planets) throws IOException {
        File xml = file(planets);
        XMLPlanetLoader.DimensionPropertyCoupling loaded;
        try {
            loaded = load(xml);
        } catch (RuntimeException refused) {
            return;
        }
        DimensionProperties body = find(loaded, copier);
        fail(verdict + " the load went on, and " + copier + " holds "
                + (body == null ? "nothing" : body.getAir().toString()));
    }

    private static DimensionProperties find(XMLPlanetLoader.DimensionPropertyCoupling loaded, String name) {
        DimensionProperties found = null;
        for (DimensionProperties body : loaded.dims) {
            if (name.equals(body.getName())) {
                requireArranged("one body named " + name, found == null);
                found = body;
            }
        }
        return found;
    }

    private static DimensionProperties body(XMLPlanetLoader.DimensionPropertyCoupling loaded, String name) {
        DimensionProperties found = find(loaded, name);
        requireArranged("the file loaded a body named " + name, found != null);
        return found;
    }
}
