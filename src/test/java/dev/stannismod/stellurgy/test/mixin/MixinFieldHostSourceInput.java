package dev.stannismod.stellurgy.test.mixin;

import dev.stannismod.stellurgy.gravity.GravitySource;
import dev.stannismod.stellurgy.gravity.GravitySources;
import dev.stannismod.stellurgy.test.trace.FieldHostDataWindow;
import dev.stannismod.stellurgy.test.trace.TestTrace;
import net.minecraft.util.math.BlockPos;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;
import java.util.Collection;
import java.util.Map;

@Mixin(value = GravitySources.class, remap = false)
public abstract class MixinFieldHostSourceInput {
    @Inject(method = "entries", at = @At("RETURN"), cancellable = true, require = 1)
    private void stellurgyTest$sourceRead(CallbackInfoReturnable<Collection<Map.Entry<BlockPos, GravitySource>>> cir) {
        TestTrace.instrumentHere("field_host_data_source");
        cir.setReturnValue(FieldHostDataWindow.sources((GravitySources) (Object) this, cir.getReturnValue()));
    }
}
