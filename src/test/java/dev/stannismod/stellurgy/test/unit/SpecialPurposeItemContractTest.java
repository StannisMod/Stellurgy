package dev.stannismod.stellurgy.test.unit;

import dev.stannismod.stellurgy.item.ItemBiomeChanger;
import dev.stannismod.stellurgy.item.ItemThermite;
import dev.stannismod.stellurgy.item.ItemWeatherController;
import dev.stannismod.stellurgy.test.MinecraftBootstrap;
import dev.stannismod.stellurgy.test.contract.Pins;
import dev.stannismod.stellurgy.test.contract.RedWitness;
import io.netty.buffer.ByteBuf;
import io.netty.buffer.Unpooled;
import net.minecraft.item.ItemStack;
import net.minecraft.nbt.NBTTagCompound;
import net.minecraftforge.fml.relauncher.Side;
import org.junit.BeforeClass;
import org.junit.Test;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

/**
 * special-purpose item contracts (unit tier).
 *
 * <p>Pins the surface that doesn't require a real EntityPlayer / world /
 * satellite. {@code onItemRightClick} and {@code useNetworkData} (which
 * call into a real satellite's {@code performAction}) live in the
 * testClient e2e harness.</p>
 *
 * <p>Scope:</p>
 * <ul>
 *   <li>{@link ItemThermite} — furnace burn-time contract.</li>
 *   <li>{@link ItemBiomeChanger} — IModularInventory metadata +
 *       wire&rarr;NBT round-trip for the satellite-modification packet.</li>
 *   <li>{@link ItemWeatherController} — IModularInventory metadata +
 *       wire&rarr;NBT round-trip for the weather-state packet (3 fields).</li>
 * </ul>
 *
 * <p>{@link dev.stannismod.stellurgy.item.ItemData} and
 * {@link dev.stannismod.stellurgy.item.ItemMultiData} are covered in
 * the dedicated {@code ItemDataCarrierNBTRoundTripTest}.</p>
 */
public class SpecialPurposeItemContractTest {

    @BeforeClass
    public static void bootstrap() {
        MinecraftBootstrap.ensure();
    }

    // ───────────────────── ItemThermite ──────────────────────────────────

    /** Pins INV-ITM-10 (thermite burns for 6000 ticks regardless of count). */
    @Pins("INV-ITM-10")
    @Test
    public void thermiteBurnTimeMatchesFurnaceContract() {
        // Thermite's vanilla-Forge furnace fuel value is 6000 ticks. This
        // is externally observable — modpack recipes / autoclave logic
        // depend on it for crafting outcomes. The value is the contract;
        // the constant 6000 IS the API surface (in the same sense as a
        // registry name or recipe ID).
        ItemThermite item = new ItemThermite();
        ItemStack stack = new ItemStack(item, 1);
        assertEquals("ItemThermite must report 6000-tick furnace burn time",
                6000, item.getItemBurnTime(stack));
    }

    /** Pins INV-ITM-10 (thermite burns for 6000 ticks regardless of count). */
    @Pins("INV-ITM-10")
    @RedWitness(member = "ItemThermite#getItemBurnTime", at = "return 6000;",
            replacedBy = "return 6000 * itemStack.getCount();", fails = "expected:<6000> but was:<384000>",
            on = "2026-10-19")
    @Test
    public void thermiteBurnTimeIsStackInsensitive() {
        // Burn time must not depend on stack size or NBT — vanilla furnace
        // takes one item at a time and burns the configured time.
        ItemThermite item = new ItemThermite();
        ItemStack single = new ItemStack(item, 1);
        ItemStack many = new ItemStack(item, 64);
        ItemStack tagged = new ItemStack(item, 1);
        tagged.setTagCompound(new NBTTagCompound());

        assertEquals(6000, item.getItemBurnTime(single));
        assertEquals(6000, item.getItemBurnTime(many));
        assertEquals(6000, item.getItemBurnTime(tagged));
    }

    // ───────────────────── ItemBiomeChanger ──────────────────────────────

    @Test
    public void biomeChangerModularInventoryNameIsI18nKey() {
        // Production contract: the GUI uses this string as the i18n
        // lookup key for the chest title bar. Renaming it silently swaps
        // the GUI title (vanilla I18n returns the key verbatim when no
        // match). Pin the exact key.
        ItemBiomeChanger item = new ItemBiomeChanger();
        assertEquals("item.biomeChanger.name", item.getModularInventoryName());
    }

    @Test
    public void biomeChangerContainerAlwaysOpenable() {
        ItemBiomeChanger item = new ItemBiomeChanger();
        assertTrue("biome-changer GUI must always be openable",
                item.canInteractWithContainer(null));
    }

    /** Pins INV-ITM-11 (the biome changer persists packet id 0 as its biome and ignores unknown ids). */
    @Pins("INV-ITM-11")
    @RedWitness(member = "ItemBiomeChanger#readDataFromNetwork", at = "if (packetId == 0) {", replacedBy = "if (Boolean.TRUE) {",
            fails = "unknown packet id must leave NBT untouched", on = "2026-10-19")
    @Test
    public void biomeChangerReadDataFromNetworkOtherPacketIdIsNoOp() {
        // Production gates on packetId==0; other ids must NOT mutate NBT.
        // Contract: forward-compatibility for future packet ids — an
        // unknown packetId silently does nothing rather than corrupting
        // existing state.
        ItemBiomeChanger item = new ItemBiomeChanger();
        ItemStack stack = new ItemStack(item, 1);
        NBTTagCompound nbt = new NBTTagCompound();
        ByteBuf wire = Unpooled.buffer().writeInt(42);
        item.readDataFromNetwork(wire, (byte) 99, nbt, stack);
        assertTrue("unknown packet id must leave NBT untouched (no 'biome' key)",
                !nbt.hasKey("biome"));
    }

    // ───────────────────── ItemWeatherController ─────────────────────────

    @Test
    public void weatherControllerModularInventoryNameIsI18nKey() {
        ItemWeatherController item = new ItemWeatherController();
        assertEquals("item.weatherController.name",
                item.getModularInventoryName());
    }

    @Test
    public void weatherControllerContainerAlwaysOpenable() {
        ItemWeatherController item = new ItemWeatherController();
        assertTrue("weather-controller GUI must always be openable",
                item.canInteractWithContainer(null));
    }

    // ── C047: null-safe network callbacks when the bound satellite is gone ──

    @Test
    public void weatherControllerWriteDataToNetworkIsNullSafeWhenSatelliteMissing() {
        // C047: an unbound stack (no tag) resolves getSatellite → null. The former
        // body cast that null to SatelliteWeatherController and derefed sat.mode_id →
        // server NPE (the satellite was removed while the GUI was open). The fix writes
        // three zero defaults so readDataFromNetwork (which reads three ints
        // unconditionally) stays in sync. Pins: no throw + the 3-int payload is emitted.
        ItemWeatherController item = new ItemWeatherController();
        ItemStack unbound = new ItemStack(item, 1); // no satellite bound → getSatellite null
        ByteBuf buf = Unpooled.buffer();
        item.writeDataToNetwork(buf, (byte) 0, unbound);
        assertEquals("writeDataToNetwork must still emit the 3-int weather payload "
                        + "(defaults) for a missing satellite so readDataFromNetwork stays in sync",
                12, buf.readableBytes()); // 3 * 4 bytes
    }

    @Test
    public void weatherControllerUseNetworkDataIsNullSafeWhenSatelliteMissing() {
        // C047: the server-side useNetworkData formerly cast getSatellite → null to
        // SatelliteWeatherController and wrote sat.mode_id/... → NPE. The fix early-
        // returns when the satellite is missing/wrong type. Pins: no throw (the weather
        // useNetworkData ignores its player arg, so null player is fine here).
        ItemWeatherController item = new ItemWeatherController();
        ItemStack unbound = new ItemStack(item, 1);
        NBTTagCompound nbt = new NBTTagCompound();
        nbt.setInteger("mode_id", 1);
        nbt.setInteger("floodlevel", 2);
        nbt.setInteger("last_mode_id", 3);
        item.useNetworkData(null, Side.SERVER, (byte) 0, nbt, unbound);
        // Reaching here without a NullPointerException is the contract.
    }

    /**
     * The weather controller's packet carries three ints, and the reader stores them, in wire
     * order, under {@code mode_id}, {@code floodlevel}, {@code last_mode_id} - the keys the server
     * side then applies. Each payload's three values are distinct, so a swapped or dropped lane
     * cannot match by coincidence; the second payload carries both ends of {@code int}.
     */
    @Pins("INV-ITM-12")
    @RedWitness(member = "ItemWeatherController#readDataFromNetwork",
            at = "\"mode_id\", byteBuf.readInt()", replacedBy = "\"floodlevel\", byteBuf.readInt()",
            fails = "INV-ITM-12 the three ints were not stored in wire order", on = "2026-10-21")
    @Test
    public void weatherControllerReaderStoresTheThreeIntsInWireOrder() {
        ItemWeatherController item = new ItemWeatherController();
        ItemStack stack = new ItemStack(item, 1);
        int[][] payloads = {{2, 117, 1}, {Integer.MIN_VALUE, 0, Integer.MAX_VALUE}};

        for (int[] payload : payloads) {
            ByteBuf wire = Unpooled.buffer();
            for (int lane : payload) {
                wire.writeInt(lane);
            }
            NBTTagCompound nbt = new NBTTagCompound();

            item.readDataFromNetwork(wire, (byte) 0, nbt, stack);

            int[] stored = {nbt.getInteger("mode_id"), nbt.getInteger("floodlevel"), nbt.getInteger("last_mode_id")};
            org.junit.Assert.assertArrayEquals("INV-ITM-12 the three ints were not stored in wire order: " + nbt,
                    payload, stored);
            assertEquals("the reader consumed exactly the three lanes", 0, wire.readableBytes());
        }
    }
}
