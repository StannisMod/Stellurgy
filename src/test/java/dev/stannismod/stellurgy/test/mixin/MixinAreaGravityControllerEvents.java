package dev.stannismod.stellurgy.test.mixin;

import dev.stannismod.stellurgy.test.trace.TestTrace;
import dev.stannismod.stellurgy.tile.multiblock.TileAreaGravityController;
import net.minecraft.tileentity.TileEntity;
import net.minecraft.util.math.BlockPos;
import net.minecraft.world.World;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * An area gravity block's own update placing its field among its world's sources, and withdrawing it:
 * {@code gravity_source_placed} on the update that places a field where the block's previous update placed
 * none, carrying the emitter's cell ({@code x}, {@code y}, {@code z} — a subspace cell for a block on a craft).
 * One record per placement, not per tick: the block re-places its field every update it runs. Read by
 * {@code VSLivingBodyOnADeckTest}'s device instrument.
 */
@Mixin(value = TileAreaGravityController.class, remap = false)
public abstract class MixinAreaGravityControllerEvents {

    private static final String INSTRUMENT = "gravity_source_events";

    /** Whether this block's last update placed a field; cleared by the update's own withdraw. */
    @Unique
    private boolean stellurgyTest$placed;
    @Unique
    private boolean stellurgyTest$resolved;

    @Inject(method = "update", at = @At(value = "INVOKE",
            target = "Ldev/stannismod/stellurgy/gravity/GravitySources;place(Lnet/minecraft/util/math/BlockPos;"
                    + "Ldev/stannismod/stellurgy/gravity/GravitySource;)V"))
    private void stellurgyTest$placing(CallbackInfo ci) {
        World world = ((TileEntity) (Object) this).getWorld();
        TestTrace.instrument(world, INSTRUMENT);
        stellurgyTest$firstResolution(true);
        if (stellurgyTest$placed) {
            return;
        }
        stellurgyTest$placed = true;
        BlockPos pos = ((TileEntity) (Object) this).getPos();
        TestTrace.record(world, "gravity_source_placed",
                "\"x\":" + pos.getX() + ",\"y\":" + pos.getY() + ",\"z\":" + pos.getZ());
    }

    @Inject(method = "update", at = @At(value = "INVOKE",
            target = "Ldev/stannismod/stellurgy/gravity/GravitySources;withdraw(Lnet/minecraft/util/math/BlockPos;)V"))
    private void stellurgyTest$withdrawing(CallbackInfo ci) {
        World world = ((TileEntity) (Object) this).getWorld();
        TestTrace.instrument(world, "gravity_source_withdraw_events");
        stellurgyTest$firstResolution(false);
        stellurgyTest$placed = false;
    }

    @Unique
    private void stellurgyTest$firstResolution(boolean active) {
        if (stellurgyTest$resolved) return;
        stellurgyTest$resolved = true;
        TileEntity tile = (TileEntity) (Object) this;
        BlockPos pos = tile.getPos();
        TestTrace.record(tile.getWorld(), "gravity_source_resolved", "\"x\":" + pos.getX()
                + ",\"y\":" + pos.getY() + ",\"z\":" + pos.getZ() + ",\"active\":" + active);
    }
}
