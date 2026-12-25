package dev.stannismod.stellurgy.test.trace;

import dev.stannismod.stellurgy.tile.multiblock.machine.TileComparatorController;
import net.minecraft.tileentity.TileEntity;
import net.minecraft.util.math.BlockPos;
import net.minecraft.world.World;
import net.minecraftforge.common.DimensionManager;

import java.util.List;

/**
 * One position at which {@code World.removeTileEntity} is suppressed while a scenario cuts the
 * block to {@code air} - see {@code MixinWorldOrphanTileCut} for where it is read.
 *
 * <p>Cutting a block to {@code air} writes the new state into the chunk's block storage first and
 * only then asks for tile removal. Holding removal for the duration of that single block write
 * leaves the scenario's tile still in the chunk's tile map and in {@code tickableTileEntities},
 * still valid, on a cell that already reads {@code air} - the orphan a controller must survive.
 * The window is closed before the scenario runs any observation ticks.</p>
 *
 * <p>Scoped to one exact dimension and block position; every other position and every other world
 * remove tiles normally. Server thread only. Written as {@code orphan_tile_cut} on close:
 * {@code suppressed} counts how many removal calls the window refused, {@code tilePresent} and
 * {@code ticking} report what the world still holds at the position after the window closed.</p>
 *
 * <p>Test source set: absent from a released jar.</p>
 */
public final class OrphanTileCutWindow implements TraceWindow {

    private final int dim;
    private final BlockPos pos;
    private int suppressed;

    private OrphanTileCutWindow(int dim, BlockPos pos) {
        this.dim = dim;
        this.pos = pos;
    }

    /** Open a window suppressing tile removal at ({@code x}, {@code y}, {@code z}) of {@code dim}. */
    public static int open(int dim, int x, int y, int z) {
        return SideTrace.here().open(new OrphanTileCutWindow(dim, new BlockPos(x, y, z)));
    }

    /** End the window and record how many removals it refused and the tile's state afterwards. */
    public static int close(int handle) {
        OrphanTileCutWindow closed = SideTrace.here().close(handle, OrphanTileCutWindow.class);
        World world = DimensionManager.getWorld(closed.dim);
        TileEntity tile = world == null ? null : world.getTileEntity(closed.pos);
        boolean tilePresent = tile instanceof TileComparatorController && !tile.isInvalid();
        boolean ticking = tilePresent && world.tickableTileEntities.contains(tile);
        TestTrace.recordServer("orphan_tile_cut", "\"dim\":" + closed.dim
                + ",\"x\":" + closed.pos.getX() + ",\"y\":" + closed.pos.getY()
                + ",\"z\":" + closed.pos.getZ() + ",\"suppressed\":" + closed.suppressed
                + ",\"tilePresent\":" + tilePresent + ",\"ticking\":" + ticking);
        return closed.suppressed;
    }

    /** Whether removal of {@code pos} in {@code world} is held by an open window; counts a match. */
    public static boolean suppressRemoval(World world, BlockPos pos) {
        if (world == null || world.isRemote || pos == null) {
            return false;
        }
        List<OrphanTileCutWindow> open = SideTrace.of(world).windows(OrphanTileCutWindow.class);
        for (int i = 0; i < open.size(); i++) {
            OrphanTileCutWindow window = open.get(i);
            if (window.dim == world.provider.getDimension() && window.pos.equals(pos)) {
                window.suppressed++;
                return true;
            }
        }
        return false;
    }
}
