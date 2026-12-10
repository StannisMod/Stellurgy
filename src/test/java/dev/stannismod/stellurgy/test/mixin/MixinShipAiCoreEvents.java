package dev.stannismod.stellurgy.test.mixin;

import dev.stannismod.stellurgy.test.trace.TestTrace;
import dev.stannismod.stellurgy.tile.multiblock.TileShipAiCore;
import net.minecraft.util.math.BlockPos;
import net.minecraftforge.energy.CapabilityEnergy;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/** Observes the physical host's own operating decision, without supplying or choosing an intent. */
@Mixin(TileShipAiCore.class)
public abstract class MixinShipAiCoreEvents {
    @Inject(method = "payForThisTick", at = @At("RETURN"))
    private void observedOperation(CallbackInfoReturnable<Boolean> result) {
        TileShipAiCore core = (TileShipAiCore) (Object) this;
        if (core.getWorld() == null || core.getWorld().isRemote) return;
        BlockPos pos = core.getPos();
        TestTrace.instrumentHere("ship_ai_core_operation");
        TestTrace.recordServer("ship_ai_core_operation", "\"at\":\"" + pos.getX() + "," + pos.getY()
                + "," + pos.getZ() + "\",\"dim\":" + core.getWorld().provider.getDimension()
                + ",\"paid\":" + result.getReturnValue() + ",\"complete\":" + core.isComplete()
                + ",\"worldTick\":" + core.getWorld().getTotalWorldTime()
                + ",\"energy\":" + core.getCapability(CapabilityEnergy.ENERGY, null).getEnergyStored());
    }
}
