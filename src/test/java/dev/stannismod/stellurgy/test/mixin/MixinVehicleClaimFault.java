package dev.stannismod.stellurgy.test.mixin;

import dev.stannismod.stellurgy.network.DeckVehicleMovement;
import dev.stannismod.stellurgy.test.trace.VehicleClaimMutation;
import dev.stannismod.stellurgy.test.trace.VehicleWildClaimWindow;
import net.minecraft.entity.Entity;
import net.minecraft.util.math.Vec3d;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Mutable;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/** BEHAVIOUR: changes only the armed outgoing declaration, not either side's physical body. */
@Mixin(value = DeckVehicleMovement.class, remap = false)
public abstract class MixinVehicleClaimFault implements VehicleClaimMutation {
    @Shadow @Final @Mutable private Vec3d point;

    @Override
    public void stellurgyTest$replaceDeckPoint(Vec3d point) {
        this.point = point;
    }

    @Inject(method = "captureEntityPosition", at = @At("RETURN"), require = 1)
    private static void stellurgyTest$forgeVehicleClaim(Entity vehicle,
            CallbackInfoReturnable<DeckVehicleMovement> ci) {
        if (vehicle.world.isRemote) VehicleWildClaimWindow.forge(vehicle, ci.getReturnValue());
    }
}
