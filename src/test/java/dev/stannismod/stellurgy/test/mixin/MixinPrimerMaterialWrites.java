package dev.stannismod.stellurgy.test.mixin;

/** Records actual completed vanilla primer writes, including huge-crater writes through its safe wrapper. */
@org.spongepowered.asm.mixin.Mixin(net.minecraft.world.chunk.ChunkPrimer.class)
public abstract class MixinPrimerMaterialWrites implements dev.stannismod.stellurgy.test.trace.PrimerMaterialTraceAccess {
    @org.spongepowered.asm.mixin.Unique
    private dev.stannismod.stellurgy.test.trace.FeatureMaterialTrace stellurgyTest$materialTrace;

    @Override
    public void stellurgyTest$setMaterialTrace(dev.stannismod.stellurgy.test.trace.FeatureMaterialTrace trace) {
        stellurgyTest$materialTrace = trace;
    }

    @org.spongepowered.asm.mixin.injection.Inject(method = "setBlockState", at = @org.spongepowered.asm.mixin.injection.At("RETURN"), require = 1)
    private void stellurgyTest$wrote(int x, int y, int z, net.minecraft.block.state.IBlockState state, org.spongepowered.asm.mixin.injection.callback.CallbackInfo ci) {
        if (stellurgyTest$materialTrace != null) stellurgyTest$materialTrace.wrote(state);
    }
}
