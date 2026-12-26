package dev.stannismod.stellurgy.network;

import dev.stannismod.stellurgy.libvulpes.network.BasePacket;
import io.netty.buffer.ByteBuf;
import net.minecraft.entity.player.EntityPlayer;
import net.minecraft.entity.player.EntityPlayerMP;
import net.minecraft.util.math.BlockPos;
import net.minecraft.world.World;
import net.minecraftforge.fml.relauncher.Side;
import net.minecraftforge.fml.relauncher.SideOnly;

/**
 * Server-to-client variable-composition revision notice: controller position, monotonic revision and
 * canonical member-set hash. Carries no cell manifest; the client walks its replicated blocks to
 * produce the candidate set and verifies its hash against this notice before drawing.
 *
 * <p>Decoding reads bytes into primitive fields only on the Netty thread. World and connection checks
 * and client recording run in {@link #executeClient} on the client game thread. Never sent to a server,
 * so {@link #read} and {@link #executeServer} are empty no-ops.</p>
 */
public final class PacketCompositionRevision extends BasePacket
        implements BasePacket.RequiresCurrentClientConnection {

    private int dimension;
    private long packedPos;
    private long revision;
    private long hash;

    public PacketCompositionRevision() {
    }

    public static PacketCompositionRevision of(World world, BlockPos pos, long revision, long hash) {
        PacketCompositionRevision packet = new PacketCompositionRevision();
        packet.dimension = world.provider.getDimension();
        packet.packedPos = pos.toLong();
        packet.revision = revision;
        packet.hash = hash;
        return packet;
    }

    @Override
    public void write(ByteBuf out) {
        out.writeInt(dimension);
        out.writeLong(packedPos);
        out.writeLong(revision);
        out.writeLong(hash);
    }

    @Override
    public void readClient(ByteBuf in) {
        dimension = in.readInt();
        packedPos = in.readLong();
        revision = in.readLong();
        hash = in.readLong();
    }

    @Override
    public void read(ByteBuf in) {
        // Server-bound direction is never sent.
    }

    @Override
    @SideOnly(Side.CLIENT)
    public void executeClient(EntityPlayer player) {
        if (player == null || player.world == null
                || player.world.provider.getDimension() != dimension) {
            return;
        }
        dev.stannismod.stellurgy.client.render.variable.VariableCompositionClientEvents
                .onPacketNotice(player.world, packedPos, revision, hash);
    }

    @Override
    public void executeServer(EntityPlayerMP player) {
        // Server-bound direction is never sent.
    }
}
