package dev.stannismod.stellurgy.test.mixin;

import dev.stannismod.stellurgy.test.trace.TestTrace;
import net.minecraft.client.Minecraft;
import net.minecraft.client.network.NetHandlerPlayClient;
import net.minecraft.network.play.server.SPacketWindowProperty;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(NetHandlerPlayClient.class)
public abstract class MixinWindowPropertyEvents {
    @Inject(method = "handleWindowProperty", at = @At("RETURN"), require = 1)
    private void stellurgyTest$property(SPacketWindowProperty packet, CallbackInfo ci) {
        if (Minecraft.getMinecraft().isCallingFromMinecraftThread()) {
            TestTrace.recordHere("client_window_property", "\"window\":" + packet.getWindowId()
                    + ",\"property\":" + packet.getProperty() + ",\"value\":" + packet.getValue());
        }
    }
}
