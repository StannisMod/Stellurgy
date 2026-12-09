package dev.stannismod.stellurgy.test.mixin;

import dev.stannismod.stellurgy.test.trace.VehicleForeignResultWindow;
import net.minecraft.entity.Entity;
import net.minecraft.entity.player.EntityPlayerMP;
import net.minecraft.network.NetHandlerPlayServer;
import net.minecraft.network.play.client.CPacketVehicleMove;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** BEHAVIOUR: a selected external result after thread handoff and before movement-point decoding. */
@Mixin(NetHandlerPlayServer.class)
public abstract class MixinVehicleForeignResultInput {
    @Shadow public EntityPlayerMP player;
    @Shadow public Entity lowestRiddenEnt;

    @Inject(method = "processVehicleMove", at = @At(value = "INVOKE",
            target = "Lnet/minecraft/entity/Entity;getControllingPassenger()Lnet/minecraft/entity/Entity;", shift = At.Shift.AFTER),
            require = 1, expect = 1, allow = 1)
    private void stellurgyTest$foreignVehicleResult(CPacketVehicleMove packet, CallbackInfo ci) {
        Entity vehicle = player.getLowestRidingEntity();
        if (vehicle == lowestRiddenEnt && vehicle.getControllingPassenger() == player) {
            VehicleForeignResultWindow.beforeMovement(vehicle, packet);
        }
    }
}
