package dev.stannismod.stellurgy.test.mixin;

import dev.stannismod.stellurgy.atmosphere.hazard.AtmosphereHazards;
import dev.stannismod.stellurgy.atmosphere.hazard.HazardExposure;
import dev.stannismod.stellurgy.atmosphere.hazard.Poisoning;
import dev.stannismod.stellurgy.test.trace.TestTrace;
import net.minecraft.entity.EntityLivingBase;
import net.minecraft.entity.player.EntityPlayer;
import net.minecraft.inventory.EntityEquipmentSlot;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Redirect;

/**
 * Every second a PLAYER breathes poisoned air, as an event: whether the suit kept it out, and the dose
 * the body came into that second carrying.
 *
 * <p>{@code poison_breathed} is written where {@link Poisoning#tick} asks the suit gate — the call it
 * makes only when the air's toxic index has reached one, so a record means the player WAS breathing
 * poison that second, and its absence over a window in which he stood in such air means the tick never
 * reached the question. {@code immune} is the gate's answer, handed back to production unchanged.
 * {@code dose} is the entity's stored dose read through {@link Poisoning#DOSE_KEY} before production
 * advances it — the value the gate's answer is about to act on — so a run of records says whether the
 * dose moved while the gate said one thing or the other. {@code worn} names the armour slots holding
 * something when the gate was asked, so the pieces an answer was given about are on the same record.</p>
 *
 * <p><b>Seam and side.</b> The {@code isImmune} call inside the static {@code Poisoning#tick}, server
 * side, a redirect that calls the original once and returns its answer. Not the RETURN of
 * {@code isImmune} itself: that method answers for every hazard set, and the poison question cannot be
 * told from the vacuum's there. The instrument reports itself on every call, player or not.</p>
 *
 * <p>The clock and completion records also include early returns and sub-limit air. Damage records
 * describe actual native attack requests, including requests rejected by vanilla hurt resistance;
 * they do not by themselves prove that health decreased. Non-player calls are forwarded unchanged.</p>
 */
@Mixin(Poisoning.class)
public abstract class MixinPoisoningEvents {

    private static final String INSTRUMENT = "poison_events";

    @org.spongepowered.asm.mixin.injection.Inject(method = "tick", require = 1, at = @At("HEAD"))
    private static void stellurgyTest$clock(EntityLivingBase body,
            java.util.function.Supplier<dev.stannismod.stellurgy.atmosphere.AirState> breathed,
            org.spongepowered.asm.mixin.injection.callback.CallbackInfo callback) {
        if (!(body instanceof EntityPlayer) || body.world == null || body.world.isRemote) return;
        int period;
        try {
            java.lang.reflect.Field field = Poisoning.class.getDeclaredField("TICKS_PER_SECOND");
            field.setAccessible(true);
            period = field.getInt(null);
        } catch (ReflectiveOperationException failure) {
            throw new IllegalStateException("Cannot observe the native poison clock", failure);
        }
        TestTrace.instrument(body, INSTRUMENT);
        TestTrace.record(body, "poison_clock_sampled", "\"who\":\"" + TestTrace.json(body.getName())
                + "\",\"periodTicks\":" + period
                + ",\"opportunity\":" + (body.world.getTotalWorldTime() % period == 0L)
                + ",\"doseBeforeLimitSeconds\":" + Double.toString(body.getEntityData().getDouble(Poisoning.DOSE_KEY)));
    }

    @org.spongepowered.asm.mixin.injection.Inject(method = "tick", require = 1, at = @At("RETURN"))
    private static void stellurgyTest$completed(EntityLivingBase body,
            java.util.function.Supplier<dev.stannismod.stellurgy.atmosphere.AirState> breathed,
            org.spongepowered.asm.mixin.injection.callback.CallbackInfo callback) {
        if (!(body instanceof EntityPlayer) || body.world == null || body.world.isRemote) return;
        TestTrace.record(body, "poison_tick_completed", "\"who\":\"" + TestTrace.json(body.getName())
                + "\",\"doseAfterLimitSeconds\":" + Double.toString(body.getEntityData().getDouble(Poisoning.DOSE_KEY)));
    }

    @Redirect(method = "tick", require = 1,
            at = @At(value = "INVOKE", target = "Lnet/minecraft/entity/EntityLivingBase;attackEntityFrom(Lnet/minecraft/util/DamageSource;F)Z"))
    private static boolean stellurgyTest$damage(EntityLivingBase body, net.minecraft.util.DamageSource source, float amount) {
        float before = body.getHealth();
        boolean accepted = body.attackEntityFrom(source, amount);
        if (body instanceof EntityPlayer && body.world != null && !body.world.isRemote) {
            TestTrace.record(body, "poison_damage_attempted", "\"who\":\"" + TestTrace.json(body.getName())
                    + "\",\"source\":\"" + TestTrace.json(source.getDamageType())
                    + "\",\"amountHealthPoints\":" + amount + ",\"accepted\":" + accepted
                    + ",\"healthBeforePoints\":" + before + ",\"healthAfterPoints\":" + body.getHealth());
        }
        return accepted;
    }

    @Redirect(method = "tick", require = 1,
            at = @At(value = "INVOKE", target = "Ldev/stannismod/stellurgy/atmosphere/hazard/AtmosphereHazards;"
                    + "isImmune(Ldev/stannismod/stellurgy/atmosphere/hazard/HazardExposure;"
                    + "Lnet/minecraft/entity/EntityLivingBase;)Z"))
    private static boolean stellurgyTest$poisonGate(HazardExposure exposure, EntityLivingBase body) {
        boolean immune = AtmosphereHazards.isImmune(exposure, body);
        TestTrace.instrument(body, INSTRUMENT);
        if (body instanceof EntityPlayer && body.world != null) {
            TestTrace.record(body, "poison_breathed", "\"e\":" + body.getEntityId()
                    + ",\"who\":\"" + TestTrace.json(body.getName())
                    + "\",\"immune\":" + immune
                    + ",\"dose\":" + TestTrace.fmt(body.getEntityData().getDouble(Poisoning.DOSE_KEY))
                    + ",\"worn\":\"" + stellurgyTest$worn(body) + "\"");
        }
        return immune;
    }

    /**
     * The armour slots holding something at the moment the gate was asked, in slot order and joined by
     * {@code +} ({@code "FEET+LEGS+CHEST+HEAD"} for a whole suit, {@code "none"} for none) — so a reader
     * can tell which pieces the answer was given about without a second probe of the player.
     */
    private static String stellurgyTest$worn(EntityLivingBase body) {
        StringBuilder worn = new StringBuilder();
        for (EntityEquipmentSlot slot : EntityEquipmentSlot.values()) {
            if (slot.getSlotType() == EntityEquipmentSlot.Type.ARMOR && !body.getItemStackFromSlot(slot).isEmpty()) {
                worn.append(worn.length() > 0 ? "+" : "").append(slot.name());
            }
        }
        return worn.length() == 0 ? "none" : worn.toString();
    }
}
