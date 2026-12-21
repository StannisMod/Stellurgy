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
import dev.stannismod.stellurgy.Stellurgy;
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
    /** The text of the last chat packet, so a refusal's REASON is observable, not just its count. */
    private String lastChat;
    /**
     * Why the last recording failed, when the recorder itself threw. A recorder that lets a
     * recording error escape is killed by the pipeline — the connection's own {@code
     * exceptionCaught} closes the channel — so one packet it cannot serialize takes the
     * connection it records with it, and every later read answers "no recording connection".
     * The failure is caught, logged, and reported as data instead; the connection outlives it.
     */
    private String writeError;
    /**
     * How an SPacketChat's component is read on the runtime this recorder lives in. The MCP getter is
     * {@code @SideOnly(CLIENT)} — a dedicated server's SideTransformer strips it, so a direct call
     * compiles and then throws NoSuchMethodError — and the client harness runs SRG names. The probe's
     * reflective reader (handed over at {@code connect}) resolves either name, falling back to the field.
     */
    private final java.util.function.Function<net.minecraft.network.play.server.SPacketChat,
            net.minecraft.util.text.ITextComponent> componentReader;
    private int total;

    private SentPacketRecorder(java.util.function.Function<net.minecraft.network.play.server.SPacketChat,
            net.minecraft.util.text.ITextComponent> componentReader) {
        this.componentReader = componentReader;
    }

    /**
     * Give {@code player} a recording connection: the embedded channel, the network manager on it in the PLAY
     * state, FML's server dispatcher, and the play handler, which sets {@code player.connection} itself.
     * {@code componentReader} is how the recorder reads an SPacketChat's component on this runtime — see
     * the field of that name for why it cannot be a plain getter call.
     */
    static void connect(MinecraftServer server, EntityPlayerMP player,
                        java.util.function.Function<net.minecraft.network.play.server.SPacketChat,
                                net.minecraft.util.text.ITextComponent> componentReader) {
        NetworkManager manager = new NetworkManager(EnumPacketDirection.SERVERBOUND);
        // Head first: an outbound write travels tail to head, so every handler added later (the chat tap)
        // sees a packet before this one swallows it. Registering the channel fires channelActive, which is
        // where the manager takes the channel as its own.
        EmbeddedChannel channel = new EmbeddedChannel();
        channel.pipeline().addLast(NAME, new SentPacketRecorder(componentReader));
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
            try {
                byKind.merge(kind, 1, Integer::sum);
                total++;
                if (msg instanceof FMLProxyPacket) {
                    io.netty.buffer.ByteBuf payload = ((FMLProxyPacket) msg).payload();
                    byte[] bytes = new byte[payload.readableBytes()];
                    payload.getBytes(payload.readerIndex(), bytes);
                    lastPayloadByKind.put(kind, java.util.Base64.getEncoder().encodeToString(bytes));
                }
                // A chat packet's component, serialized as the wire carries it: the translation key and
                // its `with` arguments verbatim. A server resolves no mod translations — its language
                // map holds vanilla keys only — so a player-facing REASON rides the arguments, the half
                // of the line no unformatted-text read reaches; this is the exact JSON a client would
                // have translated for the player.
                if (msg instanceof net.minecraft.network.play.server.SPacketChat) {
                    net.minecraft.util.text.ITextComponent component =
                            componentReader.apply((net.minecraft.network.play.server.SPacketChat) msg);
                    if (component != null) {
                        lastChat = net.minecraft.util.text.ITextComponent.Serializer.componentToJson(component);
                    } else {
                        writeError = "an SPacketChat's component could not be read on this runtime";
                    }
                }
            } catch (Throwable t) {
                writeError = t.toString();
                Stellurgy.logger.warn("[stellurgytest] the sent-recorder failed to record an outbound " + kind, t);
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
                .append(",\"lastChat\":").append(lastChat == null ? null : "\"" + lastChat
                        .replace("\\", "\\\\").replace("\"", "\\\"") + "\"")
                .append(",\"writeError\":").append(writeError == null ? null : "\"" + writeError
                        .replace("\\", "\\\\").replace("\"", "\\\"") + "\"")
                .append(",\"cleared\":").append(clear).append('}');
        if (clear) {
            byKind.clear();
            lastPayloadByKind.clear();
            lastChat = null;
            writeError = null;
            total = 0;
        }
        return b.toString();
    }
}
