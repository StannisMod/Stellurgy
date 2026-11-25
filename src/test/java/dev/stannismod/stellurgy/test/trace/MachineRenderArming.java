package dev.stannismod.stellurgy.test.trace;

import dev.stannismod.stellurgy.libvulpes.tile.multiblock.TileMultiBlock;
import dev.stannismod.stellurgy.test.mixin.MixinMachineRenderAccess;

/** Readiness of one already formed client multiblock, for one actual TESR call. */
public final class MachineRenderArming implements TraceWindow {
    private final int x, y, z;
    private final boolean ready;
    private int handle, parts;
    private boolean pending = true;
    private MachineRenderArming(int x, int y, int z, boolean ready) { this.x = x; this.y = y; this.z = z; this.ready = ready; }
    public static int open(int x, int y, int z, int ready) {
        MachineRenderArming request = new MachineRenderArming(x, y, z, ready != 0);
        request.handle = SideTrace.client().open(request); return request.handle;
    }
    public static int close(int handle) { return SideTrace.client().close(handle, MachineRenderArming.class).pending ? 0 : 1; }
    public static MachineRenderArming take(TileMultiBlock tile) {
        for (MachineRenderArming request : SideTrace.client().windows(MachineRenderArming.class)) {
            if (request.pending && tile.getWorld().provider.getDimension() == 0 && tile.getPos().getX() == request.x
                    && tile.getPos().getY() == request.y && tile.getPos().getZ() == request.z && tile.canRender()) {
                request.pending = false;
                ((MixinMachineRenderAccess) tile).stellurgyTest$setRenderable(request.ready);
                return request;
            }
        }
        return null;
    }
    public void part() { parts++; }
    public void finish(TileMultiBlock tile) {
        try {
            TestTrace.recordHere("machine_render_snapshot", "\"handle\":" + handle + ",\"type\":\"" + tile.getClass().getSimpleName()
                    + "\",\"ready\":" + tile.canRender() + ",\"complete\":" + tile.isComplete() + ",\"parts\":" + parts);
        } finally { ((MixinMachineRenderAccess) tile).stellurgyTest$setRenderable(true); }
    }
}
