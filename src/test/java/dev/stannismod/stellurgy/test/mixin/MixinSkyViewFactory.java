package dev.stannismod.stellurgy.test.mixin;

/** Constructs a fixture-owned replicated-data component without replacing the connection's component. */
@org.spongepowered.asm.mixin.Mixin(value = dev.stannismod.stellurgy.client.ServerView.class, remap = false)
public interface MixinSkyViewFactory {
    @org.spongepowered.asm.mixin.gen.Invoker("<init>")
    static dev.stannismod.stellurgy.client.ServerView stellurgyTest$newView(net.minecraft.network.NetworkManager connection) {
        throw new AssertionError("The native ServerView constructor invoker was not applied");
    }
}
