package dev.stannismod.stellurgy.test.unit;

import dev.stannismod.stellurgy.atmosphere.AirState;
import dev.stannismod.stellurgy.atmosphere.BodyAtmosphere;
import dev.stannismod.stellurgy.atmosphere.gas.Gas;
import dev.stannismod.stellurgy.atmosphere.gas.GasRegistry;
import dev.stannismod.stellurgy.test.contract.LegacyWitness;
import org.junit.Test;

import java.util.Arrays;
import java.util.Set;

import static org.junit.Assert.*;

/**
 * The rule that shares an unauthored body's pressure between gases: one rule for every body, taken
 * from its own mass, size and temperature.
 * <p>
 * The bodies below are the solar system's, with their measured mass and radius in Earth units and
 * their mean surface temperature (one-bar level for the giants). Each is a place where the rule has a
 * known right answer, so each verdict is "the rule reproduces what that body really holds", never a
 * number the rule happened to produce.
 */
public class BodyAtmosphereTest {

    /**
     * The configuration in force is read on the way (with no proxy it is the process's own defaults), and
     * reading it loads the mod class, whose static initializer reaches vanilla's registries.
     */
    @org.junit.BeforeClass
    public static void bootstrapVanilla() {
        dev.stannismod.stellurgy.test.MinecraftBootstrap.ensure();
    }

    private static final long ONE_ATM = AirState.ONE_ATM;

    /** The red witnesses' fragment for the escape rule. */
    private static final String ESCAPES = "boolean escapes = retention * gas.molarMass() < ESCAPE_THRESHOLD;";

    /** The red witnesses' fragment for the cold trap. */
    private static final String FROZEN = "boolean frozen = !gasGiant && kelvin < gas.boilingKelvin();";

    /** The red witnesses' fragment for how well a body holds its air. */
    private static final String RETENTION = "return (massEarths / radiusEarths) / (kelvin / EARTH_SURFACE_KELVIN);";

    /** Its inversion: radius over mass. */
    private static final String RETENTION_INVERTED = "return (radiusEarths / massEarths) / (kelvin / EARTH_SURFACE_KELVIN);";

    /**
     * A world the derivation gave oxygen breathes Earth's mix, whatever its pressure.
     */
    @dev.stannismod.stellurgy.test.contract.RedWitness(verdict = "shared out", member = "BodyAtmosphere#derive",
            at = "Math.round(totalPressure * (entry.getValue() / share))",
            replacedBy = "Math.round(totalPressure * (entry.getValue() / share) / 2)",
            fails = "the whole stated pressure is shared out", on = "2026-10-19")
    @dev.stannismod.stellurgy.test.contract.RedWitness(verdict = "oxygen", member = "BodyAtmosphere#derive",
            at = "if (oxygenated)", replacedBy = "if (Boolean.FALSE)", fails = "oxygen share expected", on = "2026-10-19")
    @dev.stannismod.stellurgy.test.contract.RedWitness(verdict = "nitrogen", member = "BodyAtmosphere#derive",
            at = "kept.put(entry.getKey(), (double) entry.getValue());",
            replacedBy = "kept.put(entry.getKey(), entry.getKey() == GasRegistry.NITROGEN ? 0.9D * entry.getValue()"
                    + " : (double) entry.getValue()); if (entry.getKey() == GasRegistry.NITROGEN) {"
                    + " kept.put(GasRegistry.HELIUM, 0.1D * entry.getValue()); }",
            fails = "expected:<0.7", on = "2026-10-19")
    @Test
    public void anOxygenatedWorldBreathesEarthsMix() {
        AirState air = BodyAtmosphere.derive(1.0D, 1.0D, 288, false, true, 2L * ONE_ATM);
        AirState earth = AirState.earthLike();
        assertEquals("the whole stated pressure is shared out", 2L * ONE_ATM, air.getTotalPressure(), 2L);
        assertEquals("oxygen share expected " + share(earth, GasRegistry.OXYGEN) + " but was "
                        + share(air, GasRegistry.OXYGEN),
                share(earth, GasRegistry.OXYGEN), share(air, GasRegistry.OXYGEN), 1e-9D);
        assertEquals(share(earth, GasRegistry.NITROGEN), share(air, GasRegistry.NITROGEN), 1e-9D);
    }

    /**
     * Venus: heavy, hot, never rearranged by life — the outgassed air itself, carbon dioxide over
     * nitrogen, with its trace of water still airborne because nothing is cold enough to trap it.
     */
    @dev.stannismod.stellurgy.test.contract.RedWitness(verdict = "what it holds", member = "BodyAtmosphere#derive",
            at = ESCAPES, replacedBy = "boolean escapes = retention * gas.molarMass() < 8.0D;",
            fails = "Venus holds", on = "2026-10-19")
    @dev.stannismod.stellurgy.test.contract.RedWitness(verdict = "dominant", member = "BodyAtmosphere#OUTGASSED",
            at = "0.965D, 0.035D", replacedBy = "0.035D, 0.965D", fails = "carbon dioxide dominates Venus",
            on = "2026-10-19")
    @Test
    public void venusKeepsItsOutgassedAir() {
        AirState air = BodyAtmosphere.derive(0.815D, 0.949D, 737, false, false, 92L * ONE_ATM);
        assertGases("Venus", air, GasRegistry.CARBON_DIOXIDE, GasRegistry.NITROGEN, GasRegistry.WATER);
        assertTrue("carbon dioxide dominates Venus: " + air,
                share(air, GasRegistry.CARBON_DIOXIDE) > 0.9D);
    }

    /**
     * Titan: too cold for carbon dioxide to stay airborne, heavy enough for the cold to keep its
     * nitrogen — a nitrogen world, as it really is.
     */
    @dev.stannismod.stellurgy.test.contract.RedWitness(verdict = "its carbon dioxide is ice", member = "BodyAtmosphere#derive",
            at = FROZEN, replacedBy = "boolean frozen = false;", fails = "Titan holds [",
            on = "2026-10-19")
    @dev.stannismod.stellurgy.test.contract.RedWitness(verdict = "it keeps its nitrogen", member = "BodyAtmosphere#derive",
            at = ESCAPES, replacedBy = "boolean escapes = retention * gas.molarMass() < 8.0D;",
            fails = "Titan holds [],", on = "2026-10-19")
    @Test
    public void titanIsANitrogenWorldBecauseItsCarbonDioxideIsIce() {
        AirState air = BodyAtmosphere.derive(0.0225D, 0.404D, 94, false, false, 145L * ONE_ATM / 100L);
        assertGases("Titan", air, GasRegistry.NITROGEN);
    }

    /**
     * Mars: light but cold enough to hold both of its outgassed bulk gases, and cold enough that its
     * water lies on the ground rather than in the air.
     */
    @dev.stannismod.stellurgy.test.contract.RedWitness(verdict = "keeps nitrogen", member = "BodyAtmosphere#derive",
            at = ESCAPES, replacedBy = "boolean escapes = retention * gas.molarMass() < 8.0D;",
            fails = "Mars holds [carbondioxide],", on = "2026-10-19")
    @dev.stannismod.stellurgy.test.contract.RedWitness(verdict = "freezes its water", member = "BodyAtmosphere#derive",
            at = FROZEN, replacedBy = "boolean frozen = false;", fails = "Mars holds [",
            on = "2026-10-19")
    @Test
    public void marsKeepsCarbonDioxideAndNitrogenAndFreezesItsWater() {
        AirState air = BodyAtmosphere.derive(0.107D, 0.532D, 210, false, false, 6L * ONE_ATM / 1000L);
        assertGases("Mars", air, GasRegistry.CARBON_DIOXIDE, GasRegistry.NITROGEN);
    }

    /**
     * The Moon, Mercury and Ganymede hold nothing: whatever total they are asked to share out, every
     * gas either escapes or freezes, and the honest answer is a vacuum rather than a pressure made of
     * nothing. Ganymede is the one that separates this from Titan — nearly the same size and cold,
     * and its nitrogen still escapes.
     */
    @dev.stannismod.stellurgy.test.contract.RedWitness(verdict = "Mercury", member = "BodyAtmosphere#derive",
            at = ESCAPES, replacedBy = "boolean escapes = retention * gas.molarMass() < 4.0D;",
            fails = "Mercury holds", on = "2026-10-19")
    @dev.stannismod.stellurgy.test.contract.RedWitness(verdict = "Ganymede escapes", member = "BodyAtmosphere#derive",
            at = ESCAPES, replacedBy = "boolean escapes = retention * gas.molarMass() < 4.3D;",
            fails = "Ganymede holds [nitrogen]", on = "2026-10-19")
    @dev.stannismod.stellurgy.test.contract.RedWitness(verdict = "Ganymede freezes", member = "BodyAtmosphere#derive",
            at = FROZEN, replacedBy = "boolean frozen = false;", fails = "Ganymede holds [carbondioxide]",
            on = "2026-10-19")
    @dev.stannismod.stellurgy.test.contract.RedWitness(verdict = "Moon", member = "BodyAtmosphere#retention",
            at = RETENTION, replacedBy = RETENTION_INVERTED, fails = "Moon holds", on = "2026-10-19")
    @Test
    public void airlessBodiesAreAVacuumWhateverTheyAreAskedToHold() {
        assertGases("Moon", BodyAtmosphere.derive(0.0123D, 0.273D, 250, false, false, ONE_ATM));
        assertGases("Mercury", BodyAtmosphere.derive(0.0553D, 0.383D, 440, false, false, ONE_ATM));
        assertGases("Ganymede", BodyAtmosphere.derive(0.0248D, 0.413D, 110, false, false, ONE_ATM));
        assertEquals("a vacuum totals nothing", 0L,
                BodyAtmosphere.derive(0.0123D, 0.273D, 250, false, false, ONE_ATM).getTotalPressure());
    }

    /**
     * A giant keeps the nebula it formed from — hydrogen, helium and methane — while a hot one has
     * burnt its methane to carbon monoxide.
     */
    @dev.stannismod.stellurgy.test.contract.RedWitness(verdict = "hot", member = "BodyAtmosphere#derive",
            at = "boolean burnt = gasGiant && gas == GasRegistry.METHANE && kelvin >= METHANE_CEILING_KELVIN;",
            replacedBy = "boolean burnt = false;", fails = "hot Jupiter holds", on = "2026-10-19")
    @dev.stannismod.stellurgy.test.contract.RedWitness(verdict = "keeps", member = "BodyAtmosphere#retention",
            at = RETENTION, replacedBy = RETENTION_INVERTED, fails = "Jupiter holds", on = "2026-10-19")
    @Test
    public void aGiantKeepsItsNebulaAndAHotOneLosesItsMethane() {
        assertGases("Jupiter", BodyAtmosphere.derive(317.8D, 11.21D, 165, true, false, 10L * ONE_ATM),
                GasRegistry.HYDROGEN, GasRegistry.HELIUM, GasRegistry.METHANE);
        assertGases("hot Jupiter", BodyAtmosphere.derive(317.8D, 13.0D, 1500, true, false, 10L * ONE_ATM),
                GasRegistry.HYDROGEN, GasRegistry.HELIUM);
    }

    /**
     * Neptune is colder than methane's boiling point and still holds it: a giant has no surface to
     * freeze onto. This is what keeps the cold trap a rule about rocky worlds.
     */
    @dev.stannismod.stellurgy.test.contract.RedWitness(member = "BodyAtmosphere#derive", at = FROZEN,
            replacedBy = "boolean frozen = kelvin < gas.boilingKelvin();", fails = "Neptune holds", on = "2026-10-19")
    @Test
    public void aGiantHasNoColdTrap() {
        assertGases("Neptune", BodyAtmosphere.derive(17.15D, 3.883D, 72, true, false, 10L * ONE_ATM),
                GasRegistry.HYDROGEN, GasRegistry.HELIUM, GasRegistry.METHANE);
    }

    /**
     * More mass never costs a body a gas: across a sweep, everything a lighter body keeps, a heavier
     * one of the same size and temperature keeps too. (Temperature has no such rule — colder holds
     * against escape but freezes out — which is why this sweeps mass alone.)
     */
    @dev.stannismod.stellurgy.test.contract.RedWitness(member = "BodyAtmosphere#retention", at = RETENTION,
            replacedBy = RETENTION_INVERTED, fails = "mass", on = "2026-10-19")
    @Test
    public void moreMassNeverCostsABodyAGas() {
        int gasesSeen = 0;
        for (int kelvin : new int[]{60, 120, 250, 400, 900}) {
            Set<Gas> lighter = null;
            double lighterMass = 0.0D;
            for (double mass = 0.01D; mass < 5.0D; mass *= 1.5D) {
                Set<Gas> kept = BodyAtmosphere.derive(mass, 0.5D, kelvin, false, false, ONE_ATM)
                        .composition().keySet();
                gasesSeen += kept.size();
                if (lighter != null) {
                    for (Gas gas : lighter) {
                        if (!kept.contains(gas)) {
                            fail("mass " + lighterMass + " kept " + gas.name() + ", mass " + mass
                                    + " did not (T=" + kelvin + ")");
                        }
                    }
                }
                lighter = kept;
                lighterMass = mass;
            }
        }
        // The sweep must cross the escape boundary for the verdict above to say anything: a sweep
        // in which every body kept nothing would pass it vacuously.
        assertTrue("the sweep never produced an atmosphere, so it compared nothing", gasesSeen > 0);
    }

    /**
     * A body with no mass or no size has nothing to hold air with, and the rule refuses rather than
     * answers.
     */
    @dev.stannismod.stellurgy.test.contract.RedWitness(member = "BodyAtmosphere#derive",
            at = "if (!(massEarths > 0.0D) || !(radiusEarths > 0.0D))", replacedBy = "if (Boolean.FALSE)",
            fails = "no refusal for mass 0", on = "2026-10-19")
    @Test
    public void aBodyWithoutBulkIsRefused() {
        try {
            BodyAtmosphere.derive(0.0D, 1.0D, 288, false, false, ONE_ATM);
            fail("no refusal for mass 0");
        } catch (IllegalArgumentException expected) {
            assertTrue(expected.getMessage(), expected.getMessage().contains("mass"));
        }
    }

    private static void assertGases(String body, AirState air, Gas... expected) {
        Set<Gas> held = air.composition().keySet();
        boolean same = held.size() == expected.length;
        for (Gas gas : expected) {
            same &= held.contains(gas);
        }
        if (!same) {
            fail(body + " holds " + names(held) + ", expected " + names(Arrays.asList(expected)));
        }
    }

    private static String names(Iterable<Gas> gases) {
        StringBuilder sb = new StringBuilder("[");
        for (Gas gas : gases) {
            sb.append(sb.length() > 1 ? ", " : "").append(gas.name());
        }
        return sb.append(']').toString();
    }

    private static double share(AirState air, Gas gas) {
        long total = air.getTotalPressure();
        if (total <= 0L) {
            return 0.0D;
        }
        Long held = air.composition().get(gas);
        return held == null ? 0.0D : (double) held / total;
    }
}
