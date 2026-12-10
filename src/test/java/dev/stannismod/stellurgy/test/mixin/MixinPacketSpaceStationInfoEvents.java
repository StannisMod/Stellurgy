package dev.stannismod.stellurgy.test.mixin;

import dev.stannismod.stellurgy.network.PacketSpaceStationInfo;
import dev.stannismod.stellurgy.test.trace.TestTrace;
import net.minecraft.entity.player.EntityPlayer;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** The station identity whose update has completed in the receiving client. */
@Mixin(PacketSpaceStationInfo.class)
public abstract class MixinPacketSpaceStationInfoEvents {

    @Shadow int stationNumber;

    @Inject(method = "executeClient", at = @At("RETURN"), require = 1)
    private void stellurgyTest$stationPacketApplied(EntityPlayer player, CallbackInfo ci) {
        TestTrace.instrumentHere("station_packet_events");
        TestTrace.recordHere("client_login_packet", "\"packet\":\"stations\",\"id\":" + stationNumber);
    }
}
