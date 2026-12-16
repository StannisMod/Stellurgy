package dev.stannismod.stellurgy.test.mixin;

import dev.stannismod.stellurgy.test.trace.TestTrace;
import dev.stannismod.stellurgy.tile.multiblock.energy.TileBlackHoleGenerator;
import net.minecraft.tileentity.TileEntity;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(TileBlackHoleGenerator.class)
public abstract class MixinBlackHoleGeneratorTickEvents extends TileEntity {
    @Shadow private long last_usage;

    @Inject(method = "update", at = @At("RETURN"), require = 1)
    private void stellurgyTest$ticked(CallbackInfo ci) {
        if (getWorld().isRemote) return;
        TileBlackHoleGenerator generator = (TileBlackHoleGenerator) (Object) this;
        TestTrace.instrument(getWorld(), "black_hole_generator_tick");
        // World-routed, and no payload "tick": the record's envelope already carries this world's
        // own clock, which is exactly the value the payload used to restate — and a payload key named
        // "tick" is an envelope key, refused at the write. This generator lives in the space dim, so
        // the world-routed form is not interchangeable with recordHere's overworld stamp.
        TestTrace.record(getWorld(), "black_hole_generator_tick", "\"dim\":" + getWorld().provider.getDimension()
                + ",\"x\":" + getPos().getX() + ",\"y\":" + getPos().getY() + ",\"z\":" + getPos().getZ()
                + ",\"enabled\":" + generator.getMachineEnabled() + ",\"complete\":" + generator.isComplete()
                + ",\"burnUntil\":" + last_usage
                + ",\"power\":" + generator.getPowerMadeLastTick());
    }
}
