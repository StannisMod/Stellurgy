package dev.stannismod.stellurgy.test.mixin;

import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import dev.stannismod.stellurgy.api.atmosphere.Atmosphere;
import dev.stannismod.stellurgy.atmosphere.hazard.AtmosphereHazards;
import dev.stannismod.stellurgy.atmosphere.hazard.HazardEffect;
import dev.stannismod.stellurgy.atmosphere.hazard.HazardExposure;
import dev.stannismod.stellurgy.test.trace.TestTrace;
import net.minecraft.entity.EntityLivingBase;
import net.minecraft.entity.player.EntityPlayer;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * Every completed player atmosphere tick, including early returns with no effects. Row eligibility
 * describes the native input clock, independently of immunity and of whether applyTo was called.
 * Damage sources describe the input rows, not a prediction that any damage operation happened.
 * <p>Re-targeted from {@code Atmosphere#onTick} to the hazard side's {@code tick}: the value type
 * no longer performs the tick itself, so this observation follows the body that does.</p>
 */
@Mixin(AtmosphereHazards.class)
public abstract class MixinAtmosphereTickCompletionEvents {
    @Inject(method = "tick", at = @At("RETURN"), require = 1)
    private static void stellurgyTest$completed(Atmosphere atmosphere, EntityLivingBase body, CallbackInfo ci) {
        if (!(body instanceof EntityPlayer) || body.world == null || body.world.isRemote) return;
        HazardExposure exposure = AtmosphereHazards.effectOn(atmosphere);
        JsonArray due = new JsonArray();
        JsonObject sources = new JsonObject();
        JsonArray rows = new JsonArray();
        boolean allDue = !exposure.isEmpty();
        for (HazardEffect row : exposure.rows()) {
            boolean eligible = row.firesOn(body.world.getTotalWorldTime());
            allDue &= eligible;
            if (eligible) due.add(row.hazard().name());
            JsonObject input = new JsonObject();
            input.addProperty("hazard", row.hazard().name());
            input.addProperty("due", eligible);
            input.addProperty("slowness", row.slowness());
            input.addProperty("miningFatigue", row.miningFatigue());
            input.addProperty("nausea", row.nausea());
            input.addProperty("narcosis", row.narcosis());
            input.addProperty("ignites", row.ignites());
            input.addProperty("announces", row.announcesOxygenState());
            rows.add(input);
            if (row.damage() == null) sources.add(row.hazard().name(), com.google.gson.JsonNull.INSTANCE);
            else sources.addProperty(row.hazard().name(), row.damage().getDamageType());
        }
        JsonObject fields = new JsonObject();
        fields.addProperty("who", body.getName());
        fields.addProperty("entity", body.getEntityId());
        fields.addProperty("atmosphere", atmosphere.getUnlocalizedName());
        fields.addProperty("allDue", allDue);
        fields.addProperty("dueRowCount", due.size());
        fields.add("due", due);
        fields.add("sources", sources);
        fields.add("rows", rows);
        fields.addProperty("nauseaEnabled", dev.stannismod.stellurgy.api.StellurgyConfiguration.getCurrentConfig().enableNausea);
        String json = fields.toString();
        TestTrace.instrument(body, "atmosphere_tick_completion");
        TestTrace.record(body, "atmosphere_tick_completed", json.substring(1, json.length() - 1));
    }
}
