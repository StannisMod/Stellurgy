package dev.stannismod.stellurgy.test.mixin;

import dev.stannismod.stellurgy.test.trace.PlayConnectionPacketWindow;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.WorldClient;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** The real disconnect closes the channel before this unload call removes the old presence. */
@Mixin(Minecraft.class)
public abstract class MixinPlayHostDisconnectInput {
    @Inject(method = "loadWorld(Lnet/minecraft/client/multiplayer/WorldClient;Ljava/lang/String;)V", at = @At("HEAD"), require = 1)
    private void stellurgyTest$beforeUnload(WorldClient world, String reason, CallbackInfo ci) {
        if (world == null) PlayConnectionPacketWindow.beforeWorldUnload();
    }
}
