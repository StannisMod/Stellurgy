package dev.stannismod.stellurgy.test.mixin;

import dev.stannismod.stellurgy.test.trace.ShipReplicationTaskWindow;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.WorldClient;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** Releases an armed batch on the actual client tick or after the actual world-unload return. */
@Mixin(Minecraft.class)
public abstract class MixinShipReplicationTaskClock {
    @Inject(method = "runTick", at = @At("RETURN"), require = 1)
    private void stellurgyTest$tick(CallbackInfo ci) {
        ShipReplicationTaskWindow.clientTick();
    }

    @Inject(method = "loadWorld(Lnet/minecraft/client/multiplayer/WorldClient;Ljava/lang/String;)V",
            at = @At("RETURN"), require = 1)
    private void stellurgyTest$worldChanged(WorldClient world, String message, CallbackInfo ci) {
        if (world == null) ShipReplicationTaskWindow.worldUnloaded();
    }
}
