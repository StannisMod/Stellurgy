package dev.stannismod.stellurgy.test.server;

import com.github.stannismod.forge.testing.junit.AbstractHeadlessServerTest;
import com.github.stannismod.forge.testing.server.RealDedicatedServerHarness;
import dev.stannismod.stellurgy.test.DimList;
import dev.stannismod.stellurgy.test.Reply;
import dev.stannismod.stellurgy.test.client.GameDirSeed;
import dev.stannismod.stellurgy.test.contract.LegacyWitness;
import dev.stannismod.stellurgy.test.contract.RedWitness;
import org.junit.Test;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

/**
 * planet XML config integration test.
 *
 * Pre-writes a deterministic fixture {@code planetDefs.xml} into
 * {@code <workDir>/config/advRocketry/} BEFORE the harness boots, then asserts
 * that {@code /stellurgytest planet info <fixture-dim>} round-trips the values from
 * the XML.
 *
 * <p>Doesn't extend {@link AbstractHeadlessServerTest} because the standard
 * harness lifecycle pre-creates its workDir via {@code Files.createTempDirectory}
 * AFTER spawning. We need to write the XML BEFORE startup, so the harness is
 * managed manually via {@link RealDedicatedServerHarness#startWith}.</p>
 *
 * <p>One server for the class, booted once over the galaxy {@link Galaxy} declares.</p>
 */
public class PlanetXmlConfigIntegrationTest extends AbstractSharedServerTest {

    /** Dim id we declare in the fixture. Must be outside vanilla 0/-1/1 + Stellurgy's
     *  defaults (Sol=0, Stellurgy uses 2+ for first planet). 9001 is well clear. */
    private static final int FIXTURE_DIM = 9001;
    private static final String FIXTURE_PLANET_NAME = "StellurgyTestPlanet";
    private static final int FIXTURE_GRAVITY_HUNDREDTHS = 75;          // 0.75 multiplier
    private static final int FIXTURE_ORBITAL_DISTANCE = 250;
    private static final int FIXTURE_ATM_DENSITY = 50;
    private static final int FIXTURE_ROTATIONAL_PERIOD = 16000;


    @Override
    protected void seedGameDirectory(GameDirSeed seed) {
        new Galaxy().seed(seed);
    }

    /** The galaxy this class's one shared server boots over. */
    public static final class Galaxy implements WorldSeed {
        @Override
        public void seed(dev.stannismod.stellurgy.test.client.GameDirSeed seed) {
            String xml =
                    "<?xml version=\"1.0\" encoding=\"UTF-8\"?>\n" +
                    "<galaxy>\n" +
                    "    <star name=\"Sol\" temp=\"100\" x=\"0\" y=\"0\" size=\"1.0\" " +
                    "          isBlackHole=\"false\" diskAngle=\"70\" " +
                    "          numPlanets=\"1\" numGasGiants=\"0\">\n" +
                    "        <planet name=\"" + FIXTURE_PLANET_NAME + "\" DIMID=\"" + FIXTURE_DIM + "\">\n" +
                    "            <mass>1.0</mass>\n" +
                    "            <radius>1.0</radius>\n" +
                    "            <isKnown>true</isKnown>\n" +
                    "            <fogColor>0.5,0.5,0.5</fogColor>\n" +
                    "            <skyColor>0.4,0.6,0.9</skyColor>\n" +
                    "            <gravitationalMultiplier>" + FIXTURE_GRAVITY_HUNDREDTHS + "</gravitationalMultiplier>\n" +
                    "            <orbitalDistance>" + FIXTURE_ORBITAL_DISTANCE + "</orbitalDistance>\n" +
                    "            <orbitalTheta>0</orbitalTheta>\n" +
                    "            <orbitalPhi>0</orbitalPhi>\n" +
                    "            <retrograde>false</retrograde>\n" +
                    "            <averageTemperature>250</averageTemperature>\n" +
                    "            <rotationalPeriod>" + FIXTURE_ROTATIONAL_PERIOD + "</rotationalPeriod>\n" +
                    "            <atmosphereDensity>" + FIXTURE_ATM_DENSITY + "</atmosphereDensity>\n" +
                    "            <generateCraters>false</generateCraters>\n" +
                    "            <generateCaves>true</generateCaves>\n" +
                    "            <generateVolcanos>false</generateVolcanos>\n" +
                    "        </planet>\n" +
                    new dev.stannismod.stellurgy.test.BodyAirDefinitions().planets() +
                    "    </star>\n" +
                    "</galaxy>\n";
            seed.planetDefs(xml, PlanetXmlConfigIntegrationTest.class);
        }
    }

    @dev.stannismod.stellurgy.test.contract.Pins("CON-C21-11")
    @RedWitness(member = "DimensionProperties#realizeAtmosphere",
            at = "BodyAtmosphere.derive(mass, radius, getAverageTemp(), isGasGiant, oxygenated,",
            replacedBy = "BodyAtmosphere.derive(1.0, 1.0, getAverageTemp(), isGasGiant, oxygenated,",
            fails = "server-start derivation keeps the low-mass world airless", on = "2026-11-27")
    @RedWitness(member = "XMLPlanetLoader#readPlanetFromNode",
            at = "properties.realizeAtmosphere(oxygenated, statedDensity);", replacedBy = "properties.realizeAtmosphere(true, statedDensity);",
            fails = "server-start derivation retains the heavy rocky gases instead of default oxygen", on = "2026-11-27")
    @RedWitness(member = "XMLPlanetLoader#readPlanetFromNode",
            at = "properties.authorAtmosphere(statedAir);", replacedBy = "properties.realizeAtmosphere(false, 100);",
            fails = "server-start authoring preserves the hydrogen that derivation would lose", on = "2026-11-27")
    @Test
    public void serverStartInstallsDerivedAndAuthoredAirWithoutSubstitution() throws Exception {
        java.util.Map<String, Reply> bodies = new java.util.HashMap<>();
        for (String name : new String[]{"Heavy", "Weak", "Authored"}) {
            int[] ids = read("stellurgytest planet named " + name).intArray("dims");
            dev.stannismod.stellurgy.test.ArrangementFailure.requireArranged("the started catalogue contains one " + name, ids.length == 1);
            dev.stannismod.stellurgy.test.ArrangementFailure.requireArranged("the stated body is registered rather than an Earth fallback",
                    dev.stannismod.stellurgy.test.DimList.from(command -> read(command).raw()).holds(ids[0]));
            bodies.put(name, read("stellurgytest planet info " + ids[0]));
        }
        Reply heavy = Reply.of(bodies.get("Heavy").object("gases"));
        assertTrue("server-start derivation retains the heavy rocky gases instead of default oxygen",
                heavy.has("carbondioxide") && heavy.has("nitrogen") && !heavy.has("oxygen"));
        assertEquals("server-start derivation keeps the low-mass world airless", 0, bodies.get("Weak").objectKeys("gases").length);
        Reply authored = bodies.get("Authored");
        com.google.gson.JsonObject expectedAir = new com.google.gson.JsonObject();
        expectedAir.addProperty("hydrogen", 250000L * dev.stannismod.stellurgy.atmosphere.AirState.PER_PPM);
        assertEquals("server-start authoring preserves the hydrogen that derivation would lose",
                expectedAir, new com.google.gson.JsonParser().parse(authored.object("gases")).getAsJsonObject());
    }

    /**
     * The fixture's fields as the running server holds them, and — its last verdicts — that a file
     * stating no {@code <galaxyGen>} runs the shipped procedural galaxy.
     */
    @RedWitness(verdict = "built from the shipped configuration", member = "UniverseSchemaV0#generator",
            at = "new ClusteredGalaxyGenerator(reports, config, new BodyDerivationV0(types), laws())",
            replacedBy = "new ClusteredGalaxyGenerator(reports, new GalaxyGenConfig(config.minSpacing, config.density / 2.0D,"
                    + " config.galaxySpacing, config.galaxyDensity, config.starTypes, config.galaxyTypes,"
                    + " config.reservedGalaxies), new BodyDerivationV0(types), laws())",
            fails = "built from the shipped configuration", on = "2026-10-17")
    @RedWitness(verdict = "the shipped procedural galaxy", member = "XMLPlanetLoader.DimensionPropertyCoupling#galaxyGenConfig",
            at = "GalaxyGenConfig.defaults()", replacedBy = "GalaxyGenConfig.nonProcedural()",
            fails = "a planetDefs.xml with no <galaxyGen> must run the shipped procedural galaxy", on = "2026-10-19")
    @Test
    public void fixtureXmlRoundTripsThroughServerStart() throws Exception {

        // `holds` refuses a reply carrying no `stellurgyDimensions` of its own, so the malformed-reply
        // claim that used to stand here as a separate line is the same claim, made where it bites.
        DimList dimList = DimList.of(String.join("\n", client().read("stellurgytest dim list")));
        assertTrue("fixture dim " + FIXTURE_DIM + " not in stellurgyDimensions: " + dimList,
                dimList.holds(FIXTURE_DIM));

        String planetInfo = String.join("\n",
                client().read("stellurgytest planet info " + FIXTURE_DIM));
        assertTrue("planet info errored: " + planetInfo,
                !Reply.of(planetInfo).has("error"));

        // Five fields, read by name. As substring needles they were five renderings — the numeric
        // ones matched a PREFIX, so `"orbitalDistance":250` was satisfied by 2500, and `0.75`
        // depended on how gson chose to print the double that tick.
        Reply info = Reply.of("stellurgytest planet info", planetInfo);
        assertEquals("planet name did not round-trip: " + planetInfo,
                FIXTURE_PLANET_NAME, info.text("name"));
        assertEquals("orbitalDistance did not round-trip: " + planetInfo,
                FIXTURE_ORBITAL_DISTANCE, info.integer("orbitalDistance"));
        assertEquals("atmosphereDensity did not round-trip: " + planetInfo,
                FIXTURE_ATM_DENSITY, info.integer("atmosphereDensity"));
        assertEquals("rotationalPeriod did not round-trip: " + planetInfo,
                FIXTURE_ROTATIONAL_PERIOD, info.integer("rotationalPeriod"));
        assertEquals("gravity did not round-trip: " + planetInfo,
                FIXTURE_GRAVITY_HUNDREDTHS / 100.0, info.number("gravity"), 1e-9);

        // This fixture states no <galaxyGen>: the shipped procedural galaxy, read off the generator the
        // running universe has in force. (The file WITH a <galaxyGen> is PlanetDefsAuthoringTest's.)
        Reply inForce = Reply.of("stellurgytest space gen-config",
                String.join("\n", client().read("stellurgytest space gen-config")));
        assertEquals("a planetDefs.xml with no <galaxyGen> must run the shipped procedural galaxy: "
                + inForce, "ClusteredGalaxyGenerator", inForce.text("generator"));
        assertEquals("built from the shipped configuration: " + inForce,
                dev.stannismod.stellurgy.universe.GalaxyGenConfig.defaults().density,
                Reply.of("gen-config config", inForce.object("config")).number("density"), 0d);
    }
}
