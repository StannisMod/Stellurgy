package dev.stannismod.stellurgy.test.integration;

import dev.stannismod.stellurgy.dimension.DimensionProperties;
import dev.stannismod.stellurgy.dimension.DimensionProperties.AtmosphereTypes;
import dev.stannismod.stellurgy.dimension.TerrainSource;
import dev.stannismod.stellurgy.test.MinecraftBootstrap;
import dev.stannismod.stellurgy.test.contract.Pins;
import dev.stannismod.stellurgy.test.contract.RedWitness;
import net.minecraft.nbt.NBTTagCompound;
import org.junit.BeforeClass;
import org.junit.Test;


import static org.junit.Assert.*;

/**
 * DimensionProperties domain logic — defaults, NBT round-trip, hierarchy.
 *
 * Tests stay clear of biome / ocean-block / filler-block round-trip because those
 * pull from {@code Block.REGISTRY} / {@code StellurgyBiomes.instance} which
 * require the Stellurgy registry pipeline. Those branches are exercised in scenario tests.
 */
public class DimensionPropertiesTest {

    @Pins("INV-DIM-04")
    @RedWitness(member = "DimensionProperties#getGeodeMultiplier", at = "return geodeFrequencyMultiplier;",
            replacedBy = "return volcanoFrequencyMultiplier;", fails = "each feature reads its own multiplier",
            on = "2026-12-08")
    @RedWitness(member = "DimensionProperties#getCraterMultiplier", at = "return craterFrequencyMultiplier;",
            replacedBy = "return volcanoFrequencyMultiplier;", fails = "each feature reads its own multiplier",
            on = "2026-12-08")
    @RedWitness(member = "DimensionProperties#getVolcanoMultiplier", at = "return volcanoFrequencyMultiplier;",
            replacedBy = "return geodeFrequencyMultiplier;", fails = "each feature reads its own multiplier",
            on = "2026-12-08")
    @Test public void eachFeatureMultiplierReadsTheValueItsOwnSetterWasGiven() {
        DimensionProperties properties = new DimensionProperties(9921);
        float[] values = {0.01f, 0.5f, 1.5f, 4f};
        for (float crater : values) for (float geode : values) for (float volcano : values) {
            properties.setCraterMultiplier(crater);
            properties.setGeodeMultiplier(geode);
            properties.setVolcanoMultiplier(volcano);
            assertArrayEquals("each feature reads its own multiplier",
                    new float[]{crater, geode, volcano}, new float[]{properties.getCraterMultiplier(),
                            properties.getGeodeMultiplier(), properties.getVolcanoMultiplier()}, 0f);
        }
    }

    @BeforeClass
    public static void bootstrap() {
        MinecraftBootstrap.ensure();
    }

    // ---- terrainSource -------------------------------------------------------

    @Test
    public void terrainSourceSettersNullGuardToDefaults() {
        DimensionProperties props = new DimensionProperties(9101);
        props.setTerrainSource(null);
        props.setTerrainWorldType(null);
        props.setTerrainTemplate(null);
        assertSame(TerrainSource.NATIVE, props.getTerrainSource());
        assertEquals("", props.getTerrainWorldType());
        assertEquals("", props.getTerrainTemplate());
    }

    @Test
    public void nativeTerrainSourceEmitsNoNbtKeys() {
        // A default (NATIVE) planet must serialise byte-identically to pre-terrainSource saves.
        DimensionProperties props = new DimensionProperties(9102, "PlainWorld");
        NBTTagCompound nbt = new NBTTagCompound();
        props.writeToNBT(nbt);
        assertFalse("NATIVE must not write terrainSource", nbt.hasKey("terrainSource"));
        assertFalse("empty worldType must not be written", nbt.hasKey("terrainWorldType"));
        assertFalse("empty template must not be written", nbt.hasKey("terrainTemplate"));
    }

    /** Pins INV-DIM-06 (realizeAtmosphere yields an air whose density is the stated one). */
    @Pins("INV-DIM-06")
    @RedWitness(member = "DimensionProperties#realizeAtmosphere", at = "statedDensity <= 0 ? AirState.vacuum()",
            replacedBy = "true ? AirState.vacuum()", fails = "the derived air must read the stated density",
            on = "2026-10-19")
    @Test
    public void realizingTheAtmosphereYieldsTheStatedDensity() {
        DimensionProperties props = new DimensionProperties(123, "Mars");
        props.setBulk(1d, 1d);

        props.realizeAtmosphere(true, 42);

        assertEquals("the derived air must read the stated density", 42, props.getAtmosphereDensity());
    }

    /**
     * Derive AtmosphereTypes from density value (boundary-checked).
     *
     * Production callers (oxygen handler, sealable-block detection, oregen) read
     * the type via {@link AtmosphereTypes#getAtmosphereTypeFromValue(int)} — the
     * mapping is the contract that downstream gameplay depends on.
     */
    @Test
    public void atmosphereTypeFromDensityAndTemperature() {
        // Boundary rule: value > type.value -> that type, walked top-down.
        // SUPERHIGHPRESSURE(800), HIGHPRESSURE(200), NORMAL(75), LOW(25), NONE(0).

        assertEquals(AtmosphereTypes.SUPERHIGHPRESSURE,
                AtmosphereTypes.getAtmosphereTypeFromValue(801));
        assertEquals(AtmosphereTypes.SUPERHIGHPRESSURE,
                AtmosphereTypes.getAtmosphereTypeFromValue(10_000));

        // value == 800 is NOT super-high (strict >); falls into HIGHPRESSURE.
        assertEquals(AtmosphereTypes.HIGHPRESSURE,
                AtmosphereTypes.getAtmosphereTypeFromValue(800));
        assertEquals(AtmosphereTypes.HIGHPRESSURE,
                AtmosphereTypes.getAtmosphereTypeFromValue(201));

        assertEquals(AtmosphereTypes.NORMAL,
                AtmosphereTypes.getAtmosphereTypeFromValue(200));
        assertEquals(AtmosphereTypes.NORMAL,
                AtmosphereTypes.getAtmosphereTypeFromValue(100));
        assertEquals(AtmosphereTypes.NORMAL,
                AtmosphereTypes.getAtmosphereTypeFromValue(76));

        assertEquals(AtmosphereTypes.LOW,
                AtmosphereTypes.getAtmosphereTypeFromValue(75));
        assertEquals(AtmosphereTypes.LOW,
                AtmosphereTypes.getAtmosphereTypeFromValue(26));

        assertEquals(AtmosphereTypes.NONE,
                AtmosphereTypes.getAtmosphereTypeFromValue(25));
        assertEquals(AtmosphereTypes.NONE,
                AtmosphereTypes.getAtmosphereTypeFromValue(0));
        assertEquals(AtmosphereTypes.NONE,
                AtmosphereTypes.getAtmosphereTypeFromValue(-100));

        // DimensionProperties.hasAtmosphere() flips at NORMAL/LOW boundary.
        DimensionProperties earth = new DimensionProperties(7771, "Earth");
        earth.setBulk(1d, 1d);
        earth.realizeAtmosphere(true, 100);
        assertTrue("density=100 should have atmosphere", earth.hasAtmosphere());

        DimensionProperties vacuum = new DimensionProperties(7772, "Vac");
        vacuum.realizeAtmosphere(false, 0);
        assertFalse("density=0 should be no atmosphere", vacuum.hasAtmosphere());
    }

    /**
     * The free-flight map lays a planet out 10 000 map units per AU from its star, along its orbital
     * angle. That is 100 per distance unit as it was laid out before the unit became a length — then
     * a unit was a hundredth of an AU — and the rocket's free-flight capture, gravity and landing
     * radii, and the solar view, are all measured on this map.
     *
     * <p>Acceptance, stated before the code: a planet two AU out (not the default one AU a body takes
     * when nothing states its orbit) stands at (20 000, 0) at angle 0 and at (0, 20 000) at a quarter
     * turn, within the rounding of {@code cos(PI / 2)}. Read raw, it stands 14 960 times further.</p>
     *
     * <p>What this does not see: a MOON's placement, which has a law of its own — see
     * {@link #theFreeFlightMapLaysAMoonOutAsItDidWhenLunaStoodAt150}.</p>
     */
    @RedWitness(member = "DimensionProperties#getSpacePosition",
            at = "orbitalDist / (double) AstronomicalBodyHelper.DISTANCE_UNITS_PER_AU * AstronomicalBodyHelper.SPACE_MAP_UNITS_PER_AU",
            replacedBy = "100f * orbitalDist", fails = "(x, z) at angle 0, then at a quarter turn:", on = "2026-10-17")
    @Test
    public void theFreeFlightMapLaysAPlanetOutTenThousandUnitsPerAu() {
        DimensionProperties planet = new DimensionProperties(9002, "TwoAuOut");
        planet.setStar(new dev.stannismod.stellurgy.api.dimension.solar.StellarBody());
        planet.orbitalDist = 2L * dev.stannismod.stellurgy.util.AstronomicalBodyHelper.DISTANCE_UNITS_PER_AU;

        planet.orbitTheta = 0d;
        dev.stannismod.stellurgy.util.SpacePosition atZero = planet.getSpacePosition();
        planet.orbitTheta = Math.PI / 2;
        dev.stannismod.stellurgy.util.SpacePosition atQuarter = planet.getSpacePosition();

        // One verdict over both placements. The radius is exact (2.0 AU x 10 000); the only inexact
        // term is Math.cos(PI / 2) = 6.1e-17, which puts x at 1.2e-12 — so 1e-9 is slack for that
        // rounding and for nothing else.
        double[] expected = {20_000d, 0d, 0d, 20_000d};
        double[] actual = {atZero.x, atZero.z, atQuarter.x, atQuarter.z};
        org.junit.Assert.assertArrayEquals("(x, z) at angle 0, then at a quarter turn: "
                + java.util.Arrays.toString(actual), expected, actual, 1e-9);
    }

}
