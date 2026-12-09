package dev.stannismod.stellurgy.mixin;

import net.minecraft.entity.Entity;
import net.minecraft.world.World;

import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.Redirect;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

import dev.stannismod.stellurgy.integration.vs.DeckFrameTick;
import dev.stannismod.stellurgy.integration.vs.DeckFrameWorld;

/**
 * Runs the update of an entity a deck holds in that deck's frame, and returns to the world every body
 * a query in a craft's frame has put in that frame, at each point of the world's tick after which
 * world-side code may read it.
 *
 * <p>The call redirected is the one place the world ticks an entity that is not riding, so an entity
 * a deck holds is updated there by its own, unmodified code - only the frame it runs in differs.</p>
 */
@Mixin(World.class)
public abstract class MixinWorldDeckFrameTick implements DeckFrameWorld {

    @Unique
    private final DeckFrameTick.Swaps stellurgy$deckSwaps = new DeckFrameTick.Swaps();

    @Override
    public DeckFrameTick.Swaps stellurgy$deckSwaps() {
        return stellurgy$deckSwaps;
    }

    @Redirect(method = "updateEntityWithOptionalForce",
            at = @At(value = "INVOKE", target = "Lnet/minecraft/entity/Entity;onUpdate()V"))
    private void stellurgy$updateInDeckFrame(Entity entity) {
        try {
            if (!dev.stannismod.stellurgy.gravity.WorldBodyFrameTick.update(entity) && !DeckFrameTick.update(entity)) {
                entity.onUpdate();
            }
        } finally {
            dev.stannismod.stellurgy.gravity.WorldBodyFrameTick.finishRead(entity);
            DeckFrameTick.betweenUpdates((World) (Object) this);
        }
    }

    /** The world's block ticks have run since the last return; its entities are about to. */
    @Inject(method = "updateEntities", at = @At("HEAD"))
    private void stellurgy$returnBeforeEntities(CallbackInfo ci) {
        DeckFrameTick.betweenUpdates((World) (Object) this);
    }

    @Inject(method = "updateEntities", at = @At(value = "INVOKE", target = "Lnet/minecraft/util/ITickable;update()V",
            shift = At.Shift.AFTER))
    private void stellurgy$returnAfterTile(CallbackInfo ci) {
        DeckFrameTick.betweenUpdates((World) (Object) this);
    }
}
