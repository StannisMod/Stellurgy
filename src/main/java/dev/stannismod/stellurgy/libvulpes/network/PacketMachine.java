package dev.stannismod.stellurgy.libvulpes.network;

import dev.stannismod.stellurgy.libvulpes.util.INetworkMachine;
import dev.stannismod.stellurgy.libvulpes.LibVulpes;
import io.netty.buffer.ByteBuf;
import io.netty.buffer.Unpooled;
import net.minecraft.entity.player.EntityPlayer;
import net.minecraft.entity.player.EntityPlayerMP;
import net.minecraft.nbt.NBTTagCompound;
import net.minecraft.tileentity.TileEntity;
import net.minecraft.util.math.BlockPos;
import net.minecraft.world.World;
import net.minecraftforge.fml.relauncher.Side;
import net.minecraftforge.fml.relauncher.SideOnly;

/**
 * A packet addressed to an {@link INetworkMachine} tile: a dimension, a block position, a machine
 * packet id, and whatever bytes that machine writes for that id.
 *
 * <p><b>Decoding reads BYTES; the game thread resolves the MACHINE.</b> Netty decodes on its own IO
 * thread, so anything a decoder does to a world it does off the game thread. {@link #read(ByteBuf)}
 * copies the payload and stops; world, chunk and tile are looked up in
 * {@link #executeServer(EntityPlayerMP)} / {@link #executeClient(EntityPlayer)}, which the channel's
 * handlers schedule onto the game thread. A machine that cannot be found there is dropped.</p>
 *
 * <p>The payload is COPIED rather than retained: a retained buffer would have to be released on
 * every path out of the executor, including the ones that drop the packet.</p>
 *
 * <p><b>From a client, the address is a claim.</b> The server applies it only when the machine is in
 * the sender's own world and the machine itself allows his use
 * ({@link INetworkMachine#canBeUsedBy}); bytes that do not decode — too short a header, or a payload
 * the machine cannot read — are a dropped packet, never an exception on the server thread. Each
 * refusal is logged.</p>
 */
public class PacketMachine extends BasePacket {

	/** The header every machine packet carries before its payload: dimension, x, y, z, packet id. */
	private static final int HEADER_BYTES = 4 * Integer.BYTES + 1;

	INetworkMachine machine;

	NBTTagCompound nbt;

	byte packetId;

	/** Where the machine is. Read off the wire; resolved only on the game thread. */
	private int dimId;
	private BlockPos pos;
	/**
	 * Captured outbound request bytes, or bytes copied from the decoder for the game thread.
	 * Null on a normal outbound packet (the machine writes it), or when decoding refused the header.
	 */
	private byte[] payload;

	public PacketMachine() {
		nbt = new NBTTagCompound();
	}

	public PacketMachine(INetworkMachine machine, byte packetId) {
		this();
		this.machine = machine;
		this.packetId = packetId;
	}

	/** Capture a viewer's request bytes now, rather than reading mutable tile fields at encode time. */
	public static PacketMachine withPayload(INetworkMachine machine, byte packetId, byte[] bytes) {
		PacketMachine packet = new PacketMachine(machine, packetId);
		packet.payload = java.util.Arrays.copyOf(bytes, bytes.length);
		return packet;
	}


	@Override
	public void write(ByteBuf outline) {
		outline.writeInt(((TileEntity)machine).getWorld().provider.getDimension());
		outline.writeInt(((TileEntity)machine).getPos().getX());
		outline.writeInt(((TileEntity)machine).getPos().getY());
		outline.writeInt(((TileEntity)machine).getPos().getZ());

		outline.writeByte(packetId);

		if (payload != null) {
			outline.writeBytes(payload);
		} else {
			machine.writeDataToNetwork(outline, packetId);
		}
	}

	@Override
	@SideOnly(Side.CLIENT)
	public void readClient(ByteBuf in) {
		readAddressAndPayload(in);
	}

	@Override
	public void read(ByteBuf in) {
		readAddressAndPayload(in);
	}

	/**
	 * The whole of decoding: an address, and the bytes behind it. Touches nothing that ticks. A header
	 * shorter than {@link #HEADER_BYTES} leaves {@link #payload} {@code null}, and the executor drops
	 * the packet: an exception here would be thrown inside Netty's decoder, which closes the connection.
	 */
	private void readAddressAndPayload(ByteBuf in) {
		if (in.readableBytes() < HEADER_BYTES) {
			in.skipBytes(in.readableBytes());
			return;
		}
		dimId = in.readInt();
		int x = in.readInt();
		int y = in.readInt();
		int z = in.readInt();
		pos = new BlockPos(x, y, z);
		packetId = in.readByte();
		payload = new byte[in.readableBytes()];
		in.readBytes(payload);
	}

	/** The packet as the log names it. */
	private String describe() {
		return "machine packet " + packetId + (pos == null ? " (no address)" : " for " + pos + " in dimension " + dimId);
	}

	/**
	 * Find the addressed machine in {@code world}. Game thread only, where a world lookup means
	 * something.
	 *
	 * @return the machine, or {@code null} when the world is not loaded, the block is not loaded, or
	 *         whatever is at that position is not an {@link INetworkMachine}
	 */
	private INetworkMachine resolve(World world) {
		if (world == null || payload == null || !world.isBlockLoaded(pos)) {
			return null;
		}
		TileEntity ent = world.getTileEntity(pos);
		return ent instanceof INetworkMachine ? (INetworkMachine) ent : null;
	}

	public void executeClient(EntityPlayer player) {
		// The receiving player's own world, not Minecraft.getMinecraft() — this method is not
		// @SideOnly and must stay loadable on a dedicated server, where that class does not exist.
		machine = resolve(player == null ? null : player.world);
		//Machine can be null if not all chunks are loaded
		if (machine != null) {
			machine.readDataFromNetwork(Unpooled.wrappedBuffer(payload), packetId, nbt);
			machine.useNetworkData(player, Side.CLIENT, packetId, nbt);
		}
	}

	/**
	 * A client's press of one of the machine's buttons. The address is the client's to write, so it
	 * may name a machine the sender is nowhere near: the machine is asked whether this player may use
	 * it before a byte of the payload is read, and a refusal is logged — a press that silently did
	 * nothing would read, from the server log, exactly like a button nobody pressed.
	 */
	public void executeServer(EntityPlayerMP player) {
		if (payload == null) {
			PacketSenderCheck.refuse(player, describe(), "the header is shorter than " + HEADER_BYTES + " bytes");
			return;
		}
		if (!PacketSenderCheck.inSendersWorld(player, dimId)) {
			PacketSenderCheck.refuse(player, describe(), "the machine is not in the sender's world (he is in "
					+ player.world.provider.getDimension() + ")");
			return;
		}
		INetworkMachine found = resolve(player.world);
		if (found == null) {
			return;
		}
		if (!found.canBeUsedBy(player)) {
			PacketSenderCheck.refuse(player, describe(), "the player may not use it (he is at "
					+ player.getPosition() + ")");
			return;
		}
		try {
			found.readDataFromNetwork(Unpooled.wrappedBuffer(payload), packetId, nbt);
		} catch (RuntimeException e) {
			// Whatever a machine's reader throws on these bytes, the bytes are the client's.
			PacketSenderCheck.refuse(player, describe(), "its payload of " + payload.length
					+ " bytes does not decode as the machine reads it (" + e + ")");
			return;
		}
		machine = found;
		machine.useNetworkData(player, Side.SERVER, packetId, nbt);
	}

}
