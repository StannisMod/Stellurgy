package dev.stannismod.stellurgy.test.mixin;

import dev.stannismod.stellurgy.api.StellurgyConfiguration;
import dev.stannismod.stellurgy.environment.ControlConfiguration;
import dev.stannismod.stellurgy.test.trace.TestTrace;
import dev.stannismod.stellurgy.tile.multiblock.machine.TileComparatorController;
import net.minecraft.tileentity.TileEntity;
import net.minecraft.world.World;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * Observation of the comparator's one measurement decision point:
 * {@code TileComparatorController#finishWindow}, at RETURN, after the window's outcome fields are
 * written and before any port pump can move the docked carrier. Records what THIS window decided
 * (status, overrange flag, control that ran, window length in space ticks, end space tick, and the
 * last recorded reading fields) keyed by the controller's position.
 */
@Mixin(TileComparatorController.class)
public abstract class MixinComparatorWindowDecision {

    /** A constant: the instrument name of this single hook, never shared with another hook. */
    private static final String INSTRUMENT = "comparator_window_events";
    /** A constant: the record type this hook publishes. */
    private static final String RECORD_TYPE = "comparator_window_decided";

    @Inject(method = "finishWindow", at = @At("RETURN"), require = 1)
    private void stellurgyTest$comparatorWindowDecided(TileComparatorController.SiteContext site,
                                                      long windowTicks, long endSpaceTick,
                                                      ControlConfiguration control,
                                                      StellurgyConfiguration cfg,
                                                      CallbackInfo ci) {
        TileEntity self = (TileEntity) (Object) this;
        World world = self.getWorld();
        if (world == null || world.isRemote) {
            return;
        }
        TestTrace.instrument(world, INSTRUMENT);
        TileComparatorController c = (TileComparatorController) (Object) this;
        TestTrace.record(world, RECORD_TYPE,
                "\"dim\":" + world.provider.getDimension()
                        + ",\"x\":" + self.getPos().getX()
                        + ",\"y\":" + self.getPos().getY()
                        + ",\"z\":" + self.getPos().getZ()
                        + ",\"status\":\"" + c.getLastWindowStatus() + "\""
                        + ",\"overrange\":" + c.isLastWindowOverrange()
                        + ",\"control\":\"" + control.name() + "\""
                        + ",\"windowTicks\":" + windowTicks
                        + ",\"endTick\":" + endSpaceTick
                        + ",\"recordTick\":" + c.getLastRecordedTick()
                        + ",\"value\":" + TestTrace.fmt(c.getLastRecordedValue())
                        + ",\"uncertainty\":" + TestTrace.fmt(c.getLastRecordedUncertainty())
                        + ",\"signal\":\"" + c.getLastRecordedSignal() + "\""
                        + ",\"recordsWritten\":" + c.getRecordsWritten()
                        + ",\"overrangeRefusals\":" + c.getOverrangeRefusals());
    }
}
