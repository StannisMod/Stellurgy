package dev.stannismod.stellurgy.test.mixin;

import dev.stannismod.stellurgy.libvulpes.interfaces.IRecipe;
import dev.stannismod.stellurgy.tile.multiblock.machine.TilePrecisionAssembler;
import dev.stannismod.stellurgy.test.trace.TestTrace;
import net.minecraft.util.math.BlockPos;
import net.minecraft.world.World;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/**
 * The precision assembler's evidence gate deciding, recorded where it decides:
 * {@code precision_gate}, carrying the machine's {@code dim}, {@code x}, {@code y}, {@code z},
 * its {@code admitted} verdict, and how many requirement rows stand refused.
 *
 * <p><b>The seam.</b> {@code TilePrecisionAssembler#evidenceAdmitted} is the one decision the
 * whole gate is — the craft path asks it after the recipe resolves, and its return is what the
 * craft obeys. The record is written at its RETURN, so a reader waking on it reads the verdict
 * the craft has already obeyed: a refusal means no ingredients were consumed, an admission means
 * the craft started. The quantities are taken as production computed them — the boolean the
 * method returns, the refusal lines the tile holds — never recomputed here, which is what lets a
 * test say the GATE decided, and not this mixin.</p>
 *
 * <p>Server worlds only: the client copy of the method answers admission without deciding (the
 * server owns the verdict, the client learns it through the tile's synced state), so a client
 * record would be a lie about who decided. The method is asked at most once per inventory
 * change, so every record is kept.</p>
 */
@Mixin(TilePrecisionAssembler.class)
public abstract class MixinPrecisionAssemblerEvidenceGate {

    private static final String INSTRUMENT = "precision_gate_events";

    @Inject(method = "evidenceAdmitted", at = @At("RETURN"), require = 1)
    private void stellurgyTest$gateDecided(IRecipe recipe, CallbackInfoReturnable<Boolean> cir) {
        TilePrecisionAssembler self = (TilePrecisionAssembler) (Object) this;
        World world = self.getWorld();
        if (world == null || world.isRemote) {
            return;
        }
        TestTrace.instrument(world, INSTRUMENT);
        BlockPos pos = self.getPos();
        TestTrace.record(world, "precision_gate",
                "\"dim\":" + world.provider.getDimension()
                        + ",\"x\":" + pos.getX() + ",\"y\":" + pos.getY() + ",\"z\":" + pos.getZ()
                        + ",\"admitted\":" + cir.getReturnValue()
                        + ",\"missing\":" + self.gateRefusals().size());
    }
}
