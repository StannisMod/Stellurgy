package dev.stannismod.stellurgy.test.mixin;

import com.google.common.util.concurrent.ListenableFuture;
import dev.stannismod.stellurgy.libvulpes.network.BasePacket;
import dev.stannismod.stellurgy.test.trace.PlayConnectionPacketWindow;
import net.minecraft.client.Minecraft;
import net.minecraftforge.fml.common.network.simpleimpl.MessageContext;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Redirect;

@Mixin(value = BasePacket.BasePacketHandlerClient.class, remap = false)
public abstract class MixinPlayHostTaskInput {
    @Redirect(method = "onMessage(Ldev/stannismod/stellurgy/libvulpes/network/BasePacket;Lnet/minecraftforge/fml/common/network/simpleimpl/MessageContext;)Lnet/minecraftforge/fml/common/network/simpleimpl/IMessage;",
            at = @At(value = "INVOKE", target = "Lnet/minecraft/client/Minecraft;addScheduledTask(Ljava/lang/Runnable;)Lcom/google/common/util/concurrent/ListenableFuture;", remap = true),
            require = 1, expect = 1, allow = 1)
    private ListenableFuture<Object> stellurgyTest$schedule(Minecraft client, Runnable original, BasePacket message, MessageContext context) {
        return client.addScheduledTask(() -> PlayConnectionPacketWindow.received(original, message, context));
    }
}
