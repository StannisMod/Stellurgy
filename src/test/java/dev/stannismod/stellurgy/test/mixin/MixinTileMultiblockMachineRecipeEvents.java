package dev.stannismod.stellurgy.test.mixin;

import net.minecraft.util.math.BlockPos;
import net.minecraft.world.World;

import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

import dev.stannismod.stellurgy.libvulpes.tile.multiblock.TileMultiblockMachine;
import dev.stannismod.stellurgy.test.trace.TestTrace;

/**
 * A recipe machine finishing a recipe, recorded where it finishes: {@code machine_recipe_completed},
 * carrying the controller's {@code dim}, {@code x}, {@code y}, {@code z}. Read by
 * {@code MachineLibraryGroupTest}.
 *
 * <p><b>The seam.</b> {@code TileMultiblockMachine#processComplete} is the one place a running recipe
 * ends and its outputs are handed to the output hatches; the machine's own powered tick calls it when
 * its progress reaches the recipe's time. The record is written at its RETURN, so a reader that wakes
 * on it reads hatches the outputs have already reached. A machine class that overrides the method
 * without calling it is not recorded.</p>
 *
 * <p>Server worlds only: a client counts its copy's progress for the bar and delivers nothing. A
 * machine completes at most once per recipe, so every record is kept.</p>
 */
@Mixin(TileMultiblockMachine.class)
public abstract class MixinTileMultiblockMachineRecipeEvents {

    private static final String INSTRUMENT = "machine_recipe_events";

    @Inject(method = "processComplete()V", at = @At("RETURN"), require = 1)
    private void stellurgyTest$recipeCompleted(CallbackInfo ci) {
        TileMultiblockMachine self = (TileMultiblockMachine) (Object) this;
        World world = self.getWorld();
        if (world == null || world.isRemote) {
            return;
        }
        TestTrace.instrument(world, INSTRUMENT);
        BlockPos pos = self.getPos();
        TestTrace.record(world, "machine_recipe_completed",
                "\"dim\":" + world.provider.getDimension()
                        + ",\"x\":" + pos.getX() + ",\"y\":" + pos.getY() + ",\"z\":" + pos.getZ());
    }
}
