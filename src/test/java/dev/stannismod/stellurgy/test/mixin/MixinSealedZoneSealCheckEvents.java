package dev.stannismod.stellurgy.test.mixin;

import dev.stannismod.stellurgy.api.util.IBlobHandler;
import dev.stannismod.stellurgy.atmosphere.AtmosphereHandler;
import dev.stannismod.stellurgy.test.trace.TestTrace;
import net.minecraft.util.math.BlockPos;
import net.minecraft.world.World;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/**
 * Every seal check a zone runs, recorded as it returns: whether the flood fill has ANSWERED yet, what it
 * answered, and how big the zone it left is. Read by {@code SealCheckGroupTest}.
 *
 * <h2>The event</h2>
 *
 * <p>{@code zone_seal_checked}, written at the RETURN of {@code SealedZone#checkSeal} — the one method
 * through which a vent or a ventilation port asks whether its room is closed, whether the ask comes from
 * the owner's own tick (every {@code SEAL_CHECK_TICKS} while unsealed) or from anything else. Fields:
 * {@code pos} — the anchor the fill was seeded at, as {@code x,y,z}; {@code dim}; {@code answered} —
 * {@code false} while an off-thread fill is still running and the zone is waiting for it (the call then
 * says nothing about the room), {@code true} once a fill has answered; {@code sealed} — what the call
 * returned; {@code size} — the zone's cell count as the handler holds it right after the call.</p>
 *
 * <h2>What it is silent about</h2>
 *
 * <p>The client side (the method runs only on the server). WHY a fill failed — a leak, an overflowing cap
 * and an unloaded neighbour all read {@code sealed:false}; telling them apart is the scenario's
 * arrangement, not this record. A zone that loses its cells between checks (a breach the block-change
 * handler clears) is recorded only at the next check.</p>
 */
@Mixin(targets = "dev.stannismod.stellurgy.tile.atmosphere.SealedZone", remap = false)
public abstract class MixinSealedZoneSealCheckEvents {

    private static final String INSTRUMENT = "zone_seal_check_events";

    @Shadow
    @Final
    private IBlobHandler owner;

    @Shadow
    private boolean awaitingFill;

    @Inject(method = "checkSeal", at = @At("RETURN"), require = 1)
    private void stellurgyTest$sealChecked(AtmosphereHandler handler, BlockPos anchor,
                                           CallbackInfoReturnable<Boolean> cir) {
        World world = owner.getWorldObj();
        if (world == null || world.isRemote) {
            return;
        }
        TestTrace.instrument(world, INSTRUMENT);
        TestTrace.record(world, "zone_seal_checked", "\"pos\":\"" + anchor.getX() + "," + anchor.getY() + ","
                + anchor.getZ() + "\",\"dim\":" + world.provider.getDimension()
                + ",\"answered\":" + !awaitingFill
                + ",\"sealed\":" + cir.getReturnValue()
                + ",\"size\":" + handler.getBlobSize(owner));
    }
}
