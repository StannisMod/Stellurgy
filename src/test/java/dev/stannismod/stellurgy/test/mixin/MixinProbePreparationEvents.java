package dev.stannismod.stellurgy.test.mixin;

import com.google.gson.JsonObject;
import dev.stannismod.stellurgy.test.trace.PreparationState;
import dev.stannismod.stellurgy.test.trace.TestTrace;
import dev.stannismod.stellurgy.libvulpes.recipe.RecipesMachine;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/** Observe the real recipe declaration when production reads it, independently of any encoded viewer frame. */
@Mixin(RecipesMachine.Recipe.class)
public abstract class MixinProbePreparationEvents {
    @Inject(method = "getTime", at = @At("RETURN"), remap = false, require = 1)
    private void stellurgyTest$source(CallbackInfoReturnable<Integer> result) {
        // Recipe declarations are read during post-init too; observing must never hotload a world.
        net.minecraft.world.World world = net.minecraftforge.common.DimensionManager.getWorld(0);
        if (world == null || world.isRemote) return;
        JsonObject source = PreparationState.registeredSource((RecipesMachine.Recipe) (Object) this, result.getReturnValue());
        String json = source.toString();
        TestTrace.instrument(world, "probe_preparation_source");
        TestTrace.record(world, "probe_preparation_source", json.substring(1, json.length() - 1));
    }
}
