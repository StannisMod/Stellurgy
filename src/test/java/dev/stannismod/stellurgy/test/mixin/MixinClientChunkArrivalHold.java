package dev.stannismod.stellurgy.test.mixin;

import net.minecraft.client.network.NetHandlerPlayClient;
import net.minecraft.network.play.server.SPacketChunkData;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import dev.stannismod.stellurgy.test.trace.ClientChunkArrivalHold;

/** BEHAVIOUR: delays selected chunk application after vanilla has handed it to the client thread. */
@Mixin(NetHandlerPlayClient.class)
public abstract class MixinClientChunkArrivalHold {
    @Inject(method = "handleChunkData", cancellable = true, require = 1, expect = 1, allow = 1,
            at = @At(value = "INVOKE", shift = At.Shift.AFTER,
                    target = "Lnet/minecraft/network/PacketThreadUtil;checkThreadAndEnqueue(Lnet/minecraft/network/Packet;Lnet/minecraft/network/INetHandler;Lnet/minecraft/util/IThreadListener;)V"))
    private void stellurgyTest$holdChunk(SPacketChunkData packet, CallbackInfo ci) {
        if (ClientChunkArrivalHold.defer(packet)) ci.cancel();
    }
}
