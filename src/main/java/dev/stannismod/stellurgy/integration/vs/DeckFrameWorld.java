package dev.stannismod.stellurgy.integration.vs;

/**
 * A world as the deck frame keeps it: the bodies a query in a craft's frame has put in that frame
 * ({@link DeckFrameTick#answerInDeckFrame}), held by the world object so they go with it.
 */
public interface DeckFrameWorld {

    DeckFrameTick.Swaps stellurgy$deckSwaps();

    /** Visibility in the stored voxel geometry, without an active entity's environment overlay. */
    boolean stellurgy$rawCanSeeSky(net.minecraft.util.math.BlockPos pos);
}
