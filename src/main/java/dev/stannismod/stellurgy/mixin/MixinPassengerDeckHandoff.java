package dev.stannismod.stellurgy.mixin;

import dev.stannismod.stellurgy.network.DeckMountHandoff;
import dev.stannismod.stellurgy.network.DeckMountPacket;
import net.minecraft.entity.Entity;
import net.minecraft.network.PacketBuffer;
import net.minecraft.network.play.server.SPacketSetPassengers;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(SPacketSetPassengers.class)
public abstract class MixinPassengerDeckHandoff implements DeckMountPacket {
    @Unique
    private DeckMountHandoff stellurgy$deckHandoff;

    @Override
    public DeckMountHandoff stellurgy$deckMountHandoff() {
        return stellurgy$deckHandoff;
    }

    @Inject(method = "<init>(Lnet/minecraft/entity/Entity;)V", at = @At("RETURN"), require = 1)
    private void stellurgy$captureMountPoint(Entity vehicle, CallbackInfo ci) {
        stellurgy$deckHandoff = DeckMountHandoff.captureControlTransfer(vehicle);
        if (stellurgy$deckHandoff != null) {
            dev.stannismod.stellurgy.integration.vs.ServerVehiclePlacements.remember(vehicle,
                    (SPacketSetPassengers) (Object) this, stellurgy$deckHandoff.requestSequence());
        }
    }

    @Inject(method = "writePacketData", at = @At("TAIL"), require = 1)
    private void stellurgy$writeMountPoint(PacketBuffer out, CallbackInfo ci) {
        out.writeBoolean(stellurgy$deckHandoff != null);
        if (stellurgy$deckHandoff != null) {
            stellurgy$deckHandoff.write(out);
        }
    }

    @Inject(method = "readPacketData", at = @At("TAIL"), require = 1)
    private void stellurgy$readMountPoint(PacketBuffer in, CallbackInfo ci) {
        stellurgy$deckHandoff = in.readBoolean() ? DeckMountHandoff.read(in) : null;
    }
}
