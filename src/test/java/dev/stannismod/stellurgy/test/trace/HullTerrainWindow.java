package dev.stannismod.stellurgy.test.trace;

import net.minecraft.util.math.BlockPos;
import net.minecraft.world.ChunkCache;
import org.joml.Vector3d;
import org.valkyrienskies.mod.common.collision.HullDistance;
import org.valkyrienskies.mod.common.collision.TerrainShape;
import org.valkyrienskies.mod.common.ships.ship_transform.ShipTransform;
import org.valkyrienskies.mod.common.ships.ship_world.PhysicsObject;
import org.valkyrienskies.api.TransformType;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

/**
 * Measures actual envelope-cell corners against terrain at each collider pose, independently of where
 * collision samples lie within those cells. Physics writes; open/close run on the game thread; the
 * monitor publishes one complete summary after the requested physics span. Unlike the body's bounded
 * {@link ChunkCache}, the oracle snapshots the whole loaded, static test plot on the game thread.
 * Distances to its exposed unit rectangles are independent of {@link TerrainShape}; they saturate
 * at one block, which still rejects every penetration beyond the one-pixel acceptance bound.
 */
public final class HullTerrainWindow implements TraceWindow {
    private final int dim;
    private final int x;
    private final int y;
    private final int z;
    private final double spanSeconds;
    private final int terrainX;
    private final int terrainZ;
    private final int terrainSize;
    private final boolean[] terrain;
    private int handle;
    private PhysicsObject ship;
    private HullDistance geometry;
    private final List<Vector3d> corners = new ArrayList<>();
    private boolean closed;
    private int steps;
    private int near;
    private int uncovered;
    private double seconds;
    private double minDistance = Double.POSITIVE_INFINITY;
    private double minUpY = 1;
    private double minUpYNear = 1;

    private HullTerrainWindow(int dim, int x, int y, int z, int spanMillis,
                              int terrainX, int terrainZ, int terrainSize, boolean[] terrain) {
        this.dim = dim;
        this.x = x;
        this.y = y;
        this.z = z;
        this.spanSeconds = spanMillis / 1000.0;
        this.terrainX = terrainX;
        this.terrainZ = terrainZ;
        this.terrainSize = terrainSize;
        this.terrain = terrain;
    }

    public static int open(int dim, int x, int y, int z, int spanMillis,
                           int terrainX, int terrainZ, int terrainSize) {
        if (spanMillis <= 0) throw new IllegalArgumentException("a terrain window needs a positive span");
        net.minecraft.world.WorldServer world = net.minecraftforge.fml.common.FMLCommonHandler.instance()
                .getMinecraftServerInstance().getWorld(dim);
        if (world == null) throw new IllegalStateException("terrain world is not loaded: " + dim);
        boolean[] terrain = new boolean[terrainSize * 256 * terrainSize];
        for (int cx = terrainX >> 4; cx <= (terrainX + terrainSize - 1) >> 4; cx++) {
            for (int cz = terrainZ >> 4; cz <= (terrainZ + terrainSize - 1) >> 4; cz++) {
                net.minecraft.world.chunk.Chunk chunk = world.getChunkProvider().getLoadedChunk(cx, cz);
                if (chunk == null) throw new IllegalStateException("terrain plot chunk not loaded: " + cx + "," + cz);
                for (int wx = Math.max(terrainX, cx * 16); wx < Math.min(terrainX + terrainSize, cx * 16 + 16); wx++) {
                    for (int wz = Math.max(terrainZ, cz * 16); wz < Math.min(terrainZ + terrainSize, cz * 16 + 16); wz++) {
                        for (int wy = 0; wy < 256; wy++) {
                            terrain[((wx - terrainX) * 256 + wy) * terrainSize + wz - terrainZ] =
                                    chunk.getBlockState(new BlockPos(wx, wy, wz)).getMaterial().isSolid();
                        }
                    }
                }
            }
        }
        HullTerrainWindow window = new HullTerrainWindow(dim, x, y, z, spanMillis,
                terrainX, terrainZ, terrainSize, terrain);
        synchronized (window) {
            window.handle = SideTrace.here().open(window);
            return window.handle;
        }
    }

    public static int close(int handle) {
        HullTerrainWindow window = SideTrace.here().window(handle, HullTerrainWindow.class);
        synchronized (window) { window.closed = true; }
        SideTrace.here().close(handle, HullTerrainWindow.class);
        return handle;
    }

    public static void stepped(PhysicsObject body) {
        for (HullTerrainWindow window : SideTrace.of(body.getWorld()).windows(HullTerrainWindow.class)) {
            window.sample(body);
        }
    }

    private boolean solid(int wx, int wy, int wz) {
        if (wy < 0 || wy >= 256) return false;
        return terrain[((wx - terrainX) * 256 + wy) * terrainSize + wz - terrainZ];
    }

    private double distanceWithinOneBlock(double x, double y, double z) {
        int cx = (int) Math.floor(x), cy = (int) Math.floor(y), cz = (int) Math.floor(z);
        double bestSquared = 1;
        for (int bx = cx - 1; bx <= cx + 1; bx++) {
            for (int by = cy - 1; by <= cy + 1; by++) {
                for (int bz = cz - 1; bz <= cz + 1; bz++) {
                    if (!solid(bx, by, bz)) continue;
                    for (int axis = 0; axis < 3; axis++) {
                        for (int side = 0; side < 2; side++) {
                            double delta = (axis == 0 ? x - bx : axis == 1 ? y - by : z - bz) - side;
                            if (delta * delta >= bestSquared) continue;
                            int sign = side * 2 - 1;
                            if (solid(bx + (axis == 0 ? sign : 0), by + (axis == 1 ? sign : 0),
                                    bz + (axis == 2 ? sign : 0))) continue;
                            double dx = axis == 0 ? delta : x - Math.max(bx, Math.min(bx + 1, x));
                            double dy = axis == 1 ? delta : y - Math.max(by, Math.min(by + 1, y));
                            double dz = axis == 2 ? delta : z - Math.max(bz, Math.min(bz + 1, z));
                            bestSquared = Math.min(bestSquared, dx * dx + dy * dy + dz * dz);
                        }
                    }
                }
            }
        }
        return (solid(cx, cy, cz) ? -1 : 1) * Math.sqrt(bestSquared);
    }

    private synchronized void sample(PhysicsObject body) {
        if (closed || body.getWorld().provider.getDimension() != dim) return;
        if (ship == null && body.getBlockPositions().contains(x, y, z)) ship = body;
        if (ship != body) return;
        HullDistance hull = body.getPhysicsCalculations().getWorldCollision().stepHull();
        ShipTransform pose = body.getPhysicsCalculations().getWorldCollision().stepPose();
        if (hull == null || pose == null) { uncovered++; return; }
        if (hull != geometry) {
            geometry = hull;
            corners.clear();
            Set<BlockPos> distinct = new HashSet<>();
            for (HullDistance.SurfacePoint p : hull.surfacePoints()) {
                for (int c = 0; c < 8; c++) {
                    distinct.add(new BlockPos(p.cellX() + (c & 1), p.cellY() + ((c >> 1) & 1),
                            p.cellZ() + ((c >> 2) & 1)));
                }
            }
            for (BlockPos p : distinct) corners.add(new Vector3d(p.getX(), p.getY(), p.getZ()));
        }
        Vector3d point = new Vector3d();
        pose.transformDirection(point.set(0, 1, 0), TransformType.SUBSPACE_TO_GLOBAL);
        double upY = point.y;
        minUpY = Math.min(minUpY, upY);
        for (Vector3d corner : corners) {
            pose.transformPosition(point.set(corner), TransformType.SUBSPACE_TO_GLOBAL);
            int cx = (int) Math.floor(point.x), cy = (int) Math.floor(point.y), cz = (int) Math.floor(point.z);
            if (cx - 1 < terrainX || cz - 1 < terrainZ || cx + 1 >= terrainX + terrainSize
                    || cz + 1 >= terrainZ + terrainSize) { uncovered++; continue; }
            boolean adjacent = false;
            for (int dx = -1; dx <= 1 && !adjacent; dx++) {
                for (int dy = -1; dy <= 1 && !adjacent; dy++) {
                    for (int dz = -1; dz <= 1; dz++) {
                        if (solid(cx + dx, cy + dy, cz + dz)) { adjacent = true; break; }
                    }
                }
            }
            if (!adjacent) continue;
            double distance = distanceWithinOneBlock(point.x, point.y, point.z);
            minDistance = Math.min(minDistance, distance);
            if (distance <= org.valkyrienskies.mod.common.collision.ContactSolve.SKIN_MARGIN) {
                near++;
                minUpYNear = Math.min(minUpYNear, upY);
            }
        }
        if (steps++ > 0) seconds += body.getPhysicsCalculations().getPhysicsTimeDeltaPerPhysTick();
        if (seconds >= spanSeconds) {
            closed = true;
            TestTrace.record(body.getWorld(), "hull_terrain_span", "\"handle\":" + handle
                    + ",\"afcX\":" + x + ",\"afcY\":" + y + ",\"afcZ\":" + z
                    + ",\"steps\":" + steps + ",\"engineSeconds\":" + seconds + ",\"near\":" + near
                    + ",\"uncovered\":" + uncovered + ",\"minUpY\":" + minUpY
                    + ",\"minUpYNear\":" + minUpYNear + ",\"minDistance\":"
                    + (Double.isFinite(minDistance) ? minDistance : "null"));
        }
    }
}
