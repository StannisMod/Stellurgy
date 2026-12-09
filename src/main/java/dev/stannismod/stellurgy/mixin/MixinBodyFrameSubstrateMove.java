package dev.stannismod.stellurgy.mixin;

import dev.stannismod.stellurgy.gravity.BodyFrameMove;
import net.minecraft.entity.Entity;
import net.minecraft.entity.MoverType;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

@Mixin(targets = "org.valkyrienskies.mod.common.ships.entity_interaction.EntityMoveInjectionMethods", remap = false)
public abstract class MixinBodyFrameSubstrateMove {
    @Inject(method = "handleMove", at = @At("HEAD"), cancellable = true)
    private static void stellurgy$oneBodyResolution(MoverType type, double x, double y, double z, Entity body,
            CallbackInfoReturnable<Object> cir) {
        if (BodyFrameMove.colliding(body)) cir.setReturnValue(null);
    }
}
