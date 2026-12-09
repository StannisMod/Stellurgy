package dev.stannismod.stellurgy.test.mixin;

import dev.stannismod.stellurgy.test.trace.TestTrace;
import dev.stannismod.stellurgy.integration.vs.DeckFrameTick;
import net.minecraft.entity.passive.EntityPig;
import net.minecraft.util.math.Vec3d;
import net.minecraft.util.math.BlockPos;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** Observes entry to vanilla's locally controlled travel, independently of deck admission. */
@Mixin(EntityPig.class)
public abstract class MixinPigSteeringEvents {
    @Unique
    private boolean stellurgyTest$wasSteered;
    @Unique
    private int stellurgyTest$controlSteps;

    @Inject(method = "travel", at = @At("HEAD"), require = 1)
    private void stellurgyTest$steering(float strafe, float vertical, float forward, CallbackInfo ci) {
        EntityPig pig = (EntityPig) (Object) this;
        TestTrace.instrument(pig.world, "pig_steering_events");
        boolean steered = pig.world.isRemote && pig.isBeingRidden()
                && pig.canBeSteered() && pig.canPassengerSteer();
        if (steered) dev.stannismod.stellurgy.test.trace.VehicleWildClaimWindow.controlledStep(pig);
        if (steered && !stellurgyTest$wasSteered) {
            stellurgyTest$controlSteps = 0;
            stellurgyTest$sample(pig, "pig_steering_started");
        }
        if (steered) ++stellurgyTest$controlSteps;
        if (steered && stellurgyTest$controlSteps <= 6) {
            stellurgyTest$sample(pig, "pig_control_step_before");
        }
        stellurgyTest$wasSteered = steered;
    }

    @Inject(method = "travel", at = @At("RETURN"), require = 1)
    private void stellurgyTest$steeredResult(float strafe, float vertical, float forward, CallbackInfo ci) {
        if (stellurgyTest$wasSteered) {
            dev.stannismod.stellurgy.test.trace.VehicleWildClaimWindow.controlledResult((EntityPig) (Object) this);
        }
        if (stellurgyTest$wasSteered && stellurgyTest$controlSteps <= 6) {
            stellurgyTest$sample((EntityPig) (Object) this, "pig_control_step_after");
        }
        if (stellurgyTest$wasSteered && stellurgyTest$controlSteps == 6) {
            stellurgyTest$sample((EntityPig) (Object) this, "pig_steering_sixth_step");
        }
    }

    @Unique
    private void stellurgyTest$sample(EntityPig pig, String event) {
        Vec3d point = DeckFrameTick.worldPointBlocksOf(pig);
        BlockPos under = new BlockPos(pig.posX, pig.posY - 0.01, pig.posZ);
        boolean loaded = pig.world.isBlockLoaded(under);
        TestTrace.record(pig.world, event, "\"e\":" + pig.getEntityId()
                + ",\"mapped\":" + (point != null)
                + ",\"controlStep\":" + stellurgyTest$controlSteps
                + ",\"inDeckFrame\":" + DeckFrameTick.inDeckFrame(pig)
                + ",\"rawX\":" + pig.posX + ",\"rawY\":" + pig.posY + ",\"rawZ\":" + pig.posZ
                + ",\"boxMinY\":" + pig.getEntityBoundingBox().minY
                + ",\"motionX\":" + pig.motionX + ",\"motionY\":" + pig.motionY + ",\"motionZ\":" + pig.motionZ
                + ",\"onGround\":" + pig.onGround + ",\"noClip\":" + pig.noClip
                + ",\"floorLoaded\":" + loaded
                + ",\"floorBlock\":" + (loaded ? "\"" + pig.world.getBlockState(under).getBlock().getRegistryName() + "\"" : "null")
                + (point == null ? "" : ",\"x\":" + point.x + ",\"y\":" + point.y + ",\"z\":" + point.z));
    }
}
