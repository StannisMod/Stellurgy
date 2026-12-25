package dev.stannismod.stellurgy.test.mixin;

import dev.stannismod.stellurgy.item.IMeasurementCarrier;
import dev.stannismod.stellurgy.test.trace.TestTrace;
import dev.stannismod.stellurgy.tile.TileWirelessTransceiver;
import dev.stannismod.stellurgy.wirelessdata.DataNetwork;
import net.minecraft.item.ItemStack;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/**
 * Observation of the wireless record side-channel's per-pair decision:
 * {@code wireless_record_copied} at RETURN of {@code DataNetwork#exchangeMeasurementRecords}, after any
 * write to the sink carrier's measurements has been committed. Carries both transceivers' coordinates,
 * their shared dimension, how many records this exchange changed on the sink (the method's return value,
 * including 0), and how many records the sink slot's carrier holds afterwards — so a reader that wakes on
 * this record reads the sink's already-written log, never a half-written one. Pure observation: nothing
 * is modified, cancelled or retried.
 */
@Mixin(value = DataNetwork.class, remap = false)
public abstract class MixinDataNetworkRecordCopy {

    /** A constant: the instrument name of this single hook, never shared with another hook. */
    private static final String INSTRUMENT = "wireless_record_copy_events";
    /** A constant: the record type this hook publishes. */
    private static final String RECORD_TYPE = "wireless_record_copied";

    @Inject(method = "exchangeMeasurementRecords", at = @At("RETURN"), require = 1)
    private void stellurgyTest$recordCopied(TileWirelessTransceiver source, TileWirelessTransceiver sink,
                                           CallbackInfoReturnable<Integer> cir) {
        if (source.getWorld() == null || source.getWorld().isRemote) {
            return;
        }
        TestTrace.instrumentHere(INSTRUMENT);
        ItemStack target = sink.getRecordCarrierStack();
        int sinkRecords = 0;
        if (!target.isEmpty() && target.getItem() instanceof IMeasurementCarrier) {
            sinkRecords = ((IMeasurementCarrier) target.getItem()).measurementsOf(target).size();
        }
        TestTrace.recordServer(RECORD_TYPE,
                "\"dim\":" + source.getWorld().provider.getDimension()
                        + ",\"srcX\":" + source.getPos().getX()
                        + ",\"srcY\":" + source.getPos().getY()
                        + ",\"srcZ\":" + source.getPos().getZ()
                        + ",\"dstX\":" + sink.getPos().getX()
                        + ",\"dstY\":" + sink.getPos().getY()
                        + ",\"dstZ\":" + sink.getPos().getZ()
                        + ",\"changed\":" + cir.getReturnValue()
                        + ",\"sinkRecords\":" + sinkRecords);
    }
}
