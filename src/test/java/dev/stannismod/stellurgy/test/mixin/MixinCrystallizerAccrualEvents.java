package dev.stannismod.stellurgy.test.mixin;

@org.spongepowered.asm.mixin.Mixin(dev.stannismod.stellurgy.tile.multiblock.machine.TileCrystallizer.class)
public abstract class MixinCrystallizerAccrualEvents {
    @org.spongepowered.asm.mixin.Unique private int stellurgyTest$progressBefore;

    @org.spongepowered.asm.mixin.injection.Inject(method = "onRunningPoweredTick", at = @org.spongepowered.asm.mixin.injection.At("HEAD"), require = 1)
    private void stellurgyTest$before(org.spongepowered.asm.mixin.injection.callback.CallbackInfo ci) {
        dev.stannismod.stellurgy.tile.multiblock.machine.TileCrystallizer self =
                (dev.stannismod.stellurgy.tile.multiblock.machine.TileCrystallizer) (Object) this;
        stellurgyTest$progressBefore = self.getProgress(0);
    }

    @org.spongepowered.asm.mixin.injection.Inject(method = "onRunningPoweredTick", at = @org.spongepowered.asm.mixin.injection.At("RETURN"), require = 1)
    private void stellurgyTest$after(org.spongepowered.asm.mixin.injection.callback.CallbackInfo ci) {
        dev.stannismod.stellurgy.tile.multiblock.machine.TileCrystallizer self =
                (dev.stannismod.stellurgy.tile.multiblock.machine.TileCrystallizer) (Object) this;
        net.minecraft.world.World world = self.getWorld();
        if (world.isRemote) return;
        dev.stannismod.stellurgy.test.trace.TestTrace.instrumentHere("crystallizer_accrual");
        dev.stannismod.stellurgy.test.trace.TestTrace.recordHere("crystallizer_powered_tick",
                "\"dim\":" + world.provider.getDimension()
                        + ",\"x\":" + self.getPos().getX() + ",\"y\":" + self.getPos().getY()
                        + ",\"z\":" + self.getPos().getZ()
                        + ",\"before\":" + stellurgyTest$progressBefore + ",\"after\":" + self.getProgress(0)
                        + ",\"gravity\":" + dev.stannismod.stellurgy.dimension.DimensionManager.getInstance()
                        .getDimensionProperties(world.provider.getDimension()).getGravitationalMultiplier()
                        + ",\"limit\":" + dev.stannismod.stellurgy.api.StellurgyConfiguration.getCurrentConfig().crystalliserMaximumGravity);
    }
}
