package dev.stannismod.stellurgy.test.mixin;

import net.minecraft.server.MinecraftServer;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** Runs only explicitly armed, detached connection fixtures after a real server tick. */
@Mixin(MinecraftServer.class)
public abstract class MixinOutboundQueueRaceInput {
    @Inject(method = "tick", at = @At("RETURN"), require = 1)
    private void stellurgyTest$exerciseQueuedConnection(CallbackInfo ci) {
        dev.stannismod.stellurgy.test.trace.OutboundQueueRaceWindow.serverTick();
    }
}
