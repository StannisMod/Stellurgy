package dev.stannismod.stellurgy.test.mixin;

/** Observes the same solve on both sides of its energy commits, including early returns. */
@org.spongepowered.asm.mixin.Mixin(targets = "dev.stannismod.stellurgy.subsystem.network.SubsystemNetworkManager$ComponentTopology", remap = false)
public abstract class MixinSubsystemSolveEvents {
    @org.spongepowered.asm.mixin.Shadow @org.spongepowered.asm.mixin.Final
    private dev.stannismod.stellurgy.subsystem.network.SubsystemNetworkState state;
    @org.spongepowered.asm.mixin.Shadow @org.spongepowered.asm.mixin.Final
    private java.util.List<dev.stannismod.stellurgy.subsystem.network.ISubsystemNetworkNode> members;

    @org.spongepowered.asm.mixin.injection.Inject(method = "solve", at = @org.spongepowered.asm.mixin.injection.At("HEAD"))
    private void stellurgyTest$before(org.spongepowered.asm.mixin.injection.callback.CallbackInfo ci) {
        dev.stannismod.stellurgy.test.trace.TestTrace.instrumentHere("subsystem_solve_entry");
        dev.stannismod.stellurgy.test.trace.SubsystemSolveWindow.begin(members);
    }

    @org.spongepowered.asm.mixin.injection.Inject(method = "solve", at = @org.spongepowered.asm.mixin.injection.At("RETURN"))
    private void stellurgyTest$after(org.spongepowered.asm.mixin.injection.callback.CallbackInfo ci) {
        dev.stannismod.stellurgy.test.trace.TestTrace.instrumentHere("subsystem_solve_return");
        dev.stannismod.stellurgy.test.trace.SubsystemSolveWindow.end(state, members);
        dev.stannismod.stellurgy.test.trace.SubsystemTickWindow.componentReturned(state, members);
    }
}
