package dev.stannismod.stellurgy.test.mixin;

import dev.stannismod.stellurgy.network.PacketDimInfo;
import dev.stannismod.stellurgy.test.trace.TestTrace;
import net.minecraft.entity.player.EntityPlayer;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** Records dimension packet completion even when the update refreshes an already registered dimension. */
@Mixin(PacketDimInfo.class)
public abstract class MixinPacketDimInfoEvents {

    @Shadow private int dimNumber;

    @Inject(method = "executeClient", at = @At("RETURN"), require = 1)
    private void stellurgyTest$dimensionPacketApplied(EntityPlayer player, CallbackInfo ci) {
        TestTrace.instrumentHere("dimension_packet_events");
        TestTrace.recordHere("client_login_packet", "\"packet\":\"dimensions\",\"id\":" + dimNumber);
    }
}
