package dev.stannismod.stellurgy.mixin;

import dev.stannismod.stellurgy.integration.vs.DeckFrameTick;
import net.minecraft.entity.monster.EntitySnowman;
import net.minecraft.util.math.BlockPos;
import net.minecraft.world.World;
import net.minecraft.world.biome.Biome;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Redirect;

@Mixin(EntitySnowman.class)
public abstract class MixinSnowmanWorldClimate {
    /** Vanilla's Y=0 denotes a column; after a roll, projecting that zero samples a different column. */
    @Redirect(method = "onLivingUpdate", at = @At(value = "INVOKE",
            target = "Lnet/minecraft/world/World;getBiome(Lnet/minecraft/util/math/BlockPos;)"
                    + "Lnet/minecraft/world/biome/Biome;", ordinal = 0), require = 1)
    private Biome stellurgy$biomeAtBodyHeight(World world, BlockPos pos) {
        EntitySnowman self = (EntitySnowman) (Object) this;
        BlockPos sample = DeckFrameTick.inDeckFrame(self)
                ? new BlockPos(pos.getX(), self.posY, pos.getZ()) : pos;
        return world.getBiome(sample);
    }

    /** Biome temperature includes altitude and coordinate noise; both belong to the world point. */
    @Redirect(method = "onLivingUpdate", at = @At(value = "INVOKE",
            target = "Lnet/minecraft/world/biome/Biome;getTemperature(Lnet/minecraft/util/math/BlockPos;)F"), require = 2)
    private float stellurgy$temperatureAtWorldPoint(Biome biome, BlockPos pos) {
        EntitySnowman self = (EntitySnowman) (Object) this;
        BlockPos at = DeckFrameTick.worldFactPoint(self.world, pos);
        return biome.getTemperature(at == null ? pos : at);
    }
}
