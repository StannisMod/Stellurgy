package dev.stannismod.stellurgy.mixin;

import dev.stannismod.stellurgy.integration.vs.DeckFrameTick;
import net.minecraft.entity.monster.EntityMob;
import net.minecraft.util.math.BlockPos;
import net.minecraft.world.EnumSkyBlock;
import net.minecraft.world.World;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Redirect;

/** The entity's raw sky query is distinct from the light engine's queries of the same storage. */
@Mixin(EntityMob.class)
public abstract class MixinEntityMobSpawnLight {

    @Redirect(method = "isValidLightLevel", at = @At(value = "INVOKE",
            target = "Lnet/minecraft/world/World;getLightFor(Lnet/minecraft/world/EnumSkyBlock;"
                    + "Lnet/minecraft/util/math/BlockPos;)I"), require = 1)
    private int stellurgy$environmentSky(World world, EnumSkyBlock sky, BlockPos pos) {
        return DeckFrameTick.environmentSkyLight(world, pos);
    }
}
