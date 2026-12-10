package dev.stannismod.stellurgy.test.mixin;

import dev.stannismod.stellurgy.integration.vs.DeckFrameTick;
import dev.stannismod.stellurgy.integration.vs.VSIntegration;
import dev.stannismod.stellurgy.test.trace.TestTrace;
import net.minecraft.util.math.BlockPos;
import net.minecraft.world.World;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/** Separates a raw entity consumer from the combined-brightness consumer of the same sky result. */
@Mixin(value = DeckFrameTick.class, remap = false)
public abstract class MixinEnvironmentSkyEvents {
    @Inject(method = "environmentSkyLight", at = @At("RETURN"))
    private static void stellurgyTest$sky(World world, BlockPos pos, CallbackInfoReturnable<Integer> cir) {
        TestTrace.instrument(world, "environment_sky_events");
        String ship = VSIntegration.shipIdManagingBlock(world, pos);
        if (ship != null) {
            StackTraceElement[] stack = new Throwable().getStackTrace();
            if (stack.length < 3) {
                throw new IllegalStateException("environment sky observation has no caller frame");
            }
            TestTrace.record(world, "environment_sky", "\"ship\":\"" + TestTrace.json(ship)
                    + "\",\"consumer\":\"" + TestTrace.json(stack[2].getClassName())
                    + "\",\"x\":" + pos.getX() + ",\"y\":" + pos.getY() + ",\"z\":" + pos.getZ()
                    + ",\"sky\":" + cir.getReturnValue());
        }
    }
}
