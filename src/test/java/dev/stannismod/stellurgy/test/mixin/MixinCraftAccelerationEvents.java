package dev.stannismod.stellurgy.test.mixin;

import dev.stannismod.stellurgy.integration.vs.VSIntegration;
import dev.stannismod.stellurgy.test.trace.TestTrace;
import net.minecraft.world.World;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/** Observes the craft's acceleration input before the deck decides what a body feels. */
@Mixin(targets = "dev.stannismod.stellurgy.integration.vs.CraftAcceleration", remap = false)
public abstract class MixinCraftAccelerationEvents {

    @Inject(method = "linear", at = @At("RETURN"))
    private void stellurgyTest$acceleration(World world, String craft, CallbackInfoReturnable<double[]> cir) {
        TestTrace.instrument(world, "craft_acceleration_events");
        double[] acceleration = cir.getReturnValue();
        double[] pose = VSIntegration.shipStateById(world, craft);
        TestTrace.record(world, "craft_acceleration",
                "\"ship\":\"" + TestTrace.json(craft) + "\",\"worldTick\":" + world.getTotalWorldTime()
                        + ",\"sampled\":" + (acceleration != null && pose != null)
                        + (acceleration == null || pose == null ? ""
                        : ",\"ax\":" + acceleration[0] + ",\"ay\":" + acceleration[1]
                                + ",\"az\":" + acceleration[2] + ",\"qw\":" + pose[3]
                                + ",\"qx\":" + pose[4] + ",\"qy\":" + pose[5] + ",\"qz\":" + pose[6]));
    }
}
