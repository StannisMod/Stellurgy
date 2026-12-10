package dev.stannismod.stellurgy.network;

/** The sender's actual deck owner; null means no deck. Vanilla retains authority over riders. */
public interface DeckMovementPacket {
    String stellurgy$deckOwnerShipId();

    void stellurgy$setDeckOwnerShipId(String shipId);
}
