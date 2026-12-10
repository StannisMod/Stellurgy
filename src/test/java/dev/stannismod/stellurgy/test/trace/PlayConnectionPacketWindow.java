package dev.stannismod.stellurgy.test.trace;

import dev.stannismod.stellurgy.libvulpes.network.BasePacket;
import dev.stannismod.stellurgy.network.PacketDeckHost;
import dev.stannismod.stellurgy.test.mixin.DeckHostPacketView;
import net.minecraft.client.Minecraft;
import net.minecraft.client.network.NetHandlerPlayClient;
import net.minecraft.entity.Entity;
import net.minecraft.world.World;
import net.minecraftforge.fml.common.network.simpleimpl.MessageContext;

import java.lang.ref.WeakReference;
import java.util.UUID;

/** Retains one real decoded host-publication job; every other delivery keeps its ordinary path. */
public final class PlayConnectionPacketWindow implements TraceWindow {
    private final int bodyId;
    private final UUID bodyUuid;
    private final NetHandlerPlayClient connection;
    private final WeakReference<World> sourceWorld;
    private Runnable pending;
    private boolean captured;
    private boolean releasing;
    private boolean releaseBeforeUnload;
    private int releasedWrites;
    private int freshWrites;

    private PlayConnectionPacketWindow(Entity body, NetHandlerPlayClient connection) {
        bodyId = body.getEntityId();
        bodyUuid = body.getUniqueID();
        this.connection = connection;
        sourceWorld = new WeakReference<>(body.world);
    }

    public static int openForBody(int bodyId) {
        Minecraft mc = Minecraft.getMinecraft();
        Entity body = mc.world == null ? null : mc.world.getEntityByID(bodyId);
        if (body == null || mc.getConnection() == null) throw new IllegalStateException("the publication window needs its real body and play connection");
        return SideTrace.client().open(new PlayConnectionPacketWindow(body, mc.getConnection()));
    }

    public static int close(int handle) {
        SideTrace.client().close(handle, PlayConnectionPacketWindow.class).pending = null;
        return 0;
    }

    public static int release(int handle) {
        SideTrace.client().window(handle, PlayConnectionPacketWindow.class).drain();
        return 0;
    }

    public static int releaseOnDisconnect(int handle) {
        SideTrace.client().window(handle, PlayConnectionPacketWindow.class).releaseBeforeUnload = true;
        return 0;
    }

    /** Called on the game thread by the original scheduler's task, after decoding has finished. */
    public static void received(Runnable original, BasePacket message, MessageContext context) {
        if (message instanceof PacketDeckHost) {
            DeckHostPacketView packet = (DeckHostPacketView) message;
            for (PlayConnectionPacketWindow window : SideTrace.client().windows(PlayConnectionPacketWindow.class)) {
                if (!window.captured && context.netHandler == window.connection
                        && packet.stellurgyTest$bodyEntityId() == window.bodyId
                        && window.bodyUuid.equals(packet.stellurgyTest$bodyUuid())) {
                    window.captured = true;
                    window.pending = original;
                    TestTrace.recordHere("play_host_task_held", "\"e\":" + window.bodyId + ",\"uuid\":\"" + window.bodyUuid + "\"");
                    return;
                }
            }
        }
        original.run();
    }

    /** The actual setter call, after the packet has resolved and validated its target body. */
    public static void applied(int bodyId, UUID bodyUuid, UUID ship) {
        Minecraft mc = Minecraft.getMinecraft();
        for (PlayConnectionPacketWindow window : SideTrace.client().windows(PlayConnectionPacketWindow.class)) {
            if (bodyId != window.bodyId || !window.bodyUuid.equals(bodyUuid)) continue;
            if (window.releasing) window.releasedWrites++;
            else if (mc.getConnection() != window.connection) window.freshWrites++;
            TestTrace.recordHere("play_host_packet_applied", "\"e\":" + bodyId + ",\"uuid\":\"" + bodyUuid
                    + "\",\"ship\":" + (ship == null ? "null" : "\"" + ship + "\"")
                    + ",\"sameConnection\":" + (mc.getConnection() == window.connection)
                    + ",\"sameWorld\":" + (mc.world == window.sourceWorld.get())
                    + ",\"releasing\":" + window.releasing);
        }
    }

    public static void beforeWorldUnload() {
        for (PlayConnectionPacketWindow window : SideTrace.client().windows(PlayConnectionPacketWindow.class)) {
            if (window.releaseBeforeUnload && window.pending != null) {
                window.releaseBeforeUnload = false;
                window.drain();
            }
        }
    }

    private void drain() {
        if (pending == null) throw new IllegalStateException("no real publication job was captured");
        Runnable original = pending;
        pending = null;
        int errors = 0;
        releasing = true;
        try {
            original.run();
        } catch (RuntimeException failure) {
            errors++;
        } finally {
            releasing = false;
            Minecraft mc = Minecraft.getMinecraft();
            TestTrace.recordHere("play_host_task_completed", "\"e\":" + bodyId + ",\"uuid\":\"" + bodyUuid
                    + "\",\"jobs\":1,\"sameConnection\":" + (mc.getConnection() == connection)
                    + ",\"connectionOpen\":" + connection.getNetworkManager().isChannelOpen()
                    + ",\"sameWorld\":" + (mc.world == sourceWorld.get()) + ",\"worldPresent\":" + (mc.world != null)
                    + ",\"writes\":" + releasedWrites + ",\"freshWrites\":" + freshWrites + ",\"errors\":" + errors);
        }
    }
}
