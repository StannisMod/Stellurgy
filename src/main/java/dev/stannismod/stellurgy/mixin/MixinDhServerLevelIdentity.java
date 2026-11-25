package dev.stannismod.stellurgy.mixin;

import dev.stannismod.stellurgy.integration.dh.LodWorldIdentity;
import dev.stannismod.stellurgy.world.provider.WorldProviderPlanet;
import net.minecraft.world.WorldServer;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

@Pseudo
@Mixin(targets = "com.seibel.distanthorizons.common.wrappers.world.ServerLevelWrapper", remap = false)
public abstract class MixinDhServerLevelIdentity {
    @Shadow private WorldServer level;

    @Inject(method = "getDhIdentifier", at = @At("HEAD"), cancellable = true, require = 1)
    private void stellurgy$logicalWorld(CallbackInfoReturnable<String> ci) {
        if (level.provider instanceof WorldProviderPlanet) {
            ci.setReturnValue(LodWorldIdentity.server(level));
        }
    }
}
