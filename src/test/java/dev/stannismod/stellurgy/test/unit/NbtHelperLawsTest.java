package dev.stannismod.stellurgy.test.unit;

import dev.stannismod.stellurgy.test.MinecraftBootstrap;
import dev.stannismod.stellurgy.test.contract.Pins;
import dev.stannismod.stellurgy.test.contract.RedWitness;
import dev.stannismod.stellurgy.util.nbt.NBTHelper;
import net.minecraft.block.state.IBlockState;
import net.minecraft.init.Blocks;
import net.minecraft.nbt.NBTBase;
import net.minecraft.nbt.NBTTagCompound;
import net.minecraft.nbt.NBTTagDouble;
import net.minecraft.nbt.NBTTagLong;
import net.minecraft.nbt.NBTTagString;
import net.minecraft.tileentity.TileEntity;
import net.minecraft.tileentity.TileEntityChest;
import net.minecraft.util.math.AxisAlignedBB;
import net.minecraft.util.math.BlockPos;
import net.minecraftforge.common.util.Constants;
import org.junit.BeforeClass;
import org.junit.Test;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

/**
 * The value shapes the util-core NBT toolkit ({@link NBTHelper}) promises every subsystem that stores
 * through it: INV-NBT-01 (a null block state or tile entity crosses as the {@code "null"} sentinel and
 * comes back as null), INV-NBT-03 (a {@code BlockPos} is one long) and INV-NBT-05 (an AABB keeps its six
 * doubles). Each is a save-format law, so each runs through the production writer AND reader, and each
 * writer's output is also compared with the shape the clause states, computed from the declared inputs
 * — a writer and a reader that shared one wrong shape would agree with each other.
 *
 * <p>What it does NOT see: the subsystems that consume these shapes (a rocket blob, a station, a
 * mission) — only that the helper writes and reads the shape the clause names. Vanilla's registries
 * are borrowed through {@link MinecraftBootstrap#ensure()} for a real block state and a real tile entity;
 * nothing of the mod is booted.</p>
 */
public class NbtHelperLawsTest {

    @BeforeClass
    public static void bootstrap() {
        MinecraftBootstrap.ensure();
    }

    /**
     * The sentinel the clause names: a string tag reading {@code "null"} (MECH-NBT-03, util-core
     * nbt-helpers), built from the clause's text rather than read off the helper.
     */
    private static NBTBase sentinel() {
        return new NBTTagString("null");
    }

    /**
     * INV-NBT-01, the block-state half: a null state is written as the sentinel and the sentinel is read
     * back as null, while a real state (granite, a block whose meta is not zero) is written as something
     * else and read back as itself — the positive half on the same pair, so the null verdicts cannot
     * hold on a helper that answers the sentinel and null for everything.
     */
    @Pins("INV-NBT-01")
    @RedWitness(verdict = "null state written", member = "NBTHelper#writeState", at = "return NBT_NULL;",
            replacedBy = "return new NBTTagCompound();",
            fails = "INV-NBT-01: a null block state must be written as the \"null\" sentinel", on = "2026-10-21")
    @RedWitness(verdict = "sentinel read", member = "NBTHelper#readState", at = "return null;",
            replacedBy = "return net.minecraft.init.Blocks.AIR.getDefaultState();",
            fails = "INV-NBT-01: the sentinel must be read back as a null block state", on = "2026-10-21")
    @RedWitness(verdict = "real state written", member = "NBTHelper#writeState", at = "if (state == null) {",
            replacedBy = "if (Boolean.TRUE) {",
            fails = "INV-NBT-01: a real block state must not be written as the sentinel", on = "2026-10-21")
    @RedWitness(verdict = "real state read", member = "NBTHelper#readState", at = "if (nbt.equals(NBT_NULL)) {",
            replacedBy = "if (Boolean.TRUE) {",
            fails = "INV-NBT-01: a real block state must be read back as itself", on = "2026-10-21")
    @Test
    public void aNullBlockStateCrossesAsTheSentinelAndARealOneAsItself() {
        IBlockState granite = Blocks.STONE.getStateFromMeta(1);

        NBTBase writtenNull = NBTHelper.writeState(null);
        NBTBase writtenReal = NBTHelper.writeState(granite);

        assertEquals("INV-NBT-01: a null block state must be written as the \"null\" sentinel",
                sentinel(), writtenNull);
        assertTrue("INV-NBT-01: a real block state must not be written as the sentinel, got " + writtenReal,
                !sentinel().equals(writtenReal));
        assertNull("INV-NBT-01: the sentinel must be read back as a null block state",
                NBTHelper.readState(writtenNull));
        assertEquals("INV-NBT-01: a real block state must be read back as itself",
                granite, NBTHelper.readState(writtenReal));
    }

    /**
     * INV-NBT-01, the tile-entity half: a null tile entity is written as the sentinel and the sentinel is
     * read back as null, while a real one (a vanilla chest) is written as its compound and read back as a
     * chest — the positive half on the same pair.
     */
    @Pins("INV-NBT-01")
    @RedWitness(verdict = "null tile written", member = "NBTHelper#writeTileEntity", at = "return NBT_NULL;",
            replacedBy = "return new NBTTagCompound();",
            fails = "INV-NBT-01: a null tile entity must be written as the \"null\" sentinel", on = "2026-10-21")
    @RedWitness(verdict = "sentinel read", member = "NBTHelper#readTileEntity(NBTBase,World)", at = "return null;",
            replacedBy = "return new net.minecraft.tileentity.TileEntityChest();",
            fails = "INV-NBT-01: the sentinel must be read back as a null tile entity", on = "2026-10-21")
    @RedWitness(verdict = "real tile written", member = "NBTHelper#writeTileEntity", at = "if (tileEntity == null) {",
            replacedBy = "if (Boolean.TRUE) {",
            fails = "INV-NBT-01: a real tile entity must not be written as the sentinel", on = "2026-10-21")
    @RedWitness(verdict = "real tile read", member = "NBTHelper#readTileEntity(NBTBase,World)",
            at = "if (nbt.equals(NBT_NULL)) {", replacedBy = "if (Boolean.TRUE) {",
            fails = "INV-NBT-01: a real tile entity must be read back as a tile of its kind", on = "2026-10-21")
    @Test
    public void aNullTileEntityCrossesAsTheSentinelAndARealOneAsItself() {
        TileEntityChest chest = new TileEntityChest();
        chest.setPos(new BlockPos(3, 70, -9));

        NBTBase writtenNull = NBTHelper.writeTileEntity(null);
        NBTBase writtenReal = NBTHelper.writeTileEntity(chest);

        assertEquals("INV-NBT-01: a null tile entity must be written as the \"null\" sentinel",
                sentinel(), writtenNull);
        assertTrue("INV-NBT-01: a real tile entity must not be written as the sentinel, got " + writtenReal,
                !sentinel().equals(writtenReal));
        assertNull("INV-NBT-01: the sentinel must be read back as a null tile entity",
                NBTHelper.readTileEntity(writtenNull));
        TileEntity readReal = NBTHelper.readTileEntity(writtenReal);
        assertTrue("INV-NBT-01: a real tile entity must be read back as a tile of its kind, got " + readReal,
                readReal instanceof TileEntityChest && chest.getPos().equals(readReal.getPos()));
    }

    /**
     * INV-NBT-03: a {@code BlockPos} is stored as ONE long — {@code BlockPos#toLong}, the packing the clause
     * names — through both of the helper's forms (keyed into a compound, and as a bare tag), and read back
     * from that long. The positions span the packing's whole width: the origin, both signs of x and z at the
     * world border, and a y below zero, so a reader that took fewer than 64 bits would lose one of them.
     */
    @Pins("INV-NBT-03")
    @RedWitness(verdict = "keyed writer", member = "NBTHelper#writeBlockPos(String,BlockPos,NBTTagCompound)",
            at = "compound.setLong(key, pos.toLong());",
            replacedBy = "compound.setIntArray(key, new int[]{pos.getX(), pos.getY(), pos.getZ()});",
            fails = "INV-NBT-03: the keyed writer must store one long", on = "2026-10-21")
    @RedWitness(verdict = "keyed reader", member = "NBTHelper#readBlockPos(String,NBTTagCompound)",
            at = "compound.getLong(key)", replacedBy = "compound.getInteger(key)",
            fails = "INV-NBT-03: the keyed reader must read the position back from the long", on = "2026-10-21")
    @RedWitness(verdict = "tag writer", member = "NBTHelper#writeBlockPos(BlockPos)",
            at = "return new NBTTagLong(pos.toLong());",
            replacedBy = "return new NBTTagIntArray(new int[]{pos.getX(), pos.getY(), pos.getZ()});",
            fails = "INV-NBT-03: the tag writer must answer one long", on = "2026-10-21")
    @RedWitness(verdict = "tag reader", member = "NBTHelper#readBlockPos(NBTBase)",
            at = "((NBTTagLong) nbt).getLong()", replacedBy = "((NBTTagLong) nbt).getInt()",
            fails = "INV-NBT-03: the tag reader must read the position back from the long", on = "2026-10-21")
    @Test
    public void aBlockPosIsStoredAsOneLong() {
        BlockPos[] positions = {
                BlockPos.ORIGIN,
                new BlockPos(29_999_999, 255, -29_999_999),
                new BlockPos(-30_000_000, -64, 30_000_000),
                new BlockPos(1, 2, 3),
        };
        for (BlockPos pos : positions) {
            NBTTagCompound compound = new NBTTagCompound();
            NBTHelper.writeBlockPos("p", pos, compound);
            assertTrue("INV-NBT-03: the keyed writer must store one long, got " + compound.getTag("p") + " for " + pos,
                    compound.hasKey("p", Constants.NBT.TAG_LONG) && compound.getLong("p") == pos.toLong());
            assertEquals("INV-NBT-03: the keyed reader must read the position back from the long",
                    pos, NBTHelper.readBlockPos("p", compound));

            NBTBase tag = NBTHelper.writeBlockPos(pos);
            assertTrue("INV-NBT-03: the tag writer must answer one long, got " + tag + " for " + pos,
                    tag instanceof NBTTagLong && ((NBTTagLong) tag).getLong() == pos.toLong());
            assertEquals("INV-NBT-03: the tag reader must read the position back from the long",
                    pos, NBTHelper.readBlockPos(tag));
        }
    }

    /**
     * INV-NBT-05: an AABB is stored as a compound of six DOUBLES under the clause's keys, and read back
     * as the same box. The corners are fractions no float can hold exactly, and of both signs, so a
     * writer or reader that narrowed a coordinate would change it.
     */
    @Pins("INV-NBT-05")
    @RedWitness(verdict = "writer", member = "NBTHelper#writeAABB", at = ".setDouble(\"minX\", aabb.minX)",
            replacedBy = ".setFloat(\"minX\", (float) aabb.minX)",
            fails = "INV-NBT-05: the writer must store minX as a double", on = "2026-10-21")
    @RedWitness(verdict = "reader", member = "NBTHelper#readAABB", at = "tag.getDouble(\"maxZ\")",
            replacedBy = "(float) tag.getDouble(\"maxZ\")",
            fails = "INV-NBT-05: the reader must give back the box that was written", on = "2026-10-21")
    @Test
    public void anAabbKeepsItsSixDoubles() {
        AxisAlignedBB box = new AxisAlignedBB(-1234.5678901234, 0.1, -0.3, 98765.4321098765, 255.7, 1.0 / 3.0);
        NBTTagCompound compound = new NBTTagCompound();

        NBTHelper.writeAABB("box", compound, box);

        NBTTagCompound shape = compound.getCompoundTag("box");
        String[] keys = {"minX", "minY", "minZ", "maxX", "maxY", "maxZ"};
        double[] expected = {box.minX, box.minY, box.minZ, box.maxX, box.maxY, box.maxZ};
        for (int i = 0; i < keys.length; i++) {
            NBTBase value = shape.getTag(keys[i]);
            assertTrue("INV-NBT-05: the writer must store " + keys[i] + " as a double, got " + value,
                    value instanceof NBTTagDouble && ((NBTTagDouble) value).getDouble() == expected[i]);
        }
        assertEquals("INV-NBT-05: the reader must give back the box that was written",
                box, NBTHelper.readAABB("box", compound));
    }
}
