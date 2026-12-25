package dev.stannismod.stellurgy.mixin;

import java.util.Collection;

import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Redirect;

import dev.stannismod.stellurgy.entity.EntityDummy;
import net.minecraft.entity.Entity;
import net.minecraft.world.World;
import net.minecraft.world.chunk.Chunk;

/**
 * Hands {@code Chunk.onUnload}'s entity unload through {@link EntityDummy#unloadChunkEntities} so a
 * seat mount carrying a rider, and its riders, are not dropped from the world's entity lists by a
 * chunk unload they cannot be rebuilt from.
 *
 * <p>Redirects rather than injecting at HEAD on purpose: HEAD runs before the dismount-free unload
 * queue has been filled, so cancelling or re-issuing the loop by hand would have to reproduce every
 * other side of vanilla's loop; replacing the single {@code unloadEntities} call leaves the rest of
 * {@code onUnload} owned by vanilla. {@code require = 1} because the config's default injector
 * requirement is 0 and a silent miss would leave mounts stranded on chunk unload again.</p>
 */
@Mixin(Chunk.class)
public abstract class MixinChunkUnloadKeepsRiddenSeats {

    @Redirect(method = "onUnload",
            at = @At(value = "INVOKE",
                    target = "Lnet/minecraft/world/World;unloadEntities(Ljava/util/Collection;)V"),
            require = 1)
    private void stellurgy$unloadWithoutRiddenSeatMounts(World world, Collection<Entity> entities) {
        EntityDummy.unloadChunkEntities(world, entities);
    }

}
