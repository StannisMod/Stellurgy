package dev.stannismod.stellurgy.test.mixin;

@org.spongepowered.asm.mixin.Mixin(value = dev.stannismod.stellurgy.mission.MissionGasCollection.class, remap = false)
public abstract class MixinGasMissionConstructEvents {
    @org.spongepowered.asm.mixin.injection.Inject(method = "<init>(JLdev/stannismod/stellurgy/entity/EntityRocket;Ljava/util/LinkedList;Lnet/minecraftforge/fluids/Fluid;)V",
            at = @org.spongepowered.asm.mixin.injection.At("RETURN"), require = 1)
    private void stellurgyTest$constructed(long ticks, dev.stannismod.stellurgy.entity.EntityRocket rocket,
            java.util.LinkedList<dev.stannismod.stellurgy.api.IInfrastructure> infrastructure, net.minecraftforge.fluids.Fluid fluid,
            org.spongepowered.asm.mixin.injection.callback.CallbackInfo ci) {
        dev.stannismod.stellurgy.test.trace.GasHarvestWindow.constructed(rocket, ticks,
                (dev.stannismod.stellurgy.mission.MissionGasCollection) (Object) this, fluid);
    }
}
