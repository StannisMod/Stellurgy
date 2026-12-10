package dev.stannismod.stellurgy.test.unit;

import dev.stannismod.stellurgy.api.dimension.solar.StellarBody;
import dev.stannismod.stellurgy.test.MinecraftBootstrap;
import dev.stannismod.stellurgy.test.contract.Pins;
import dev.stannismod.stellurgy.test.contract.RedWitness;
import dev.stannismod.stellurgy.universe.PlanetDerivation;
import org.junit.BeforeClass;
import org.junit.Test;

import static dev.stannismod.stellurgy.test.ArrangementFailure.requireArranged;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

/**
 * Laws of the cell-address-and-frame contract (C15) that belong to no single production class the
 * other C15 test classes are organised around: today, ADDR-20's one distance unit.
 *
 * <p>What it does NOT see: any world, registry or running server — every subject here is a pure
 * function of its declared inputs.</p>
 */
public class CellAddressAndFrameTest {

    /**
     * A constant: a primitive literal. Metres in one astronomical unit (IAU 2012 definition) — a
     * physical constant, the oracle's source for "an AU".
     */
    private static final double IAU_METRES_PER_AU = 149_597_870_700d;
    /**
     * A constant: a primitive literal. The distance unit as ADDR-20 states it: a LENGTH of 100 km.
     */
    private static final double CONTRACT_METRES_PER_UNIT = 100_000d;
    /**
     * A constant: a primitive literal. The bound ADDR-20 names for {@code referenceDistance}: a
     * thousand AU.
     */
    private static final double BOUND_AU = 1_000d;
    /**
     * A constant: a primitive literal. How far a bound written as "N AU" may sit from N exact AU in the
     * field's unit: an AU is held as a whole number of units, rounded to the nearest, so each AU carries
     * at most half a unit of error and N AU at most N halves (ADDR-20: an AU is an odd number of units).
     */
    private static final double HALF_UNIT_PER_AU = 0.5d;
    /**
     * A constant: a primitive literal. The scale the star sweep's temperatures are stated in — Sol is
     * this many units — an input of the experiment, matching the star model's own convention.
     */
    private static final int SOL_TEMPERATURE = 100;

    @BeforeClass
    public static void bootstrap() {
        MinecraftBootstrap.ensure();
    }

    /**
     * Pins ADDR-20: one distance unit, 100 km, and a bound on a physical distance is written AS that
     * distance — {@code referenceDistance} saturates at a thousand AU expressed in that unit, so a change
     * of unit cannot silently move it (a bare figure carried across the change would cap at 0.67 AU and
     * every star from a red dwarf to a blue giant would share one reference distance).
     *
     * <p>Arrange: a sweep of stars far too luminous for any reference distance under a thousand AU
     * (sizes 50 to 1 000 Suns, temperatures 10 to 50 times Sol's), and Sol itself. Verdict: every swept
     * star sits at a thousand IAU AU in units of 100 km, to the half unit per AU the field's integer AU
     * allows; and — the liveness half, judged against the same bound — an ordinary star stays below it.</p>
     */
    @Pins("ADDR-20")
    @RedWitness(verdict = "the liveness half", member = "PlanetDerivation#referenceDistance",
            at = "AstronomicalBodyHelper.DISTANCE_UNITS_PER_AU * ratio * ratio",
            replacedBy = "AstronomicalBodyHelper.DISTANCE_UNITS_PER_AU * ratio * ratio * 10_000d",
            fails = "ADDR-20, the liveness half: an ordinary star stays below the thousand-AU bound",
            on = "2026-10-21")
    @RedWitness(verdict = "the bound is a thousand AU", member = "PlanetDerivation#referenceDistance",
            at = "1_000d * AstronomicalBodyHelper.DISTANCE_UNITS_PER_AU", replacedBy = "1_000_000d",
            fails = "ADDR-20: the reference-distance bound is a thousand AU in units of 100 km", on = "2026-10-21")
    @Test
    public void aBoundOnADistanceIsAThousandAuInTheOneUnit() {
        double expectedBound = BOUND_AU * IAU_METRES_PER_AU / CONTRACT_METRES_PER_UNIT;
        double tolerance = BOUND_AU * HALF_UNIT_PER_AU;
        float[] sizes = {50f, 200f, 1_000f};
        int[] temperatureTimesSol = {10, 25, 50};

        int swept = 0;
        for (float size : sizes) {
            for (int t : temperatureTimesSol) {
                long reference = PlanetDerivation.referenceDistance(star(size, t * SOL_TEMPERATURE));
                assertEquals("ADDR-20: the reference-distance bound is a thousand AU in units of 100 km"
                                + " (star of " + size + " Suns at " + t + "x Sol's temperature)",
                        expectedBound, reference, tolerance);
                swept++;
            }
        }
        requireArranged("every swept star was judged: " + swept, sizes.length * temperatureTimesSol.length == swept);

        long sol = PlanetDerivation.referenceDistance(star(1f, SOL_TEMPERATURE));
        assertTrue("ADDR-20, the liveness half: an ordinary star stays below the thousand-AU bound ("
                + sol + " vs " + (expectedBound - tolerance) + ")", sol < expectedBound - tolerance);
    }

    private static StellarBody star(float sizeSuns, int temperature) {
        StellarBody star = new StellarBody();
        star.setSize(sizeSuns);
        star.setTemperature(temperature);
        return star;
    }
}
