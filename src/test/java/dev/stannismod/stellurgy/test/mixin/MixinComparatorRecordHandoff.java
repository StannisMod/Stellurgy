package dev.stannismod.stellurgy.test.mixin;

import dev.stannismod.stellurgy.item.IMeasurementCarrier;
import dev.stannismod.stellurgy.measurement.MeasurementLog;
import dev.stannismod.stellurgy.measurement.MeasurementRecord;
import dev.stannismod.stellurgy.test.trace.TestTrace;
import dev.stannismod.stellurgy.tile.multiblock.machine.TileComparatorController;
import net.minecraft.item.ItemStack;
import net.minecraft.tileentity.TileEntity;
import net.minecraft.world.World;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Redirect;

/**
 * Observation of the handoff from the comparator controller to its docked carrier: intercepts
 * {@code IMeasurementCarrier#recordMeasurement} inside {@code finishWindow}, records the exact
 * record handed over, then performs the original call with the original arguments and returns
 * what it returned. Lets a test compare what the law handed over with what the stick holds.
 */
@Mixin(TileComparatorController.class)
public abstract class MixinComparatorRecordHandoff {

    /** A constant: the instrument name of this single hook, never shared with another hook. */
    private static final String INSTRUMENT = "comparator_handoff_events";
    /** A constant: the record type this hook publishes. */
    private static final String RECORD_TYPE = "comparator_record_handed";

    @Redirect(method = "finishWindow", at = @At(value = "INVOKE",
            target = "Ldev/stannismod/stellurgy/item/IMeasurementCarrier;recordMeasurement("
                    + "Lnet/minecraft/item/ItemStack;"
                    + "Ldev/stannismod/stellurgy/measurement/MeasurementRecord;)"
                    + "Ldev/stannismod/stellurgy/measurement/MeasurementLog$Outcome;"), require = 1)
    private MeasurementLog.Outcome stellurgyTest$comparatorRecordHandoff(IMeasurementCarrier holder,
                                                                       ItemStack stack,
                                                                       MeasurementRecord record) {
        MeasurementLog.Outcome written = holder.recordMeasurement(stack, record);
        TileEntity self = (TileEntity) (Object) this;
        World world = self.getWorld();
        if (world != null && !world.isRemote && record != null) {
            TestTrace.instrument(world, INSTRUMENT);
            TestTrace.record(world, RECORD_TYPE,
                    "\"dim\":" + world.provider.getDimension()
                            + ",\"x\":" + self.getPos().getX()
                            + ",\"y\":" + self.getPos().getY()
                            + ",\"z\":" + self.getPos().getZ()
                            + ",\"value\":" + TestTrace.fmt(record.value())
                            + ",\"uncertainty\":" + TestTrace.fmt(record.uncertainty())
                            + ",\"observedTick\":" + record.observedTick()
                            + ",\"origin\":\"" + record.origin() + "\""
                            + ",\"kind\":\"" + record.kind().name() + "\""
                            + ",\"quantity\":\"" + record.quantity().key() + "\""
                            + ",\"holderOutcome\":\"" + written.name() + "\"");
        }
        return written;
    }
}
