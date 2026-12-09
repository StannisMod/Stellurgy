package dev.stannismod.stellurgy.test.mixin;

import dev.stannismod.stellurgy.network.PacketDeckHost;
import dev.stannismod.stellurgy.test.trace.PlayConnectionPacketWindow;
import dev.stannismod.stellurgy.test.trace.TestTrace;
import net.minecraft.entity.player.EntityPlayer;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import java.util.UUID;

@Mixin(value = PacketDeckHost.class, remap = false)
public abstract class MixinPlayHostPacketEvents {
    @Shadow private int bodyEntityId;
    @Shadow private UUID bodyUuid;
    @Shadow private UUID shipUuid;

    @Inject(method = "executeClient", at = @At(value = "INVOKE",
            target = "Ldev/stannismod/stellurgy/integration/vs/DeckHeld;stellurgy$setPublishedDeckHostShipId(Ljava/lang/String;)V",
            shift = At.Shift.AFTER), require = 1)
    private void stellurgyTest$applied(EntityPlayer player, CallbackInfo ci) {
        TestTrace.instrumentHere("play_host_packet_apply_events");
        net.minecraft.entity.Entity recipient = player.world.getEntityByID(bodyEntityId);
        String published = ((dev.stannismod.stellurgy.integration.vs.DeckHeld) recipient).stellurgy$publishedDeckHostShipId();
        TestTrace.recordHere("deck_host_publication_applied", "\"e\":" + recipient.getEntityId()
                + ",\"uuid\":\"" + recipient.getUniqueID() + "\",\"ship\":" + (published == null ? "null" : "\"" + published + "\""));
        PlayConnectionPacketWindow.applied(bodyEntityId, bodyUuid, shipUuid);
    }
}
