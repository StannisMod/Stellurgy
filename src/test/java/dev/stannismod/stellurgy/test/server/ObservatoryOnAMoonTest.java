package dev.stannismod.stellurgy.test.server;

import dev.stannismod.stellurgy.api.StellurgyConfiguration;
import dev.stannismod.stellurgy.test.*;
import dev.stannismod.stellurgy.test.contract.LegacyWitness;
import dev.stannismod.stellurgy.test.contract.RedWitness;
import org.junit.Test;

import static dev.stannismod.stellurgy.test.ArrangementFailure.requireArranged;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

/**
 * An observatory built ON a moon surveys from the moon's system, in the galactic lattice a survey
 * walks — never from the moon's own name inside its planet's zone, whose sector triple counts a lattice
 * four orders of magnitude finer. Before that was so, its first survey step took the server down.
 *
 * <p>A test of the instrument's MECHANICS, not an end-to-end test: the machines are placed and
 * driven by probes. Building an observatory on a moon is something a player may do, but it is not on
 * his way anywhere; the path a player walks to the moon — including the home telescope that is where
 * he learns its address — is {@code M1PlanetToPlanetMilestoneE2ETest}.</p>
 *
 * <p>Played as the game ships: the aperture is the configuration default, asserted as an arrangement
 * rather than set, because an instrument widened for the test can resolve a system that a player's
 * cannot.</p>
 */
public class ObservatoryOnAMoonTest extends AbstractSharedServerTest {

    /** The overworld: the world a player starts on, and the body whose zone is the subject. */
    private static final int HOME_DIM = 0;

    /**
     * How long the radar's completion record may take to appear. With research off production
     * resolves the whole region in the FIRST {@code completeRegionScanIfDue} pass, which the tile
     * runs every server tick ({@code TileObservatory.update}); the rest is the reader's own step
     * ({@code Events} reads the log every 5 ticks). Running out is red, never a pass.
     */
    private static final int RADAR_RECORD_TICKS = 20;

    private final Events events =
            new Events(c -> read(c).raw(), ticks -> GameTicks.advance(client(), GameTicks.server(), ticks), evictionReports());

    /**
     * The regime under test, stated: research OFF, the shipped default, where an observation
     * resolves outright. The radar reaches only the system it stands in (radius 0 — "the system you
     * are standing in and nothing else", per the setting's own definition), which is the whole
     * subject; a wider sweep would add systems this test says nothing about.
     */
    private void defaultGameLocalRadar() throws Exception {
        arrange("stellurgytest config set planetsMustBeDiscovered false");
        arrange("stellurgytest config set telescopePassiveRadiusSteps 0");
    }

    /** A body of the home world's system whose own cell lies INSIDE the home world's zone. */
    private static final class ZoneBody {
        final int dim;
        final String homeCell;
        final String cell;

        ZoneBody(int dim, String homeCell, String cell) {
            this.dim = dim;
            this.homeCell = homeCell;
            this.cell = cell;
        }

        @Override
        public String toString() {
            return "dim " + dim + " at " + cell + " inside " + homeCell;
        }
    }

    /**
     * The rule is about the home ZONE, so the subject is found by that and nothing else: the
     * registry names the home world's cell, and a body of its system whose cell key extends it by a
     * zone separator is inside its zone.
     */
    private ZoneBody bodyInsideTheHomeZone() throws Exception {
        CellInfo home = CellInfo.atSector(c -> read(c).raw(), 0, 0, 0, HOME_DIM);
        requireArranged("the registry places no home world, so there is no zone to hold a moon: "
                + home, home.dimCell != null);
        CellInfo system = CellInfo.atKey(c -> read(c).raw(), home.dimCell);
        for (CellInfo.Body body : system.systemBodies) {
            if (body.dim != HOME_DIM && body.cell != null
                    && body.cell.startsWith(home.dimCell + ".")) {
                return new ZoneBody(body.dim, home.dimCell, body.cell);
            }
        }
        requireArranged("the home world's system has no body inside its zone, so there is nothing"
                + " for this rule to be about: " + system, false);
        throw new AssertionError("unreachable");
    }

    private static boolean names(int[] dims, int dim) {
        for (int d : dims) {
            if (d == dim) {
                return true;
            }
        }
        return false;
    }

    private static String at(FixtureSite site) {
        return site.dim + " " + site.x + " " + site.y + " " + site.z;
    }

    /** The recorder names a machine by {@code x,y,z} — no dimension — so a site's key is that. */
    private static String recordKey(FixtureSite site) {
        return site.x + "," + site.y + "," + site.z;
    }

    /** An observatory at {@code site} holding a crystal read back as blank. */
    private TelescopeReading observatoryWithBlankCrystal(FixtureSite site) throws Exception {
        requireArranged("could not place an observatory at " + site,
                Reply.of(arrange("stellurgytest telescope place " + at(site)).raw()).ok());
        String crystal = arrange("stellurgytest telescope crystal " + at(site)).raw();
        requireArranged("the crystal must start blank, or what the radar wrote cannot be told from"
                        + " what was already there: " + crystal,
                Reply.of("stellurgytest telescope crystal", crystal).integer("addresses") == 0);
        TelescopeReading idle = TelescopeReading.at(c -> read(c).raw(), at(site));
        requireArranged("the instrument must be the one the game ships — aperture "
                        + StellurgyConfiguration.DEFAULT_TELESCOPE_LIMITING_MAGNITUDE + ": " + idle.raw(),
                idle.limitMagnitude == StellurgyConfiguration.DEFAULT_TELESCOPE_LIMITING_MAGNITUDE);
        requireArranged("and it must characterise whole systems, the only setting that names a"
                + " body at all: " + idle.raw(), idle.wholeSystem);
        return idle;
    }

    /** Run the local radar at {@code site} and read the instrument once it says it has finished. */
    private TelescopeReading localRadar(FixtureSite site) throws Exception {
        long mark = events.markInstrumented();
        TelescopeReading.of(act("stellurgytest telescope passive " + at(site)).raw())
                .requireOk("the local radar did not start");
        // A RECORD is the positive observation, so the recorder ran; markInstrumented has already
        // ruled out the two silences (bus unsubscribed, mixins unwoven) that would make a timeout
        // here mean nothing.
        events.awaitRecordWithFields(mark, "region_scan_advanced",
                "the local radar must finish", RADAR_RECORD_TICKS,
                "pos", recordKey(site), "complete", "true");
        return TelescopeReading.at(c -> read(c).raw(), at(site));
    }

    @RedWitness(verdict = "from its system's cell", member = "TileObservatory#scanOrigin",
            at = ".map(GalacticCoord::galacticCell).orElse(null);", replacedBy = ".orElse(null);",
            fails = "an observatory on the moon must survey from its system's galactic cell", on = "2026-10-17")
    @RedWitness(verdict = "names the moon", member = "TelescopeScan#characterise(UniverseRegistry,Detection,CrystalMemory,long,IntFunction,boolean,IntConsumer)",
            at = "for (SystemBody body : registry.systemBodiesAt(anchor)) {",
            replacedBy = "for (SystemBody body : registry.systemBodiesAt(anchor)) {"
                    + " if (body.kind() == SystemBodyKind.MOON) { continue; }",
            fails = "the moon's local radar must name the moon it stands on", on = "2026-10-19")
    @RedWitness(verdict = "names the world it orbits", member = "TelescopeScan#characterise(UniverseRegistry,Detection,CrystalMemory,long,IntFunction,boolean,IntConsumer)",
            at = "for (SystemBody body : registry.systemBodiesAt(anchor)) {",
            replacedBy = "for (SystemBody body : registry.systemBodiesAt(anchor)) {"
                    + " if (body.kind() == SystemBodyKind.PLANET) { continue; }",
            fails = "and the world that moon orbits", on = "2026-10-19")
    @Test
    public void anObservatoryOnTheMoonSurveysFromItsSystemsGalacticCell() throws Exception {
        defaultGameLocalRadar();
        ZoneBody moon = bodyInsideTheHomeZone();
        Plot plot = plot();
        // Two machines in one plot, at a stated separation: the recorder keys a machine by x,y,z
        // without its dimension, so the moon's must not share the home one's coordinates.
        FixtureSite homeSite = plot.site();
        FixtureSite onTheMoon = FixtureSite.openAir(moon.dim,
                plot.x(Plot.FIXTURE_INSET + 10), plot.z(Plot.FIXTURE_INSET));

        String homeOrigin = observatoryWithBlankCrystal(homeSite).originCellKey();
        requireArranged("the home observatory must stand in the home world's own cell ("
                + moon.homeCell + "), or it is no reference for the moon's: " + homeOrigin,
                moon.homeCell.equals(homeOrigin));

        String moonOrigin = observatoryWithBlankCrystal(onTheMoon).originCellKey();
        assertEquals("an observatory on the moon must survey from its system's galactic cell, not"
                        + " from the moon's name inside its planet's zone (" + moon.cell + ")",
                homeOrigin, moonOrigin);

        // And the survey it starts from there runs to the end and names the system it stands in:
        // the moon underfoot and the world it orbits.
        TelescopeReading done = localRadar(onTheMoon);
        assertTrue("the moon's local radar must name the moon it stands on: " + done.raw(),
                names(done.crystalDims(), moon.dim));
        assertTrue("and the world that moon orbits: " + done.raw(),
                names(done.crystalDims(), HOME_DIM));
    }
}
