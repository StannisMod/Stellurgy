package dev.stannismod.stellurgy.test.mixin;

import dev.stannismod.stellurgy.test.trace.VehicleForeignResultWindow;
import net.minecraft.network.NetHandlerPlayServer;
import net.minecraft.network.play.INetHandlerPlayServer;
import net.minecraft.network.play.client.CPacketVehicleMove;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** Reads the real movement caller after the entire handler, including an early cancellation. */
@Mixin(CPacketVehicleMove.class)
public abstract class MixinVehiclePacketCompleted {
    @Inject(method = "processPacket(Lnet/minecraft/network/play/INetHandlerPlayServer;)V", at = @At("RETURN"), require = 1)
    private void stellurgyTest$vehiclePacketCompleted(INetHandlerPlayServer handler, CallbackInfo ci) {
        if (handler instanceof NetHandlerPlayServer) {
            VehicleForeignResultWindow.completed(((NetHandlerPlayServer) handler).player, (CPacketVehicleMove) (Object) this);
        }
    }
}
