package dev.stannismod.stellurgy.network;

import dev.stannismod.stellurgy.integration.vs.DeckHeld;
import dev.stannismod.stellurgy.libvulpes.network.BasePacket;
import io.netty.buffer.ByteBuf;
import net.minecraft.entity.Entity;
import net.minecraft.entity.EntityLivingBase;
import net.minecraft.entity.player.EntityPlayer;
import net.minecraft.entity.player.EntityPlayerMP;
import net.minecraftforge.fml.relauncher.Side;
import net.minecraftforge.fml.relauncher.SideOnly;

import java.util.UUID;

/** The existing server deck episode, sent after spawn and on its actual ownership changes. */
public final class PacketDeckHost extends BasePacket implements BasePacket.RequiresCurrentClientConnection {
    private int bodyEntityId;
    private int dimension;
    private UUID bodyUuid;
    private UUID shipUuid;

    public PacketDeckHost(Entity body, String shipId) {
        bodyEntityId = body.getEntityId();
        dimension = body.dimension;
        bodyUuid = body.getUniqueID();
        shipUuid = shipId == null ? null : UUID.fromString(shipId);
    }

    public PacketDeckHost() {}

    @Override
    public void write(ByteBuf out) {
        out.writeInt(bodyEntityId);
        out.writeInt(dimension);
        out.writeLong(bodyUuid.getMostSignificantBits());
        out.writeLong(bodyUuid.getLeastSignificantBits());
        out.writeBoolean(shipUuid != null);
        if (shipUuid != null) {
            out.writeLong(shipUuid.getMostSignificantBits());
            out.writeLong(shipUuid.getLeastSignificantBits());
        }
    }

    @Override
    public void readClient(ByteBuf in) {
        bodyEntityId = in.readInt();
        dimension = in.readInt();
        bodyUuid = new UUID(in.readLong(), in.readLong());
        shipUuid = in.readBoolean() ? new UUID(in.readLong(), in.readLong()) : null;
    }

    @Override
    @SideOnly(Side.CLIENT)
    public void executeClient(EntityPlayer player) {
        if (player == null || player.dimension != dimension) return;
        Entity body = player.world.getEntityByID(bodyEntityId);
        if (body instanceof EntityLivingBase && bodyUuid.equals(body.getUniqueID())) {
            ((DeckHeld) body).stellurgy$setPublishedDeckHostShipId(shipUuid == null ? null : shipUuid.toString());
        }
    }

    @Override
    public void read(ByteBuf in) {}

    @Override
    public void executeServer(EntityPlayerMP player) {}
}
