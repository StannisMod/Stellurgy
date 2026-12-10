package dev.stannismod.stellurgy.mixin;

import java.util.List;

import com.google.common.base.Predicate;

import net.minecraft.entity.Entity;
import net.minecraft.util.math.AxisAlignedBB;
import net.minecraft.world.World;

import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

import dev.stannismod.stellurgy.integration.vs.DeckFrameTick;

/**
 * Answers the world's two entity queries - every other form delegates to one of them - with a body a
 * craft holds in that craft's frame when the query is asked there ({@link DeckFrameTick#answerInDeckFrame}),
 * and returns such bodies to the world before a query asked in the world.
 *
 * <p>The substrate replaces both methods' bodies with its own subspace-to-world translation; this
 * mixin's priority is above the substrate's so it is applied to that body and not overwritten by it.
 * That body reassigns its box parameter to the translated WORLD box before it returns, so the box the
 * caller ASKED is taken at the head ({@link DeckFrameTick#queryAsked}) and handed back at the return.</p>
 */
@Mixin(value = World.class, priority = 2100)
public abstract class MixinWorldDeckFrameQueries {

    @Inject(method = "getEntitiesInAABBexcluding", at = @At("HEAD"))
    private void stellurgy$beforeQuery(Entity excluded, AxisAlignedBB box, Predicate<? super Entity> filter,
                                       CallbackInfoReturnable<List<Entity>> cir) {
        DeckFrameTick.queryAsked((World) (Object) this, box);
    }

    @Inject(method = "getEntitiesInAABBexcluding", at = @At("RETURN"))
    private void stellurgy$answerInDeckFrame(Entity excluded, AxisAlignedBB translated,
                                             Predicate<? super Entity> filter, CallbackInfoReturnable<List<Entity>> cir) {
        DeckFrameTick.answerInDeckFrame((World) (Object) this, cir.getReturnValue(), excluded, Entity.class, filter);
    }

    @Inject(method = "getEntitiesWithinAABB(Ljava/lang/Class;Lnet/minecraft/util/math/AxisAlignedBB;Lcom/google/common/base/Predicate;)Ljava/util/List;",
            at = @At("HEAD"))
    private <T extends Entity> void stellurgy$beforeTypedQuery(Class<? extends T> type, AxisAlignedBB box,
                                                               Predicate<? super T> filter,
                                                               CallbackInfoReturnable<List<T>> cir) {
        DeckFrameTick.queryAsked((World) (Object) this, box);
    }

    @Inject(method = "getEntitiesWithinAABB(Ljava/lang/Class;Lnet/minecraft/util/math/AxisAlignedBB;Lcom/google/common/base/Predicate;)Ljava/util/List;",
            at = @At("RETURN"))
    private <T extends Entity> void stellurgy$answerTypedInDeckFrame(Class<? extends T> type, AxisAlignedBB translated,
                                                                     Predicate<? super T> filter,
                                                                     CallbackInfoReturnable<List<T>> cir) {
        DeckFrameTick.answerInDeckFrame((World) (Object) this, cir.getReturnValue(), null, type, filter);
    }
}
