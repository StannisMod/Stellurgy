package dev.stannismod.stellurgy.test.mixin;

import com.google.common.util.concurrent.ListenableFuture;
import dev.stannismod.stellurgy.test.trace.ShipReplicationTaskWindow;
import net.minecraft.util.IThreadListener;
import net.minecraftforge.fml.common.network.simpleimpl.MessageContext;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Redirect;
import org.valkyrienskies.mod.common.network.ShipTransformUpdateMessage;
import org.valkyrienskies.mod.common.network.ShipTransformUpdateMessageHandler;

/** Shares original-job staging with index delivery; no message or handler logic is replaced. */
@Mixin(value = ShipTransformUpdateMessageHandler.class, remap = false)
public abstract class MixinShipPoseTaskInput {
    @Redirect(method = "onMessage(Lorg/valkyrienskies/mod/common/network/ShipTransformUpdateMessage;Lnet/minecraftforge/fml/common/network/simpleimpl/MessageContext;)Lnet/minecraftforge/fml/common/network/simpleimpl/IMessage;",
            at = @At(value = "INVOKE", target = "Lnet/minecraft/util/IThreadListener;addScheduledTask(Ljava/lang/Runnable;)Lcom/google/common/util/concurrent/ListenableFuture;", remap = true),
            require = 1, expect = 1, allow = 1)
    private ListenableFuture<Object> stellurgyTest$schedule(IThreadListener thread, Runnable task,
            ShipTransformUpdateMessage message, MessageContext context) {
        return thread.addScheduledTask(() -> ShipReplicationTaskWindow.receivedPose(task, message, context));
    }
}
