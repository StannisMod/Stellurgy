package dev.stannismod.stellurgy.test.mixin;

import dev.stannismod.stellurgy.test.trace.WorldBodyMoveWindow;
import net.minecraft.entity.Entity;
import net.minecraft.world.World;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(World.class)
public abstract class MixinWorldBodyChunkEvents {
    @Inject(method = "updateEntityWithOptionalForce", at = @At("RETURN"))
    private void stellurgyTest$registration(Entity body, boolean force, CallbackInfo ci) {
        if (!force) WorldBodyMoveWindow.callback(body, "chunk");
    }
}
