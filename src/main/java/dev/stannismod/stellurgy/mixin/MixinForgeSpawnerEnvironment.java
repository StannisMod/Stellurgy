package dev.stannismod.stellurgy.mixin;

import dev.stannismod.stellurgy.integration.vs.DeckFrameTick;
import net.minecraft.entity.EntityLiving;
import net.minecraftforge.event.ForgeEventFactory;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Redirect;

@Mixin(value = ForgeEventFactory.class, remap = false)
public abstract class MixinForgeSpawnerEnvironment {

    @Redirect(method = "canEntitySpawnSpawner(Lnet/minecraft/entity/EntityLiving;Lnet/minecraft/world/World;"
            + "FFFLnet/minecraft/tileentity/MobSpawnerBaseLogic;)Z", at = @At(value = "INVOKE",
            target = "Lnet/minecraft/entity/EntityLiving;getCanSpawnHere()Z", remap = true), require = 1)
    private static boolean stellurgy$checkCandidateEnvironment(EntityLiving candidate) {
        return DeckFrameTick.canSpawnWithCraftEnvironment(candidate);
    }
}
