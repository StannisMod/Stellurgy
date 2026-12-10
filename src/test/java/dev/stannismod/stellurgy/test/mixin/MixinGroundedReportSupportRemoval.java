package dev.stannismod.stellurgy.test.mixin;

import net.minecraft.entity.player.EntityPlayerMP;
import net.minecraft.network.NetHandlerPlayServer;
import net.minecraft.network.play.client.CPacketPlayer;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

import dev.stannismod.stellurgy.test.trace.GroundedReportSupportRemoval;

/** BEHAVIOUR: a scenario's block removal is timed from the real movement input. */
@Mixin(NetHandlerPlayServer.class)
public abstract class MixinGroundedReportSupportRemoval {
    @Shadow public EntityPlayerMP player;

    @Inject(method = "processPlayer", require = 1, expect = 1, allow = 1,
            at = @At(value = "FIELD", target = "Lnet/minecraft/network/NetHandlerPlayServer;lastGoodX:D",
                    opcode = org.objectweb.asm.Opcodes.PUTFIELD, shift = At.Shift.AFTER))
    private void stellurgyTest$removeSupportAfterReport(CPacketPlayer packet, CallbackInfo ci) {
        if (player != null && player.getServerWorld().isCallingFromMinecraftThread()) {
            GroundedReportSupportRemoval.afterMovement(player, packet);
        }
    }
}
