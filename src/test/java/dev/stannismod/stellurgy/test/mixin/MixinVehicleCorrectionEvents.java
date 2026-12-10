package dev.stannismod.stellurgy.test.mixin;

import dev.stannismod.stellurgy.integration.vs.DeckFrameTick;
import dev.stannismod.stellurgy.test.trace.TestTrace;
import net.minecraft.entity.Entity;
import net.minecraft.network.play.server.SPacketMoveVehicle;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** Reads the correction's actual server body, independently of the client's later transform. */
@Mixin(SPacketMoveVehicle.class)
public abstract class MixinVehicleCorrectionEvents {
    @Inject(method = "<init>(Lnet/minecraft/entity/Entity;)V", at = @At("RETURN"), require = 1)
    private void stellurgyTest$correctionCreated(Entity vehicle, CallbackInfo ci) {
        TestTrace.instrument(vehicle, "vehicle_correction_created_events");
        dev.stannismod.stellurgy.test.trace.VehiclePositionCalculationWindow.correctionCreated(vehicle);
        double[] point = DeckFrameTick.currentDeckPoint(vehicle);
        StackTraceElement[] callers = new Throwable().getStackTrace();
        TestTrace.record(vehicle, "vehicle_correction_created", "\"e\":" + vehicle.getEntityId()
                + ",\"by\":\"" + TestTrace.json(java.util.Arrays.toString(
                        java.util.Arrays.copyOfRange(callers, 1, Math.min(12, callers.length)))) + "\""
                + ",\"mapped\":" + (point != null)
                + (point == null ? "" : ",\"subX\":" + point[0] + ",\"subY\":" + point[1] + ",\"subZ\":" + point[2]));
    }
}
