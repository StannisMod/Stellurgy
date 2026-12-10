package dev.stannismod.stellurgy.mixin;

import dev.stannismod.stellurgy.client.ServerView;
import dev.stannismod.stellurgy.integration.dh.LodWorldIdentity;
import dev.stannismod.stellurgy.world.provider.WorldProviderPlanet;
import net.minecraft.client.multiplayer.WorldClient;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

@Pseudo
@Mixin(targets = "com.seibel.distanthorizons.common.wrappers.world.ClientLevelWrapper", remap = false)
public abstract class MixinDhClientLevelIdentity {
    @Shadow private WorldClient level;

    @Inject(method = "<init>", at = @At("RETURN"), require = 1)
    private void stellurgy$captureWorld(CallbackInfo ci) {
        if (level.provider instanceof WorldProviderPlanet) {
            LodWorldIdentity.captureClient(level, () -> ServerView.current().lodCacheIdentity(level.provider.getDimension()));
        }
    }

    @Inject(method = "getDhIdentifier", at = @At("HEAD"), cancellable = true, require = 1)
    private void stellurgy$logicalWorld(CallbackInfoReturnable<String> ci) {
        if (level.provider instanceof WorldProviderPlanet) {
            ci.setReturnValue(LodWorldIdentity.captureClient(level,
                    () -> ServerView.current().lodCacheIdentity(level.provider.getDimension())));
        }
    }
}
