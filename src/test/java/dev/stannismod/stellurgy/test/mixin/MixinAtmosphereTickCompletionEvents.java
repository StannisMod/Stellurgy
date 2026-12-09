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
 */
@Mixin(Atmosphere.class)
public abstract class MixinAtmosphereTickCompletionEvents {
    @Inject(method = "onTick", at = @At("RETURN"), require = 1)
    private void stellurgyTest$completed(EntityLivingBase body, CallbackInfo ci) {
        if (!(body instanceof EntityPlayer) || body.world == null || body.world.isRemote) return;
        HazardExposure exposure = AtmosphereHazards.effectOn((Atmosphere) (Object) this);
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
        fields.addProperty("atmosphere", ((Atmosphere) (Object) this).getUnlocalizedName());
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

    @org.spongepowered.asm.mixin.injection.Redirect(method = "sendToRealPlayer", require = 1,
            at = @At(value = "INVOKE", target = "Ldev/stannismod/stellurgy/libvulpes/network/PacketHandler;sendToPlayer(Ldev/stannismod/stellurgy/libvulpes/network/BasePacket;Lnet/minecraft/entity/player/EntityPlayer;)V"))
    private static void stellurgyTest$oxygenDispatch(dev.stannismod.stellurgy.libvulpes.network.BasePacket packet,
            EntityPlayer player) {
        dev.stannismod.stellurgy.libvulpes.network.PacketHandler.sendToPlayer(packet, player);
        if (packet instanceof dev.stannismod.stellurgy.network.PacketOxygenState && player.world != null && !player.world.isRemote) {
            TestTrace.record(player, "atmosphere_oxygen_dispatched", "\"who\":\"" + TestTrace.json(player.getName()) + "\"");
        }
    }
}
