package dev.stannismod.stellurgy.network;

/** Receiving a placement request does not acknowledge resolution while its data is still pending. */
public interface DeckVehicleInputPacket extends DeckVehicleMovementPacket {
    long stellurgy$observedPlacementSequence();
    long stellurgy$resolvedPlacementSequence();
}
