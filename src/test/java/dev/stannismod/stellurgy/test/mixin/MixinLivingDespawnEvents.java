package dev.stannismod.stellurgy.test.mixin;

import dev.stannismod.stellurgy.integration.vs.DeckFrameTick;
import dev.stannismod.stellurgy.test.trace.TestTrace;
import net.minecraft.entity.Entity;
import net.minecraft.entity.EntityLiving;
import net.minecraft.util.math.Vec3d;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** Observes the hard-distance removal, separately from a Forge override or the idle-time lottery. */
@Mixin(EntityLiving.class)
public abstract class MixinLivingDespawnEvents {
    @Inject(method = "despawnEntity", at = @At(value = "INVOKE",
            target = "Lnet/minecraft/entity/EntityLiving;setDead()V", ordinal = 1))
    private void stellurgyTest$distanceDespawn(CallbackInfo ci) {
        EntityLiving body = (EntityLiving) (Object) this;
        TestTrace.instrument(body, "distance_despawn_events");
        Vec3d point = DeckFrameTick.worldPointBlocksOf(body);
        Entity player = body.world.getClosestPlayerToEntity(body, -1);
        if (point == null || player == null) {
            throw new IllegalStateException("the distance despawn observation has no body/player point");
        }
        TestTrace.record(body, "distance_despawn", "\"e\":" + body.getEntityId()
                + ",\"bodyX\":" + point.x + ",\"bodyY\":" + point.y + ",\"bodyZ\":" + point.z
                + ",\"playerX\":" + player.posX + ",\"playerY\":" + player.posY + ",\"playerZ\":" + player.posZ);
    }
}
