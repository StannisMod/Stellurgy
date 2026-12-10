package dev.stannismod.stellurgy.test.mixin;

import dev.stannismod.stellurgy.test.trace.VehicleWildClaimWindow;
import net.minecraft.client.Minecraft;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** BEHAVIOUR: schedules explicitly armed real-packet deliveries for chunk-gap and duplicate cases. */
@Mixin(Minecraft.class)
public abstract class MixinDelayedVehicleCorrection {
    @Inject(method = "runTick", at = @At("RETURN"), require = 1)
    private void stellurgyTest$deliverDelayedVehicleCorrection(CallbackInfo ci) {
        dev.stannismod.stellurgy.test.trace.VehicleCorrectionChunkGap.clientTick();
        VehicleWildClaimWindow.clientTick();
        dev.stannismod.stellurgy.test.trace.PendingMountSeedWindow.clientTick();
    }
}
