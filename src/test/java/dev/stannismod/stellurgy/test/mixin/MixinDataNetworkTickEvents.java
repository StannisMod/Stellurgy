package dev.stannismod.stellurgy.test.mixin;

import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

import dev.stannismod.stellurgy.test.trace.TestTrace;
import dev.stannismod.stellurgy.wirelessdata.DataNetwork;

/**
 * One wireless data network deciding a transfer, recorded where it decides:
 * {@code wireless_network_ticked}, carrying the network's {@code network} id and {@code moved}, whether
 * any data moved. Read by {@code WirelessTransceiverContractTest}.
 *
 * <p><b>The seam.</b> {@code DataNetwork#tick} is the whole decision of one scheduled pass: which band
 * of sinks and sources is active, how the amount is split, and the commits. The server's scheduler
 * calls it only for a network with at least one source and one sink, on that network's interval. The
 * record is written at its RETURN, so a reader that wakes on it reads buffers this pass has already
 * written. It names no endpoint: what each transceiver holds is read off the transceiver.</p>
 *
 * <p>The scheduler runs on the server thread with no world in hand, so the record is stamped with the
 * overworld's clock. A network ticks at most once per scheduler tick, and every record is kept.</p>
 */
@Mixin(value = DataNetwork.class, remap = false)
public abstract class MixinDataNetworkTickEvents {

    private static final String INSTRUMENT = "wireless_network_events";

    @Shadow
    @Final
    private int networkID;

    @Inject(method = "tick(I)Z", at = @At("RETURN"), require = 1)
    private void stellurgyTest$networkTicked(int amountPerTransfer, CallbackInfoReturnable<Boolean> cir) {
        TestTrace.instrumentHere(INSTRUMENT);
        TestTrace.recordServer("wireless_network_ticked",
                "\"network\":" + networkID + ",\"moved\":" + cir.getReturnValue());
    }
}
