package dev.stannismod.stellurgy.network;

import dev.stannismod.stellurgy.environment.PointMassGravity;
import dev.stannismod.stellurgy.libvulpes.network.BasePacket;
import dev.stannismod.stellurgy.space.WorldProviderSpaceSlot;
import dev.stannismod.stellurgy.world.WorldRuntime;
import io.netty.buffer.ByteBuf;
import net.minecraft.entity.player.EntityPlayer;
import net.minecraft.entity.player.EntityPlayerMP;
import net.minecraft.network.PacketBuffer;
import net.minecraft.server.MinecraftServer;
import net.minecraft.world.WorldServer;

import java.util.LinkedHashMap;
import java.util.Map;

/**
 * Server&rarr;client sync of each slot world's captured gravity law: the framing body's surface
 * gravity and radius, or the absence of a law. A client simulates the bodies of a slot world it is
 * in — the entity mixin's dimension baseline is the provider's, and the provider answers from the
 * law the pool captured — so it must hold the same law the server does, and it cannot derive it:
 * the universe registry and the pool's bindings are server state. Sent to each player at login and
 * whenever a slot (re)binds, always as the FULL snapshot of every loaded slot world's law, so an
 * entry the server no longer holds is cleared by the snapshot's absence rather than by a second
 * message kind.
 *
 * <p>Wire contract (same-version): a count-prefixed list of (dimension id, surface gravity in
 * standard gravities, radius in metres) triples. A slot absent from the list has no law — it is
 * weightless by absence, never by a zero somebody might mistake for a reading.</p>
 */
public class PacketCellGravitySync extends BasePacket {

    private Map<Integer, PointMassGravity> laws = new LinkedHashMap<>();

    /**
     * Every LOADED slot world's captured law. A bound slot holds its world loaded, so this is every
     * bound cell that has a law; an unbound or scratch slot has no world and answers nothing.
     */
    public static PacketCellGravitySync current(MinecraftServer server) {
        PacketCellGravitySync p = new PacketCellGravitySync();
        if (server == null) {
            return p;
        }
        for (WorldServer world : server.worlds) {
            if (world.provider instanceof WorldProviderSpaceSlot) {
                PointMassGravity law = WorldRuntime.existing(world, PointMassGravity.class);
                if (law != null) {
                    p.laws.put(world.provider.getDimension(), law);
                }
            }
        }
        return p;
    }

    /** Neither a slot world with a law nor any to tell a client about. */
    public boolean isEmpty() {
        return laws.isEmpty();
    }

    @Override
    public void write(ByteBuf out) {
        PacketBuffer buffer = new PacketBuffer(out);
        buffer.writeInt(laws.size());
        for (Map.Entry<Integer, PointMassGravity> entry : laws.entrySet()) {
            buffer.writeInt(entry.getKey());
            buffer.writeDouble(entry.getValue().surfacePerG());
            buffer.writeDouble(entry.getValue().radiusM());
        }
    }

    @Override
    public void readClient(ByteBuf in) {
        PacketBuffer buffer = new PacketBuffer(in);
        int n = buffer.readInt();
        laws = new LinkedHashMap<>();
        for (int i = 0; i < n; i++) {
            int dim = buffer.readInt();
            // of() refuses a law a garbled packet might name (no radius, not a number): a broken
            // law on the wire dies here, loudly, rather than answering gravity for a cell.
            laws.put(dim, PointMassGravity.of(buffer.readDouble(), buffer.readDouble()));
        }
    }

    @Override
    public void read(ByteBuf in) {
        // never read on the server
    }

    @Override
    @net.minecraftforge.fml.relauncher.SideOnly(net.minecraftforge.fml.relauncher.Side.CLIENT)
    public void executeClient(EntityPlayer player) {
        dev.stannismod.stellurgy.client.ServerView.current().adoptCellLaws(laws);
    }

    @Override
    public void executeServer(EntityPlayerMP player) {
    }
}
