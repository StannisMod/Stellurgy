package dev.stannismod.stellurgy.mixin;

import dev.stannismod.stellurgy.network.DeckVehicleMovement;
import dev.stannismod.stellurgy.network.DeckVehicleMovementPacket;
import dev.stannismod.stellurgy.network.DeckVehicleInputPacket;
import dev.stannismod.stellurgy.integration.vs.DeckHeld;
import dev.stannismod.stellurgy.integration.vs.VehiclePlacementBody;
import net.minecraft.entity.Entity;
import net.minecraft.network.PacketBuffer;
import net.minecraft.network.play.client.CPacketVehicleMove;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(CPacketVehicleMove.class)
public abstract class MixinVehicleMovementDeckPoint implements DeckVehicleInputPacket {
    @Shadow private double x;
    @Shadow private double y;
    @Shadow private double z;
    @Unique private DeckVehicleMovement stellurgy$deckMovement;
    @Unique private long stellurgy$observedPlacement, stellurgy$resolvedPlacement;

    @Override
    public long stellurgy$observedPlacementSequence() { return stellurgy$observedPlacement; }

    @Override
    public long stellurgy$resolvedPlacementSequence() { return stellurgy$resolvedPlacement; }

    @Override
    public DeckVehicleMovement stellurgy$deckVehicleMovement() {
        return stellurgy$deckMovement;
    }

    @Override
    public void stellurgy$setVehicleWorldPosition(double x, double y, double z) {
        this.x = x;
        this.y = y;
        this.z = z;
    }

    @Inject(method = "<init>(Lnet/minecraft/entity/Entity;)V", at = @At("RETURN"), require = 1)
    private void stellurgy$captureVehiclePoint(Entity vehicle, CallbackInfo ci) {
        stellurgy$deckMovement = DeckVehicleMovement.captureEntityPosition(vehicle);
        stellurgy$observedPlacement = ((DeckHeld) vehicle).stellurgy$latestClientPlacementIntent();
        stellurgy$resolvedPlacement = ((VehiclePlacementBody) vehicle).stellurgy$resolvedClientPlacementIntent();
    }

    @Inject(method = "writePacketData", at = @At("TAIL"), require = 1)
    private void stellurgy$writeVehiclePoint(PacketBuffer out, CallbackInfo ci) {
        if (stellurgy$deckMovement == null) {
            throw new IllegalStateException("vehicle movement has no coordinate provenance");
        }
        stellurgy$deckMovement.write(out);
        out.writeLong(stellurgy$observedPlacement);
        out.writeLong(stellurgy$resolvedPlacement);
    }

    @Inject(method = "readPacketData", at = @At("TAIL"), require = 1)
    private void stellurgy$readVehiclePoint(PacketBuffer in, CallbackInfo ci) {
        stellurgy$deckMovement = DeckVehicleMovement.read(in);
        stellurgy$observedPlacement = in.readLong();
        stellurgy$resolvedPlacement = in.readLong();
        if (stellurgy$resolvedPlacement < 0 || stellurgy$observedPlacement < stellurgy$resolvedPlacement) {
            throw new IllegalArgumentException("invalid vehicle placement receipt");
        }
    }
}
