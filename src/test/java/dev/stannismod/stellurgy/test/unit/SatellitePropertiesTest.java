package dev.stannismod.stellurgy.test.unit;

import dev.stannismod.stellurgy.api.DataStorage;
import dev.stannismod.stellurgy.api.DataStorage.DataType;
import dev.stannismod.stellurgy.api.SatelliteRegistry;
import dev.stannismod.stellurgy.api.satellite.SatelliteBase;
import dev.stannismod.stellurgy.api.satellite.SatelliteProperties;
import dev.stannismod.stellurgy.api.satellite.SatelliteProperties.Property;
import dev.stannismod.stellurgy.test.contract.Pins;
import dev.stannismod.stellurgy.test.contract.RedWitness;
import net.minecraft.nbt.NBTTagCompound;
import org.junit.Test;

import static org.junit.Assert.*;

/**
 * Satellite domain logic — SatelliteProperties id assignment + property flags.
 */
public class SatellitePropertiesTest {

    @Test
    public void satelliteIdChipStoresAndReadsId() {
        SatelliteProperties props = new SatelliteProperties();
        assertEquals(-1, props.getId());

        boolean assigned = props.setId(42L);
        assertTrue("first setId on a fresh property must succeed", assigned);

        // setId is one-shot: subsequent assignments are rejected and the first id is kept.
        boolean reassigned = props.setId(99L);
        assertFalse("setId must reject when an ID is already present", reassigned);
        assertEquals(42L, props.getId());
    }

    @Test
    public void propertyFlagsReflectConfiguredFields() {
        // No type, no power, no data -> only zero-valued fields.
        SatelliteProperties empty = new SatelliteProperties();
        int emptyFlag = empty.getPropertyFlag();
        assertFalse(Property.MAIN.isOfType(emptyFlag));
        assertFalse(Property.POWER_GEN.isOfType(emptyFlag));
        assertFalse(Property.BATTERY.isOfType(emptyFlag));
        assertFalse(Property.DATA.isOfType(emptyFlag));

        SatelliteProperties full = new SatelliteProperties(50, 1000, "ar:full", 256, 1.0f);
        int flag = full.getPropertyFlag();
        assertTrue(Property.MAIN.isOfType(flag));
        assertTrue(Property.POWER_GEN.isOfType(flag));
        assertTrue(Property.BATTERY.isOfType(flag));
        assertTrue(Property.DATA.isOfType(flag));
    }

    @Test
    public void propertyFlagsAreDistinctBits() {
        // The flag enum uses 1 << ordinal() — verify they don't collide.
        int seen = 0;
        for (Property p : Property.values()) {
            int flag = p.getFlag();
            assertTrue("flag must be a single non-zero bit: " + p, flag > 0 && (flag & (flag - 1)) == 0);
            assertTrue("flags must be distinct: " + p, (seen & flag) == 0);
            seen |= flag;
        }
    }

    // ---- SatelliteRegistry contract -----------------------------------

    /**
     * Unknown / never-registered satellite type ids must NOT throw — the
     * factory returns null silently so a corrupted save can be reported by the
     * caller, not blow up the world load.
     */
    @Test
    public void unknownSatelliteTypeFailsClearly() {
        SatelliteBase instance = SatelliteRegistry.getNewSatellite(
                "ar.test.never_registered_" + System.nanoTime());
        assertNull("unknown satellite type id must return null, not throw",
                instance);

        // createFromNBT's unknown-type handling (returns null → caller drops it,
        // the C002/C155 fix) is verified in SatelliteRegistryFallbackTest and the
        // server/client e2e; kept out of this pure-unit class.
    }

    // ---- api-public/satellite-data: INV-API-18 .. INV-API-21 -----------------------------------
    //
    // What these do NOT see: a satellite's id as the server allocates it (that needs the galaxy a
    // running server holds), and a DataStorage inside the tile or satellite that saves it — they see
    // the value objects' own decisions, entered the way their owners enter them.

    /**
     * INV-API-18: a satellite's id is assigned once. The first assignment to a fresh properties object
     * takes and says so; every later one, whatever id it offers, is refused and leaves the first.
     */
    @Test
    @Pins("INV-API-18")
    @RedWitness(verdict = "a later assignment is refused",
            member = "SatelliteProperties#setId",
            at = "this.id == -1",
            replacedBy = "Boolean.TRUE",
            fails = "INV-API-18: a second assignment",
            on = "2026-10-21")
    @RedWitness(verdict = "the first assignment takes",
            member = "SatelliteProperties#setId",
            at = "this.id == -1",
            replacedBy = "Boolean.FALSE",
            fails = "INV-API-18: the first assignment",
            on = "2026-10-21")
    public void aSatellitesIdIsAssignedOnceForLife() {
        SatelliteProperties properties = new SatelliteProperties();
        long first = 42L;

        assertTrue("INV-API-18: the first assignment to a fresh satellite must take", properties.setId(first));
        assertEquals("INV-API-18: the first assignment must be the id the satellite answers",
                first, properties.getId());

        for (long later : new long[]{43L, 0L, -1L, Long.MAX_VALUE, first}) {
            assertFalse("INV-API-18: a second assignment (" + later + ") must be refused", properties.setId(later));
            assertEquals("INV-API-18: a refused assignment (" + later + ") must leave the first id",
                    first, properties.getId());
        }
    }

    /**
     * The save numbers of the data types, as the save format fixes them: a world written with one of
     * these numbers must read back the same type. Written out rather than taken from the enum, which
     * is the thing under test.
     *
     * <p>A constant: an unmodifiable list of strings, index = save number.</p>
     */
    private static final java.util.List<String> SAVE_NUMBERS = java.util.Collections.unmodifiableList(
            java.util.Arrays.asList("UNDEFINED", "DISTANCE", "HUMIDITY", "TEMPERATURE", "COMPOSITION",
                    "ATMOSPHEREDENSITY", "MASS", "RADIATION_DOSE_RATE"));

    /**
     * INV-API-19: a buffer's data type is saved as its number (0 UNDEFINED .. 7 RADIATION_DOSE_RATE) and read back by
     * it; a number outside that range reads as UNDEFINED. The buffers are filled (unlocked, non-empty)
     * so the read is not also normalising an empty one (INV-API-20).
     */
    @Test
    @Pins("INV-API-19")
    @RedWitness(verdict = "written as its number",
            member = "DataStorage#writeToNBT",
            at = "dataType.ordinal()",
            replacedBy = "(6 - dataType.ordinal())",
            fails = "INV-API-19: a buffer of",
            on = "2026-10-21")
    @RedWitness(verdict = "read by its number",
            member = "DataStorage#readFromNBT",
            at = "DataType.values()[nbt.getInteger(\"DataType\")]",
            replacedBy = "DataType.values()[6 - nbt.getInteger(\"DataType\")]",
            fails = "INV-API-19: save number",
            on = "2026-10-21")
    @RedWitness(verdict = "out of range reads UNDEFINED",
            member = "DataStorage#readFromNBT",
            at = "catch (ArrayIndexOutOfBoundsException e) { dataType = DataType.UNDEFINED;",
            replacedBy = "catch (ArrayIndexOutOfBoundsException e) { dataType = DataType.MASS;",
            fails = "INV-API-19: an out-of-range save number",
            on = "2026-10-21")
    public void aDataTypeIsSavedAndReadByItsFixedNumber() {
        for (int number = 1; number < SAVE_NUMBERS.size(); number++) {
            DataType type = DataType.valueOf(SAVE_NUMBERS.get(number));
            DataStorage buffer = new DataStorage();
            buffer.setMaxData(10);
            buffer.addData(3, type, true);
            NBTTagCompound saved = new NBTTagCompound();
            buffer.writeToNBT(saved);
            assertEquals("INV-API-19: a buffer of " + type.name() + " must be saved as " + number,
                    number, saved.getInteger("DataType"));
        }

        for (int number = 0; number < SAVE_NUMBERS.size(); number++) {
            DataStorage buffer = new DataStorage();
            buffer.readFromNBT(filledBufferSaying(number));
            assertEquals("INV-API-19: save number " + number + " must read back as " + SAVE_NUMBERS.get(number),
                    SAVE_NUMBERS.get(number), buffer.getDataType().name());
        }

        for (int number : new int[]{SAVE_NUMBERS.size(), -1, 1000}) {
            DataStorage buffer = new DataStorage();
            buffer.readFromNBT(filledBufferSaying(number));
            assertEquals("INV-API-19: an out-of-range save number (" + number + ") must read as UNDEFINED",
                    DataType.UNDEFINED, buffer.getDataType());
        }
    }

    private static NBTTagCompound filledBufferSaying(int saveNumber) {
        NBTTagCompound saved = new NBTTagCompound();
        saved.setInteger("Data", 3);
        saved.setInteger("maxData", 10);
        saved.setInteger("DataType", saveNumber);
        return saved;
    }

    /**
     * INV-API-20: an EMPTY, UNLOCKED buffer holds no type, whichever way it became empty — set to
     * zero, drained, or read empty from a save. The control on each path is the same buffer while
     * still holding data (it keeps its type), and a LOCKED empty buffer read from a save (it keeps
     * the type it was locked to): the normalisation belongs to an unlocked buffer's emptiness.
     */
    @Test
    @Pins("INV-API-20")
    @RedWitness(verdict = "set to zero",
            member = "DataStorage#setData",
            at = "!this.locked && this.data == 0",
            replacedBy = "Boolean.FALSE",
            fails = "INV-API-20: set to zero",
            on = "2026-10-21")
    @RedWitness(verdict = "drained",
            member = "DataStorage#removeData",
            at = "!locked && this.data == 0",
            replacedBy = "Boolean.FALSE",
            fails = "INV-API-20: drained",
            on = "2026-10-21")
    @RedWitness(verdict = "read empty",
            member = "DataStorage#readFromNBT",
            at = "!locked && data == 0",
            replacedBy = "Boolean.FALSE",
            fails = "INV-API-20: read empty",
            on = "2026-10-21")
    public void anEmptyUnlockedBufferHoldsNoType() {
        DataStorage set = new DataStorage();
        set.setMaxData(10);
        set.setData(5, DataType.HUMIDITY);
        assertEquals("INV-API-20: a buffer holding data must keep its type", DataType.HUMIDITY, set.getDataType());
        set.setData(0, DataType.HUMIDITY);
        assertEquals("INV-API-20: set to zero, an unlocked buffer must hold no type",
                DataType.UNDEFINED, set.getDataType());

        DataStorage drained = new DataStorage();
        drained.setMaxData(10);
        drained.addData(4, DataType.MASS, true);
        drained.removeData(1, true);
        assertEquals("INV-API-20: a buffer still holding data must keep its type", DataType.MASS, drained.getDataType());
        drained.removeData(3, true);
        assertEquals("INV-API-20: drained, an unlocked buffer must hold no type",
                DataType.UNDEFINED, drained.getDataType());

        NBTTagCompound emptySave = new NBTTagCompound();
        emptySave.setInteger("Data", 0);
        emptySave.setInteger("maxData", 10);
        emptySave.setInteger("DataType", 3);
        DataStorage read = new DataStorage();
        read.readFromNBT(emptySave);
        assertEquals("INV-API-20: read empty from a save, an unlocked buffer must hold no type",
                DataType.UNDEFINED, read.getDataType());

        NBTTagCompound lockedSave = emptySave.copy();
        lockedSave.setBoolean("locked", true);
        DataStorage locked = new DataStorage();
        locked.readFromNBT(lockedSave);
        assertEquals("INV-API-20: a LOCKED empty buffer keeps the type it was locked to",
                DataType.TEMPERATURE, locked.getDataType());
    }

    /**
     * INV-API-21: a data type's {@code toString} is its display key {@code data.<name>.name}, never
     * its constant name. The keys are written out from the clause's form, one per type.
     */
    @Test
    @Pins("INV-API-21")
    @RedWitness(member = "DataStorage.DataType#toString",
            at = "\"data.\" + name().toLowerCase(Locale.ENGLISH) + \".name\"",
            replacedBy = "name()",
            fails = "INV-API-21: UNDEFINED",
            on = "2026-10-21")
    public void aDataTypeDisplaysAsItsLangKey() {
        String[][] keys = {
                {"UNDEFINED", "data.undefined.name"},
                {"DISTANCE", "data.distance.name"},
                {"HUMIDITY", "data.humidity.name"},
                {"TEMPERATURE", "data.temperature.name"},
                {"COMPOSITION", "data.composition.name"},
                {"ATMOSPHEREDENSITY", "data.atmospheredensity.name"},
                {"MASS", "data.mass.name"},
                {"RADIATION_DOSE_RATE", "data.radiation_dose_rate.name"},
        };
        assertEquals("INV-API-21: every data type must have its key written here",
                keys.length, DataType.values().length);
        for (String[] row : keys) {
            assertEquals("INV-API-21: " + row[0] + " must display as its lang key",
                    row[1], DataType.valueOf(row[0]).toString());
        }
    }
}
