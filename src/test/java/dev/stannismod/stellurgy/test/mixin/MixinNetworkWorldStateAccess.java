package dev.stannismod.stellurgy.test.mixin;

@org.spongepowered.asm.mixin.Mixin(value = dev.stannismod.stellurgy.subsystem.network.SubsystemNetworkManager.class, remap = false)
public interface MixinNetworkWorldStateAccess extends dev.stannismod.stellurgy.test.trace.NetworkWorldStateAccess {
    @Override @org.spongepowered.asm.mixin.gen.Accessor("worldStates")
    java.util.Map<dev.stannismod.stellurgy.subsystem.network.SubsystemNetworkDomain, ? extends java.util.Map<Integer, ?>>
            stellurgyTest$worldStates();
}
