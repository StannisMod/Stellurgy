package org.valkyrienskies.mod.common.util;

import net.minecraft.util.math.BlockPos;
import org.joml.Vector3d;
import org.valkyrienskies.mod.common.ships.ship_transform.ShipTransform;
import org.valkyrienskies.api.TransformType;

import java.util.function.Function;

/**
 * An entity's squared distance to a point of its world, where that point may be a shipyard address.
 *
 * <p>Vanilla's answer is the square of the distance from the entity's feet to the point — to a block, to
 * its minimum corner — and every vanilla caller compares it against a squared bound. A block aboard a
 * ship has a shipyard address millions of blocks from where the ship shows it, so a point that a loaded
 * ship manages is measured as well where that ship has it in the world, and the nearer of the two
 * counts. Within {@link #NEAR_SQ} by its own address a point is already near and the ship is not asked.</p>
 */
public final class ShipAwareDistance {

    /**
     * Below this plain squared distance the ship placement is not looked up. Eight blocks: vanilla's
     * container reach, the bound most callers compare against.
     */
    private static final double NEAR_SQ = 64.0D;

    private ShipAwareDistance() {
    }

    /**
     * The squared distance from {@code (ex, ey, ez)} to the point {@code (x, y, z)}.
     *
     * @param placement the pose this tick of the loaded ship managing a block, or {@code null} when no
     *                  loaded ship manages it
     */
    public static double toPoint(double ex, double ey, double ez, double x, double y, double z,
                                 Function<BlockPos, ShipTransform> placement) {
        double plain = squared(ex - x, ey - y, ez - z);
        if (plain < NEAR_SQ) {
            return plain;
        }
        return Math.min(plain, toShipPlaced(ex, ey, ez, x, y, z, placement.apply(new BlockPos(x, y, z))));
    }

    /**
     * The squared distance from {@code (ex, ey, ez)} to the block at {@code pos}: to its minimum corner
     * as vanilla measures it, and to its centre where a ship has it.
     *
     * @param placement as for {@link #toPoint}
     */
    public static double toBlock(double ex, double ey, double ez, BlockPos pos,
                                 Function<BlockPos, ShipTransform> placement) {
        double plain = squared(ex - pos.getX(), ey - pos.getY(), ez - pos.getZ());
        if (plain < NEAR_SQ) {
            return plain;
        }
        return Math.min(plain, toShipPlaced(ex, ey, ez, pos.getX() + 0.5D, pos.getY() + 0.5D,
                pos.getZ() + 0.5D, placement.apply(pos)));
    }

    private static double toShipPlaced(double ex, double ey, double ez, double x, double y, double z,
                                       ShipTransform ship) {
        if (ship == null) {
            return Double.POSITIVE_INFINITY;
        }
        Vector3d placed = new Vector3d(x, y, z);
        ship.transformPosition(placed, TransformType.SUBSPACE_TO_GLOBAL);
        return squared(placed.x - ex, placed.y - ey, placed.z - ez);
    }

    private static double squared(double dx, double dy, double dz) {
        return dx * dx + dy * dy + dz * dz;
    }
}
