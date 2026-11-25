package dev.stannismod.stellurgy.test.mixin;

import dev.stannismod.stellurgy.test.trace.TestTrace;
import dev.stannismod.stellurgy.tile.satellite.TileSatelliteBuilder;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** Records the server completing a native builder button entry, including a refused build. */
@Mixin(TileSatelliteBuilder.class)
public abstract class MixinTileSatelliteBuilderEvents {
    @Inject(method = "onInventoryButtonPressed", at = @At("TAIL"), remap = false, require = 1)
    private void stellurgyTest$buttonReceived(int buttonId, CallbackInfo ci) {
        TileSatelliteBuilder builder = (TileSatelliteBuilder) (Object) this;
        if (builder.getWorld() == null || builder.getWorld().isRemote) return;
        TestTrace.instrument(builder.getWorld(), "satellite_builder_pressed");
        TestTrace.record(builder.getWorld(), "satellite_builder_pressed", "\"button\":" + buttonId
                + ",\"x\":" + builder.getPos().getX() + ",\"y\":" + builder.getPos().getY()
                + ",\"z\":" + builder.getPos().getZ() + ",\"pending\":" + !builder.getStackInSlot(10).isEmpty());
    }
}
