package dev.stannismod.stellurgy.test.unit;

import dev.stannismod.stellurgy.test.contract.Pins;
import dev.stannismod.stellurgy.test.contract.RedWitness;
import dev.stannismod.stellurgy.world.weather.PlanetWeatherSavedData;
import dev.stannismod.stellurgy.world.weather.PlanetWeatherState;
import net.minecraft.nbt.NBTTagCompound;
import net.minecraft.nbt.NBTTagList;
import org.junit.Test;

import static org.junit.Assert.*;

/**
 * {@link PlanetWeatherSavedData} stores state by dimension id
 * and round-trips its full map through NBT. Pure-NBT test; no MC bootstrap.
 *
 * Also pins the storage key — changing it would silently lose all existing
 * players' weather state, so it lives behind a regression test.
 *
 * <p>Pins INV-WGEN-12 (each weather field crosses a save under a key of its own) and INV-WGEN-13 (the
 * record's stable name, and {@code getOrCreate}). What it does not see: that vanilla's map storage
 * files the record under its name and hands the same object back on the next load (a server boot),
 * and the legacy migration that fills a state from the old record.</p>
 */
public class PlanetWeatherSavedDataTest {

    /** Pins INV-WGEN-13 (getOrCreate is idempotent and isolates dimensions). */
    @Pins("INV-WGEN-13")
    @Test
    public void getOrCreateInsertsFreshStateAndIsIdempotent() {
        PlanetWeatherSavedData data = new PlanetWeatherSavedData();
        PlanetWeatherState first = data.getOrCreate(42);
        assertNotNull(first);

        PlanetWeatherState second = data.getOrCreate(42);
        assertSame("second call must return the same instance, not a fresh one",
                first, second);
        assertTrue("inserting fresh state must mark dirty", data.isDirty());
    }

    /** Pins INV-WGEN-13 (getOrCreate is idempotent and isolates dimensions). */
    @Pins("INV-WGEN-13")
    @Test
    public void getOrCreateIsolatesDimensions() {
        PlanetWeatherSavedData data = new PlanetWeatherSavedData();
        PlanetWeatherState a = data.getOrCreate(101);
        PlanetWeatherState b = data.getOrCreate(102);

        assertNotSame("different dim ids must yield different state instances", a, b);
        a.setRaining(true);
        assertFalse("mutation on dim A must not leak to dim B", b.isRaining());
    }

    /**
     * INV-WGEN-13, the name half: the record the weather manager creates is called
     * {@code stellurgy_planet_weather}, the string the clause states. That name is the file a world's
     * weather lives in; a record that named itself anything else would load an empty weather map from
     * every existing save.
     *
     * <p>Read off the object production builds (its no-argument constructor names it), never off the
     * constant: a {@code static final String} is copied into this class when it compiles, so comparing
     * the constant would compare the test with itself.</p>
     */
    @Pins("INV-WGEN-13")
    @RedWitness(member = "PlanetWeatherSavedData#STORAGE_KEY", at = "\"stellurgy_planet_weather\"",
            replacedBy = "\"stellurgy_weather\"", fails = "INV-WGEN-13: the weather record's name", on = "2026-10-21")
    @Test
    public void theWeatherRecordIsNamedWhatItsSavesAreFiledUnder() {
        PlanetWeatherSavedData data = new PlanetWeatherSavedData();

        assertEquals("INV-WGEN-13: the weather record's name", "stellurgy_planet_weather", data.mapName);
    }

    /**
     * INV-WGEN-12: every one of the five weather fields crosses a save, each under a key of its own,
     * through the production writer and reader of the record a world actually saves.
     *
     * <p>Two verdicts. FORMAT: what the writer minted holds each field under the key the persistence
     * contract names for it (C1, world-gen: {@code cleanWeatherTime}, {@code rainTime},
     * {@code thunderTime}, {@code raining}, {@code thundering}) -- a writer and a reader that shared one
     * wrong key would agree perfectly and still fail to load an older save. ROUND TRIP: a fresh record
     * reads back, per dimension, exactly the values written. Two dimensions carry different values in
     * every field and opposite booleans, so a swapped key, a constant, or one dimension's state read
     * into another cannot pass. The values are the experiment's own inputs, chosen distinct; nothing
     * about them comes from production.</p>
     */
    @Pins("INV-WGEN-12")
    @RedWitness(verdict = "format", member = "PlanetWeatherState#writeToNBT", at = "nbt.setInteger(\"rainTime\", rainTime);",
            replacedBy = "nbt.setInteger(\"rainTicks\", rainTime);", fails = "INV-WGEN-12 format: dim", on = "2026-10-21")
    @RedWitness(verdict = "round trip", member = "PlanetWeatherState#readFromNBT",
            at = "this.thundering = nbt.getBoolean(\"thundering\");",
            replacedBy = "this.thundering = nbt.getBoolean(\"raining\");", fails = "INV-WGEN-12 round trip: dim", on = "2026-10-21")
    @Test
    public void everyWeatherFieldCrossesASaveUnderAKeyOfItsOwn() {
        // (clean, rain, thunder, raining, thundering), booleans as 0/1.
        int[] wetDim7 = {1_201, 3_403, 5_605, 1, 0};
        int[] stormyDimMinus9 = {7_807, 9_009, 11_011, 0, 1};
        PlanetWeatherSavedData written = new PlanetWeatherSavedData();
        stage(written.getOrCreate(7), wetDim7);
        stage(written.getOrCreate(-9), stormyDimMinus9);

        NBTTagCompound saved = written.writeToNBT(new NBTTagCompound());
        PlanetWeatherSavedData read = new PlanetWeatherSavedData();
        read.readFromNBT(saved);

        NBTTagList entries = saved.getTagList("dimensions", 10);
        assertEquals("arrival: both dimensions were written", 2, entries.tagCount());
        for (int i = 0; i < entries.tagCount(); i++) {
            NBTTagCompound entry = entries.getCompoundTagAt(i);
            int dim = entry.getInteger("dim");
            int[] minted = {
                    entry.hasKey("cleanWeatherTime", 3) ? entry.getInteger("cleanWeatherTime") : -1,
                    entry.hasKey("rainTime", 3) ? entry.getInteger("rainTime") : -1,
                    entry.hasKey("thunderTime", 3) ? entry.getInteger("thunderTime") : -1,
                    entry.hasKey("raining", 1) ? (entry.getBoolean("raining") ? 1 : 0) : -1,
                    entry.hasKey("thundering", 1) ? (entry.getBoolean("thundering") ? 1 : 0) : -1};
            assertArrayEquals("INV-WGEN-12 format: dim " + dim + " was written as " + entry
                    + " (a missing key reads -1)", dim == 7 ? wetDim7 : stormyDimMinus9, minted);
        }
        for (int dim : new int[]{7, -9}) {
            PlanetWeatherState back = read.getIfPresent(dim);
            assertNotNull("INV-WGEN-12 round trip: dim " + dim + " came back", back);
            assertArrayEquals("INV-WGEN-12 round trip: dim " + dim + " (clean, rain, thunder, raining, thundering)",
                    dim == 7 ? wetDim7 : stormyDimMinus9, new int[]{back.getCleanWeatherTime(), back.getRainTime(),
                            back.getThunderTime(), back.isRaining() ? 1 : 0, back.isThundering() ? 1 : 0});
        }
    }

    /** Put the experiment's five values on a state, in the order of {@code values}. */
    private static void stage(PlanetWeatherState state, int[] values) {
        state.setCleanWeatherTime(values[0]);
        state.setRainTime(values[1]);
        state.setThunderTime(values[2]);
        state.setRaining(values[3] == 1);
        state.setThundering(values[4] == 1);
    }
}
