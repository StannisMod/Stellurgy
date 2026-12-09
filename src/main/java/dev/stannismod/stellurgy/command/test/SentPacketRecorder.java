package dev.stannismod.stellurgy.command.test;

import io.netty.channel.ChannelHandlerContext;
import io.netty.channel.ChannelOutboundHandlerAdapter;
import io.netty.channel.ChannelPromise;
import io.netty.channel.embedded.EmbeddedChannel;
import net.minecraft.entity.player.EntityPlayerMP;
import net.minecraft.network.EnumConnectionState;
import net.minecraft.network.EnumPacketDirection;
import net.minecraft.network.NetHandlerPlayServer;
import net.minecraft.network.NetworkManager;
import net.minecraft.server.MinecraftServer;
import net.minecraftforge.fml.common.network.handshake.NetworkDispatcher;
import net.minecraftforge.fml.common.network.internal.FMLProxyPacket;

import java.util.LinkedHashMap;
import java.util.Map;

/**
 * The headless test player's connection when a scenario asks for one ({@code player ensure-fake … connected}):
 * a real {@link NetHandlerPlayServer} over a {@link NetworkManager} whose channel is a Netty
 * {@link EmbeddedChannel}, at the head of which this handler takes every outbound packet, COUNTS it by kind,
 * and lets it go no further. So code that writes to a player's connection -- a chat line, a position update
 * on a dismount, a mod's packet -- runs instead of failing on a null connection, and what it sent is data
 * ({@code player sent}).
 *
 * <p>A mod's packets reach a player only through FML's dispatcher on that player's channel; one is attached
 * (server side, bound to the server's player list), so a {@code SimpleNetworkWrapper#sendTo} is counted as
 * {@code fml:<channel>#<discriminator>} rather than dropped by FML for want of a dispatcher. The probe's chat
 * tap ({@code player last-chat}) reads the same channel, so it works on this player too.</p>
 *
 * <p>What it is NOT: a client. Nothing is decoded on the far side, no keep-alive is answered, and the player
 * is not in the server's player list, so a broadcast to every player does not reach him and a disconnect of
 * this connection is not a logout. It holds counts and the last raw mod payload of each kind; it is reached only
 * through the player it is attached to, and it goes with that player's connection.</p>
 */
final class SentPacketRecorder extends ChannelOutboundHandlerAdapter {

    /** The handler's name in the channel's pipeline, by which the probe finds it again. */
    static final String NAME = "stellurgy-test-sent-recorder";

    private final Map<String, Integer> byKind = new LinkedHashMap<>();
    /** Written by this connection's outbound handler; released with this recorder or by clear. */
    private final Map<String, String> lastPayloadByKind = new LinkedHashMap<>();
    private int total;

    private SentPacketRecorder() {
    }

    /**
     * Give {@code player} a recording connection: the embedded channel, the network manager on it in the PLAY
     * state, FML's server dispatcher, and the play handler, which sets {@code player.connection} itself.
     */
    static void connect(MinecraftServer server, EntityPlayerMP player) {
        NetworkManager manager = new NetworkManager(EnumPacketDirection.SERVERBOUND);
        // Head first: an outbound write travels tail to head, so every handler added later (the chat tap)
        // sees a packet before this one swallows it. Registering the channel fires channelActive, which is
        // where the manager takes the channel as its own.
        EmbeddedChannel channel = new EmbeddedChannel();
        channel.pipeline().addLast(NAME, new SentPacketRecorder());
        channel.pipeline().addLast("packet_handler", manager);
        channel.pipeline().fireChannelActive();
        manager.setConnectionState(EnumConnectionState.PLAY);
        channel.attr(NetworkDispatcher.FML_DISPATCHER).set(new NetworkDispatcher(manager, server.getPlayerList()));
        new NetHandlerPlayServer(server, manager, player);
    }

    /** Take the recording connection away again: the channel is closed and the player has none. */
    static void disconnect(EntityPlayerMP player) {
        if (player.connection != null && player.connection.netManager.channel() != null) {
            player.connection.netManager.channel().close();
        }
        player.connection = null;
    }

    /** The recorder on {@code player}'s connection, or null when he has none or it is not a recording one. */
    static SentPacketRecorder of(EntityPlayerMP player) {
        if (player.connection == null || player.connection.netManager.channel() == null) {
            return null;
        }
        return (SentPacketRecorder) player.connection.netManager.channel().pipeline().get(NAME);
    }

    @Override
    public void write(ChannelHandlerContext ctx, Object msg, ChannelPromise promise) {
        String kind = kindOf(msg);
        synchronized (this) {
            byKind.merge(kind, 1, Integer::sum);
            total++;
            if (msg instanceof FMLProxyPacket) {
                io.netty.buffer.ByteBuf payload = ((FMLProxyPacket) msg).payload();
                byte[] bytes = new byte[payload.readableBytes()];
                payload.getBytes(payload.readerIndex(), bytes);
                lastPayloadByKind.put(kind, java.util.Base64.getEncoder().encodeToString(bytes));
            }
        }
        // Delivered nowhere: the write is complete as far as the sender is concerned.
        promise.trySuccess();
    }

    /** A vanilla packet by its class; a mod's by its channel and the discriminator its first byte carries. */
    private static String kindOf(Object msg) {
        if (msg instanceof FMLProxyPacket) {
            FMLProxyPacket p = (FMLProxyPacket) msg;
            int disc = p.payload().readableBytes() > 0 ? p.payload().getUnsignedByte(p.payload().readerIndex()) : -1;
            return "fml:" + p.channel() + "#" + disc;
        }
        return msg.getClass().getSimpleName();
    }

    /** The counts as JSON -- {@code connected}, {@code total}, {@code byKind} -- and, when asked, reset after. */
    synchronized String reply(boolean clear) {
        StringBuilder b = new StringBuilder("{\"ok\":true,\"connected\":true,\"total\":").append(total)
                .append(",\"byKind\":{");
        boolean first = true;
        for (Map.Entry<String, Integer> e : byKind.entrySet()) {
            if (!first) {
                b.append(',');
            }
            first = false;
            b.append('"').append(e.getKey().replace("\\", "\\\\").replace("\"", "\\\"")).append("\":")
                    .append(e.getValue());
        }
        b.append("},\"lastPayloadByKind\":").append(new com.google.gson.Gson().toJson(lastPayloadByKind))
                .append(",\"cleared\":").append(clear).append('}');
        if (clear) {
            byKind.clear();
            lastPayloadByKind.clear();
            total = 0;
        }
        return b.toString();
    }
}
