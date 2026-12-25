package dev.stannismod.stellurgy.test.mixin;

import dev.stannismod.stellurgy.client.render.entity.RenderElevatorCapsule;
import dev.stannismod.stellurgy.entity.EntityElevatorCapsule;
import dev.stannismod.stellurgy.test.trace.TestTrace;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** Records each capsule entity draw with its client motion flag and each Door group submission. */
@Mixin(RenderElevatorCapsule.class)
public abstract class M6SpaceElevatorCapsuleDrawEvents {

    @Inject(method = "doRender(Ldev/stannismod/stellurgy/entity/EntityElevatorCapsule;DDDFF)V",
            at = @At("RETURN"), require = 1)
    private void stellurgyTest$m6CapsuleRendered(EntityElevatorCapsule entity, double x, double y, double z,
                                                 float entityYaw, float partialTicks, CallbackInfo ci) {
        TestTrace.recordHere("m6_capsule_render", "\"entityId\":" + entity.getEntityId()
                + ",\"inMotion\":" + entity.isInMotion()
                + ",\"px\":" + TestTrace.fmt(entity.posX)
                + ",\"py\":" + TestTrace.fmt(entity.posY)
                + ",\"pz\":" + TestTrace.fmt(entity.posZ));
    }

    @Inject(method = "doRender(Ldev/stannismod/stellurgy/entity/EntityElevatorCapsule;DDDFF)V",
            at = @At(value = "INVOKE",
                     target = "Ldev/stannismod/stellurgy/backwardCompat/WavefrontObject;renderOnly([Ljava/lang/String;)V",
                     ordinal = 1), require = 1)
    private void stellurgyTest$m6CapsuleDoorDrawn(EntityElevatorCapsule entity, double x, double y, double z,
                                                  float entityYaw, float partialTicks, CallbackInfo ci) {
        TestTrace.recordHere("m6_capsule_door_drawn", "\"entityId\":" + entity.getEntityId()
                + ",\"px\":" + TestTrace.fmt(entity.posX)
                + ",\"py\":" + TestTrace.fmt(entity.posY)
                + ",\"pz\":" + TestTrace.fmt(entity.posZ));
    }
}
