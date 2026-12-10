package dev.stannismod.stellurgy.test.mixin;

import dev.stannismod.stellurgy.test.trace.ShipReplicationTaskWindow;
import net.minecraft.world.World;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;
import org.valkyrienskies.mod.common.ships.QueryableShipData;
import org.valkyrienskies.mod.common.ships.ShipData;

/** Observes completed registry applications; it neither supplies data nor decides its acceptance. */
@Mixin(value = QueryableShipData.class, remap = false)
public abstract class MixinShipIndexRegistryEvents {
    @Inject(method = "addOrUpdateShipPreservingPhysObj", at = @At("RETURN"), require = 1)
    private void stellurgyTest$applied(ShipData data, World world, CallbackInfoReturnable<ShipData> cir) {
        if (world.isRemote) ShipReplicationTaskWindow.registryApplied(world);
    }
}
