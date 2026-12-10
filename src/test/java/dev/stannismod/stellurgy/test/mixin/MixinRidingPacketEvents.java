package dev.stannismod.stellurgy.test.mixin;

/** Reports the applied packet even when its vehicle could not be resolved. */
@org.spongepowered.asm.mixin.Mixin(net.minecraft.client.network.NetHandlerPlayClient.class)
public abstract class MixinRidingPacketEvents {
    @org.spongepowered.asm.mixin.injection.Inject(method = "handleSetPassengers", at = @org.spongepowered.asm.mixin.injection.At("RETURN"), require = 1)
    private void stellurgyTest$passengers(net.minecraft.network.play.server.SPacketSetPassengers packet,
            org.spongepowered.asm.mixin.injection.callback.CallbackInfo ci) {
        net.minecraft.entity.Entity riding = net.minecraft.client.Minecraft.getMinecraft().player.getRidingEntity();
        dev.stannismod.stellurgy.test.trace.TestTrace.recordHere("client_riding_packet_applied",
                "\"vehicle\":" + packet.getEntityId() + ",\"riddenId\":" + (riding == null ? -1 : riding.getEntityId()));
    }
}
