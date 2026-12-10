package dev.stannismod.stellurgy.mixin;

import dev.stannismod.stellurgy.integration.vs.DeckFrameTick;
import net.minecraft.entity.EntityLiving;
import net.minecraft.world.WorldEntitySpawner;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Redirect;

@Mixin(WorldEntitySpawner.class)
public abstract class MixinWorldEntitySpawnerEnvironment {

    @Redirect(method = "findChunksForSpawning", at = @At(value = "INVOKE",
            target = "Lnet/minecraft/entity/EntityLiving;getCanSpawnHere()Z"), require = 1)
    private boolean stellurgy$checkCandidateEnvironment(EntityLiving candidate) {
        return DeckFrameTick.canSpawnWithCraftEnvironment(candidate);
    }
}
