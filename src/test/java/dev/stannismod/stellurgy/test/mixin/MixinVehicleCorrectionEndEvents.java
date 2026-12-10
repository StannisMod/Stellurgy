package dev.stannismod.stellurgy.test.mixin;

import dev.stannismod.stellurgy.integration.vs.DeckVehicleCorrections;
import dev.stannismod.stellurgy.test.trace.TestTrace;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Redirect;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** Reads the actual completion publisher's arguments, without changing the call or parsing a log. */
@Mixin(value = DeckVehicleCorrections.class, remap = false)
public abstract class MixinVehicleCorrectionEndEvents {
    @Inject(method = "worldUnloaded", at = @At("HEAD"), require = 1)
    private static void stellurgyTest$worldUnloadStarted(net.minecraft.world.World world, CallbackInfo ci) {
        dev.stannismod.stellurgy.test.trace.VehicleCorrectionChunkGap.worldUnloadStarted(world);
    }

    @Inject(method = "worldUnloaded", at = @At("RETURN"), require = 1)
    private static void stellurgyTest$worldUnloadCompleted(net.minecraft.world.World world, CallbackInfo ci) {
        dev.stannismod.stellurgy.test.trace.VehicleCorrectionChunkGap.worldUnloadCompleted(world);
    }
    @Inject(method = "clientTick", at = @At("RETURN"), require = 1)
    private static void stellurgyTest$completedCorrectionClock(net.minecraft.world.World world, net.minecraft.entity.Entity vehicle,
            java.util.function.Consumer<net.minecraft.network.play.server.SPacketMoveVehicle> deliver, CallbackInfo ci) {
        dev.stannismod.stellurgy.test.trace.VehicleCorrectionChunkGap.correctionTickCompleted(world, vehicle);
    }
    @Inject(method = "clientTick", at = @At("HEAD"), require = 1)
    private static void stellurgyTest$correctionClock(net.minecraft.world.World world, net.minecraft.entity.Entity vehicle,
            java.util.function.Consumer<net.minecraft.network.play.server.SPacketMoveVehicle> deliver, CallbackInfo ci) {
        if (world.isRemote) {
            TestTrace.instrument(world, "vehicle_correction_clock_events");
            TestTrace.instrument(world, "vehicle_correction_end_events");
            dev.stannismod.stellurgy.test.trace.VehicleCorrectionChunkGap.clientCorrectionTick(world, vehicle);
        }
    }
    @Redirect(method = "finish", at = @At(value = "INVOKE",
            target = "Lorg/apache/logging/log4j/Logger;info(Ljava/lang/String;Ljava/lang/Object;Ljava/lang/Object;Ljava/lang/Object;)V"),
            require = 1, expect = 1, allow = 1)
    private void stellurgyTest$correctionEnded(org.apache.logging.log4j.Logger logger, String message,
                                               Object entity, Object request, Object terminal) {
        logger.info(message, entity, request, terminal);
        int entityId = ((Number) entity).intValue();
        long sequence = ((Number) request).longValue();
        String outcome = (String) terminal;
        TestTrace.instrumentHere("vehicle_correction_end_events");
        TestTrace.recordHere("vehicle_correction_ended", "\"e\":" + entityId
                + ",\"requestSequence\":" + sequence + ",\"outcome\":\"" + TestTrace.json(outcome) + "\"");
        dev.stannismod.stellurgy.test.trace.VehicleCorrectionChunkGap.correctionEnded(entityId, sequence, outcome);
    }
}
