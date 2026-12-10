package dev.stannismod.stellurgy.test.mixin;

import dev.stannismod.stellurgy.test.trace.VehicleWildClaimWindow;
import net.minecraft.client.Minecraft;
import net.minecraft.client.network.NetHandlerPlayClient;
import net.minecraft.network.play.server.SPacketMoveVehicle;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** BEHAVIOUR: only the armed legacy world target differs; the actual correction/S point are real. */
@Mixin(NetHandlerPlayClient.class)
public abstract class MixinVehicleCorrectionTargetSkew {
    @Inject(method = "handleMoveVehicle", at = @At("HEAD"), cancellable = true, require = 1)
    private void stellurgyTest$skewLegacyCorrection(SPacketMoveVehicle packet, CallbackInfo ci) {
        if (Minecraft.getMinecraft().isCallingFromMinecraftThread()) {
            VehicleWildClaimWindow.skewCorrection(packet);
            if (dev.stannismod.stellurgy.test.trace.VehicleCorrectionChunkGap.defer(packet)) ci.cancel();
        }
    }
}
