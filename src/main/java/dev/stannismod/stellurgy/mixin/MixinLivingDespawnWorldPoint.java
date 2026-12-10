package dev.stannismod.stellurgy.mixin;

import dev.stannismod.stellurgy.integration.vs.DeckFrameTick;
import net.minecraft.entity.EntityLiving;
import net.minecraft.util.math.Vec3d;
import org.objectweb.asm.Opcodes;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Redirect;

/** Vanilla subtracts position fields directly here; its distance thresholds are world-frame facts. */
@Mixin(EntityLiving.class)
public abstract class MixinLivingDespawnWorldPoint {
    @Redirect(method = "despawnEntity", at = @At(value = "FIELD",
            target = "Lnet/minecraft/entity/EntityLiving;posX:D", opcode = Opcodes.GETFIELD), require = 1)
    private double stellurgy$worldX(EntityLiving body) {
        return worldPoint(body).x;
    }

    @Redirect(method = "despawnEntity", at = @At(value = "FIELD",
            target = "Lnet/minecraft/entity/EntityLiving;posY:D", opcode = Opcodes.GETFIELD), require = 1)
    private double stellurgy$worldY(EntityLiving body) {
        return worldPoint(body).y;
    }

    @Redirect(method = "despawnEntity", at = @At(value = "FIELD",
            target = "Lnet/minecraft/entity/EntityLiving;posZ:D", opcode = Opcodes.GETFIELD), require = 1)
    private double stellurgy$worldZ(EntityLiving body) {
        return worldPoint(body).z;
    }

    private static Vec3d worldPoint(EntityLiving body) {
        Vec3d point = DeckFrameTick.worldPointBlocksOf(body);
        if (point == null) {
            throw new IllegalStateException("a despawn distance has no world point for " + body);
        }
        return point;
    }
}
