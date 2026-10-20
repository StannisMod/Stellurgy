package dev.stannismod.stellurgy.test.mixin;

import dev.stannismod.stellurgy.test.trace.ReleasedClaimTouchArming;
import net.minecraft.world.World;
import net.minecraft.world.WorldServer;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import org.valkyrienskies.mod.common.ships.chunk_claims.VSChunkClaim;
import org.valkyrienskies.mod.common.ships.ship_world.PhysicsObject;

/**
 * The instant a server ship has queued its claim for unload — the RETURN of {@code unload()} — and,
 * when a scenario has armed it ({@link ReleasedClaimTouchArming}), one access to every chunk of that
 * claim: the access that, between the queueing and the provider's sweep, withdraws a chunk's unload.
 *
 * <p>Changes what the game does (the marks it clears), so it is a mechanics child's environment only.
 * The target is a vendored class the project compiles, with no vanilla names, so nothing here may be
 * SRG-remapped.</p>
 */
@Mixin(value = PhysicsObject.class, remap = false)
public abstract class MixinPhysicsObjectReleasedTouch {

    @Shadow
    public abstract World getWorld();

    @Shadow
    public abstract VSChunkClaim getChunkClaim();

    @Inject(method = "unload", at = @At("RETURN"), remap = false)
    private void stellurgyTest$touchReleasedClaim(CallbackInfo ci) {
        if (getWorld() instanceof WorldServer) {
            ReleasedClaimTouchArming.touchIfArmed((WorldServer) getWorld(), getChunkClaim().getClaimedChunks());
        }
    }
}
