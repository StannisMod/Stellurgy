package dev.stannismod.stellurgy.mixin;

import net.minecraft.entity.Entity;
import net.minecraft.entity.item.EntityMinecart;

import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

import dev.stannismod.stellurgy.gravity.FieldFramedBody;
import dev.stannismod.stellurgy.integration.vs.DeckFrameTick;
import dev.stannismod.stellurgy.integration.vs.DeckHeld;

/**
 * The deck's write admission, on the one deck body whose {@code setPosition} is its own.
 *
 * <p>{@code EntityMinecart.setPosition} overrides {@code Entity.setPosition} without calling
 * super, so the admission woven into the base method's head ({@code MixinEntityDeckHeld}) never
 * runs for a cart: a foreign position write - a teleport, a command, another mod placing the
 * entity - goes unanswered while the deck keeps standing the cart at its deck point, and the
 * write is gone. This mixin runs the same admission on the override itself.</p>
 *
 * <p>Only the admission half of the base bookkeeping is mirrored. The override writes the
 * position and the bounding box itself, which is everything a holder of a cart reads - the deck's
 * own writes to a cart go through the override and carried carts by jumps and pushes without the
 * base method's return half - and a cart was never driven by the vehicle placement protocol the
 * return half reports for.</p>
 *
 * <p>The override family, measured over the decompiled vanilla tree: {@code EntityShulker} calls
 * super; {@code EntityHanging} and {@code EntityLeashKnot} do not but are hanging bodies a deck
 * never holds; boats do not override {@code setPosition} at all. The minecart is the only deck
 * body whose override bypasses the base bookkeeping.</p>
 */
@Mixin(EntityMinecart.class)
public abstract class MixinEntityMinecartDeckWrite {

    @Inject(method = "setPosition", at = @At("HEAD"))
    private void stellurgy$noteCartPositionWrite(double x, double y, double z, CallbackInfo ci) {
        // The cached gravity-field read is bound to the position it was taken at; a write to a new
        // position drops it, exactly as the base method's head does for every body that inherits
        // it and this override skips.
        ((FieldFramedBody) (Object) this).stellurgy$setWorldFieldRead(null);
        DeckHeld held = (DeckHeld) (Object) this;
        if (held.stellurgy$deckEpisode() != null || held.stellurgy$latestClientPlacementIntent() > 0) {
            DeckFrameTick.noteWrite((Entity) (Object) this);
        }
    }
}
