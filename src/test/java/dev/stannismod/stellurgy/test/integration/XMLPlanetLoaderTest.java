package dev.stannismod.stellurgy.test.integration;

import dev.stannismod.stellurgy.api.Constants;
import dev.stannismod.stellurgy.dimension.DimensionManager;
import dev.stannismod.stellurgy.dimension.DimensionProperties;
import dev.stannismod.stellurgy.test.MinecraftBootstrap;
import dev.stannismod.stellurgy.test.contract.Pins;
import dev.stannismod.stellurgy.test.contract.RedWitness;
import dev.stannismod.stellurgy.universe.GalaxyGenConfig;
import dev.stannismod.stellurgy.util.XMLPlanetLoader;
import org.junit.BeforeClass;
import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;

import java.io.File;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;

import static org.junit.Assert.*;

/**
 * XML planet definitions — deep parsing path that needs
 * {@link MinecraftBootstrap#ensure()}.
 *
 * <p>The simple {@code loadFile}/{@code isValid} sanity checks live in
 * {@code unit/XMLPlanetLoaderTest}. This class drives {@code readAllPlanets()}
 * through actual XML fixtures and verifies every parsed field (DIMID
 * resolution, atmosphere/gravity clamping, weather field preservation,
 * defaults, parent/child planet hierarchy), the two-halves law of the
 * read itself: what a refused body consumes (INV-XML-08/-09), and what a
 * refusal releases (INV-XML-10).</p>
 */
public class XMLPlanetLoaderTest {

    @BeforeClass
    public static void bootstrap() {
        MinecraftBootstrap.ensure();
    }

    @Rule
    public TemporaryFolder tempFolder = new TemporaryFolder();

    private static String galaxy(String stars) {
        return "<?xml version=\"1.0\" encoding=\"UTF-8\"?>\n<galaxy>\n" + stars + "</galaxy>\n";
    }

    private static String star(String name, String body) {
        return "<star name=\"" + name + "\" temp=\"100\" x=\"0\" y=\"0\" size=\"1.0\""
                + " isBlackHole=\"false\" diskAngle=\"70\""
                + " numPlanets=\"1\" numGasGiants=\"0\">\n"
                + body
                + "</star>\n";
    }

    // ---- Star/planet discovery -----------------------------------------------

    // ---- Weather fields ------------------------------------------------------

    // ---- Clamping ------------------------------------------------------------

    // ---- Write -> read full round-trip ---------------------------------------

    /**
     * Minimal IGalaxy fixture wrapping a single star. Only {@link #getStars()}
     * is consumed by {@link XMLPlanetLoader#writeXML}; all other methods throw
     * so that if the write path expands its API usage we fail loudly.
     */
    private static final class SingleStarGalaxyFixture
            implements dev.stannismod.stellurgy.api.dimension.solar.IGalaxy {
        private final dev.stannismod.stellurgy.api.dimension.solar.StellarBody star;
        SingleStarGalaxyFixture(dev.stannismod.stellurgy.api.dimension.solar.StellarBody s) {
            this.star = s;
        }

        @Override
        public java.util.Collection<dev.stannismod.stellurgy.api.dimension.solar.StellarBody>
        getStars() {
            return java.util.Collections.singletonList(star);
        }
        @Override public Integer[] getRegisteredDimensions() { throw new UnsupportedOperationException(); }
        @Override public dev.stannismod.stellurgy.api.satellite.SatelliteBase getSatellite(long satId) { throw new UnsupportedOperationException(); }
        @Override public boolean canTravelTo(int dimId) { throw new UnsupportedOperationException(); }
        @Override public dev.stannismod.stellurgy.api.dimension.IDimensionProperties getDimensionProperties(int dimId) { throw new UnsupportedOperationException(); }
        @Override public dev.stannismod.stellurgy.api.dimension.solar.StellarBody getStar(int id) { throw new UnsupportedOperationException(); }
        @Override public boolean isDimensionCreated(int dimId) { throw new UnsupportedOperationException(); }
        @Override public boolean areDimensionsInSamePlanetMoonSystem(int a, int b) { throw new UnsupportedOperationException(); }
    }

    // ---- laser drill ores: tolerant ore-name resolution ----------------------

    // ---- fault tolerance: skip bad planet, crash loudly on broken file -------

    /**
     * Issue #77 broader fix (C) — a completely unparseable planetDefs file is a
     * genuinely fatal/structural error. It must throw so that Forge produces a
     * normal crash report at server start, rather than the old silent
     * {@code FMLCommonHandler.exitJava} that closed the window with no report.
     * Catching a {@link RuntimeException} here (instead of the test JVM dying)
     * is the testable proxy for "crashes with a report, doesn't exit silently".
     */
    @Test
    public void completelyMalformedXmlThrowsForCrashReportInsteadOfSilentExit() throws Exception {
        File garbage = tempFolder.newFile("garbage-planetDefs.xml");
        Files.write(garbage.toPath(),
                "this is not xml <<< &&& >>>".getBytes(StandardCharsets.UTF_8));

        XMLPlanetLoader loader = new XMLPlanetLoader();
        try {
            loader.loadPlanetsOrThrow(garbage, new dev.stannismod.stellurgy.dimension.DimensionManager(
                    new dev.stannismod.stellurgy.api.StellurgyConfiguration().minDimension));
            fail("unparseable planetDefs XML must throw so Forge generates a crash "
                    + "report — it must not be swallowed or trigger a silent exitJava");
        } catch (RuntimeException expected) {
            assertNotNull("fatal load failure must carry a diagnostic message",
                    expected.getMessage());
            assertTrue("the message should point at the planetDefs XML file: "
                            + expected.getMessage(),
                    expected.getMessage().contains("planetDefs XML"));
        }
    }

    // ---- oregen persistence (issue #73) --------------------------------------

    // ---- terrainSource -------------------------------------------------------

    // ---- the procedural galaxy ----------------------------------------------

    @RedWitness(verdict = "procedural", member = "XMLPlanetLoader#readAllPlanets",
            at = "DimensionPropertyCoupling coupling = new DimensionPropertyCoupling();",
            replacedBy = "DimensionPropertyCoupling coupling = new DimensionPropertyCoupling();"
                    + " coupling.galaxyGenConfig = dev.stannismod.stellurgy.universe.GalaxyGenConfig.nonProcedural();",
            fails = "no <galaxyGen> is the shipped procedural galaxy, not an empty one", on = "2026-10-17")
    @RedWitness(verdict = "knob for knob", member = "XMLPlanetLoader#readAllPlanets",
            at = "DimensionPropertyCoupling coupling = new DimensionPropertyCoupling();",
            replacedBy = "DimensionPropertyCoupling coupling = new DimensionPropertyCoupling();"
                    + " coupling.galaxyGenConfig = dev.stannismod.stellurgy.universe.GalaxyGenConfig.defaults()"
                    + ".withReservedGalaxies(java.util.Collections.singletonList("
                    + "dev.stannismod.stellurgy.universe.GalaxyKey.of(1L, 0L, 0L)));",
            fails = "and the shipped configuration, knob for knob", on = "2026-10-17")
    @Test
    public void aPackThatStatesNoGalaxyGenIsGivenTheShippedConfiguration() throws Exception {
        XMLPlanetLoader.DimensionPropertyCoupling read =
                load("no-galaxygen.xml", galaxy(star("Sol", "")));

        assertTrue("no <galaxyGen> is the shipped procedural galaxy, not an empty one",
                read.galaxyGenConfig.procedural);
        assertEquals("and the shipped configuration, knob for knob",
                GalaxyGenConfig.defaults().fingerprint(), read.galaxyGenConfig.fingerprint());
    }

    @RedWitness(member = "PlanetFileFormat#readGalaxyGen", at = "return nonProcedural(node);",
            replacedBy = "value = \"true\";",
            fails = "procedural=\"false\" must be read as a galaxy with nothing between its anchors", on = "2026-10-17")
    @Test
    public void proceduralFalseIsAGalaxyOfAuthoredAnchorsOnly() throws Exception {
        XMLPlanetLoader.DimensionPropertyCoupling read = load("opt-out.xml",
                galaxy("<galaxyGen procedural=\"false\"/>\n" + star("Sol", "")));

        assertFalse("procedural=\"false\" must be read as a galaxy with nothing between its anchors",
                read.galaxyGenConfig.procedural);
    }

    @RedWitness(verdict = "refused", member = "PlanetFileFormat#nonProcedural", at = "if (!knobs.isEmpty())",
            replacedBy = "if (Boolean.FALSE)",
            fails = "a density beside procedural=\"false\" tunes a population the pack asked not to have",
            on = "2026-10-19")
    @RedWitness(verdict = "the knob named", member = "PlanetFileFormat#nonProcedural",
            at = "setting; remove \" + knobs", replacedBy = "setting\"",
            fails = "the refusal must name the knob the pack must remove", on = "2026-10-17")
    @Test
    public void proceduralFalseBesideAKnobIsRefusedAndTheKnobNamed() throws Exception {
        try {
            load("opt-out-with-density.xml",
                    galaxy("<galaxyGen procedural=\"false\" density=\"0.4\"/>\n" + star("Sol", "")));
            fail("a density beside procedural=\"false\" tunes a population the pack asked not to have"
                    + " — it must be refused, not ignored");
        } catch (RuntimeException refused) {
            assertTrue("the refusal must name the knob the pack must remove: " + refused.getMessage(),
                    String.valueOf(refused.getMessage()).contains("density"));
        }
    }

    @RedWitness(verdict = "refused", member = "PlanetFileFormat#readGalaxyGen",
            at = "if (!\"true\".equalsIgnoreCase(value))", replacedBy = "if (Boolean.FALSE)",
            fails = "procedural=\"no\" is neither answer", on = "2026-10-19")
    @RedWitness(verdict = "the attribute named", member = "PlanetFileFormat#readGalaxyGen",
            at = "throw new RuntimeException(\"<galaxyGen procedural=\\\"\" + procedural + \"\\\">: procedural is \"",
            replacedBy = "throw new RuntimeException(\"value \" + value + \" is neither \"",
            fails = "the refusal must name the attribute", on = "2026-10-17")
    @Test
    public void aProceduralValueThatIsNotTrueOrFalseIsRefused() throws Exception {
        try {
            load("opt-out-misspelt.xml", galaxy("<galaxyGen procedural=\"no\"/>\n" + star("Sol", "")));
            fail("procedural=\"no\" is neither answer — reading it as either would be a guess");
        } catch (RuntimeException refused) {
            assertTrue("the refusal must name the attribute: " + refused.getMessage(),
                    String.valueOf(refused.getMessage()).contains("procedural"));
        }
    }

    // ---- the two halves of one <planet>: what a refusal consumes ----------------------------

    /**
     * INV-XML-08: a body the parse half refuses consumes no id. The refused body states no DIMID —
     * the region where the question lives, because a stated id is reserved by the pre-pass whatever
     * later happens to its body — and its fault is one the format law refuses at parse (an
     * {@code <atmosphere>} stated twice). The body after it states none either.
     *
     * <p>Acceptance, stated before the run: the id the later body receives from the star WITH the
     * refused body in the file equals the id it receives from the same star with the refused body
     * deleted. The contract is relative on purpose — the absolute id depends on the galaxy's offset
     * and on whatever Forge has registered, both identical across the two loads, which is exactly
     * what must cancel. Liveness, the twin the safety half needs: the later body loads in both files
     * and holds a real id, so an equal pair is two loaded bodies and not two refusals.</p>
     */
    @Pins("INV-XML-08")
    @RedWitness(member = "PlanetFileFormat#parsePlanet",
            at = "throw new IllegalArgumentException(\"planet '\" + decl.name + \"' states <\""
                    + " + ELEMENT_ATMOSPHERE + \"> twice\");",
            replacedBy = "decl.dimIdInvalid = true;",
            fails = "a body refused by its shape must consume no dimension id", on = "2026-12-21")
    @Test
    public void aBodyRefusedByItsShapeConsumesNoDimensionId() throws Exception {
        String twiceStated = "    <atmosphere><gas name=\"nitrogen\" ppm=\"900000\"/></atmosphere>\n";
        DimensionManager withTheRefused = freshGalaxy();
        XMLPlanetLoader.DimensionPropertyCoupling faulted = read("shape-refused.xml",
                anchorStar(unstatedBody("TwiceAir", twiceStated + twiceStated)
                        + unstatedBody("After", "")), withTheRefused);
        DimensionManager withoutIt = freshGalaxy();
        XMLPlanetLoader.DimensionPropertyCoupling bare = read("shape-refused-bare.xml",
                anchorStar(unstatedBody("After", "")), withoutIt);

        assertNull("ARRANGED: the twice-stated atmosphere must refuse its body — otherwise this "
                        + "experiment says nothing about what a REFUSAL consumes: " + bodyNames(faulted),
                bodyNamed(faulted, "TwiceAir"));
        DimensionProperties afterTheRefused = bodyNamed(faulted, "After");
        DimensionProperties afterNothing = bodyNamed(bare, "After");
        assertNotNull("LIVENESS: the body after the refused one must load from the same file: "
                + bodyNames(faulted), afterTheRefused);
        assertNotNull("LIVENESS: the same body must load from the file without the refused one: "
                + bodyNames(bare), afterNothing);
        assertTrue("LIVENESS: both ids must be real ids, not the refusal sentinel",
                afterTheRefused.getId() != Constants.INVALID_PLANET
                        && afterNothing.getId() != Constants.INVALID_PLANET);
        assertEquals("a body refused by its shape must consume no dimension id — the id the next body"
                        + " receives is the id it receives with the refused body absent: after the refusal "
                        + afterTheRefused.getId() + ", with it absent " + afterNothing.getId(),
                afterNothing.getId(), afterTheRefused.getId());
    }

    /**
     * INV-XML-09: a parent's shape fault refuses its whole subtree before any body in it claims an
     * id or marks itself known — a moon written AHEAD of the fault included, which is the position
     * where an element walk would have reached the moon first. The parent and its moon state no
     * DIMID; the moon marks itself known, because a known-mark is state a half-applied subtree would
     * leave in the galaxy the file is read into.
     *
     * <p>Acceptance, stated before the run: from the faulted file the galaxy's initially-known set
     * is exactly what the bare file leaves it (the overworld's 0, nothing more), and the id the body
     * after the subtree receives is the id it receives with the subtree absent — both relative, both
     * cancelling the manager's construction the same way. Liveness: a top-level body marking itself
     * known loads and IS marked, so an empty gain is the fault at work, not a mark that never lands.
     * The moon's own loadability under a healthy parent is not this tier's to show — linking a moon
     * to its parent resolves the parent's star through the side's manager (MECH-XML-01's one
     * exception), which a fast tier has none of — and is pinned booted by
     * {@code PlanetDefsAuthoringTest#aNestedPlanetIsMadeAChildOfTheBodyItIsWrittenInside}. The
     * known-set verdict is green by construction for a parse-phase fault — nothing of the subtree
     * is written — and since INV-XML-10's release law began cleaning even deferred refusals, no
     * single sabotage reddens it here: its red side, a mark surviving a refusal, is witnessed on
     * INV-XML-10's pin, against the clearing itself.</p>
     */
    @Pins("INV-XML-09")
    @RedWitness(verdict = "claims an id", member = "PlanetFileFormat#parsePlanet",
            at = "throw new IllegalArgumentException(\"planet '\" + decl.name + \"' lists a <\""
                    + " + ELEMENT_GAS + \"> of its own; what can be harvested is what its air holds, so\""
                    + " + \" state the gas inside <\" + ELEMENT_ATMOSPHERE + \"> instead\");",
            replacedBy = "decl.dimIdInvalid = true;",
            fails = "a parent's shape fault must refuse its subtree before any body in it claims an id",
            on = "2026-12-21")
    @Test
    public void aShapeFaultAfterTheMoonRefusesTheMoonBeforeItClaims() throws Exception {
        String moonAheadOfTheFault = unstatedBody("Led", "    <isKnown>true</isKnown>\n");
        DimensionManager markedGalaxy = freshGalaxy();
        XMLPlanetLoader.DimensionPropertyCoupling marked = read("moon-marked.xml",
                anchorStar(unstatedBody("Marked", "    <isKnown>true</isKnown>\n")
                        + unstatedBody("After", "")), markedGalaxy);
        DimensionManager faultedGalaxy = freshGalaxy();
        XMLPlanetLoader.DimensionPropertyCoupling faulted = read("moon-faulted.xml",
                anchorStar(unstatedBody("Carrier", moonAheadOfTheFault
                        + "    <gas>hydrogen</gas>\n") + unstatedBody("After", "")), faultedGalaxy);
        DimensionManager bareGalaxy = freshGalaxy();
        XMLPlanetLoader.DimensionPropertyCoupling bare = read("moon-bare.xml",
                anchorStar(unstatedBody("After", "")), bareGalaxy);

        DimensionProperties knownBody = bodyNamed(marked, "Marked");
        assertNotNull("LIVENESS: a body that is not refused must load: " + bodyNames(marked),
                knownBody);
        assertTrue("LIVENESS: a body that loads marks itself known — the mark the faulted load must"
                        + " not leave: known=" + markedGalaxy.getInitiallyKnownPlanets(),
                markedGalaxy.getInitiallyKnownPlanets().contains(knownBody.getId()));
        assertNull("ARRANGED: the parent's fault must refuse the parent: " + bodyNames(faulted),
                bodyNamed(faulted, "Carrier"));
        assertNull("ARRANGED: and refuse its moon with it, though the moon is written ahead of the "
                + "fault and is itself well-formed: " + bodyNames(faulted), bodyNamed(faulted, "Led"));
        assertNotNull("LIVENESS: the body after the subtree must load from the faulted file: "
                + bodyNames(faulted), bodyNamed(faulted, "After"));

        assertEquals("a parent's shape fault must refuse its subtree before any body in it marks "
                        + "itself known — the galaxy's initially-known set gains nothing from the subtree:"
                        + " with the fault " + faultedGalaxy.getInitiallyKnownPlanets() + ", without it "
                        + bareGalaxy.getInitiallyKnownPlanets(),
                bareGalaxy.getInitiallyKnownPlanets(), faultedGalaxy.getInitiallyKnownPlanets());
        assertEquals("a parent's shape fault must refuse its subtree before any body in it claims an "
                        + "id — the id the next body receives is the id it receives with the subtree absent: "
                        + "after the fault " + bodyNamed(faulted, "After").getId() + ", with it absent "
                        + bodyNamed(bare, "After").getId(),
                bodyNamed(bare, "After").getId(), bodyNamed(faulted, "After").getId());
    }

    /**
     * INV-XML-10: the per-planet guard's refusal releases every initially-known mark the refused
     * definition's subtree wrote — the body's own and its already-applied children's. The fixture
     * is the measured shape of the ruled defect: a parent that marks itself and carries a marked
     * moon, refused once both marks are written (the parent states no bulk, so its walk closes on
     * a refusal — the sizeless throw in a booted tier, the moon-link ask for a side manager in
     * this one; the guard's release is the same decision under either trigger).
     *
     * <p>Acceptance, stated before the run: the faulted file leaves the galaxy's initially-known
     * set exactly what the bare file leaves it — the overworld's 0, nothing more. Liveness: a
     * top-level body marking itself known loads and IS marked, so an equal pair is two marks
     * released, not a mark that never lands. The moon's own loadability under a healthy parent is
     * not this tier's to show (MECH-XML-01's one exception) and is pinned booted by
     * {@code PlanetDefsAuthoringTest#aNestedPlanetIsMadeAChildOfTheBodyItIsWrittenInside}.</p>
     */
    @Pins("INV-XML-10")
    @RedWitness(member = "XMLPlanetLoader#readAllPlanets",
            at = "into.getInitiallyKnownPlanets().removeAll(markedKnownIds);",
            replacedBy = ";",
            fails = "a definition the guard refuses releases the known marks its subtree wrote",
            on = "2026-12-21")
    @Test
    public void aRefusedDefinitionReleasesTheKnownMarksItWrote() throws Exception {
        String markedMoon = unstatedBody("Led", "    <isKnown>true</isKnown>\n");
        DimensionManager markedGalaxy = freshGalaxy();
        XMLPlanetLoader.DimensionPropertyCoupling marked = read("release-marked.xml",
                anchorStar(unstatedBody("Marked", "    <isKnown>true</isKnown>\n")), markedGalaxy);
        DimensionManager faultedGalaxy = freshGalaxy();
        XMLPlanetLoader.DimensionPropertyCoupling faulted = read("release-faulted.xml",
                anchorStar("  <planet name=\"Carrier\">\n"
                        + "    <isKnown>true</isKnown>\n"
                        + markedMoon
                        + "  </planet>\n"
                        + unstatedBody("After", "")), faultedGalaxy);
        DimensionManager bareGalaxy = freshGalaxy();
        XMLPlanetLoader.DimensionPropertyCoupling bare = read("release-bare.xml",
                anchorStar(unstatedBody("After", "")), bareGalaxy);

        DimensionProperties markedBody = bodyNamed(marked, "Marked");
        assertNotNull("LIVENESS: a body whose definition is not refused must load: "
                + bodyNames(marked), markedBody);
        assertTrue("LIVENESS: a body that loads marks itself known — the mark the refused "
                        + "definition's subtree must have written and its refusal must release: known="
                        + markedGalaxy.getInitiallyKnownPlanets(),
                markedGalaxy.getInitiallyKnownPlanets().contains(markedBody.getId()));
        assertNull("ARRANGED: the parent must be refused with its whole subtree: "
                + bodyNames(faulted), bodyNamed(faulted, "Carrier"));
        assertNull("ARRANGED: and its marked moon must be discarded with it, though the moon "
                + "itself states bulk: " + bodyNames(faulted), bodyNamed(faulted, "Led"));
        assertNotNull("LIVENESS: the body after the refused definition must load from the faulted "
                + "file: " + bodyNames(faulted), bodyNamed(faulted, "After"));

        assertEquals("a definition the guard refuses releases the known marks its subtree wrote — "
                        + "the galaxy's initially-known set gains nothing from the refused subtree: with "
                        + "the refusal " + faultedGalaxy.getInitiallyKnownPlanets() + ", without the "
                        + "subtree " + bareGalaxy.getInitiallyKnownPlanets(),
                bareGalaxy.getInitiallyKnownPlanets(), faultedGalaxy.getInitiallyKnownPlanets());
    }

    private XMLPlanetLoader.DimensionPropertyCoupling load(String name, String xml) throws Exception {
        File file = tempFolder.newFile(name);
        Files.write(file.toPath(), xml.getBytes(StandardCharsets.UTF_8));
        return new XMLPlanetLoader().loadPlanetsOrThrow(file,
                new dev.stannismod.stellurgy.dimension.DimensionManager(
                        new dev.stannismod.stellurgy.api.StellurgyConfiguration().minDimension));
    }

    // ---- helpers -------------------------------------------------------------

    /**
     * One load of the two-halves experiments: the file through the production loader into a galaxy
     * this test owns, the manager kept so what the load writes into it — its initially-known set —
     * can be read back. Each load gets a fresh manager built the same way, so no body of one load is
     * visible to another and the ids they hand a body are comparable.
     */
    private XMLPlanetLoader.DimensionPropertyCoupling read(String name, String star,
            DimensionManager into) throws Exception {
        File file = tempFolder.newFile(name);
        Files.write(file.toPath(), galaxy(star).getBytes(StandardCharsets.UTF_8));
        return new XMLPlanetLoader().loadPlanetsOrThrow(file, into);
    }

    /** A galaxy of the test's own, built the way the server builds its: from the shipped
     *  configuration's lowest id. */
    private static DimensionManager freshGalaxy() {
        return new DimensionManager(
                new dev.stannismod.stellurgy.api.StellurgyConfiguration().minDimension);
    }

    /**
     * The star every load of the two-halves experiments reads: authored bodies only, nothing
     * procedural asked of it, so every id in play is one an authored body takes or does not.
     */
    private static String anchorStar(String bodies) {
        return "<star name=\"Anchor\" temp=\"100\" x=\"0\" y=\"0\" size=\"1.0\""
                + " numPlanets=\"0\" numGasGiants=\"0\">\n" + bodies + "</star>\n";
    }

    /**
     * A body that states no DIMID — the region the refusal-consumption question lives in, for a
     * stated id is reserved by the pre-pass whatever later happens to its body. Bulk is stated so
     * the body would load but for the fault the experiment adds; {@code elements} is inserted after
     * the bulk, the position a fault-after-the-moon experiment writes its moon and fault into.
     */
    private static String unstatedBody(String name, String elements) {
        return "  <planet name=\"" + name + "\">\n"
                + "    <mass>1</mass>\n"
                + "    <radius>1</radius>\n"
                + elements
                + "  </planet>\n";
    }

    /**
     * The one body of a load carrying this name, or null when none does. More than one is a broken
     * fixture and fails loudly — a verdict must not read through a duplicate.
     */
    private static DimensionProperties bodyNamed(XMLPlanetLoader.DimensionPropertyCoupling read,
            String name) {
        DimensionProperties found = null;
        for (DimensionProperties body : read.dims) {
            if (name.equals(body.getName())) {
                if (found != null) {
                    throw new IllegalStateException("two bodies named " + name + " in one load");
                }
                found = body;
            }
        }
        return found;
    }

    /** Every body a load returned, as {@code name#id} — failure messages that name what loaded. */
    private static String bodyNames(XMLPlanetLoader.DimensionPropertyCoupling read) {
        StringBuilder names = new StringBuilder();
        for (DimensionProperties body : read.dims) {
            if (names.length() > 0) {
                names.append(", ");
            }
            names.append(body.getName()).append('#').append(body.getId());
        }
        return names.toString();
    }
}
