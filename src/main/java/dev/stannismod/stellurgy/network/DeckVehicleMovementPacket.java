package dev.stannismod.stellurgy.network;

/** Coordinate provenance survives conversion of vanilla's target to the receiver's world pose. */
public interface DeckVehicleMovementPacket {
    DeckVehicleMovement stellurgy$deckVehicleMovement();

    void stellurgy$setVehicleWorldPosition(double x, double y, double z);
}
