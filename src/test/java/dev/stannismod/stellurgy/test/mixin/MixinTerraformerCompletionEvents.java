package dev.stannismod.stellurgy.test.mixin;

@org.spongepowered.asm.mixin.Mixin(dev.stannismod.stellurgy.tile.multiblock.TileAtmosphereTerraformer.class)
public abstract class MixinTerraformerCompletionEvents {
    @org.spongepowered.asm.mixin.Unique private int stellurgyTest$densityBefore;

    @org.spongepowered.asm.mixin.injection.Inject(method = "processComplete", at = @org.spongepowered.asm.mixin.injection.At("HEAD"), require = 1)
    private void stellurgyTest$before(org.spongepowered.asm.mixin.injection.callback.CallbackInfo ci) {
        dev.stannismod.stellurgy.tile.multiblock.TileAtmosphereTerraformer self =
                (dev.stannismod.stellurgy.tile.multiblock.TileAtmosphereTerraformer) (Object) this;
        stellurgyTest$densityBefore = dev.stannismod.stellurgy.dimension.DimensionManager.getInstance()
                .getDimensionProperties(self.getWorld().provider.getDimension()).getAtmosphereDensity();
    }

    @org.spongepowered.asm.mixin.injection.Inject(method = "processComplete", at = @org.spongepowered.asm.mixin.injection.At("RETURN"), require = 1)
    private void stellurgyTest$after(org.spongepowered.asm.mixin.injection.callback.CallbackInfo ci) {
        dev.stannismod.stellurgy.tile.multiblock.TileAtmosphereTerraformer self =
                (dev.stannismod.stellurgy.tile.multiblock.TileAtmosphereTerraformer) (Object) this;
        net.minecraft.world.World world = self.getWorld();
        if (world.isRemote) return;
        dev.stannismod.stellurgy.test.trace.TestTrace.instrumentHere("terraformer_completion");
        dev.stannismod.stellurgy.test.trace.TestTrace.recordHere("terraformer_cycle_completed",
                "\"dim\":" + world.provider.getDimension()
                        + ",\"x\":" + self.getPos().getX() + ",\"y\":" + self.getPos().getY()
                        + ",\"z\":" + self.getPos().getZ()
                        + ",\"before\":" + stellurgyTest$densityBefore
                        + ",\"after\":" + dev.stannismod.stellurgy.dimension.DimensionManager.getInstance()
                        .getDimensionProperties(world.provider.getDimension()).getAtmosphereDensity()
                        + ",\"enabled\":" + self.getMachineEnabled()
                        + ",\"selected\":" + self.writeToNBT(new net.minecraft.nbt.NBTTagCompound()).getInteger("selected"));
    }
}
