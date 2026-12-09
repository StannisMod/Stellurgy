package dev.stannismod.stellurgy.test.mixin;

import dev.stannismod.stellurgy.test.trace.WorldBodyMoveWindow;
import net.minecraft.entity.Entity;
import net.minecraft.entity.MoverType;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(Entity.class)
public abstract class MixinWorldBodyBlockEvents {
    @Inject(method = "move", at = @At(value = "INVOKE", target = "Lnet/minecraft/block/Block;onLanded(Lnet/minecraft/world/World;Lnet/minecraft/entity/Entity;)V"))
    private void stellurgyTest$landed(MoverType type, double x, double y, double z, CallbackInfo ci) {
        WorldBodyMoveWindow.callback((Entity) (Object) this, "landed");
    }

    @Inject(method = "move", at = @At(value = "INVOKE", target = "Lnet/minecraft/block/Block;onEntityWalk(Lnet/minecraft/world/World;Lnet/minecraft/util/math/BlockPos;Lnet/minecraft/entity/Entity;)V"))
    private void stellurgyTest$walk(MoverType type, double x, double y, double z, CallbackInfo ci) {
        WorldBodyMoveWindow.callback((Entity) (Object) this, "walk");
    }
}
