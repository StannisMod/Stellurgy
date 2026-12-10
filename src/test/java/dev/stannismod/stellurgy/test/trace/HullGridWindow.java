package dev.stannismod.stellurgy.test.trace;

/** Records complete collision-grid adoptions for one craft and one point in its block frame. */
public final class HullGridWindow implements TraceWindow {
    private final int dim;
    private final int afcX;
    private final int afcY;
    private final int afcZ;
    private final int cellX;
    private final int cellY;
    private final int cellZ;
    private org.valkyrienskies.mod.common.ships.ship_world.PhysicsObject ship;
    private org.valkyrienskies.mod.common.collision.HullDistance last;
    private boolean closed;

    private HullGridWindow(int dim, int afcX, int afcY, int afcZ, int cellX, int cellY, int cellZ) {
        this.dim = dim;
        this.afcX = afcX;
        this.afcY = afcY;
        this.afcZ = afcZ;
        this.cellX = cellX;
        this.cellY = cellY;
        this.cellZ = cellZ;
    }

    public static int open(int dim, int afcX, int afcY, int afcZ, int cellX, int cellY, int cellZ) {
        return SideTrace.here().open(new HullGridWindow(dim, afcX, afcY, afcZ, cellX, cellY, cellZ));
    }

    public static int close(int handle) {
        HullGridWindow window = SideTrace.here().close(handle, HullGridWindow.class);
        synchronized (window) {
            window.closed = true;
        }
        return handle;
    }

    public static void stepped(org.valkyrienskies.mod.common.ships.ship_world.PhysicsObject ship) {
        for (HullGridWindow window : SideTrace.of(ship.getWorld()).windows(HullGridWindow.class)) {
            window.sample(ship);
        }
    }

    private synchronized void sample(org.valkyrienskies.mod.common.ships.ship_world.PhysicsObject of) {
        if (closed || of.getWorld().provider.getDimension() != dim) {
            return;
        }
        if (ship == null && of.getBlockPositions().contains(afcX, afcY, afcZ)) {
            ship = of;
        }
        if (ship != of) {
            return;
        }
        org.valkyrienskies.mod.common.collision.HullDistance grid =
                of.getPhysicsCalculations().getWorldCollision().stepHull();
        if (grid == null || grid == last) {
            return;
        }
        String phase = last == null ? "baseline" : "adopted";
        last = grid;
        double distance = grid.at(cellX + 0.5D, cellY + 0.5D, cellZ + 0.5D, null);
        TestTrace.record(of.getWorld(), "hull_grid_adopted", "\"afcX\":" + afcX + ",\"afcY\":" + afcY
                + ",\"afcZ\":" + afcZ + ",\"cellX\":" + cellX + ",\"cellY\":" + cellY
                + ",\"cellZ\":" + cellZ + ",\"phase\":\"" + phase + "\",\"distance\":" + distance
                + ",\"sizeX\":" + (grid.maxX() - grid.minX()) + ",\"sizeZ\":" + (grid.maxZ() - grid.minZ()));
    }
}
