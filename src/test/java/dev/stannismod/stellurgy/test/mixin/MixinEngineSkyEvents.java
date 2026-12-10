package dev.stannismod.stellurgy.test.mixin;

import dev.stannismod.stellurgy.integration.vs.DeckFrameTick;
import dev.stannismod.stellurgy.integration.vs.DeckFrameWorld;
import dev.stannismod.stellurgy.integration.vs.VSIntegration;
import dev.stannismod.stellurgy.test.trace.TestTrace;
import net.minecraft.util.math.BlockPos;
import net.minecraft.world.EnumSkyBlock;
import net.minecraft.world.World;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/** The engine's sky result where its raw geometry and a held body's environment disagree. */
@Mixin(World.class)
public abstract class MixinEngineSkyEvents {
    @Inject(method = "getRawLight", at = @At("RETURN"))
    private void stellurgyTest$engineSky(BlockPos pos, EnumSkyBlock kind, CallbackInfoReturnable<Integer> cir) {
        World world = (World) (Object) this;
        TestTrace.instrument(world, "engine_sky_events");
        if (kind != EnumSkyBlock.SKY) return;
        BlockPos at = DeckFrameTick.worldFactPoint(world, pos);
        if (at == null) return;
        DeckFrameWorld raw = (DeckFrameWorld) world;
        if (raw.stellurgy$rawCanSeeSky(pos) && !raw.stellurgy$rawCanSeeSky(at)) {
            String ship = VSIntegration.shipIdManagingBlock(world, pos);
            TestTrace.record(world, "engine_sky", "\"ship\":\"" + TestTrace.json(ship)
                    + "\",\"x\":" + pos.getX() + ",\"y\":" + pos.getY() + ",\"z\":" + pos.getZ()
                    + ",\"sky\":" + cir.getReturnValue());
        }
    }
}
