package dev.stannismod.stellurgy.network;

import dev.stannismod.stellurgy.libvulpes.network.BasePacket;
import io.netty.buffer.ByteBuf;
import net.minecraft.entity.player.EntityPlayer;
import net.minecraft.entity.player.EntityPlayerMP;
import net.minecraftforge.fml.relauncher.Side;
import net.minecraftforge.fml.relauncher.SideOnly;

import dev.stannismod.stellurgy.integration.vs.DeckBoarding;
/**
 * Server -> client: put the recipient (a just-dismounted pilot, or a player a relog returns) on his
 * ship's deck, at a DECK point expressed in the ship's own SUBSPACE.
 *
 * <p>Crew movement is client-authoritative, so the hold that actually carries a body must live on the
 * client's own player object; the server can only ask for it. The deck point travels as a SUBSPACE
 * triple, never a world position: the client maps it to world through its OWN ship transform, so the
 * point it is held at is exactly the deck point the server named, whatever the two sides' poses of the
 * craft differ by. Re-sent across the short dismount window; a no-op once the seed has taken.</p>
 */
public class PacketDeckCapture extends BasePacket {

    /** UUID string of the ANCHOR ship, resolved server-side from the seat's SUBSPACE block (claims of
     *  distinct ships never overlap, so the resolution is unambiguous). The client seeds the capture
     *  through THIS ship's transform — never by picking a ship from overlapping world boxes. */
    private String shipId;
    private double subX;
    private double subY;
    private double subZ;

    /**
     * Whether this seed RESTORES a recorded state rather than opening a new one.
     *
     * <p>The difference decides who wins against a capture the client installed on its own. For a
     * dismount, a pre-existing capture is respected: the body was already legitimately somewhere and
     * the seat point is only the contractual place to stand. For a LOGIN, it is not: the fresh
     * player entity carries the position and the velocity vanilla saved, its first-contact capture
     * is younger than the player himself, and the durable record is the authority on where he was.
     * Letting that capture win is what made a returning crew member skate across his own deck in the
     * direction he logged out walking.</p>
     */
    private boolean restore;
    private int recipientEntityId;
    private int recipientDimension;
    /** Allocated once by the server body, so a delayed copy cannot reopen an ended request. */
    private long intentSequence;

    public PacketDeckCapture(EntityPlayerMP recipient, long intentSequence, String shipId,
                             double subX, double subY, double subZ, boolean restore) {
        if (intentSequence <= 0) {
            throw new IllegalArgumentException("capture intent sequence must be positive");
        }
        this.recipientEntityId = recipient.getEntityId();
        this.recipientDimension = recipient.dimension;
        this.intentSequence = intentSequence;
        this.shipId = shipId;
        this.subX = subX;
        this.subY = subY;
        this.subZ = subZ;
        this.restore = restore;
    }

    public PacketDeckCapture() {
    }

    @Override
    public void write(ByteBuf out) {
        net.minecraftforge.fml.common.network.ByteBufUtils.writeUTF8String(
                out, shipId == null ? "" : shipId);
        out.writeDouble(subX);
        out.writeDouble(subY);
        out.writeDouble(subZ);
        out.writeBoolean(restore);
        out.writeInt(recipientEntityId);
        out.writeInt(recipientDimension);
        out.writeLong(intentSequence);
    }

    @Override
    public void readClient(ByteBuf in) {
        String id = net.minecraftforge.fml.common.network.ByteBufUtils.readUTF8String(in);
        shipId = id.isEmpty() ? null : id;
        subX = in.readDouble();
        subY = in.readDouble();
        subZ = in.readDouble();
        restore = in.readBoolean();
        recipientEntityId = in.readInt();
        recipientDimension = in.readInt();
        intentSequence = in.readLong();
    }

    @Override
    public void read(ByteBuf in) {
    }

    @Override
    @SideOnly(Side.CLIENT)
    public void executeClient(EntityPlayer thePlayer) {
        // The seed is a BOARDING INTENT, not a one-shot: it is queued as a pending seed that waits
        // for the body's transient exclusion (the riding flag lingers a few ticks after dismount)
        // to clear and then applies exactly once - superseding a first-contact capture the client
        // installed at vanilla's dismount spot in the meantime. A seed that already took no-ops;
        // an exclusion that persists (a pilot who flew away in creative) lets the seed expire
        // without ever snapping him.
        if (thePlayer != null) {
            if (thePlayer.getEntityId() == recipientEntityId && thePlayer.dimension == recipientDimension) {
                DeckBoarding.installPendingSeed(thePlayer, intentSequence, shipId, subX, subY, subZ, restore);
            }
        }
    }

    @Override
    public void executeServer(EntityPlayerMP player) {
    }
}
