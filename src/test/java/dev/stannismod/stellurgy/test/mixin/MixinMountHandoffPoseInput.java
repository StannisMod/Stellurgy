package dev.stannismod.stellurgy.test.mixin;

import dev.stannismod.stellurgy.network.DeckMountHandoff;
import dev.stannismod.stellurgy.network.DeckMountPacket;
import dev.stannismod.stellurgy.test.trace.VehicleWildClaimWindow;
import net.minecraft.client.Minecraft;
import net.minecraft.client.network.NetHandlerPlayClient;
import net.minecraft.entity.Entity;
import net.minecraft.network.play.server.SPacketSetPassengers;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** BEHAVIOUR: an armed pre-handoff body-pose error, independent of handoff application. */
@Mixin(NetHandlerPlayClient.class)
public abstract class MixinMountHandoffPoseInput {
    @Inject(method = "handleSetPassengers", at = @At(value = "INVOKE",
            target = "Lnet/minecraft/entity/Entity;startRiding(Lnet/minecraft/entity/Entity;Z)Z", shift = At.Shift.AFTER),
            require = 1, expect = 1, allow = 1)
    private void stellurgyTest$handoffPoseInput(SPacketSetPassengers packet, CallbackInfo ci) {
        Minecraft client = Minecraft.getMinecraft();
        if (!client.isCallingFromMinecraftThread() || client.world == null) return;
        Entity vehicle = client.world.getEntityByID(packet.getEntityId());
        DeckMountHandoff handoff = ((DeckMountPacket) packet).stellurgy$deckMountHandoff();
        if (vehicle != null && handoff != null) VehicleWildClaimWindow.handoffPoseInput(vehicle, handoff);
        if (vehicle != null && handoff != null) dev.stannismod.stellurgy.test.trace.PendingMountSeedWindow.handoffInput(vehicle, packet);
    }

}
