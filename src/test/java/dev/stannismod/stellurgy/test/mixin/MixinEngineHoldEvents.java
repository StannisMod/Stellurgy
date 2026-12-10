package dev.stannismod.stellurgy.test.mixin;

import dev.stannismod.stellurgy.client.KeyBindings;
import dev.stannismod.stellurgy.client.PilotInput;
import dev.stannismod.stellurgy.entity.EntityRocket;
import dev.stannismod.stellurgy.libvulpes.network.BasePacket;
import dev.stannismod.stellurgy.libvulpes.network.PacketEntity;
import dev.stannismod.stellurgy.libvulpes.network.PacketHandler;
import dev.stannismod.stellurgy.test.trace.EngineHoldWindow;
import net.minecraft.client.Minecraft;
import net.minecraftforge.fml.common.gameevent.TickEvent;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.Redirect;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(KeyBindings.class)
public abstract class MixinEngineHoldEvents {
    @Inject(method = "onClientTick", at = @At("RETURN"), require = 1)
    private void stellurgyTest$heldTick(TickEvent.ClientTickEvent event, CallbackInfo ci) {
        Minecraft mc = Minecraft.getMinecraft();
        if (event.phase == TickEvent.Phase.END && mc.player != null && mc.player.getRidingEntity() instanceof EntityRocket) {
            EngineHoldWindow.tick(mc.player.getRidingEntity().getEntityId(),
                    ((MixinEngineHoldAccess) (Object) PilotInput.of(mc.player)).stellurgyTest$holdTicks());
        }
    }
    @Redirect(method = "onClientTick", at = @At(value = "INVOKE", target = "Ldev/stannismod/stellurgy/libvulpes/network/PacketHandler;sendToServer(Ldev/stannismod/stellurgy/libvulpes/network/BasePacket;)V"), require = 1)
    private void stellurgyTest$sent(BasePacket packet) {
        if (packet instanceof PacketEntity) {
            MixinEnginePacketAccess envelope = (MixinEnginePacketAccess) packet;
            if (envelope.stellurgyTest$packetId() == (byte) EntityRocket.PacketType.ENGINE_START.ordinal()) {
                EntityRocket rocket = (EntityRocket) envelope.stellurgyTest$entity();
                EngineHoldWindow.sent(rocket.getEntityId(), ((MixinEngineHoldAccess) (Object)
                        PilotInput.of(Minecraft.getMinecraft().player)).stellurgyTest$holdTicks());
            }
        }
        PacketHandler.sendToServer(packet);
    }
}
