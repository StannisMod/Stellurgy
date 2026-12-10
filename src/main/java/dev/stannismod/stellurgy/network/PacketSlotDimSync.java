package dev.stannismod.stellurgy.network;

import dev.stannismod.stellurgy.Stellurgy;
import dev.stannismod.stellurgy.libvulpes.network.BasePacket;
import dev.stannismod.stellurgy.space.HyperspaceWorld;
import dev.stannismod.stellurgy.space.SpaceSlotPool;
import io.netty.buffer.ByteBuf;
import net.minecraft.entity.player.EntityPlayer;
import net.minecraft.entity.player.EntityPlayerMP;
import net.minecraft.network.PacketBuffer;

import java.util.ArrayList;
import java.util.List;

/**
 * Server&rarr;client sync of the space-subsystem slot dimensions (the pool slots + the shared
 * hyperspace world). Slot dims are registered SERVER-side at pool registration; on a dedicated
 * server the client knows nothing about them, so moving a player into one (entry, descent, login
 * restore, station docking) would respawn him into a dimension his Forge {@code DimensionManager}
 * has never heard of. This packet checks the server's slot dimension-type id against the client's
 * (both register the type in pre-init) and registers the current slot dim ids client-side. It is
 * sent to each player at login and broadcast whenever the pool (re)registers or grows — always
 * BEFORE anything can relocate a player into a slot (the sequencing contract).
 *
 * <p>Wire contract (same-version): the server's slot {@code DimensionType} id, then the hyperspace
 * dim id ({@code Integer.MIN_VALUE} when hyperspace is not registered), a boolean marking whether
 * a resolved login dimension follows (one int when present), then a count-prefixed list
 * of dim ids, then a count-prefixed map of world identities (dim id, logical key, DH-server presence,
 * and native DH key when present). A type id that differs from the client's means a mismatched client/server mod set; it
 * is logged and no dim is registered, never masked. On an integrated server both sides share the
 * JVM-global {@code DimensionManager}, so the dim registration finds every id already present.</p>
 *
 * <p><b>Why hyperspace is NAMED and not merely listed.</b> Every id in the list is registered the
 * same way, so the list says which dimensions exist and not which one is which. The client has its
 * own reason to tell them apart — hyperspace's sky is a transit corridor while a pool slot's is a
 * descent boundary — and it cannot derive it: {@link HyperspaceWorld#register()} is server state,
 * and on a client {@code dimId()} would otherwise never be answerable. One int buys that.</p>
 */
public class PacketSlotDimSync extends BasePacket {


    private int typeId = Integer.MIN_VALUE;
    private int hyperDim = Integer.MIN_VALUE;
    private boolean hasLoginDimension;
    private int loginDim;
    private List<Integer> dims = new ArrayList<>();
    private java.util.Map<Integer, dev.stannismod.stellurgy.integration.dh.LodIdentity> lodIdentities = new java.util.HashMap<>();

    public PacketSlotDimSync() {
    }

    /** The current pool snapshot: every registered slot dim + the hyperspace dim when registered. */
    public static PacketSlotDimSync current() {
        PacketSlotDimSync p = new PacketSlotDimSync();
        p.typeId = SpaceSlotPool.slotType == null ? Integer.MIN_VALUE : SpaceSlotPool.slotType.getId();
        p.dims.addAll(dev.stannismod.stellurgy.Stellurgy.serverState().slots.slotDims());
        int hyper = dev.stannismod.stellurgy.Stellurgy.serverState().hyperspace.dimId();
        if (hyper != Integer.MIN_VALUE) {
            // Listed like any other slot dim, because it has to be REGISTERED like one, and named
            // separately because the client also has to tell it apart from one.
            p.dims.add(hyper);
            p.hyperDim = hyper;
        }
        net.minecraft.server.MinecraftServer server = net.minecraftforge.fml.common.FMLCommonHandler.instance()
                .getMinecraftServerInstance();
        if (server != null) {
            for (net.minecraft.world.WorldServer world : server.worlds) {
                p.addLodIdentity(world);
            }
        }
        return p;
    }

    public static PacketSlotDimSync forWorld(net.minecraft.world.WorldServer world) {
        PacketSlotDimSync packet = current();
        packet.addLodIdentity(world);
        return packet;
    }

    private void addLodIdentity(net.minecraft.world.WorldServer world) {
        if (world != null && world.provider instanceof dev.stannismod.stellurgy.world.provider.WorldProviderPlanet) {
            lodIdentities.put(world.provider.getDimension(),
                    dev.stannismod.stellurgy.integration.dh.DhServerIdentity.snapshot(world,
                            dev.stannismod.stellurgy.integration.dh.LodWorldIdentity.server(world)));
        }
    }

    /** The resolved player world, sent after save restoration and before JoinGame. */
    public static PacketSlotDimSync forLogin(int dimensionId) {
        PacketSlotDimSync p = current();
        p.hasLoginDimension = true;
        p.loginDim = dimensionId;
        return p;
    }

    /** Neither a resolved login world nor a registered pool snapshot. */
    public boolean isEmpty() {
        return !hasLoginDimension && (typeId == Integer.MIN_VALUE || dims.isEmpty());
    }

    @Override
    public void write(ByteBuf out) {
        PacketBuffer buffer = new PacketBuffer(out);
        buffer.writeInt(typeId);
        buffer.writeInt(hyperDim);
        buffer.writeBoolean(hasLoginDimension);
        if (hasLoginDimension) {
            buffer.writeInt(loginDim);
        }
        buffer.writeInt(dims.size());
        for (Integer d : dims) {
            buffer.writeInt(d);
        }
        buffer.writeInt(lodIdentities.size());
        for (java.util.Map.Entry<Integer, dev.stannismod.stellurgy.integration.dh.LodIdentity> entry : lodIdentities.entrySet()) {
            buffer.writeInt(entry.getKey());
            buffer.writeString(entry.getValue().logicalKey);
            buffer.writeBoolean(entry.getValue().dhServer);
            if (entry.getValue().dhServer) {
                buffer.writeString(entry.getValue().cacheKey);
            }
        }
    }

    @Override
    public void readClient(ByteBuf in) {
        PacketBuffer buffer = new PacketBuffer(in);
        typeId = buffer.readInt();
        hyperDim = buffer.readInt();
        hasLoginDimension = buffer.readBoolean();
        if (hasLoginDimension) {
            loginDim = buffer.readInt();
        }
        int n = buffer.readInt();
        dims = new ArrayList<>();
        for (int i = 0; i < n; i++) {
            dims.add(buffer.readInt());
        }
        int identityCount = buffer.readInt();
        lodIdentities = new java.util.HashMap<>();
        for (int i = 0; i < identityCount; i++) {
            int dimension = buffer.readInt();
            String logicalKey = buffer.readString(32767);
            boolean dhServer = buffer.readBoolean();
            lodIdentities.put(dimension, dhServer
                    ? dev.stannismod.stellurgy.integration.dh.LodIdentity.withDhServer(logicalKey, buffer.readString(32767))
                    : dev.stannismod.stellurgy.integration.dh.LodIdentity.withoutDhServer(logicalKey));
        }
    }

    @Override
    public void read(ByteBuf in) {
        // never read on the server
    }

    @Override
    @net.minecraftforge.fml.relauncher.SideOnly(net.minecraftforge.fml.relauncher.Side.CLIENT)
    public void executeClient(EntityPlayer player) {
        dev.stannismod.stellurgy.client.ServerView.current().adoptLodIdentities(lodIdentities);
        if (hasLoginDimension) {
            dev.stannismod.stellurgy.client.ServerView.current().adoptLoginDimension(loginDim);
        }
        // Ahead of the DimensionType handling below, and deliberately: which dimension hyperspace IS
        // does not depend on the type registering cleanly, and the sky renderer's gate reads it. A
        // client that bailed out on a type collision would otherwise draw a descent boundary in the
        // transit corridor on top of everything else that is already wrong.
        dev.stannismod.stellurgy.client.ServerView.current().adoptHyperspaceDimId(hyperDim);
        if (typeId == Integer.MIN_VALUE) {
            return;
        }
        // Both sides register the slot type in pre-init; the server's id must be the client's.
        if (SpaceSlotPool.slotType.getId() != typeId) {
            Stellurgy.logger.error("[SPACE] slot DimensionType id mismatch: client {} vs server {} - "
                    + "slot dims will NOT register", SpaceSlotPool.slotType.getId(), typeId);
            return;
        }
        for (Integer d : dims) {
            if (!net.minecraftforge.common.DimensionManager.isDimensionRegistered(d)) {
                net.minecraftforge.common.DimensionManager.registerDimension(d, SpaceSlotPool.slotType);
                dev.stannismod.stellurgy.client.ServerView.current().rememberSlotDimensionRegistration(d);
            }
        }
    }

    @Override
    public void executeServer(EntityPlayerMP player) {
    }
}
