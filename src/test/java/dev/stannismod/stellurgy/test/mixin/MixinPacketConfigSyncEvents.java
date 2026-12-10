package dev.stannismod.stellurgy.test.mixin;

import dev.stannismod.stellurgy.api.StellurgyConfiguration;
import dev.stannismod.stellurgy.network.PacketConfigSync;
import dev.stannismod.stellurgy.test.trace.TestTrace;
import net.minecraft.entity.player.EntityPlayer;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * Observes the received configuration and the connection's adopted view, without installing either.
 * The configuration arrives before the client has a player, so recording is routed by the client thread.
 */
@Mixin(PacketConfigSync.class)
public abstract class MixinPacketConfigSyncEvents {

    @Shadow
    StellurgyConfiguration config;

    @Inject(method = "executeClient", at = @At("HEAD"), require = 1)
    private void stellurgyTest$configBeforeAdoption(EntityPlayer player, CallbackInfo ci) {
        TestTrace.instrumentHere("config_sync_events");
        TestTrace.recordHere("client_config_before_adoption", "\"stationRadius\":"
                + StellurgyConfiguration.getCurrentConfig().stationSize);
    }

    @Inject(method = "executeClient", at = @At("RETURN"), require = 1)
    private void stellurgyTest$configAfterAdoption(EntityPlayer player, CallbackInfo ci) {
        TestTrace.recordHere("client_config_adopted", "\"receivedStationRadius\":" + config.stationSize
                + ",\"appliedStationRadius\":" + StellurgyConfiguration.getCurrentConfig().stationSize);
    }
}
