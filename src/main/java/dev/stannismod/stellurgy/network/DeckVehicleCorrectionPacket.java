package dev.stannismod.stellurgy.network;

/** A server placement request; retransmission retains the body's allocated sequence. */
public interface DeckVehicleCorrectionPacket extends DeckVehicleMovementPacket {
    long stellurgy$correctionIntentSequence();
}
