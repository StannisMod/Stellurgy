package dev.stannismod.stellurgy.mixin;

import java.util.Objects;

import net.minecraft.client.entity.EntityPlayerSP;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

import dev.stannismod.stellurgy.integration.vs.DeckFrameTick;
import dev.stannismod.stellurgy.integration.vs.DeckHeld;

@Mixin(EntityPlayerSP.class)
public abstract class MixinClientMovementOwnerReport {
    @Shadow
    private int positionUpdateTicks;

    @Inject(method = "onUpdateWalkingPlayer", at = @At("HEAD"), require = 1)
    private void stellurgy$reportOwnerChange(CallbackInfo ci) {
        EntityPlayerSP player = (EntityPlayerSP) (Object) this;
        DeckHeld reported = (DeckHeld) player;
        if (!reported.stellurgy$hasClientDeckOwner()
                || !Objects.equals(reported.stellurgy$clientDeckOwnerShipId(), DeckFrameTick.heldShipId(player))) {
            // Vanilla's unchanged-position interval, EntityPlayerSP.onUpdateWalkingPlayer (1.12.2).
            // Making that existing report due preserves its coordinate/rotation bookkeeping.
            final int vanillaUnchangedPositionReportIntervalTicks = 20;
            positionUpdateTicks = vanillaUnchangedPositionReportIntervalTicks;
        }
    }
}
