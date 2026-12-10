package dev.stannismod.stellurgy.mixin;

import dev.stannismod.stellurgy.network.DeckMountHandoff;
import dev.stannismod.stellurgy.network.DeckMountPacket;
import net.minecraft.client.Minecraft;
import net.minecraft.client.network.NetHandlerPlayClient;
import net.minecraft.entity.Entity;
import net.minecraft.network.play.server.SPacketSetPassengers;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(NetHandlerPlayClient.class)
public abstract class MixinClientPassengerDeckHandoff {
    @Unique
    private Entity stellurgy$controllerBeforePassengerPacket;

    @Inject(method = "handleSetPassengers", at = @At(value = "INVOKE",
            target = "Lnet/minecraft/entity/Entity;removePassengers()V"), require = 1)
    private void stellurgy$beforePassengerMutation(SPacketSetPassengers packet, CallbackInfo ci) {
        Entity vehicle = Minecraft.getMinecraft().world.getEntityByID(packet.getEntityId());
        stellurgy$controllerBeforePassengerPacket = vehicle.getControllingPassenger();
    }

    @Inject(method = "handleSetPassengers", at = @At("RETURN"), require = 1)
    private void stellurgy$afterPassengerHandoff(SPacketSetPassengers packet, CallbackInfo ci) {
        Minecraft client = Minecraft.getMinecraft();
        Entity vehicle = client.world.getEntityByID(packet.getEntityId());
        Entity previousController = stellurgy$controllerBeforePassengerPacket;
        stellurgy$controllerBeforePassengerPacket = null;
        if (vehicle != null && previousController != vehicle.getControllingPassenger()) {
            dev.stannismod.stellurgy.integration.vs.DeckBoarding.controllerChanged(vehicle);
        }
        DeckMountHandoff handoff = ((DeckMountPacket) packet).stellurgy$deckMountHandoff();
        if (handoff != null) {
            handoff.applyToLocalController(vehicle);
        }
    }
}
