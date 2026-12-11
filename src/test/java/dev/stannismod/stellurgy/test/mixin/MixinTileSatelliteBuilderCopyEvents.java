package dev.stannismod.stellurgy.test.mixin;

import com.github.stannismod.forge.testing.client.bridge.ForgeTestClientBootstrap;
import com.google.gson.JsonObject;
import dev.stannismod.stellurgy.test.trace.PreparationState;
import dev.stannismod.stellurgy.tile.satellite.TileSatelliteBuilder;
import net.minecraft.network.NetworkManager;
import net.minecraft.network.play.server.SPacketUpdateTileEntity;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** The preparation frame actually applied to the client tile, with stale responses reported separately. */
@Mixin(TileSatelliteBuilder.class)
public abstract class MixinTileSatelliteBuilderCopyEvents {
    @Inject(method = "onDataPacket", at = @At("TAIL"), remap = false, require = 1)
    private void stellurgyTest$preparationApplied(NetworkManager network, SPacketUpdateTileEntity packet, CallbackInfo ci) {
        if (packet.getTileEntityType() != 2) return;
        TileSatelliteBuilder tile = (TileSatelliteBuilder) (Object) this;
        JsonObject frame = PreparationState.clientFrame(tile);
        frame.addProperty("x", packet.getPos().getX());
        frame.addProperty("applied", frame.has("request") && frame.get("request").getAsLong()
                == packet.getNbtCompound().getLong("request") && frame.get("request").getAsLong() == tile.preparationRequest());
        String json = frame.toString();
        ForgeTestClientBootstrap.noteInstrumentEntered("probe_preparation_applied");
        ForgeTestClientBootstrap.recordEvent("probe_preparation_applied", json.substring(1, json.length() - 1));
    }
}
