package dev.stannismod.stellurgy.test.mixin;

import dev.stannismod.stellurgy.test.trace.TestTrace;
import dev.stannismod.stellurgy.tile.multiblock.machine.TileComparatorController;
import net.minecraft.tileentity.TileEntity;
import net.minecraft.world.World;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * Observation of the comparator's operating-status transitions: records an edge of
 * {@code TileComparatorController#setOperatingStatus} only when the requested status differs
 * from the one currently standing on the tile (never a per-tick repeat of an unchanged status).
 */
@Mixin(TileComparatorController.class)
public abstract class MixinComparatorStatusEdge {

    /** A constant: the instrument name of this single hook, never shared with another hook. */
    private static final String INSTRUMENT = "comparator_status_events";
    /** A constant: the record type this hook publishes. */
    private static final String RECORD_TYPE = "comparator_status";

    @Inject(method = "setOperatingStatus", at = @At("HEAD"), require = 1)
    private void stellurgyTest$comparatorStatusEdge(String status, CallbackInfo ci) {
        TileEntity self = (TileEntity) (Object) this;
        World world = self.getWorld();
        if (world == null || world.isRemote || status == null) {
            return;
        }
        TileComparatorController c = (TileComparatorController) (Object) this;
        if (status.equals(c.getOperatingStatus())) {
            return;
        }
        TestTrace.instrument(world, INSTRUMENT);
        TestTrace.record(world, RECORD_TYPE,
                "\"dim\":" + world.provider.getDimension()
                        + ",\"x\":" + self.getPos().getX()
                        + ",\"y\":" + self.getPos().getY()
                        + ",\"z\":" + self.getPos().getZ()
                        + ",\"status\":\"" + status + "\"");
    }
}
