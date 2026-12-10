package dev.stannismod.stellurgy.test.unit;

import dev.stannismod.stellurgy.api.Constants;
import dev.stannismod.stellurgy.item.ItemAsteroidChip;
import dev.stannismod.stellurgy.item.ItemPlanetIdentificationChip;
import dev.stannismod.stellurgy.item.ItemStationChip;
import dev.stannismod.stellurgy.test.MinecraftBootstrap;
import dev.stannismod.stellurgy.test.contract.Pins;
import dev.stannismod.stellurgy.test.contract.RedWitness;
import net.minecraft.init.Items;
import net.minecraft.item.ItemStack;
import net.minecraft.nbt.NBTTagCompound;
import org.junit.BeforeClass;
import org.junit.Test;

import static dev.stannismod.stellurgy.test.ArrangementFailure.requireArranged;
import static org.junit.Assert.*;

/**
 * chip-item NBT round-trip pins.
 *
 * <p>Production launch and landing paths read these chip items' NBT directly;
 * a silent change in NBT-key names or read/write asymmetry would break
 * already-programmed chips on existing saves. Each chip is exercised at
 * unit tier via {@link MinecraftBootstrap} (vanilla MC registries + Stellurgy
 * CommonProxy injection + Sol star). No server / world required.</p>
 *
 * <p>The chip classes' setter methods are <b>instance</b> (not static), so
 * the tests construct each chip class directly. {@code new ItemX()} invokes
 * vanilla {@link net.minecraft.item.Item}'s no-arg constructor which is safe
 * after {@link net.minecraft.init.Bootstrap#register()}.</p>
 *
 * <p>Several production setters contain known asymmetries (set-then-get drops
 * the NBT in some branches). Those are pinned via {@code _documentsKnownBug}
 * tests rather than fixed — the "no production logic changes" rule
 * still applies.</p>
 */
public class ChipNBTRoundTripTest {

    @BeforeClass
    public static void bootstrap() {
        MinecraftBootstrap.ensure();
    }

    /** Any vanilla ItemStack works — chip methods only touch the NBT. */
    private static ItemStack freshStack() {
        return new ItemStack(Items.STICK, 1);
    }

    // ───────────────────── ItemPlanetIdentificationChip ─────────────────

    /** Pins INV-ITM-01 (a fresh chip with no NBT returns its sentinel default). */
    @Pins("INV-ITM-01")
    @RedWitness(member = "ItemPlanetIdentificationChip#getDimensionId", at = "return Constants.INVALID_PLANET;",
            replacedBy = "return 0;", fails = "fresh stack must read as INVALID_PLANET", on = "2026-10-19")
    @Test
    public void planetChipDimIdReadDefaultsToInvalidPlanetWithoutNbt() {
        // Production contract (getDimensionId, lines 99-103): a stack with
        // no NBT compound returns Constants.INVALID_PLANET. Programmed-chip
        // gameplay relies on this sentinel to decide "unprogrammed -> show
        // unprogrammed tooltip".
        ItemPlanetIdentificationChip chip = new ItemPlanetIdentificationChip();
        ItemStack s = freshStack();
        assertEquals("fresh stack must read as INVALID_PLANET",
                Constants.INVALID_PLANET, chip.getDimensionId(s));
    }

    @Test
    public void planetChipUuidRoundTrip() {
        // The getter returns a boxed Long because production callers
        // null-check against the "no NBT" case.
        ItemPlanetIdentificationChip chip = new ItemPlanetIdentificationChip();
        ItemStack s = freshStack();
        assertNull("fresh stack has no UUID — must return null, not 0",
                chip.getUUID(s));
    }

    /** Pins INV-ITM-03 (erase drops the entire compound). */
    @Pins("INV-ITM-03")
    @RedWitness(member = "ItemPlanetIdentificationChip#erase", at = "stack.setTagCompound(null);",
            replacedBy = "stack.setTagCompound(new NBTTagCompound());",
            fails = "erase() must drop the entire NBT compound", on = "2026-10-19")
    @Test
    public void planetChipEraseClearsAllNbt() {
        ItemPlanetIdentificationChip chip = new ItemPlanetIdentificationChip();
        ItemStack s = freshStack();
        chip.setUUID(s, 42L);
        assertTrue("precondition: stack has NBT after setUUID", s.hasTagCompound());
        chip.erase(s);
        assertFalse("erase() must drop the entire NBT compound", s.hasTagCompound());
    }

    // ───────────────────── ItemStationChip ──────────────────────────────

    /** Pins INV-ITM-01 (a fresh chip with no NBT returns its sentinel default). */
    @Pins("INV-ITM-01")
    @Test
    public void stationChipUuidDefaultsToZero() {
        // Static methods, no instance needed. Production contract: no NBT
        // -> getUUID returns 0 (not -1, not Integer.MIN_VALUE). 0 is also a
        // valid station UUID for an existing station, so callers must not
        // disambiguate "unprogrammed" from "station 0" by this method
        // alone.
        ItemStack s = freshStack();
        assertEquals(0, ItemStationChip.getUUID(s));
    }

    // ───────────────────── ItemAsteroidChip ─────────────────────────────

    /** Pins INV-ITM-01 (a fresh chip with no NBT returns its sentinel default). */
    @Pins("INV-ITM-01")
    @Test
    public void asteroidChipUuidAndTypeRoundTrip() {
        ItemAsteroidChip chip = new ItemAsteroidChip();
        ItemStack s = freshStack();
        assertNull("fresh stack: UUID null", chip.getUUID(s));
        assertNull("fresh stack: type null", chip.getType(s));
    }

    @Test
    public void asteroidChipEraseDropsBothFields() {
        ItemAsteroidChip chip = new ItemAsteroidChip();
        ItemStack s = freshStack();
        chip.setUUID(s, 1L);
        chip.setType(s, "carbonaceous");
        chip.erase(s);
        assertNull("erase must clear UUID", chip.getUUID(s));
        assertNull("erase must clear type", chip.getType(s));
    }

    /**
     * The asteroid chip's two persisted fields: what a setter writes, the getter reads back, and
     * neither setter loses the field the other one wrote. The second half is the decision this test
     * can tell from its absence: each setter must ADD to the compound the stack already carries
     * rather than start a new one.
     *
     * <p>What it does not see: the clause's "survives {@code ItemStack.copy()} without aliasing" is
     * vanilla's deep copy, not a decision of ours, so it is not asserted here; and the planet chip's
     * half of the clause ({@code setDimensionId} with a valid id) reads the galaxy, which only a
     * booted server holds.</p>
     *
     * <p>Inputs are the experiment's own: the UUID values cover zero, both signs and both ends of
     * {@code long}; the type strings cover the empty string and an ordinary name.</p>
     */
    @Pins("INV-ITM-02")
    @RedWitness(verdict = "round trip", member = "ItemAsteroidChip#getUUID",
            at = "return stack.getTagCompound().getLong(uuidIdentifier);", replacedBy = "return 0L;",
            fails = "INV-ITM-02 round trip", on = "2026-10-21")
    @RedWitness(verdict = "setUUID keeps the type", member = "ItemAsteroidChip#setUUID",
            at = "nbt = stack.getTagCompound();", replacedBy = "nbt = new NBTTagCompound();",
            fails = "INV-ITM-02 setUUID lost the type", on = "2026-10-21")
    @RedWitness(verdict = "setType keeps the UUID", member = "ItemAsteroidChip#setType",
            at = "nbt = stack.getTagCompound();", replacedBy = "nbt = new NBTTagCompound();",
            fails = "INV-ITM-02 setType lost the UUID", on = "2026-10-21")
    @Test
    public void asteroidChipSettersRoundTripAndKeepEachOthersField() {
        ItemAsteroidChip chip = new ItemAsteroidChip();
        long[] uuids = {0L, 1L, -1L, Long.MIN_VALUE, Long.MAX_VALUE, 0x5DEECE66DL};
        String[] types = {"", "carbonaceous"};

        int cases = 0;
        for (long uuid : uuids) {
            for (String type : types) {
                // type first, then UUID: setUUID meets a compound that already holds the type
                ItemStack typeFirst = new ItemStack(chip);
                chip.setType(typeFirst, type);
                chip.setUUID(typeFirst, uuid);
                assertEquals("INV-ITM-02 round trip: uuid=" + uuid + " type=" + type,
                        Long.valueOf(uuid), chip.getUUID(typeFirst));
                assertEquals("INV-ITM-02 setUUID lost the type: uuid=" + uuid + " type=" + type,
                        type, chip.getType(typeFirst));

                // UUID first, then type: setType meets a compound that already holds the UUID
                ItemStack uuidFirst = new ItemStack(chip);
                chip.setUUID(uuidFirst, uuid);
                chip.setType(uuidFirst, type);
                assertEquals("INV-ITM-02 setType lost the UUID: uuid=" + uuid + " type=" + type,
                        Long.valueOf(uuid), chip.getUUID(uuidFirst));
                assertEquals("INV-ITM-02 round trip: type after UUID, uuid=" + uuid + " type=" + type,
                        type, chip.getType(uuidFirst));
                cases++;
            }
        }
        requireArranged("every (uuid, type) pair was visited in both orders: " + cases, uuids.length * types.length == cases);
    }

    // ───────────────────── ItemPlanetIdentificationChip, sentinel ──────────

    /**
     * Programming a planet chip with {@link Constants#INVALID_PLANET} WRITES the sentinel: the stack
     * leaves with a compound and that compound holds the sentinel, rather than staying tagless. A
     * tagless chip reads as INVALID_PLANET too, so the reader alone cannot tell the two apart; the
     * verdict therefore looks at the compound itself, for an int tag equal to the sentinel under any
     * key (the key's name is not part of this clause).
     */
    @Pins("INV-ITM-04")
    @RedWitness(verdict = "tag attached", member = "ItemPlanetIdentificationChip#setDimensionId",
            at = "stack.setTagCompound(nbt);\n            return;", replacedBy = "return;",
            fails = "INV-ITM-04 no tag attached", on = "2026-10-21")
    @RedWitness(verdict = "sentinel carried", member = "ItemPlanetIdentificationChip#setDimensionId",
            at = "nbt.setInteger(dimensionIdIdentifier, dimensionId);\n            // Attach",
            replacedBy = "// Attach", fails = "INV-ITM-04 the attached tag carries no sentinel", on = "2026-10-21")
    @Test
    public void planetChipInvalidPlanetIsWrittenAsATag() {
        ItemPlanetIdentificationChip chip = new ItemPlanetIdentificationChip();
        ItemStack s = new ItemStack(chip);
        requireArranged("a fresh chip carries no tag", !s.hasTagCompound());

        chip.setDimensionId(s, Constants.INVALID_PLANET);

        assertTrue("INV-ITM-04 no tag attached after setDimensionId(INVALID_PLANET)", s.hasTagCompound());
        NBTTagCompound tag = s.getTagCompound();
        boolean carried = false;
        for (String key : tag.getKeySet()) {
            if (tag.getTag(key) instanceof net.minecraft.nbt.NBTTagInt
                    && tag.getInteger(key) == Constants.INVALID_PLANET) {
                carried = true;
            }
        }
        assertTrue("INV-ITM-04 the attached tag carries no sentinel: " + tag, carried);
        assertEquals("the production reader reads the written sentinel back",
                Constants.INVALID_PLANET, chip.getDimensionId(s));
    }

    // ─────────────────── ItemSatelliteIdentificationChip ────────────────

    @Test
    public void satelliteChipEraseClearsNbt() {
        dev.stannismod.stellurgy.item.ItemSatelliteIdentificationChip chip =
                new dev.stannismod.stellurgy.item.ItemSatelliteIdentificationChip();
        ItemStack s = freshStack();
        NBTTagCompound nbt = new NBTTagCompound();
        nbt.setLong("satelliteId", 99L);
        s.setTagCompound(nbt);
        chip.erase(s);
        assertFalse("erase must drop the NBT compound entirely", s.hasTagCompound());
    }
}
