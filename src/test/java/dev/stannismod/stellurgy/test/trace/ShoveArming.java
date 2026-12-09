package dev.stannismod.stellurgy.test.trace;

import java.util.List;

/**
 * One armed shove of a body a deck holds, added inside the client's own held update — see
 * {@code MixinDeckFrameTickShove} for why it has to be applied there and nowhere else.
 *
 * <p>A window the scenario opens with the number of blocks, consumed by the NEXT commit and then
 * spent: one shove per arming, so a test can say exactly when it happens. The pending shove was a
 * static int on the mixin until 2026-09-23, armed by name through the bridge and left armed for
 * whichever scenario next reached a commit if the one that armed it never did.</p>
 *
 * <p>Client thread only. Test source set: absent from a released jar.</p>
 */
public final class ShoveArming implements TraceWindow {

    private int pendingBlocks;
    private boolean declareWorld;
    private boolean declarationReady;

    private ShoveArming(int blocks) {
        this.pendingBlocks = blocks;
    }

    /** Arm one shove of {@code blocks}; answers the window's handle. */
    public static int open(int blocks) {
        return SideTrace.client().open(new ShoveArming(blocks));
    }

    /** Arm a wild step whose movement packet deliberately advertises WORLD instead of its deck. */
    public static int openWithWorldDeclaration(int blocks) {
        ShoveArming window = new ShoveArming(blocks);
        window.declareWorld = true;
        return SideTrace.client().open(window);
    }

    /** End the window; answers the blocks it still had pending (0 once the shove was taken). */
    public static int close(int handle) {
        return SideTrace.client().close(handle, ShoveArming.class).pendingBlocks;
    }

    /** The blocks of the first pending shove on this client, spending it; 0 when none is armed. */
    public static int take() {
        List<ShoveArming> open = SideTrace.client().windows(ShoveArming.class);
        for (int i = 0; i < open.size(); i++) {
            ShoveArming w = open.get(i);
            if (w.pendingBlocks != 0) {
                int blocks = w.pendingBlocks;
                w.pendingBlocks = 0;
                w.declarationReady = w.declareWorld;
                return blocks;
            }
        }
        return 0;
    }

    /** Runs after production stamps the header and before the network manager queues the packet. */
    public static void beforeMovementSend(net.minecraft.entity.Entity body,
                                          net.minecraft.network.play.client.CPacketPlayer packet) {
        for (ShoveArming window : SideTrace.client().windows(ShoveArming.class)) {
            if (window.declarationReady) {
                window.declarationReady = false;
                ((dev.stannismod.stellurgy.network.DeckMovementPacket) packet).stellurgy$setDeckOwnerShipId(null);
                TestTrace.record(body, "shove_world_declaration_sent", "\"wire\":\""
                        + TestTrace.json(MovementExchangeWindow.metadataKey(packet)) + "\"");
                return;
            }
        }
    }
}
