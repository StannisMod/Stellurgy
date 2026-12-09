package dev.stannismod.stellurgy.test.trace;

import java.util.ArrayList;
import java.util.List;
import net.minecraft.client.Minecraft;
import net.minecraft.network.play.server.SPacketChunkData;

/** Scenario-owned delay of a chunk region's incoming packets; all operations run on the client thread. */
public final class ClientChunkArrivalHold implements TraceWindow {
    private final int minChunkX;
    private final int minChunkZ;
    private final int maxChunkX;
    private final int maxChunkZ;
    private final List<SPacketChunkData> queued = new ArrayList<>();
    private boolean released;
    private boolean applied;

    private ClientChunkArrivalHold(int minChunkX, int minChunkZ, int maxChunkX, int maxChunkZ) {
        this.minChunkX = minChunkX;
        this.minChunkZ = minChunkZ;
        this.maxChunkX = maxChunkX;
        this.maxChunkZ = maxChunkZ;
    }

    public static int open(int minChunkX, int minChunkZ, int maxChunkX, int maxChunkZ) {
        return SideTrace.client().open(new ClientChunkArrivalHold(minChunkX, minChunkZ, maxChunkX, maxChunkZ));
    }

    /** Cover every chunk that can contain a cell within this radius of a point in the named block cell. */
    public static int openAroundBlockCell(int blockX, int blockZ, int radiusBlocks) {
        if (radiusBlocks < 0) throw new IllegalArgumentException("radiusBlocks must be nonnegative");
        int lower = Math.addExact(radiusBlocks, 1);
        return open(Math.subtractExact(blockX, lower) >> 4, Math.subtractExact(blockZ, lower) >> 4,
                Math.addExact(blockX, radiusBlocks) >> 4, Math.addExact(blockZ, radiusBlocks) >> 4);
    }

    /** Only arms the next ship-manager pass; packet application belongs to the behaviour mixin. */
    public static int release(int handle) {
        ClientChunkArrivalHold hold = SideTrace.client().window(handle, ClientChunkArrivalHold.class);
        hold.released = true;
        return hold.queued.size();
    }

    public static int close(int handle) {
        return SideTrace.client().close(handle, ClientChunkArrivalHold.class).queued.size();
    }

    public static boolean defer(SPacketChunkData packet) {
        for (ClientChunkArrivalHold hold : SideTrace.client().windows(ClientChunkArrivalHold.class)) {
            if (!hold.released && packet.getChunkX() >= hold.minChunkX && packet.getChunkX() <= hold.maxChunkX
                    && packet.getChunkZ() >= hold.minChunkZ && packet.getChunkZ() <= hold.maxChunkZ) {
                hold.queued.add(packet);
                TestTrace.recordHere("client_chunk_held", "\"cx\":" + packet.getChunkX() + ",\"cz\":" + packet.getChunkZ());
                return true;
            }
        }
        return false;
    }

    /** Ship-manager passes provide a client-thread tick even when no further chunk packet arrives. */
    public static void applyReleased() {
        for (ClientChunkArrivalHold hold : SideTrace.client().windows(ClientChunkArrivalHold.class)) {
            if (hold.released && !hold.applied) {
                hold.applied = true;
                int count = hold.queued.size();
                for (SPacketChunkData packet : hold.queued) {
                    Minecraft.getMinecraft().getConnection().handleChunkData(packet);
                }
                hold.queued.clear();
                TestTrace.recordHere("client_chunk_released", "\"minCx\":" + hold.minChunkX
                        + ",\"minCz\":" + hold.minChunkZ + ",\"packets\":" + count);
            }
        }
    }
}
