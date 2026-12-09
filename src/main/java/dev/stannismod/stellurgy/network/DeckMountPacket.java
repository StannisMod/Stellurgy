package dev.stannismod.stellurgy.network;

/** The deck point attached to vanilla's actual passenger handoff, absent for a world-owned mount. */
public interface DeckMountPacket {
    DeckMountHandoff stellurgy$deckMountHandoff();
}
