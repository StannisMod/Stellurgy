package dev.stannismod.stellurgy.test.mixin;

import com.google.gson.Gson;
import dev.stannismod.stellurgy.command.test.CraftReading;
import dev.stannismod.stellurgy.ship.archetype.CraftArchetype;
import dev.stannismod.stellurgy.ship.archetype.CraftConstruction;
import dev.stannismod.stellurgy.test.trace.TestTrace;
import net.minecraft.util.math.BlockPos;
import net.minecraft.world.WorldServer;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

import java.util.UUID;

/** One observation after physical formation/seating, before substrate admission can trigger rollback. */
@Mixin(CraftConstruction.class)
public abstract class MixinCraftConstructionEvents {
    @Inject(method = "build", at = @At(value = "INVOKE", target =
            "Ldev/stannismod/stellurgy/integration/vs/VSIntegration;builtTier2ShipRefusal(Lnet/minecraft/world/World;Lnet/minecraft/util/math/AxisAlignedBB;)Ldev/stannismod/stellurgy/integration/vs/VSIntegration$AssemblyRefusal;"))
    private void stellurgyTest$constructed(WorldServer world, BlockPos origin, CraftArchetype description,
                                           CallbackInfoReturnable<UUID> ci) {
        TestTrace.instrumentHere("craft_construction_preflight_events");
        java.util.Map<String, Object> survey;
        try {
            survey = CraftReading.site(world, origin,
                    origin.add(description.width - 1, description.height - 1, description.length - 1));
        } catch (RuntimeException unavailable) {
            // An addon generator may not use the declared box. Observation must not refuse its build.
            survey = new java.util.LinkedHashMap<>();
            survey.put("surveyAvailable", false);
            survey.put("error", unavailable.toString());
        }
        TestTrace.recordServer("craft_construction_preflight",
                "\"archetype\":\"" + TestTrace.json(description.id) + "\",\"dim\":" + world.provider.getDimension()
                        + ",\"origin\":\"" + origin.getX() + "," + origin.getY() + "," + origin.getZ() + "\",\"site\":"
                        + new Gson().toJson(survey));
    }
}
