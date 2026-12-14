package dev.stannismod.stellurgy.test.unit;

import dev.stannismod.stellurgy.util.WeightTables;
import dev.stannismod.stellurgy.test.contract.Pins;
import dev.stannismod.stellurgy.test.contract.RedWitness;
import dev.stannismod.stellurgy.test.contract.Regions;
import org.junit.Test;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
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
}
