package dev.stannismod.stellurgy.test.trace;

/** One frame's replicated parent id, with the real world/provider and actual draw left in place. */
public final class WarpSkyArming implements TraceWindow {
    private final int dimension, parent;
    private int handle, streaks, rotations;
    private boolean pending = true;
    private WarpSkyArming(int dimension, int parent) { this.dimension = dimension; this.parent = parent; }
    public static int open(int dimension, int parent) {
        WarpSkyArming request = new WarpSkyArming(dimension, parent);
        request.handle = SideTrace.client().open(request); return request.handle;
    }
    public static int close(int handle) { return SideTrace.client().close(handle, WarpSkyArming.class).pending ? 0 : 1; }
    public static WarpSkyArming take(int dimension) {
        for (WarpSkyArming request : SideTrace.client().windows(WarpSkyArming.class)) {
            if (request.pending && request.dimension == dimension) { request.pending = false; return request; }
        }
        return null;
    }
    public int parent() { return parent; }
    public void streak() { streaks++; }
    public void rotation() { rotations++; }
    public void finish() {
        TestTrace.recordHere("warp_sky_snapshot", "\"handle\":" + handle + ",\"dim\":" + dimension
                + ",\"parent\":" + parent + ",\"streaks\":" + streaks + ",\"rotations\":" + rotations);
    }
}
