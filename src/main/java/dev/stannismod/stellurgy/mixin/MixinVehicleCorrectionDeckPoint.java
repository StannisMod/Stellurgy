package dev.stannismod.stellurgy.mixin;

import dev.stannismod.stellurgy.network.DeckVehicleMovement;
import dev.stannismod.stellurgy.network.DeckVehicleCorrectionPacket;
import dev.stannismod.stellurgy.integration.vs.DeckHeld;
import net.minecraft.entity.Entity;
import net.minecraft.network.PacketBuffer;
import net.minecraft.network.play.server.SPacketMoveVehicle;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** Correction coordinates have different SRG field identities from CPacketVehicleMove. */
@Mixin(SPacketMoveVehicle.class)
public abstract class MixinVehicleCorrectionDeckPoint implements DeckVehicleCorrectionPacket {
    @Shadow private double x;
    @Shadow private double y;
    @Shadow private double z;
    @Unique private DeckVehicleMovement stellurgy$deckCorrection;
    @Unique private long stellurgy$correctionIntent;

    @Override
    public long stellurgy$correctionIntentSequence() {
        return stellurgy$correctionIntent;
    }

    @Override
    public DeckVehicleMovement stellurgy$deckVehicleMovement() {
        return stellurgy$deckCorrection;
    }

    @Override
    public void stellurgy$setVehicleWorldPosition(double x, double y, double z) {
        this.x = x;
        this.y = y;
        this.z = z;
    }

    @Inject(method = "<init>(Lnet/minecraft/entity/Entity;)V", at = @At("RETURN"), require = 1)
    private void stellurgy$captureCorrectionPoint(Entity vehicle, CallbackInfo ci) {
        stellurgy$deckCorrection = DeckVehicleMovement.captureEntityPosition(vehicle);
        stellurgy$correctionIntent = ((DeckHeld) vehicle).stellurgy$nextPlacementRequestSequence();
        dev.stannismod.stellurgy.integration.vs.ServerVehiclePlacements.remember(vehicle,
                (SPacketMoveVehicle) (Object) this, stellurgy$correctionIntent);
    }

    @Inject(method = "writePacketData", at = @At("TAIL"), require = 1)
    private void stellurgy$writeCorrectionPoint(PacketBuffer out, CallbackInfo ci) {
        if (stellurgy$deckCorrection == null) {
            throw new IllegalStateException("vehicle correction has no coordinate provenance");
        }
        stellurgy$deckCorrection.write(out);
        out.writeLong(stellurgy$correctionIntent);
    }

    @Inject(method = "readPacketData", at = @At("TAIL"), require = 1)
    private void stellurgy$readCorrectionPoint(PacketBuffer in, CallbackInfo ci) {
        stellurgy$deckCorrection = DeckVehicleMovement.read(in);
        stellurgy$correctionIntent = in.readLong();
        if (stellurgy$correctionIntent <= 0) throw new IllegalArgumentException("invalid vehicle correction request sequence");
    }
}
