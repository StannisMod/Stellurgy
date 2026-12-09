package dev.stannismod.stellurgy.test.mixin;

import dev.stannismod.stellurgy.test.trace.FieldHostDataWindow;
import dev.stannismod.stellurgy.test.trace.TestTrace;
import dev.stannismod.stellurgy.tile.multiblock.TileAreaGravityController;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

@Mixin(value = TileAreaGravityController.class, remap = false)
public abstract class MixinFieldHostEmitterInput {
    @Inject(method = "hasResolvedFieldState", at = @At("RETURN"), cancellable = true, require = 1)
    private void stellurgyTest$stateRead(CallbackInfoReturnable<Boolean> cir) {
        TestTrace.instrumentHere("field_host_data_emitter_state");
        cir.setReturnValue(FieldHostDataWindow.emitterResolved((TileAreaGravityController) (Object) this,
                cir.getReturnValue()));
    }
}
