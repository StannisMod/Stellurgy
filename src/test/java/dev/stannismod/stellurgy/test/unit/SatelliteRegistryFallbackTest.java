package dev.stannismod.stellurgy.test.unit;

import dev.stannismod.stellurgy.api.SatelliteRegistry;
import dev.stannismod.stellurgy.api.satellite.SatelliteBase;
import net.minecraft.nbt.NBTTagCompound;
import org.junit.Test;

import static org.junit.Assert.assertNull;

/**
 * Save/wire compatibility for an unregistered satellite type (C002/C155).
 *
 * <p>{@link SatelliteRegistry#getNewSatellite(String)} is the dispatch point
 * for "load a satellite from NBT" (called by
 * {@link SatelliteRegistry#createFromNBT(NBTTagCompound)}). When a save/packet
 * carries a satellite whose type was registered by a companion mod that's been
 * removed from the modpack, the type can't be reconstructed.</p>
 *
 * <p><b>Corrected contract (C002/C155 fix, Path B — drop)</b>:
 * {@code getNewSatellite} returns {@code null} for an unregistered id (by
 * design — callers such as {@code ItemSatellite} and {@code TileSatelliteHatch}
 * rely on that null), and {@code createFromNBT} also returns {@code null} for an
 * unresolvable type so its callers ({@code DimensionProperties.readFromNBT},
 * {@code PacketSatellite.executeClient}, {@code PacketSatellitesUpdate.executeClient})
 * drop the satellite. Previously {@code createFromNBT} dereferenced the null →
 * {@code NullPointerException}, which {@code PacketSatellite.readClient} and
 * {@code EntityRocket.readEntityFromNBT} propagated as a client disconnect /
 * entity-load failure. A placeholder ({@code SatelliteDefunct}) was rejected:
 * it re-saved as {@code dataType="poo"} (getKey fallback), permanently
 * destroying the original type, and it ticked while inert.</p>
 *
 * <p>These tests pin the corrected contract. Recorded as a known defect.</p>
 */
public class SatelliteRegistryFallbackTest {

    /** Unrelated item NBT does not mint identity zero; the assigned zero is still a valid long id. */
    @Test
    @dev.stannismod.stellurgy.test.contract.Pins({"INV-SAT-49", "INV-API-13"})
    @dev.stannismod.stellurgy.test.contract.RedWitness(member = "SatelliteRegistry#getSatelliteId",
            at = "nbt.hasKey(idKey, net.minecraftforge.common.util.Constants.NBT.TAG_LONG) ? nbt.getLong(idKey) : -1L",
            replacedBy = "nbt.getLong(idKey)",
            fails = "identity: unrelated metadata does not assign the first satellite", on = "2026-11-04")
    public void identityZeroRequiresAnActualIdentityField() {
        dev.stannismod.stellurgy.test.MinecraftBootstrap.ensure();
        net.minecraft.item.ItemStack[] carriers = {
                new net.minecraft.item.ItemStack(new dev.stannismod.stellurgy.item.ItemSatellite()),
                new net.minecraft.item.ItemStack(new dev.stannismod.stellurgy.item.ItemSatelliteIdentificationChip())};
        String[] idKeys = {"satId", "satelliteId"};
        for (int carrier = 0; carrier < carriers.length; carrier++) {
            net.minecraft.item.ItemStack stack = carriers[carrier];
            org.junit.Assert.assertEquals("identity: an untagged carrier is unassigned", -1L, SatelliteRegistry.getSatelliteId(stack));
            stack.setStackDisplayName("Unassigned carrier");
            if (stack.getItem() instanceof dev.stannismod.stellurgy.item.ItemSatellite) {
                ((dev.stannismod.stellurgy.item.ItemSatellite) stack.getItem()).writeInvToNBT(stack,
                        new dev.stannismod.stellurgy.libvulpes.util.EmbeddedInventory(7));
            }
            org.junit.Assert.assertEquals("identity: unrelated metadata does not assign the first satellite", -1L,
                    SatelliteRegistry.getSatelliteId(stack));
            assertNull("identity: unrelated metadata does not create assembled properties", SatelliteRegistry.getSatelliteProperties(stack));
            if (stack.getItem() instanceof dev.stannismod.stellurgy.item.ItemSatelliteIdentificationChip) {
                assertNull("identity: an unassigned chip resolves without consulting a world",
                        dev.stannismod.stellurgy.item.ItemSatelliteIdentificationChip.getSatellite(stack));
            }
            for (long id : new long[]{0L, 1L, Long.MAX_VALUE}) {
                stack.getTagCompound().setLong(idKeys[carrier], id);
                org.junit.Assert.assertEquals("identity: every assigned long, including zero, survives decoding", id,
                        SatelliteRegistry.getSatelliteId(stack));
            }
            stack.getTagCompound().setString(idKeys[carrier], "0");
            org.junit.Assert.assertEquals("identity: a malformed field cannot silently become zero", -1L, SatelliteRegistry.getSatelliteId(stack));
            stack.getTagCompound().setInteger(idKeys[carrier], 0);
            org.junit.Assert.assertEquals("identity: the field has the declared long type", -1L, SatelliteRegistry.getSatelliteId(stack));
            stack.getTagCompound().setLong(idKeys[carrier], -1L);
            assertNull("identity: a negative identity is not assembled", SatelliteRegistry.getSatelliteProperties(stack));
        }
    }

    /** getNewSatellite returns null for an unregistered id — by design.
     *  Callers (ItemSatellite, TileSatelliteHatch, …) rely on the null to
     *  detect an unresolvable type. */
    @Test
    public void getNewSatelliteReturnsNullForUnknownType() {
        SatelliteBase result = SatelliteRegistry.getNewSatellite(
                "stellurgy:nonexistent.satellite.type.for.gap4.test");
        assertNull("getNewSatellite must return null for an unregistered id", result);
    }

    /** createFromNBT returns null for an unknown/unregistered dataType (the
     *  caller drops the satellite) instead of NPEing the load/wire path —
     *  the C002/C155 fix. No SatelliteBase.readFromNBT runs, so this needs no
     *  Bootstrap. */
    @Test
    public void createFromNBTWithUnknownTypeReturnsNull() {
        NBTTagCompound nbt = new NBTTagCompound();
        nbt.setString("dataType",
                "stellurgy:nonexistent.satellite.type.for.gap4.test");
        SatelliteBase result = SatelliteRegistry.createFromNBT(nbt);
        assertNull("createFromNBT must return null for an unresolvable dataType "
                + "(callers drop it) — not NPE, not a placeholder", result);
    }
}
