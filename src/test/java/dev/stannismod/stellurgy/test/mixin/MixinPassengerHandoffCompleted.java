package dev.stannismod.stellurgy.test.mixin;

import dev.stannismod.stellurgy.test.trace.VehicleWildClaimWindow;
import net.minecraft.network.play.INetHandlerPlayClient;
import net.minecraft.network.play.server.SPacketSetPassengers;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** Observes the real packet caller after the complete client handler, including all its callbacks. */
@Mixin(SPacketSetPassengers.class)
public abstract class MixinPassengerHandoffCompleted {
    @Inject(method = "processPacket(Lnet/minecraft/network/play/INetHandlerPlayClient;)V", at = @At("RETURN"),
            require = 1, expect = 1, allow = 1)
    private void stellurgyTest$completedPassengerPacket(INetHandlerPlayClient handler, CallbackInfo ci) {
        VehicleWildClaimWindow.passengerPacketCompleted((SPacketSetPassengers) (Object) this);
    }
}
