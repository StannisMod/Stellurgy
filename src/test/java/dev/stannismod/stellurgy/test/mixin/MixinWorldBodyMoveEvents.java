package dev.stannismod.stellurgy.test.mixin;

import dev.stannismod.stellurgy.gravity.BodyFrameMove;
import dev.stannismod.stellurgy.test.trace.WorldBodyMoveWindow;
import net.minecraft.entity.Entity;
import net.minecraft.block.Block;
import net.minecraft.world.World;
import net.minecraft.entity.MoverType;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

@Mixin(value = BodyFrameMove.class, remap = false)
public abstract class MixinWorldBodyMoveEvents {
    @Inject(method = "landed", at = @At("HEAD"), require = 1)
    private static void stellurgyTest$landedTarget(Block block, World world, Entity body, CallbackInfo ci) {
        WorldBodyMoveWindow.landedTarget(body, block);
    }
    @Inject(method = "move", at = @At("HEAD"), require = 1)
    private static void stellurgyTest$begin(Entity body, MoverType type, double x, double y, double z,
            CallbackInfoReturnable<Boolean> cir) { WorldBodyMoveWindow.begin(body, x, y, z); }

    @Inject(method = "restorePosition", at = @At("RETURN"), require = 1)
    private static void stellurgyTest$resolved(Entity body, CallbackInfo ci) { WorldBodyMoveWindow.resolved(body); }

    @Inject(method = "move", at = @At("RETURN"), require = 1)
    private static void stellurgyTest$after(Entity body, MoverType type, double x, double y, double z,
            CallbackInfoReturnable<Boolean> cir) { WorldBodyMoveWindow.after(body, cir.getReturnValue()); }
}
