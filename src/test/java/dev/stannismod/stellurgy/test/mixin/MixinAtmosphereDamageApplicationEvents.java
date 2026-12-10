package dev.stannismod.stellurgy.test.mixin;

import com.google.gson.JsonObject;
import dev.stannismod.stellurgy.atmosphere.hazard.HazardExposure;
import dev.stannismod.stellurgy.test.trace.TestTrace;
import net.minecraft.entity.EntityLivingBase;
import net.minecraft.entity.player.EntityPlayer;
import net.minecraft.util.DamageSource;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Redirect;

/**
 * Actual damage operations made by the atmosphere row application, forwarded exactly once.
 * A rejected operation is recorded too: vanilla hurt resistance can reject a second injury,
 * which must not be confused with the atmosphere failing to apply that row at all.
 */
@Mixin(HazardExposure.class)
public abstract class MixinAtmosphereDamageApplicationEvents {
    @Redirect(method = "applyTo", require = 1, at = @At(value = "INVOKE",
            target = "Lnet/minecraft/entity/EntityLivingBase;attackEntityFrom(Lnet/minecraft/util/DamageSource;F)Z"))
    private boolean stellurgyTest$damage(EntityLivingBase body, DamageSource source, float amount) {
        float before = body.getHealth();
        boolean accepted = body.attackEntityFrom(source, amount);
        if (body instanceof EntityPlayer && body.world != null && !body.world.isRemote) {
            JsonObject fields = new JsonObject();
            fields.addProperty("who", body.getName());
            fields.addProperty("entity", body.getEntityId());
            fields.addProperty("source", source.getDamageType());
            fields.addProperty("amountHealthPoints", amount);
            fields.addProperty("accepted", accepted);
            fields.addProperty("healthBeforePoints", before);
            fields.addProperty("healthAfterPoints", body.getHealth());
            String json = fields.toString();
            TestTrace.instrument(body, "atmosphere_damage_application");
            TestTrace.record(body, "atmosphere_damage_attempted", json.substring(1, json.length() - 1));
        }
        return accepted;
    }
}
