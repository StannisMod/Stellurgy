package dev.stannismod.stellurgy.network;

import dev.stannismod.stellurgy.libvulpes.network.BasePacket;
import io.netty.buffer.ByteBuf;
import net.minecraft.client.Minecraft;
import net.minecraft.client.network.NetHandlerPlayClient;
import net.minecraft.entity.player.EntityPlayer;
import net.minecraft.entity.player.EntityPlayerMP;
import net.minecraftforge.fml.relauncher.Side;
import net.minecraftforge.fml.relauncher.SideOnly;

/**
 * Precedes a vanilla position-look on the same connection. Equal positions and fresh teleport ids
 * occur for both deliberate placements and automatic corrections, so neither identifies the origin.
 */
public class PacketTeleportOrigin extends BasePacket {

    private int recipientEntityId;
    private int recipientDimension;
    private int teleportId;
    private boolean automatic;

    public PacketTeleportOrigin(EntityPlayerMP recipient, int teleportId, boolean automatic) {
        this.recipientEntityId = recipient.getEntityId();
        this.recipientDimension = recipient.dimension;
        this.teleportId = teleportId;
        this.automatic = automatic;
    }

    public PacketTeleportOrigin() {
    }

    @Override
    public void write(ByteBuf out) {
        out.writeInt(recipientEntityId);
        out.writeInt(recipientDimension);
        out.writeInt(teleportId);
        out.writeBoolean(automatic);
    }

    @Override
    public void readClient(ByteBuf in) {
        recipientEntityId = in.readInt();
        recipientDimension = in.readInt();
        teleportId = in.readInt();
        automatic = in.readBoolean();
    }

    @Override
    public void read(ByteBuf in) {
    }

    @Override
    @SideOnly(Side.CLIENT)
    public void executeClient(EntityPlayer player) {
        if (player != null && player.getEntityId() == recipientEntityId
                && player.dimension == recipientDimension) {
            NetHandlerPlayClient connection = Minecraft.getMinecraft().getConnection();
            if (connection != null) {
                ((TeleportOriginReceiver) connection).stellurgy$rememberTeleportOrigin(teleportId, automatic);
            }
        }
    }

    @Override
    public void executeServer(EntityPlayerMP player) {
    }
}
