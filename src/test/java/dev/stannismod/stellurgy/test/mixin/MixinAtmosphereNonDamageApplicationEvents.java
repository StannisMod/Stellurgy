package dev.stannismod.stellurgy.test.mixin;

/** Actual non-damage operations, forwarded once; lingering effects are not new applications. */
@org.spongepowered.asm.mixin.Mixin(dev.stannismod.stellurgy.atmosphere.hazard.HazardExposure.class)
public abstract class MixinAtmosphereNonDamageApplicationEvents {
    @org.spongepowered.asm.mixin.injection.Redirect(method = "applyTo", require = 1,
            at = @org.spongepowered.asm.mixin.injection.At(value = "INVOKE",
                    target = "Lnet/minecraft/entity/EntityLivingBase;setFire(I)V"))
    private void stellurgyTest$fire(net.minecraft.entity.EntityLivingBase body, int seconds) {
        body.setFire(seconds);
        if (!(body instanceof net.minecraft.entity.player.EntityPlayer) || body.world == null || body.world.isRemote) return;
        dev.stannismod.stellurgy.test.trace.TestTrace.record(body, "atmosphere_fire_applied",
                "\"who\":\"" + dev.stannismod.stellurgy.test.trace.TestTrace.json(body.getName())
                        + "\",\"seconds\":" + seconds + ",\"burningAfter\":" + body.isBurning());
    }

    @org.spongepowered.asm.mixin.injection.Redirect(method = "applyTo", require = 1,
            at = @org.spongepowered.asm.mixin.injection.At(value = "INVOKE",
                    target = "Lnet/minecraft/entity/EntityLivingBase;addPotionEffect(Lnet/minecraft/potion/PotionEffect;)V"))
    private void stellurgyTest$potion(net.minecraft.entity.EntityLivingBase body, net.minecraft.potion.PotionEffect effect) {
        body.addPotionEffect(effect);
        if (!(body instanceof net.minecraft.entity.player.EntityPlayer) || body.world == null || body.world.isRemote) return;
        dev.stannismod.stellurgy.test.trace.TestTrace.record(body, "atmosphere_potion_applied",
                "\"who\":\"" + dev.stannismod.stellurgy.test.trace.TestTrace.json(body.getName())
                        + "\",\"potion\":\"" + effect.getPotion().getRegistryName()
                        + "\",\"amplifier\":" + effect.getAmplifier() + ",\"durationTicks\":" + effect.getDuration()
                        + ",\"activeAfter\":" + (body.getActivePotionEffect(effect.getPotion()) != null));
    }
}
