package dev.stannismod.stellurgy.test.mixin;

import com.google.common.util.concurrent.ListenableFuture;
import dev.stannismod.stellurgy.test.trace.ShipReplicationTaskWindow;
import net.minecraft.util.IThreadListener;
import net.minecraftforge.fml.common.network.simpleimpl.MessageContext;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Redirect;
import org.valkyrienskies.mod.common.network.ShipIndexDataMessage;
import org.valkyrienskies.mod.common.network.ShipIndexDataMessageHandler;

/** Only an armed window can retain the original scheduled job; every other job runs unchanged. */
@Mixin(value = ShipIndexDataMessageHandler.class, remap = false)
public abstract class MixinShipIndexTaskInput {
    @Redirect(method = "onMessage(Lorg/valkyrienskies/mod/common/network/ShipIndexDataMessage;Lnet/minecraftforge/fml/common/network/simpleimpl/MessageContext;)Lnet/minecraftforge/fml/common/network/simpleimpl/IMessage;",
            at = @At(value = "INVOKE", target = "Lnet/minecraft/util/IThreadListener;addScheduledTask(Ljava/lang/Runnable;)Lcom/google/common/util/concurrent/ListenableFuture;", remap = true),
            require = 1, expect = 1, allow = 1)
    private ListenableFuture<Object> stellurgyTest$schedule(IThreadListener thread, Runnable task,
            ShipIndexDataMessage message, MessageContext context) {
        return thread.addScheduledTask(() -> ShipReplicationTaskWindow.receivedIndex(task, message, context));
    }
}
