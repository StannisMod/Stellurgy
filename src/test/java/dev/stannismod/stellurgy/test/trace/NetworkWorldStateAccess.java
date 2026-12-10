package dev.stannismod.stellurgy.test.trace;

/** Read-only access to the manager's stored dimensions; reading must not create a replacement state. */
public interface NetworkWorldStateAccess {
    java.util.Map<dev.stannismod.stellurgy.subsystem.network.SubsystemNetworkDomain, ? extends java.util.Map<Integer, ?>>
            stellurgyTest$worldStates();
}
