package dev.stannismod.stellurgy.test.mixin;

import dev.stannismod.stellurgy.integration.vs.VSIntegration;
import dev.stannismod.stellurgy.test.trace.TestTrace;
import net.minecraft.entity.monster.EntityMob;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/** The check's result is recorded even when its candidate will never be spawned. */
@Mixin(EntityMob.class)
public abstract class MixinMobSpawnLightEvents {
    @Inject(method = "isValidLightLevel", at = @At("RETURN"))
    private void stellurgyTest$checked(CallbackInfoReturnable<Boolean> cir) {
        EntityMob body = (EntityMob) (Object) this;
        TestTrace.instrument(body, "mob_spawn_light_events");
        String ship = VSIntegration.shipIdManagingBlock(body.world, body.getPosition());
        if (ship != null) {
            TestTrace.record(body, "mob_spawn_light_checked", "\"ship\":\"" + TestTrace.json(ship)
                    + "\",\"e\":" + body.getEntityId() + ",\"passed\":" + cir.getReturnValue());
        }
    }
}
