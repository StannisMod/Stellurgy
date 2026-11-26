package dev.stannismod.stellurgy.test.mixin;

import net.minecraft.entity.Entity;

import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

import dev.stannismod.stellurgy.test.trace.TestTrace;

/**
 * {@code entity_ignited}: a body is set on fire, with the seconds it was given. Vanilla sets a body alight
 * through {@code setFire} whatever lit it - a zombie's daylight, lava, a flaming arrow - so a scenario
 * links on the act itself rather than on a burning flag read later. Read by {@code VSLivingBodyOnADeckTest}'s
 * zombie scenarios. Test source set: absent from a released jar.
 */
@Mixin(Entity.class)
public abstract class MixinEntityIgnitedEvents {

    @Inject(method = "setFire", at = @At("HEAD"))
    private void stellurgyTest$ignited(int seconds, CallbackInfo ci) {
        Entity self = (Entity) (Object) this;
        TestTrace.instrument(self, "entity_ignited_events");
        if (self.world == null) {
            return;
        }
        net.minecraft.util.math.Vec3d point =
                dev.stannismod.stellurgy.integration.vs.DeckFrameTick.worldPointBlocksOf(self);
        TestTrace.record(self, "entity_ignited", "\"e\":" + self.getEntityId() + ",\"who\":\""
                + TestTrace.json(self.getName()) + "\",\"seconds\":" + seconds
                + ",\"worldPointResolved\":" + (point != null)
                + (point == null ? "" : ",\"worldX\":" + point.x + ",\"worldY\":" + point.y + ",\"worldZ\":" + point.z
                        + ",\"worldCanSeeSky\":" + self.world.canSeeSky(new net.minecraft.util.math.BlockPos(point))));
    }
}
