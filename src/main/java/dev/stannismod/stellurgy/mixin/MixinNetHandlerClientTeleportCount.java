package dev.stannismod.stellurgy.mixin;

import java.util.HashMap;
import java.util.Map;

import net.minecraft.client.Minecraft;
import net.minecraft.client.network.NetHandlerPlayClient;
import net.minecraft.network.play.server.SPacketPlayerPosLook;

import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

import dev.stannismod.stellurgy.integration.vs.DeckHeld;
import dev.stannismod.stellurgy.Stellurgy;
import dev.stannismod.stellurgy.network.TeleportOriginReceiver;

/**
 * Counts new placement requests on the body that applies them, including an unchanged target.
 *
 * <p>The server's origin record precedes its vanilla packet on the same connection. Both handlers
 * queue onto the game thread in arrival order; the record is consumed only when that position-look
 * applies. Automatic movement responses are exempt because of their call path, never their target.
 * A packet without an origin record cannot claim that exemption: it counts as a new request and
 * reports the missing classification once per connection.</p>
 */
@Mixin(NetHandlerPlayClient.class)
public abstract class MixinNetHandlerClientTeleportCount implements TeleportOriginReceiver {

    @Unique
    private final Map<Integer, Boolean> stellurgy$teleportOrigins = new HashMap<>();

    @Unique
    private boolean stellurgy$missingOriginReported;

    @Override
    public void stellurgy$rememberTeleportOrigin(int teleportId, boolean automatic) {
        stellurgy$teleportOrigins.put(teleportId, automatic);
    }

    @Inject(method = "handlePlayerPosLook", at = @At("TAIL"), require = 1)
    private void stellurgy$countTeleport(SPacketPlayerPosLook packet, CallbackInfo ci) {
        Minecraft mc = Minecraft.getMinecraft();
        if (mc.player == null) {
            return;
        }
        Boolean automatic = stellurgy$teleportOrigins.remove(packet.getTeleportId());
        if (automatic == null && !stellurgy$missingOriginReported) {
            stellurgy$missingOriginReported = true;
            Stellurgy.logger.warn("No origin record for applied teleport {}; counting it as a new request. "
                    + "Automatic retry/correction exemption is unavailable on this connection.", packet.getTeleportId());
        }
        if (automatic == null || !automatic) {
            ((DeckHeld) mc.player).stellurgy$countTeleport();
        }
    }
}
