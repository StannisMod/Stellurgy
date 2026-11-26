package dev.stannismod.stellurgy.test.mixin;

import dev.stannismod.stellurgy.integration.vs.DeckFrameTick;
import dev.stannismod.stellurgy.test.trace.TestTrace;
import net.minecraft.entity.Entity;
import net.minecraft.entity.player.EntityPlayer;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/** The actual wet check inside the local player's movement, not a probe calling isWet itself. */
@Mixin(Entity.class)
public abstract class MixinHeldPlayerWetEvents {
    @Inject(method = "isWet", at = @At("RETURN"))
    private void stellurgyTest$wet(CallbackInfoReturnable<Boolean> cir) {
        Entity self = (Entity) (Object) this;
        TestTrace.instrument(self, "held_player_wet_events");
        if (self instanceof EntityPlayer && self.world != null && self.world.isRemote
                && DeckFrameTick.inDeckFrame(self)) {
            TestTrace.record(self, "held_player_wet", "\"e\":" + self.getEntityId() + ",\"ship\":\""
                    + TestTrace.json(DeckFrameTick.heldShipId(self)) + "\",\"wet\":" + cir.getReturnValue());
        }
    }
}
