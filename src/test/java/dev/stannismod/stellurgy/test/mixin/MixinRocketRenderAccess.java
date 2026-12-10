package dev.stannismod.stellurgy.test.mixin;

import dev.stannismod.stellurgy.api.FreeFlightPhysics;
import dev.stannismod.stellurgy.entity.EntityRocket;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Accessor;

/** One-render attitude inputs; the arming window owns their restoration. */
@Mixin(EntityRocket.class)
public interface MixinRocketRenderAccess {
    @Accessor("ffQuat") void stellurgyTest$setCurrent(FreeFlightPhysics.Quat value);
    @Accessor("prevFfQuat") void stellurgyTest$setPrevious(FreeFlightPhysics.Quat value);
}
