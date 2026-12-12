package dev.stannismod.stellurgy.test.mixin;

import dev.stannismod.stellurgy.event.AcidRainHandler;
import dev.stannismod.stellurgy.test.trace.TestTrace;
import net.minecraft.entity.EntityLivingBase;
import net.minecraft.util.DamageSource;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Redirect;

/**
 * The acid-rain handler's two decisions on a living update that passed its interval gate, recorded where
 * it takes them, for {@code AtmospherePlayerEventTest}:
 * <ul>
 *   <li>{@code acid_rain_judged} — {@code who} (the body's name) and {@code exposed}, what
 *       {@code AcidRainHandler#isExposedToAcidRain} answered for it. Written on EVERY update that reached
 *       the question, exposed or not, so a reader can tell "judged and spared" from "never asked". The
 *       handler judges every living body, so records arrive for any body that updates, not only players;
 *       a reader selects a body by its {@code who}.</li>
 *   <li>{@code acid_rain_damage} — {@code who}, {@code source} (the damage type) and {@code amount}: the
 *       handler's call to hurt it. Written whether or not the hurt then lands — vanilla may still refuse
 *       it (an invulnerable body) — because what is recorded is the handler's decision, not vanilla's.</li>
 * </ul>
 *
 * <p>An OBSERVATION: both redirects make the original call with the original arguments and return what
 * it returned. Silent about an update the interval gate turned away before the question (no record at
 * all), and about anything a later handler does to the damage.</p>
 */
@Mixin(value = AcidRainHandler.class, remap = false)
public abstract class MixinAcidRainHandlerEvents {

    private static final String JUDGE_INSTRUMENT = "acid_rain_judge_events";
    private static final String DAMAGE_INSTRUMENT = "acid_rain_damage_events";

    @Redirect(method = "livingTick", require = 1, at = @At(value = "INVOKE",
            target = "Ldev/stannismod/stellurgy/event/AcidRainHandler;isExposedToAcidRain(Lnet/minecraft/entity/EntityLivingBase;)Z"))
    private boolean stellurgyTest$judged(EntityLivingBase body) {
        boolean exposed = AcidRainHandler.isExposedToAcidRain(body);
        TestTrace.instrument(body.world, JUDGE_INSTRUMENT);
        TestTrace.record(body.world, "acid_rain_judged",
                "\"who\":\"" + body.getName() + "\",\"exposed\":" + exposed);
        return exposed;
    }

    @Redirect(method = "livingTick", require = 1, at = @At(value = "INVOKE",
            target = "Lnet/minecraft/entity/EntityLivingBase;attackEntityFrom(Lnet/minecraft/util/DamageSource;F)Z"))
    private boolean stellurgyTest$damaged(EntityLivingBase body, DamageSource source, float amount) {
        TestTrace.instrument(body.world, DAMAGE_INSTRUMENT);
        TestTrace.record(body.world, "acid_rain_damage",
                "\"who\":\"" + body.getName() + "\",\"source\":\"" + source.getDamageType()
                        + "\",\"amount\":" + amount);
        return body.attackEntityFrom(source, amount);
    }
}
