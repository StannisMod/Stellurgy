package dev.stannismod.stellurgy.test.mixin;

import dev.stannismod.stellurgy.api.event.ShipCollisionImpulseEvent;
import dev.stannismod.stellurgy.test.trace.ContactCostWindow;
import dev.stannismod.stellurgy.test.trace.TestTrace;
import net.minecraft.world.World;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** Observes the physics producer before the queue, separately from the game-thread event receiver. */
@Mixin(targets = "org.valkyrienskies.mod.common.util.multithreaded.VSWorldPhysicsLoop", remap = false)
public abstract class MixinCollisionImpulsePublication {
    @Shadow @Final private World hostWorld;

    @Inject(method = "queueCollisionImpulse", at = @At("HEAD"), remap = false)
    private void stellurgyTest$produced(ShipCollisionImpulseEvent.Report report, CallbackInfo ci) {
        TestTrace.instrument(hostWorld, "server_collision_impulse_produced");
        ContactCostWindow.producedImpulse(hostWorld, report);
    }
}
