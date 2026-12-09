package dev.stannismod.stellurgy.test.mixin;

import dev.stannismod.stellurgy.gravity.BodyFrame;
import dev.stannismod.stellurgy.test.trace.GravitySampleWindow;
import dev.stannismod.stellurgy.test.trace.TestTrace;
import net.minecraft.world.World;
import net.minecraft.util.math.BlockPos;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;
import java.util.Optional;

@Mixin(targets = "dev.stannismod.stellurgy.integration.vs.VSBridge", remap = false)
public abstract class MixinGravitySampleFrameInput {
    @Inject(method = "registeredShipIdManagingBlock", at = @At("RETURN"), cancellable = true, require = 1)
    private static void stellurgyTest$identity(World world, BlockPos emitter, CallbackInfoReturnable<String> cir) {
        TestTrace.instrumentHere("gravity_sample_identity_input");
        cir.setReturnValue(GravitySampleWindow.identity(world, cir.getReturnValue()));
    }

    @Inject(method = "shipBodyFrameFor", at = @At("RETURN"), cancellable = true, require = 1)
    private static void stellurgyTest$frame(World world, String ship,
            CallbackInfoReturnable<Optional<BodyFrame>> cir) {
        TestTrace.instrumentHere("gravity_sample_frame_input");
        cir.setReturnValue(GravitySampleWindow.frame(world, ship, cir.getReturnValue()));
    }
}
