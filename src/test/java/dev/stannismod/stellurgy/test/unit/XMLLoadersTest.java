package dev.stannismod.stellurgy.test.unit;

import dev.stannismod.stellurgy.dimension.DimensionManager;
import dev.stannismod.stellurgy.libvulpes.util.HashedBlockPosition;
import dev.stannismod.stellurgy.libvulpes.util.SingleEntry;
import dev.stannismod.stellurgy.test.MinecraftBootstrap;
import dev.stannismod.stellurgy.test.contract.Pins;
import dev.stannismod.stellurgy.test.contract.RedWitness;
import dev.stannismod.stellurgy.util.OreGenProperties;
import dev.stannismod.stellurgy.util.XMLAsteroidLoader;
import dev.stannismod.stellurgy.util.XMLOreLoader;
import dev.stannismod.stellurgy.util.XMLPlanetLoader;
import net.minecraft.init.Blocks;
import net.minecraft.item.Item;
import net.minecraft.item.ItemStack;
import org.junit.BeforeClass;
import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;
import org.w3c.dom.Element;

import javax.xml.parsers.DocumentBuilderFactory;
import java.io.ByteArrayInputStream;
import java.io.File;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.List;

import static dev.stannismod.stellurgy.test.ArrangementFailure.requireArranged;
import static org.junit.Assert.*;

/**
 * The pack-author-facing rules of the XML loaders (util-core/xml-loaders): INV-XML-02, -03, -04, -06.
 *
 * <p>Each file is written by the test as a pack author would write it and handed to the loader's own
 * file entry. What these do NOT see: what a loaded galaxy, ore table or asteroid list then does in a
 * running world — the server tier's — and the loaders' reports to the log.</p>
 */
public class XMLLoadersTest {

    @Rule
    public TemporaryFolder folder = new TemporaryFolder();

    @BeforeClass
    public static void vanillaRegistries() {
        MinecraftBootstrap.ensure();
    }

    /**
     * INV-XML-02: a planet file with no {@code <galaxy>} is refused, by name — a pack author is told
     * the element is missing, not handed a stack trace from somewhere past it. The control is the
     * same loader on a file that HAS a galaxy: whatever it does then, it does not say that one is
     * missing.
     */
    @Test
    @Pins("INV-XML-02")
    @RedWitness(member = "XMLPlanetLoader#readAllPlanets",
            at = "galaxyNodes.getLength() == 0",
            replacedBy = "Boolean.FALSE",
            fails = "INV-XML-02: a planet file without <galaxy>",
            on = "2026-10-21")
    public void aPlanetFileWithoutAGalaxyIsRefusedByName() throws Exception {
        XMLPlanetLoader withoutGalaxy = new XMLPlanetLoader();
        requireArranged("the file must parse as XML for the galaxy rule to be the one that decides",
                withoutGalaxy.loadFile(written("<planets><star name=\"Sol\"/></planets>")));

        String refusal = refusalOf(withoutGalaxy);
        assertTrue("INV-XML-02: a planet file without <galaxy> must be refused naming the element, got: " + refusal,
                refusal.contains("<galaxy>"));

        XMLPlanetLoader withGalaxy = new XMLPlanetLoader();
        requireArranged("the control file must parse as XML", withGalaxy.loadFile(written("<galaxy></galaxy>")));
        String controlRefusal = refusalOf(withGalaxy);
        assertFalse("INV-XML-02: a file that has a <galaxy> must not be refused for lacking one, got: " + controlRefusal,
                controlRefusal.contains("<galaxy>"));
    }

    /** The message of what {@code readAllPlanets} threw, or {@code "<nothing thrown>"} if it returned. */
    private static String refusalOf(XMLPlanetLoader loader) {
        try {
            loader.readAllPlanets(new DimensionManager(0));
            return "<nothing thrown>";
        } catch (RuntimeException thrown) {
            return thrown.getMessage() == null ? thrown.getClass().getName() : thrown.getMessage();
        }
    }

    /**
     * INV-XML-03: an {@code <oreGen>} that states neither {@code pressure} nor {@code temp} is skipped;
     * one that states either is kept, keyed by what it stated. All three carry the same valid ore, so
     * the only thing that differs is the condition the clause is about.
     */
    @Test
    @Pins("INV-XML-03")
    @RedWitness(member = "XMLOreLoader#loadPropertyFile",
            at = "pressure == -1 && temp == -1",
            replacedBy = "Boolean.FALSE",
            fails = "INV-XML-03: an <oreGen> stating neither",
            on = "2026-10-21")
    public void anOreGenStatingNeitherPressureNorTempIsSkipped() throws Exception {
        String ore = "<ore block=\"minecraft:iron_ore\" minHeight=\"10\" maxHeight=\"40\" clumpSize=\"8\" chancePerChunk=\"4\"/>";
        XMLOreLoader loader = new XMLOreLoader();
        requireArranged("the ore file must parse as XML", loader.loadFile(written("<oreconfig>"
                + "<oreGen pressure=\"1\">" + ore + "</oreGen>"
                + "<oreGen temp=\"2\">" + ore + "</oreGen>"
                + "<oreGen>" + ore + "</oreGen>"
                + "</oreconfig>")));

        List<SingleEntry<HashedBlockPosition, OreGenProperties>> mapping = loader.loadPropertyFile();

        boolean pressureKept = false;
        boolean tempKept = false;
        for (SingleEntry<HashedBlockPosition, OreGenProperties> entry : mapping) {
            HashedBlockPosition key = entry.getKey();
            assertFalse("INV-XML-03: an <oreGen> stating neither pressure nor temp was kept: (" + key.x + ", " + key.y + ")",
                    key.x == -1 && key.y == -1);
            pressureKept |= key.x == 1 && key.y == -1;
            tempKept |= key.x == -1 && key.y == 2;
        }
        assertTrue("INV-XML-03: an <oreGen> stating only pressure must be kept", pressureKept);
        assertTrue("INV-XML-03: an <oreGen> stating only temp must be kept", tempKept);
    }

    /** The law's lower bound on an ore entry's heights: [1, the world's build ceiling]. Unit: block
     * heights. Source: INV-XML-04, the ore loader's own clamp. */
    private static final int MIN_ORE_HEIGHT = 1;

    /** Floor on how many rows of each malformed height class the scenario authors: enough that the
     * clamp law below cannot pass on one lucky row. Count in ore entries. Source: this scenario's
     * own authoring (the written array below). */
    private static final int MIN_ROWS_PER_MALFORMED_CLASS = 2;

    /** The wool metadata both stack forms author. Count in item metadata. Source: the two authoring
     * strings of the asteroid scenario below. */
    private static final int AUTHORED_WOOL_META = 3;

    /**
     * INV-XML-04: whatever heights a pack author writes on an {@code <ore>}, the entry the loader makes
     * has both inside the world's block range [1, 255] (y 0 is the bedrock floor, 255 the top block of a
     * 256-high world) and {@code minHeight <= maxHeight}. The pairs visit each way a pair can be wrong:
     * a bound above the world, a bound below it, the two bounds swapped, and both wrong at once; the
     * first pair is in range and ordered, and must load as written (the loader repairs, it does not
     * invent).
     */
    @Test
    @Pins("INV-XML-04")
    @RedWitness(verdict = "in range",
            member = "XMLOreLoader#loadOre",
            at = "minHeight = MathHelper.clamp(Integer.parseInt(node.getTextContent()), 1, 0xFF);",
            replacedBy = "minHeight = Math.max(Integer.parseInt(node.getTextContent()), 1);",
            fails = "INV-XML-04: an ore entry's heights must lie in [1, 255]",
            on = "2026-10-21")
    @RedWitness(verdict = "ordered",
            member = "XMLOreLoader#loadOre",
            at = "maxHeight = MathHelper.clamp(Integer.parseInt(node.getTextContent()), minHeight, 0xFF);",
            replacedBy = "maxHeight = MathHelper.clamp(Integer.parseInt(node.getTextContent()), 1, 0xFF);",
            fails = "INV-XML-04: an ore entry's minHeight must not exceed its maxHeight",
            on = "2026-10-21")
    public void anOreEntrysHeightsAreInsideTheWorldAndOrdered() throws Exception {
        int[][] written = {{10, 40}, {1000, 1000}, {0, -5}, {300, 20}, {-50, 400}, {200, 100}};
        StringBuilder xml = new StringBuilder("<oreGen pressure=\"1\">");
        for (int[] pair : written) {
            xml.append("<ore block=\"minecraft:iron_ore\" minHeight=\"").append(pair[0])
                    .append("\" maxHeight=\"").append(pair[1]).append("\" clumpSize=\"8\" chancePerChunk=\"4\"/>");
        }
        xml.append("</oreGen>");
        Element oreGen = DocumentBuilderFactory.newInstance().newDocumentBuilder()
                .parse(new ByteArrayInputStream(xml.toString().getBytes(StandardCharsets.UTF_8)))
                .getDocumentElement();

        OreGenProperties loaded = XMLOreLoader.loadOre(oreGen);

        requireArranged("every <ore> must load, one entry per pair written",
                loaded != null && loaded.getOreEntries().size() == written.length);
        int aboveTheWorld = 0;
        int belowTheWorld = 0;
        int swapped = 0;
        for (int[] pair : written) {
            aboveTheWorld += (pair[0] > dev.stannismod.stellurgy.space.TerrainHeightFinder.MAX_BUILD_Y
                    || pair[1] > dev.stannismod.stellurgy.space.TerrainHeightFinder.MAX_BUILD_Y) ? 1 : 0;
            belowTheWorld += (pair[0] < MIN_ORE_HEIGHT || pair[1] < MIN_ORE_HEIGHT) ? 1 : 0;
            swapped += pair[0] > pair[1] ? 1 : 0;
        }
        requireArranged("pairs above the world, below it and swapped were all written: " + aboveTheWorld + ", "
                + belowTheWorld + ", " + swapped, aboveTheWorld >= MIN_ROWS_PER_MALFORMED_CLASS
                && belowTheWorld >= MIN_ROWS_PER_MALFORMED_CLASS && swapped >= MIN_ROWS_PER_MALFORMED_CLASS);

        for (int i = 0; i < written.length; i++) {
            OreGenProperties.OreEntry entry = loaded.getOreEntries().get(i);
            String pair = "written " + written[i][0] + ".." + written[i][1] + ", loaded "
                    + entry.getMinHeight() + ".." + entry.getMaxHeight();
            assertTrue("INV-XML-04: an ore entry's heights must lie in [1, 255]: " + pair,
                    entry.getMinHeight() >= MIN_ORE_HEIGHT
                            && entry.getMinHeight() <= dev.stannismod.stellurgy.space.TerrainHeightFinder.MAX_BUILD_Y
                            && entry.getMaxHeight() >= MIN_ORE_HEIGHT
                            && entry.getMaxHeight() <= dev.stannismod.stellurgy.space.TerrainHeightFinder.MAX_BUILD_Y);
            assertTrue("INV-XML-04: an ore entry's minHeight must not exceed its maxHeight: " + pair,
                    entry.getMinHeight() <= entry.getMaxHeight());
        }
        OreGenProperties.OreEntry inRange = loaded.getOreEntries().get(0);
        assertEquals("INV-XML-04: an ore written in range and in order must load as written (min)",
                written[0][0], inRange.getMinHeight());
        assertEquals("INV-XML-04: an ore written in range and in order must load as written (max)",
                written[0][1], inRange.getMaxHeight());
    }

    /**
     * INV-XML-06: an asteroid stack is written {@code name;meta} or, the older form, {@code name meta};
     * both give the same stack. The expected stack is the vanilla block the name denotes at the meta
     * written — wool, whose meta is its colour, so a meta that was dropped reads as a different stack.
     */
    @Test
    @Pins("INV-XML-06")
    @RedWitness(verdict = "the older space form",
            member = "XMLAsteroidLoader#getStack",
            at = "text.contains(\";\") ? text.split(\";\") : text.split(\" \")",
            replacedBy = "text.split(\";\")",
            fails = "INV-XML-06: the older form",
            on = "2026-10-21")
    @RedWitness(verdict = "the semicolon form",
            member = "XMLAsteroidLoader#getStack",
            at = "text.contains(\";\") ? text.split(\";\") : text.split(\" \")",
            replacedBy = "text.split(\" \")",
            fails = "INV-XML-06: the semicolon form",
            on = "2026-10-21")
    public void anAsteroidStackReadsTheSameInEitherForm() {
        Item wool = Item.getItemFromBlock(Blocks.WOOL);

        ItemStack semicolon = XMLAsteroidLoader.getStack("minecraft:wool;" + AUTHORED_WOOL_META);
        assertTrue("INV-XML-06: the semicolon form must give wool of meta " + AUTHORED_WOOL_META + ", got " + semicolon,
                semicolon.getItem() == wool && semicolon.getMetadata() == AUTHORED_WOOL_META);

        ItemStack older = XMLAsteroidLoader.getStack("minecraft:wool " + AUTHORED_WOOL_META);
        assertTrue("INV-XML-06: the older form must give wool of meta " + AUTHORED_WOOL_META + ", got " + older,
                older.getItem() == wool && older.getMetadata() == AUTHORED_WOOL_META);
    }

    private File written(String xml) throws Exception {
        File file = folder.newFile();
        Files.write(file.toPath(), xml.getBytes(StandardCharsets.UTF_8));
        return file;
    }
}
