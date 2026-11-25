package dev.stannismod.stellurgy.mixin;

import dev.stannismod.stellurgy.client.ServerView;
import dev.stannismod.stellurgy.integration.dh.LodWorldIdentity;
import dev.stannismod.stellurgy.world.provider.WorldProviderPlanet;
import net.minecraft.client.multiplayer.WorldClient;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/** A native level-key message can lag Respawn; the pre-world metadata already names this exact store. */
@Pseudo
@Mixin(targets = "com.seibel.distanthorizons.common.wrappers.level.ServerKeyedClientLevelWrapper", remap = false)
public abstract class MixinDhServerKeyedClientIdentity {
    @Inject(method = "getServerLevelKey", at = @At("HEAD"), cancellable = true, require = 1)
    private void stellurgy$logicalCache(CallbackInfoReturnable<String> ci) {
        WorldClient world = ((com.seibel.distanthorizons.common.wrappers.world.ClientLevelWrapper) (Object) this).getLevel();
        if (world.provider instanceof WorldProviderPlanet) {
            ci.setReturnValue(LodWorldIdentity.captureClient(world,
                    () -> ServerView.current().lodCacheIdentity(world.provider.getDimension())));
        }
    }
}
