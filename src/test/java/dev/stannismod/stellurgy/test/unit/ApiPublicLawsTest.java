package dev.stannismod.stellurgy.test.unit;

import dev.stannismod.stellurgy.api.SatelliteRegistry;
import dev.stannismod.stellurgy.api.dimension.solar.StellarBody;
import dev.stannismod.stellurgy.api.fuel.FuelRegistry.FuelType;
import dev.stannismod.stellurgy.api.satellite.SatelliteBase;
import dev.stannismod.stellurgy.api.satellite.SatelliteProperties;
import dev.stannismod.stellurgy.item.ItemSatellite;
import dev.stannismod.stellurgy.item.ItemSatelliteIdentificationChip;
import dev.stannismod.stellurgy.test.MinecraftBootstrap;
import dev.stannismod.stellurgy.test.contract.Pins;
import dev.stannismod.stellurgy.test.contract.RedWitness;
import net.minecraft.entity.player.EntityPlayer;
import net.minecraft.item.ItemStack;
import net.minecraft.nbt.NBTTagCompound;
import net.minecraft.util.math.BlockPos;
import net.minecraft.world.World;
import org.junit.BeforeClass;
import org.junit.Test;

import static dev.stannismod.stellurgy.test.ArrangementFailure.requireArranged;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertSame;
import static org.junit.Assert.assertTrue;

/**
 * The laws of the public API ({@code api-public}: docs/system/20-subsystems/api-public/) that need no
 * running game: the fuel-type id space, the satellite id keys of the two item classes that carry one,
 * and the two {@link StellarBody} formats (map coordinates, colour packing).
 *
 * <p>What it does not see: any registry the mod fills at start-up (satellite types, fuels), the galaxy,
 * and how the client draws a packed colour - each needs a boot.</p>
 */
public class ApiPublicLawsTest {

    @BeforeClass
    public static void bootstrap() {
        MinecraftBootstrap.ensure();
    }

    /**
     * INV-API-12: a fuel type is saved and sent by its {@code id}, and {@link FuelType#getById} must
     * hand back the type that wrote it - for every type, so a reordered or renumbered enum shows here.
     */
    @Pins("INV-API-12")
    @RedWitness(member = "FuelRegistry.FuelType#getById", at = "FuelType.values()[id]",
            replacedBy = "FuelType.values()[FuelType.values().length - 1 - id]",
            fails = "INV-API-12 the saved id of", on = "2026-10-21")
    @Test
    public void everyFuelTypeIsReadBackFromTheIdItIsSavedBy() {
        int visited = 0;
        for (FuelType type : FuelType.values()) {
            assertSame("INV-API-12 the saved id of " + type + " (" + type.id + ") reads back as another type",
                    type, FuelType.getById(type.id));
            visited++;
        }
        requireArranged("more than one fuel type, so an index error has room to show", visited > 1);
    }

    /**
     * INV-API-14: a satellite id is stored under {@code satelliteId} on an identification chip and
     * under {@code satId} on a chassis, and {@link SatelliteRegistry#getSatelliteId} reads each class
     * by its own key. Each stack is written by its production writer - the chip's
     * {@code setSatellite}, and {@link SatelliteProperties#writeToNBT}, which is what the chassis's own
     * {@code setSatellite} stores (that method itself refuses a satellite type the mod has not
     * registered, so this test hands its compound to the stack). The two ids differ, so a reader that
     * took the other class's key cannot match by coincidence.
     */
    @Pins("INV-API-14")
    @RedWitness(verdict = "chip key", member = "ItemSatelliteIdentificationChip#setSatellite(ItemStack,SatelliteBase)",
            at = "nbt.setLong(\"satelliteId\", satellite.getId());",
            replacedBy = "nbt.setLong(\"satId\", satellite.getId());",
            fails = "INV-API-14 the chip does not store its id under satelliteId", on = "2026-10-21")
    @RedWitness(verdict = "chassis key", member = "SatelliteProperties#writeToNBT",
            at = "nbt.setLong(\"satId\", id);", replacedBy = "nbt.setLong(\"satelliteId\", id);",
            fails = "INV-API-14 the chassis does not store its id under satId", on = "2026-10-21")
    @RedWitness(verdict = "chip read", member = "SatelliteRegistry#getSatelliteId",
            at = "return nbt.getLong(\"satelliteId\");", replacedBy = "return nbt.getLong(\"satId\");",
            fails = "INV-API-14 a chip's id is not read from its own key", on = "2026-10-21")
    @RedWitness(verdict = "chassis read", member = "SatelliteRegistry#getSatelliteId",
            at = "return nbt.getLong(\"satId\");", replacedBy = "return nbt.getLong(\"satelliteId\");",
            fails = "INV-API-14 a chassis's id is not read from its own key", on = "2026-10-21")
    @Test
    public void eachSatelliteItemClassKeepsItsIdUnderItsOwnKey() {
        long chipId = 41L;
        long chassisId = 977L;

        ItemSatelliteIdentificationChip chipItem = new ItemSatelliteIdentificationChip();
        ItemStack chip = new ItemStack(chipItem);
        NamedSatellite satellite = new NamedSatellite();
        requireArranged("the satellite took its id", satellite.getProperties().setId(chipId));
        chipItem.setSatellite(chip, satellite);

        ItemStack chassis = new ItemStack(new ItemSatellite());
        SatelliteProperties properties = new SatelliteProperties(1, 1, "anyType", 1, 1f);
        requireArranged("the properties took their id", properties.setId(chassisId));
        NBTTagCompound chassisTag = new NBTTagCompound();
        properties.writeToNBT(chassisTag);
        chassis.setTagCompound(chassisTag);

        assertTrue("INV-API-14 the chip does not store its id under satelliteId: " + chip.getTagCompound(),
                chip.getTagCompound().hasKey("satelliteId") && chip.getTagCompound().getLong("satelliteId") == chipId);
        assertTrue("INV-API-14 the chassis does not store its id under satId: " + chassisTag,
                chassisTag.hasKey("satId") && chassisTag.getLong("satId") == chassisId);

        assertEquals("INV-API-14 a chip's id is not read from its own key", chipId, SatelliteRegistry.getSatelliteId(chip));
        assertEquals("INV-API-14 a chassis's id is not read from its own key", chassisId, SatelliteRegistry.getSatelliteId(chassis));
    }

    /**
     * INV-API-13: a stack that carries no satellite id answers {@code -1}, the "no satellite" every caller
     * tests for - whether it has no tag at all or a tag without its class's id key - and a stack that
     * carries one answers it, {@code 0} included: satellite ids are handed out from 0, so 0 is the first
     * satellite of a world and never a stand-in for "none". Both item classes that carry an id are
     * visited in all three states; the id is written under the key the clause pairs with each class
     * (INV-API-14).
     */
    @Pins("INV-API-13")
    @RedWitness(verdict = "chip without id", member = "SatelliteRegistry#getSatelliteId",
            at = "nbt.hasKey(\"satelliteId\", net.minecraftforge.common.util.Constants.NBT.TAG_ANY_NUMERIC)",
            replacedBy = "Boolean.TRUE",
            fails = "INV-API-13 a chip whose tag has no id must answer -1", on = "2026-10-21")
    @RedWitness(verdict = "chassis without id", member = "SatelliteRegistry#getSatelliteId",
            at = "nbt.hasKey(\"satId\", net.minecraftforge.common.util.Constants.NBT.TAG_ANY_NUMERIC)",
            replacedBy = "Boolean.TRUE",
            fails = "INV-API-13 a chassis whose tag has no id must answer -1", on = "2026-10-21")
    @Test
    public void aStackWithoutASatelliteIdAnswersMinusOne() {
        ItemStack[] stacks = {new ItemStack(new ItemSatelliteIdentificationChip()), new ItemStack(new ItemSatellite())};
        String[] names = {"chip", "chassis"};
        String[] keys = {"satelliteId", "satId"};
        for (int i = 0; i < stacks.length; i++) {
            ItemStack stack = stacks[i];
            requireArranged("the " + names[i] + " starts without a tag", !stack.hasTagCompound());
            assertEquals("INV-API-13 a " + names[i] + " without a tag must answer -1", -1L,
                    SatelliteRegistry.getSatelliteId(stack));

            NBTTagCompound withoutId = new NBTTagCompound();
            withoutId.setString("dataType", "anyType");
            stack.setTagCompound(withoutId);
            assertEquals("INV-API-13 a " + names[i] + " whose tag has no id must answer -1, tag " + withoutId, -1L,
                    SatelliteRegistry.getSatelliteId(stack));

            NBTTagCompound withIdZero = new NBTTagCompound();
            withIdZero.setLong(keys[i], 0L);
            stack.setTagCompound(withIdZero);
            assertEquals("INV-API-13 a " + names[i] + " carrying id 0 must answer 0, tag " + withIdZero, 0L,
                    SatelliteRegistry.getSatelliteId(stack));
        }
    }

    /**
     * INV-API-25: a star's map coordinates are signed 16-bit: an int assigned outside that range wraps
     * modulo 2^16 (the expected value is computed by that arithmetic, not by a cast), and a coordinate
     * survives the star's own save and load. Inputs cover zero, both ends of the range, one past each
     * end, and values several ranges away on both sides.
     */
    @Pins("INV-API-25")
    @RedWitness(verdict = "posX wraps", member = "StellarBody#setPosX", at = "posX = (short) x;",
            replacedBy = "posX = (short) Math.max(Short.MIN_VALUE, Math.min(Short.MAX_VALUE, x));",
            fails = "INV-API-25 posX did not wrap", on = "2026-10-21")
    @RedWitness(verdict = "posZ wraps", member = "StellarBody#setPosZ", at = "posZ = (short) x;",
            replacedBy = "posZ = (short) Math.max(Short.MIN_VALUE, Math.min(Short.MAX_VALUE, x));",
            fails = "INV-API-25 posZ did not wrap", on = "2026-10-21")
    @RedWitness(verdict = "posX saved", member = "StellarBody#readFromNBT", at = "posX = nbt.getShort(\"posX\");",
            replacedBy = "posX = 0;", fails = "INV-API-25 posX did not survive save and load", on = "2026-10-21")
    @RedWitness(verdict = "posZ saved", member = "StellarBody#readFromNBT", at = "posZ = nbt.getShort(\"posZ\");",
            replacedBy = "posZ = 0;", fails = "INV-API-25 posZ did not survive save and load", on = "2026-10-21")
    @Test
    public void starMapCoordinatesAreSigned16BitAndSurviveSave() {
        int[] assigned = {0, 1, -1, 32767, -32768, 32768, -32769, 65535, 65536, 100000, -100000};
        int outside = 0;
        for (int x : assigned) {
            int expected = Math.floorMod(x + 32768, 65536) - 32768;
            if (expected != x) {
                outside++;
            }
            StellarBody star = new StellarBody();
            star.setPosX(x);
            star.setPosZ(x);
            assertEquals("INV-API-25 posX did not wrap: assigned " + x, expected, star.getPosX());
            assertEquals("INV-API-25 posZ did not wrap: assigned " + x, expected, star.getPosZ());
        }
        requireArranged("values outside the 16-bit range were assigned: " + outside, outside >= 4);

        int[][] saved = {{1, -1}, {32767, -32768}, {-12345, 23456}};
        for (int[] xz : saved) {
            StellarBody star = new StellarBody();
            star.setName("saved");
            star.setPosX(xz[0]);
            star.setPosZ(xz[1]);
            NBTTagCompound nbt = new NBTTagCompound();
            star.writeToNBT(nbt);
            StellarBody loaded = new StellarBody();
            loaded.readFromNBT(nbt);
            assertEquals("INV-API-25 posX did not survive save and load", xz[0], loaded.getPosX());
            assertEquals("INV-API-25 posZ did not survive save and load", xz[1], loaded.getPosZ());
        }
    }

    /**
     * INV-API-26: {@link StellarBody#getColorRGB8} packs the star's three colour channels as bytes,
     * red in the low byte, green in the next, blue in the third ({@code R | G<<8 | B<<16}). Each byte is checked against its channel ({@link StellarBody#getColor()}, the input
     * of the packing) to within the one-unit quantisation of a byte; the sweep counts the temperatures
     * at which red and blue differ by more than that, where a swapped order is visible.
     */
    @Pins("INV-API-26")
    @RedWitness(member = "StellarBody#getColorRGB8", at = "(int) (color[0] * 0xFF) |",
            replacedBy = "((int) (color[0] * 0xFF) << 16) |",
            fails = "INV-API-26 the packed colour does not hold", on = "2026-10-21")
    @Test
    public void colourIsPackedRedLowGreenMiddleBlueHigh() {
        int redBlueDiffer = 0;
        for (int temperature = 0; temperature <= 400; temperature += 5) {
            StellarBody star = new StellarBody();
            star.setTemperature(temperature);
            float[] channel = star.getColor();
            int packed = star.getColorRGB8();
            int[] bytes = {packed & 0xFF, (packed >>> 8) & 0xFF, (packed >>> 16) & 0xFF};
            for (int c = 0; c < 3; c++) {
                assertTrue("INV-API-26 the packed colour does not hold channel " + c + " in byte " + c
                                + ": temperature " + temperature + ", channel " + channel[c] + ", packed 0x"
                                + Integer.toHexString(packed),
                        Math.abs(bytes[c] - channel[c] * 255f) < 1f);
            }
            if (Math.abs(channel[0] - channel[2]) * 255f > 2f) {
                redBlueDiffer++;
            }
        }
        // A red/blue swap is caught at any temperature whose two channels differ by more than 2 bytes: the
        // byte check above allows each channel < 1 of rounding, so one such temperature is enough.
        requireArranged("red and blue differ at some temperature, so their order is visible (" + redBlueDiffer + ")",
                redBlueDiffer >= 1);
    }

    /** A satellite the test owns, so the chip's production writer has something to record. */
    private static final class NamedSatellite extends SatelliteBase {
        @Override
        public String getInfo(World world) {
            return "";
        }

        @Override
        public String getName() {
            return "test satellite";
        }

        @Override
        public boolean performAction(EntityPlayer player, World world, BlockPos pos) {
            return false;
        }

        @Override
        public double failureChance() {
            return 0;
        }
    }
}
