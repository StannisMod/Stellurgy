package dev.stannismod.stellurgy.test.unit;

import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import dev.stannismod.stellurgy.util.WeightTables;
import dev.stannismod.stellurgy.test.contract.Pins;
import dev.stannismod.stellurgy.test.contract.RedWitness;
import dev.stannismod.stellurgy.test.contract.Regions;
import org.junit.Test;

import java.io.File;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertTrue;

/**
 * The mass and propellant tables asked by NAME — the pure half of the mass model. Everything the
 * shell resolves a Fluid, an ItemStack or a Block into, these rows answer for a string, so the
 * table's own contract (the seeded rows, the pair validity, the fallback tier's value, the codec's
 * round-trip and schema refusal) is pinned here without a single Minecraft object.
 */
public class WeightTablesTest {

    /**
     * The seeded table answers by name: hydrazine's row carries its density, its molar mass and the
     * exhaust velocity it burns alone at; hydrogen's carries no monopropellant figure, because it
     * burns in pairs and through cores, not alone; hydrogen and oxygen burn together at the pair
     * row's figures, the halves swapped are a pair the table does not list, and a name with no row
     * answers nothing.
     */
    @Pins({"MECH-WGT-03", "STAT-32"})
    @RedWitness(member = "WeightTables#defaultFluids", at = "2206.0", replacedBy = "0.0",
            fails = "hydrazine's row says what it burns alone at", on = "2026-12-14")
    @Test
    public void theSeededRowsAnswerByFluidName() {
        WeightTables tables = WeightTables.fromJson("{}");
        assertTrue("hydrazine has a row", tables.rowDensityOf("hydrazine").isPresent());
        assertEquals("hydrazine's density, kg/m3", 1021.0, tables.rowDensityOf("hydrazine").getAsDouble(), 0);
        assertEquals("hydrazine's molar mass, g/mol", 32.045, tables.molarMassOf("hydrazine").getAsDouble(), 0);
        assertTrue("hydrazine's row says what it burns alone at",
                tables.monopropellantExhaustVelocityOf("hydrazine").isPresent());
        assertEquals("hydrazine's monopropellant exhaust velocity, m/s", 2206.0,
                tables.monopropellantExhaustVelocityOf("hydrazine").getAsDouble(), 0);
        assertEquals("hydrogen's density, kg/m3", 70.8, tables.rowDensityOf("hydrogen").getAsDouble(), 0);
        assertFalse("hydrogen burns in pairs and cores, not alone",
                tables.monopropellantExhaustVelocityOf("hydrogen").isPresent());
        assertTrue("hydrogen and oxygen burn together", tables.pairOf("hydrogen", "oxygen").isPresent());
        assertEquals("the pair row's exhaust velocity, m/s", 4436.0,
                tables.pairOf("hydrogen", "oxygen").get().exhaustVelocity, 0);
        assertEquals("the pair row's mixture ratio, O/F by mass", 6.03,
                tables.pairOf("hydrogen", "oxygen").get().mixtureRatio, 0);
        assertFalse("the halves swapped are another pair the table does not list",
                tables.pairOf("oxygen", "hydrogen").isPresent());
        assertFalse("a fuel the table does not know has no pair",
                tables.pairOf("kerosene", "oxygen").isPresent());
    }

    /**
     * A pair burns only on a row that carries real figures: one written with a non-positive mixture
     * ratio is not a pair, exactly as a pair the table does not list at all is not — a pair with no
     * valid row never flies on a guessed exhaust velocity.
     */
    @Pins("STAT-32")
    @RedWitness(member = "WeightTables#pairOf(String,String)", at = "row.mixtureRatio > 0",
            replacedBy = "Boolean.TRUE", fails = "a zero mixture ratio is not a pair", on = "2026-12-14")
    @Test
    public void aPairRowWithNonPositiveFiguresIsNotAPair() {
        WeightTables tables = WeightTables.fromJson("{\"formatVersion\":3,\"propellantPairs\":"
                + "[{\"fuel\":\"kerosene\",\"oxidizer\":\"oxygen\",\"exhaustVelocity\":3100.0,\"mixtureRatio\":0}]}");
        assertFalse("a zero mixture ratio is not a pair",
                tables.pairOf("kerosene", "oxygen").isPresent());
    }

    /**
     * INV-WGT-09's tiers, asked of the table alone: a name its row answers is answered by the row;
     * a name with no row answers nothing HERE — the density is then the Minecraft-facing half's
     * question (Forge's, else the fallback) — and the fallback the whole chain bottoms out at is
     * the table's own, the seeded 998 kg/m³ unless the file names another.
     */
    @Pins("INV-WGT-09")
    @Regions(of = "INV-WGT-09", value = {"row", "fallback"})
    @RedWitness(member = "WeightTables#seedDefaults", at = "fluidFallbackDensity = DEFAULT_FLUID_FALLBACK_DENSITY;",
            replacedBy = "fluidFallbackDensity = 42.5;", fails = "the seeded fallback is liquid water, 998 kg/m3", on = "2026-12-14")
    @Test
    public void aNameWithNoRowIsLeftToTheFallbackDensityTheFileNames() {
        WeightTables seeded = WeightTables.fromJson("{}");
        assertTrue("a row answers its own name", seeded.rowDensityOf("water").isPresent());
        assertFalse("a name with no row answers nothing here", seeded.rowDensityOf("unobtainium").isPresent());
        assertEquals("the seeded fallback is liquid water, 998 kg/m3", 998.0, seeded.fluidFallbackDensity(), 0);
        WeightTables told = WeightTables.fromJson("{\"formatVersion\":3,\"fluidFallbackDensity\":42.5}");
        assertEquals("the file names its own fallback", 42.5, told.fluidFallbackDensity(), 0);
    }

    /**
     * The pure codec round-trips its own output: tables read from a file's rows, written with
     * toJson() and read back with fromJson(), answer exactly as before — the fluid and pair columns
     * a pack writes are the columns it gets back, which is what makes a hand-tuned file survive a
     * save.
     */
    @Pins("MECH-WGT-05")
    @RedWitness(member = "WeightTables#toJson", at = "json.add(\"fluids\", gson.toJsonTree(fluids));",
            replacedBy = "", fails = "the custom row survives its own round trip", on = "2026-12-14")
    @Test
    public void theFluidColumnsSurviveARoundTripThroughThePureCodec() {
        String file = "{\"formatVersion\":3,\"fluids\":{\"unobtainium\":{\"density\":5000.0}},"
                + "\"propellantPairs\":[{\"fuel\":\"kerosene\",\"oxidizer\":\"oxygen\","
                + "\"exhaustVelocity\":3100.0,\"mixtureRatio\":2.4}]}";
        WeightTables first = WeightTables.fromJson(file);
        assertTrue("the file's own fluid row answers before the round trip",
                first.rowDensityOf("unobtainium").isPresent());
        WeightTables again = WeightTables.fromJson(first.toJson());
        assertTrue("the custom row survives its own round trip",
                again.rowDensityOf("unobtainium").isPresent());
        assertEquals("the custom row's density survives", 5000.0,
                again.rowDensityOf("unobtainium").getAsDouble(), 0);
        assertTrue("the custom pair survives its own round trip", again.pairOf("kerosene", "oxygen").isPresent());
        assertEquals("the custom pair's exhaust velocity survives", 3100.0,
                again.pairOf("kerosene", "oxygen").get().exhaustVelocity, 0);
    }

    /**
     * A file written against another schema is refused whole: its rows are not read and the
     * defaults are seeded, because the older file's numbers mean something else than what a row
     * means here.
     */
    @Pins("MECH-WGT-06")
    @RedWitness(member = "WeightTables#read", at = "root.get(\"formatVersion\").getAsInt() != FORMAT_VERSION",
            replacedBy = "Boolean.FALSE", fails = "a v2 file's rows are not read", on = "2026-12-14")
    @Test
    public void aFileFromAnotherSchemaIsRefusedWhole() {
        WeightTables tables = WeightTables.fromJson(
                "{\"formatVersion\":2,\"fluids\":{\"unobtainium\":{\"density\":5000.0}}}");
        assertFalse("a v2 file's rows are not read", tables.rowDensityOf("unobtainium").isPresent());
        assertTrue("the defaults are seeded instead", tables.rowDensityOf("water").isPresent());
    }

    // ---- INV-WGT-12: the declared reaction recipes conserve mass and moles -----------------

    /**
     * One declared stream of a reaction recipe: a fluid the seeded rows know, and the whole
     * millibucket amount the recipe declares for it.
     */
    private static final class Stream {
        final String fluid;
        final int millibuckets;
        Stream(String fluid, int millibuckets) {
            this.fluid = fluid;
            this.millibuckets = millibuckets;
        }
    }

    /**
     * INV-WGT-12's electrolysis region. The shipped water-splitting declaration is read from its
     * asset and judged against the seeded rows both ways INV-WGT-09 weighs: the kilograms going
     * in equal the kilograms coming out, and the ruled chemistry's mole relations hold — H2 moles
     * equal H2O moles, O2 moles equal half of them — each within the half-millibucket rounding a
     * whole-number declaration carries. The stream identities are asserted first because the
     * mole relations are meaningless for any other pairing: a declaration that swapped or renamed
     * a stream is a different reaction.
     */
    @Pins("INV-WGT-12")
    @Regions(of = "INV-WGT-12", value = {"electrolysis"})
    @RedWitness(member = "assets/stellurgy/recipes/hydrogenoxygen.json#fluidresults.0.amount",
            note = "raised the declared hydrogen output from 1578 to 2578 mB, the mass-creating shape this recipe shipped with before the stoichiometric repair",
            fails = "electrolysis creates or destroys mass: 998.0 kg in against 1069.0794 kg out, whole-millibucket rounding bound 1.1049 kg",
            on = "2026-12-26")
    @RedWitness(member = "assets/stellurgy/recipes/hydrogenoxygen.json#fluidresults",
            note = "rebalanced the outputs to 1570 mB hydrogen and 778 mB oxygen, a pairing whose mass balance still holds but which is not the reaction's stoichiometry",
            fails = "electrolysis breaks its mole relation (H2 moles equal H2O moles): 55.136904761904766 kmol against 55.39827921176797, whole-millibucket rounding bound 0.045258663415407796 kmol",
            on = "2026-12-26")
    @Test
    public void electrolysisConservesMassAndMoles() throws IOException {
        JsonObject recipe = readRecipeAsset("hydrogenoxygen.json");
        List<Stream> ins = streamsOf(recipe, "fluidingredients");
        List<Stream> outs = streamsOf(recipe, "fluidresults");
        assertEquals("electrolysis takes water and only water",
                Collections.singletonList("water"), names(ins));
        assertEquals("electrolysis yields hydrogen then oxygen",
                Arrays.asList("hydrogen", "oxygen"), names(outs));
        WeightTables tables = WeightTables.fromJson("{}"); // the seeded rows, no file of their own
        assertMassConserved("electrolysis", tables, ins, outs);
        assertMolesRelate("electrolysis", "H2 moles equal H2O moles", tables,
                outs.get(0), ins.get(0), 1.0);
        assertMolesRelate("electrolysis", "O2 moles equal half the H2O moles", tables,
                outs.get(1), ins.get(0), 0.5);
    }

    /**
     * INV-WGT-12's hydrazine-synthesis region, judged the same way: kilograms in equal kilograms
     * out, and the ruled chemistry's mole relations hold — N2H4 moles equal N2 moles, H2 moles
     * equal twice the N2H4 moles. The nitrogen input is the half the old declaration lacked: a
     * hydrazine recipe whose inputs carry no nitrogen cannot satisfy the N relation at any
     * amounts.
     */
    @Pins("INV-WGT-12")
    @Regions(of = "INV-WGT-12", value = {"hydrazine synthesis"})
    @RedWitness(member = "assets/stellurgy/recipes/hydrazine.json#fluidresults.0.amount",
            note = "raised the declared hydrazine output from 905 to 1095 mB, conjuring about 194 kg of product per batch the inputs never carried",
            fails = "hydrazine synthesis creates or destroys mass: 924.3244 kg in against 1117.995 kg out, whole-millibucket rounding bound 0.9499 kg",
            on = "2026-12-26")
    @RedWitness(member = "assets/stellurgy/recipes/hydrazine.json#fluidingredients.0.amount",
            note = "shifted the inputs to 1001 mB nitrogen and 1632 mB hydrogen, a pairing whose mass balance still holds but whose nitrogen exceeds what the product's N accounts for",
            fails = "hydrazine synthesis breaks its mole relation (N2H4 moles equal N2 moles): 28.83460758308628 kmol against 28.871564217891056, whole-millibucket rounding bound 0.03035208316979196 kmol",
            on = "2026-12-26")
    @RedWitness(member = "assets/stellurgy/recipes/hydrazine.json#fluidingredients.1.amount",
            note = "shifted the inputs to 999 mB nitrogen and 1654 mB hydrogen, where mass still balances and the N relation still holds but the hydrogen exceeds twice the product's H",
            fails = "hydrazine synthesis breaks its mole relation (H2 moles equal twice the N2H4 moles): 58.08690476190476 kmol against 57.66921516617256, whole-millibucket rounding bound 0.04942096865271307 kmol",
            on = "2026-12-26")
    @Test
    public void hydrazineSynthesisConservesMassAndMoles() throws IOException {
        JsonObject recipe = readRecipeAsset("hydrazine.json");
        List<Stream> ins = streamsOf(recipe, "fluidingredients");
        List<Stream> outs = streamsOf(recipe, "fluidresults");
        assertEquals("hydrazine synthesis takes nitrogen then hydrogen",
                Arrays.asList("nitrogen", "hydrogen"), names(ins));
        assertEquals("hydrazine synthesis yields hydrazine and only hydrazine",
                Collections.singletonList("hydrazine"), names(outs));
        WeightTables tables = WeightTables.fromJson("{}"); // the seeded rows, no file of their own
        assertMassConserved("hydrazine synthesis", tables, ins, outs);
        assertMolesRelate("hydrazine synthesis", "N2H4 moles equal N2 moles", tables,
                outs.get(0), ins.get(0), 1.0);
        assertMolesRelate("hydrazine synthesis", "H2 moles equal twice the N2H4 moles", tables,
                ins.get(1), outs.get(0), 2.0);
    }

    /** The recipe asset as it ships, read from the repository's own resources tree. */
    private static JsonObject readRecipeAsset(String fileName) throws IOException {
        File dir = new File(System.getProperty("user.dir", ".")).getCanonicalFile();
        while (dir != null
                && !(new File(dir, "build.gradle").isFile()
                && new File(dir, "src/main/resources").isDirectory())) {
            dir = dir.getParentFile();
        }
        assertNotNull("repository root (build.gradle beside src/main/resources) not found from "
                + System.getProperty("user.dir"), dir);
        Path file = dir.toPath()
                .resolve("src/main/resources/assets/stellurgy/recipes").resolve(fileName);
        assertTrue("the shipped recipe asset is missing: " + fileName, Files.isRegularFile(file));
        return new JsonParser()
                .parse(new String(Files.readAllBytes(file), StandardCharsets.UTF_8))
                .getAsJsonObject();
    }

    /** The declared streams of one side of a recipe, in declaration order. */
    private static List<Stream> streamsOf(JsonObject recipe, String field) {
        List<Stream> out = new ArrayList<>();
        for (JsonElement element : recipe.getAsJsonArray(field)) {
            JsonObject stream = element.getAsJsonObject();
            out.add(new Stream(stream.get("fluid").getAsString(),
                    stream.get("amount").getAsInt()));
        }
        return out;
    }

    private static List<String> names(List<Stream> streams) {
        List<String> out = new ArrayList<>();
        for (Stream s : streams) {
            out.add(s.fluid);
        }
        return out;
    }

    /**
     * INV-WGT-12's mass half: the kilograms the rows assign to the declared inputs equal those of
     * the outputs, within the half-millibucket rounding each whole-number stream declaration
     * carries — every declared amount is the nearest whole millibucket to the reaction's true
     * value, so each stream may sit half a millibucket off either way.
     */
    private static void assertMassConserved(String reaction, WeightTables tables,
                                            List<Stream> ins, List<Stream> outs) {
        double kilogramsIn = 0.0;
        double kilogramsOut = 0.0;
        double roundingKilograms = 0.0;
        for (Stream s : ins) {
            kilogramsIn += kilograms(tables, s);
            roundingKilograms += halfMillibucketKilograms(tables, s);
        }
        for (Stream s : outs) {
            kilogramsOut += kilograms(tables, s);
            roundingKilograms += halfMillibucketKilograms(tables, s);
        }
        assertTrue(reaction + " creates or destroys mass: " + kilogramsIn + " kg in against "
                + kilogramsOut + " kg out, whole-millibucket rounding bound " + roundingKilograms
                + " kg", Math.abs(kilogramsIn - kilogramsOut) <= roundingKilograms);
    }

    /**
     * INV-WGT-12's mole half, one ruled relation at a time: the moles of {@code left} equal
     * {@code rightScale} times the moles of {@code right}, within the half-millibucket rounding of
     * both streams translated into moles through their rows' molar masses.
     */
    private static void assertMolesRelate(String reaction, String relation, WeightTables tables,
                                          Stream left, Stream right, double rightScale) {
        double leftKmol = kilomoles(tables, left);
        double rightKmol = kilomoles(tables, right) * rightScale;
        double bound = kilomoleRounding(tables, left)
                + rightScale * kilomoleRounding(tables, right);
        assertTrue(reaction + " breaks its mole relation (" + relation + "): " + leftKmol
                + " kmol against " + rightKmol + ", whole-millibucket rounding bound " + bound
                + " kmol", Math.abs(leftKmol - rightKmol) <= bound);
    }

    /** INV-WGT-09: a millibucket is a litre of the condensed form, so kilograms are mB * density / 1000. */
    private static double kilograms(WeightTables tables, Stream s) {
        return s.millibuckets * density(tables, s.fluid) / 1000.0;
    }

    /** Moles in kilomoles: a row's molar mass is g/mol, which is kg/kmol. */
    private static double kilomoles(WeightTables tables, Stream s) {
        return kilograms(tables, s) / molarMass(tables, s.fluid);
    }

    /** Half a millibucket of a fluid, in kilograms — the most any whole-mB declaration is off by. */
    private static double halfMillibucketKilograms(WeightTables tables, Stream s) {
        return 0.5 * density(tables, s.fluid) / 1000.0;
    }

    /** The same half-millibucket rounding expressed in kilomoles through the row's molar mass. */
    private static double kilomoleRounding(WeightTables tables, Stream s) {
        return halfMillibucketKilograms(tables, s) / molarMass(tables, s.fluid);
    }

    private static double density(WeightTables tables, String fluid) {
        assertTrue("the seeded rows carry " + fluid + "'s density",
                tables.rowDensityOf(fluid).isPresent());
        return tables.rowDensityOf(fluid).getAsDouble();
    }

    private static double molarMass(WeightTables tables, String fluid) {
        assertTrue("the seeded rows carry " + fluid + "'s molar mass",
                tables.molarMassOf(fluid).isPresent());
        return tables.molarMassOf(fluid).getAsDouble();
    }
}
