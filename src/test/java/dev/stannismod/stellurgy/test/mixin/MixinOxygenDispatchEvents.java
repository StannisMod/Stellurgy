package dev.stannismod.stellurgy.test.mixin;

import dev.stannismod.stellurgy.libvulpes.network.BasePacket;
import dev.stannismod.stellurgy.libvulpes.network.PacketHandler;
import dev.stannismod.stellurgy.network.PacketOxygenState;
import dev.stannismod.stellurgy.test.trace.TestTrace;
import net.minecraft.entity.player.EntityPlayer;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Redirect;

/**
 * Every oxygen-state packet the hazard system dispatches to a real player, recorded where the
 * packet-safe send hands it to the network.
 * <p>Re-targeted from {@code Atmosphere#sendToRealPlayer} to the packet handler's overload: the
 * send moved out of the atmosphere value type, and this observation follows the body that sends.</p>
 */
@Mixin(PacketHandler.class)
public abstract class MixinOxygenDispatchEvents {
    @Redirect(method = "sendToRealPlayer", require = 1,
            at = @At(value = "INVOKE", target = "Ldev/stannismod/stellurgy/libvulpes/network/PacketHandler;sendToPlayer(Ldev/stannismod/stellurgy/libvulpes/network/BasePacket;Lnet/minecraft/entity/player/EntityPlayer;)V"))
    private static void stellurgyTest$oxygenDispatch(BasePacket packet, EntityPlayer player) {
        PacketHandler.sendToPlayer(packet, player);
        if (packet instanceof PacketOxygenState && player.world != null && !player.world.isRemote) {
            TestTrace.record(player, "atmosphere_oxygen_dispatched", "\"who\":\"" + TestTrace.json(player.getName()) + "\"");
        }
    }
}
