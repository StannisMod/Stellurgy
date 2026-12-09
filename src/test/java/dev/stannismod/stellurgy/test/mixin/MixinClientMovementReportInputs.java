package dev.stannismod.stellurgy.test.mixin;

import net.minecraft.client.entity.EntityPlayerSP;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

import dev.stannismod.stellurgy.test.trace.MovementExchangeWindow;

/** Reads the vanilla inputs before the owner-report HEAD hook makes its timer due. */
@Mixin(value = EntityPlayerSP.class, priority = 0)
public abstract class MixinClientMovementReportInputs {
    @Shadow private int positionUpdateTicks;
    @Shadow private double lastReportedPosX;
    @Shadow private double lastReportedPosY;
    @Shadow private double lastReportedPosZ;
    @Shadow private float lastReportedYaw;
    @Shadow private float lastReportedPitch;
    @Shadow private boolean prevOnGround;

    @Inject(method = "onUpdateWalkingPlayer", at = @At("HEAD"), require = 1)
    private void stellurgyTest$reportInputs(CallbackInfo ci) {
        MovementExchangeWindow.movementInputs((EntityPlayerSP) (Object) this, positionUpdateTicks,
                lastReportedPosX, lastReportedPosY, lastReportedPosZ,
                lastReportedYaw, lastReportedPitch, prevOnGround);
    }
}
