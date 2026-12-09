package dev.stannismod.stellurgy.test.mixin;

import java.util.UUID;
import dev.stannismod.stellurgy.network.DeckMountHandoff;
import dev.stannismod.stellurgy.test.trace.TestTrace;
import net.minecraft.entity.Entity;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/** Observes production's actual snapshot and recipient checks, without making either succeed. */
@Mixin(value = DeckMountHandoff.class, remap = false)
public abstract class MixinMountHandoffEvents {
    @Shadow @Final private UUID body;
    @Shadow @Final private UUID controller;
    @Shadow @Final private int dimension;
    @Shadow @Final private double y;
    @Shadow @Final private long intent;

    @Inject(method = "captureControlTransfer", at = @At("RETURN"), require = 1)
    private static void stellurgyTest$mountSnapshot(Entity vehicle,
            CallbackInfoReturnable<DeckMountHandoff> ci) {
        TestTrace.instrument(vehicle, "mount_handoff_events");
        if (!vehicle.world.isRemote) dev.stannismod.stellurgy.test.trace.MountControlIntervalWindow.published(vehicle, ci.getReturnValue());
        Entity driver = vehicle.getControllingPassenger();
        TestTrace.record(vehicle, "mount_handoff_snapshot", "\"e\":" + vehicle.getEntityId()
                + ",\"present\":" + (ci.getReturnValue() != null)
                + ",\"controllerClass\":" + (driver == null ? "null" : "\"" + driver.getClass().getName() + "\""));
    }

    @Inject(method = "applyToLocalController", at = @At("HEAD"), require = 1)
    private void stellurgyTest$mountDelivery(Entity vehicle, CallbackInfo ci) {
        if (vehicle == null) return;
        TestTrace.instrument(vehicle, "mount_handoff_delivery_events");
        Entity driver = vehicle.getControllingPassenger();
        TestTrace.record(vehicle, "mount_handoff_delivered", "\"e\":" + vehicle.getEntityId()
                + ",\"bodyMatches\":" + body.equals(vehicle.getUniqueID())
                + ",\"controllerMatches\":" + (driver != null && controller.equals(driver.getUniqueID()))
                + ",\"dimensionMatches\":" + (dimension == vehicle.dimension)
                + ",\"localControl\":" + vehicle.canPassengerSteer()
                + ",\"intent\":" + intent + ",\"subY\":" + y);
    }
}
