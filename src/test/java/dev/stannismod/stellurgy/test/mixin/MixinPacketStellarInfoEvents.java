package dev.stannismod.stellurgy.test.mixin;

import dev.stannismod.stellurgy.network.PacketStellarInfo;
import dev.stannismod.stellurgy.test.trace.TestTrace;
import net.minecraft.entity.player.EntityPlayer;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** The client's completion of a star update, including updates received before its player exists. */
@Mixin(PacketStellarInfo.class)
public abstract class MixinPacketStellarInfoEvents {

    @Shadow int starId;

    @Inject(method = "executeClient", at = @At("RETURN"), require = 1)
    private void stellurgyTest$starPacketApplied(EntityPlayer player, CallbackInfo ci) {
        TestTrace.instrumentHere("stellar_packet_events");
        TestTrace.recordHere("client_login_packet", "\"packet\":\"stars\",\"id\":" + starId);
    }
}
