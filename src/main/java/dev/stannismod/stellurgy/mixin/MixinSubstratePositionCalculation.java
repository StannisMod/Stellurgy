package dev.stannismod.stellurgy.mixin;

import dev.stannismod.stellurgy.integration.vs.ServerVehiclePlacements;
import net.minecraft.entity.Entity;
import org.joml.Matrix4dc;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Redirect;
import org.valkyrienskies.mod.common.ships.entity_interaction.EntityDraggable;
import org.valkyrienskies.mod.common.util.ValkyrienUtils;

/** The carry's measured position and its restoration are intermediate calculation values. */
@Mixin(value = EntityDraggable.class, remap = false)
public abstract class MixinSubstratePositionCalculation {
    @Redirect(method = "addEntityVelocityFromShipBelow", at = @At(value = "INVOKE",
            target = "Lorg/valkyrienskies/mod/common/util/ValkyrienUtils;transformEntity(Lorg/joml/Matrix4dc;Lnet/minecraft/entity/Entity;Z)V"),
            require = 1, expect = 1, allow = 1)
    private static void stellurgy$measurePosition(Matrix4dc transform, Entity body, boolean transformBox) {
        ServerVehiclePlacements.calculateWithoutPublishingPosition(body,
                () -> ValkyrienUtils.transformEntity(transform, body, transformBox));
    }

    @Redirect(method = "addEntityVelocityFromShipBelow", at = @At(value = "INVOKE",
            target = "Lnet/minecraft/entity/Entity;setPosition(DDD)V", remap = true), require = 1, expect = 1, allow = 1)
    private static void stellurgy$restoreMeasuredPosition(Entity body, double x, double y, double z) {
        ServerVehiclePlacements.calculateWithoutPublishingPosition(body, () -> body.setPosition(x, y, z));
    }
}
