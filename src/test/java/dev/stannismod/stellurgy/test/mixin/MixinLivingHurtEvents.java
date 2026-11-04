package dev.stannismod.stellurgy.test.mixin;

import net.minecraft.entity.EntityLivingBase;
import net.minecraft.util.DamageSource;

import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

import dev.stannismod.stellurgy.test.trace.TestTrace;

/**
 * {@code living_hurt}: a living body is asked to take damage, with the damage's type and amount - recorded
 * at the ask, before vanilla's hurt cooldown decides whether it lands, so a cause that acts every tick is
 * seen every tick. Test source set: absent from a released jar.
 */
@Mixin(EntityLivingBase.class)
public abstract class MixinLivingHurtEvents {

    /**
     * The instrument announces itself on every living update, hurt or not: a scenario whose verdict is that
     * NOTHING hurt its body reads that absence only once it knows the channel was listening.
     */
    @Inject(method = "onLivingUpdate", at = @At("HEAD"))
    private void stellurgyTest$listening(org.spongepowered.asm.mixin.injection.callback.CallbackInfo ci) {
        TestTrace.instrument((EntityLivingBase) (Object) this, "living_hurt_events");
    }

    @Inject(method = "attackEntityFrom", at = @At("HEAD"))
    private void stellurgyTest$hurt(DamageSource source, float amount, CallbackInfoReturnable<Boolean> cir) {
        EntityLivingBase self = (EntityLivingBase) (Object) this;
        TestTrace.instrument(self, "living_hurt_events");
        if (self.world == null || source == null) {
            return;
        }
        TestTrace.record(self, "living_hurt", "\"e\":" + self.getEntityId() + ",\"who\":\""
                + TestTrace.json(self.getName()) + "\",\"damage\":\"" + TestTrace.json(source.getDamageType())
                + "\",\"amount\":" + amount);
    }
}
