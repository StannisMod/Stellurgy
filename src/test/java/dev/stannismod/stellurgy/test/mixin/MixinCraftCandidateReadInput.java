package dev.stannismod.stellurgy.test.mixin;

import dev.stannismod.stellurgy.test.trace.CraftCandidateReadWindow;
import net.minecraft.world.World;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.Redirect;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import org.valkyrienskies.mod.common.ships.ship_world.PhysicsObject;

@Mixin(targets = "dev.stannismod.stellurgy.integration.vs.VSBridge", remap = false)
public abstract class MixinCraftCandidateReadInput {
    @Redirect(method = "loadedShipWorldBoundsIfAvailable", at = @At(value = "INVOKE",
            target = "Lorg/valkyrienskies/mod/common/util/ValkyrienUtils;getPhysosLoadedInWorld(Lnet/minecraft/world/World;)Ljava/lang/Iterable;"))
    private static Iterable<PhysicsObject> stellurgyTest$candidateProvider(World world) {
        dev.stannismod.stellurgy.test.trace.TestTrace.instrumentHere("craft_candidate_provider_input");
        return dev.stannismod.stellurgy.test.trace.FieldHostDataWindow.candidates(world,
                CraftCandidateReadWindow.backend(world));
    }

    @Inject(method = "reportSuppressed", at = @At(value = "INVOKE",
            target = "Lorg/apache/logging/log4j/Logger;warn(Ljava/lang/String;Ljava/lang/Throwable;)V"))
    private static void stellurgyTest$warning(World world, String operation, Throwable failure, CallbackInfo ci) {
        dev.stannismod.stellurgy.test.trace.TestTrace.instrumentHere("craft_candidate_warning");
        CraftCandidateReadWindow.warned(world, operation);
    }
}
