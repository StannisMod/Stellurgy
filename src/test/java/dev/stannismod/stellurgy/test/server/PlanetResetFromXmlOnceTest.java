package dev.stannismod.stellurgy.test.server;

import com.github.stannismod.forge.testing.junit.AbstractMechanicsTest;
import com.github.stannismod.forge.testing.server.RealDedicatedServerHarness;
import com.github.stannismod.forge.testing.server.ServerRoot;
import dev.stannismod.stellurgy.test.Reply;
import dev.stannismod.stellurgy.test.client.GameDirSeed;
import dev.stannismod.stellurgy.test.contract.OwnBoot;
import dev.stannismod.stellurgy.test.contract.Pins;
import dev.stannismod.stellurgy.test.contract.RedWitness;
import org.junit.Test;

import static dev.stannismod.stellurgy.test.ArrangementFailure.requireArranged;
import static org.junit.Assert.assertTrue;

/**
 * A "reload the planets from the config folder" request is spent by the boot that honours it when the pack
 * asks for it once ({@code ResetOnlyOnce}, the default), and honoured on every boot when it does not
 * (INV-MISC-02, MECH-MISC-02).
 *
 * <p>OWN BOOT, twice per game directory: the request is a config line read when the mod starts, and what it
 * decides is what the NEXT start does, so two starts over one directory are the subject.</p>
 *
 * <p>How a reload is seen. A world keeps its own copy of the planet catalogue, which a start reads unless a
 * reload sends it to the config folder's instead. Between the two starts the world's copy is edited (one
 * planet's gravity), so the second start's gravity says which catalogue it read: the world's (no reload) or
 * the config folder's (a reload), which still holds the first start's value. Gravity is compared with what
 * the first start read, never with a number of this test's, so the catalogue's unit does not enter.</p>
 */
@OwnBoot(reason = OwnBoot.Reason.STARTUP_FILE)
public class PlanetResetFromXmlOnceTest extends AbstractMechanicsTest {

    private static final int DIM = 9811;

    private static final String CATALOGUE = "<?xml version=\"1.0\" encoding=\"UTF-8\"?>\n"
            + "<galaxy>\n"
            + "    <star name=\"Sol\" temp=\"100\" x=\"0\" y=\"0\" size=\"1.0\" isBlackHole=\"false\" diskAngle=\"70\""
            + " numPlanets=\"1\" numGasGiants=\"0\">\n"
            + "        <planet name=\"ResetProbe\" DIMID=\"" + DIM + "\">\n"
            + "            <mass>1.0</mass>\n"
            + "            <radius>1.0</radius>\n"
            + "            <isKnown>true</isKnown>\n"
            + "            <gravitationalMultiplier>50</gravitationalMultiplier>\n"
            + "            <orbitalDistance>" + dev.stannismod.stellurgy.util.AstronomicalBodyHelper.DISTANCE_UNITS_PER_AU
            + "</orbitalDistance>\n"
            + "            <atmosphereDensity>100</atmosphereDensity>\n"
            + "        </planet>\n"
            + "    </star>\n"
            + "</galaxy>\n";

    @Pins("INV-MISC-02")
    @RedWitness(member = "Stellurgy#preInit", at = "config.get(\"Planet\", \"resetPlanetsFromXML\", false).set(false);",
            replacedBy = "", fails = "asked to reload once, the second start reads the world's own catalogue",
            on = "2026-10-26")
    @Test
    public void aReloadAskedForOnceIsSpentByTheStartThatHonoursIt() throws Exception {
        double[] once = gravityOverTwoStarts(true);
        double[] always = gravityOverTwoStarts(false);
        // The positive half on the same instrument: a request that is not spent reloads on the second start,
        // which then reads the config folder's gravity again.
        assertTrue("asked to reload on every start, the second start reads the config folder's catalogue again:"
                + " first " + always[0] + ", second " + always[1], always[1] == always[0]);
        assertTrue("asked to reload once, the second start reads the world's own catalogue: first " + once[0]
                + ", second " + once[1], once[1] != once[0]);
    }

    /** Start twice over one fresh directory asking for a reload; edit the world's copy between; both gravities. */
    private double[] gravityOverTwoStarts(boolean resetOnlyOnce) throws Exception {
        ServerRoot root = ServerRoot.fresh("forge-server-reset-" + resetOnlyOnce + "-")
                .seed(new GameDirSeed().planetDefs(CATALOGUE, getClass())
                        .config("planet", "B:resetPlanetsFromXML", true, getClass())
                        .config("planet", "B:ResetOnlyOnce", resetOnlyOnce, getClass()));
        try {
            double first;
            try (RealDedicatedServerHarness harness = RealDedicatedServerHarness.startWith(harnessBoot(), root, false)) {
                first = gravity(harness);
            }
            root.editWhileDown(SavedWorldEdit.planetDefs(saved -> {
                requireArranged("the world's own catalogue must state the planet's gravity: " + saved,
                        saved.contains("<gravitationalMultiplier>"));
                return saved.replaceFirst("<gravitationalMultiplier>[^<]*</gravitationalMultiplier>",
                        "<gravitationalMultiplier>20</gravitationalMultiplier>");
            }));
            double second;
            try (RealDedicatedServerHarness harness = RealDedicatedServerHarness.startWith(harnessBoot(), root, false)) {
                second = gravity(harness);
            }
            return new double[]{first, second};
        } finally {
            root.delete();
        }
    }

    /** The planet's gravity as the running server holds it. */
    private static double gravity(RealDedicatedServerHarness harness) throws Exception {
        // `planet info` answers an id naming no body with Earth's properties, so the body is asked for first.
        requireArranged("the catalogue's planet must be a registered world",
                dev.stannismod.stellurgy.test.DimList.from(c -> String.join("\n", harness.client().read(c))).holds(DIM));
        String info = "stellurgytest planet info " + DIM;
        return Reply.of(info, String.join("\n", harness.client().read(info))).number("gravity");
    }
}
