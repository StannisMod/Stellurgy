package dev.stannismod.stellurgy.command.test;

import dev.stannismod.stellurgy.Stellurgy;
import dev.stannismod.stellurgy.api.atmosphere.Atmosphere;
import dev.stannismod.stellurgy.api.fuel.FuelRegistry;
import dev.stannismod.stellurgy.api.satellite.SatelliteBase;
import dev.stannismod.stellurgy.api.stations.ISpaceObject;
import dev.stannismod.stellurgy.atmosphere.AtmosphereHandler;
import dev.stannismod.stellurgy.dimension.DimensionManager;
import dev.stannismod.stellurgy.dimension.DimensionProperties;
import dev.stannismod.stellurgy.entity.EntityRocket;
import dev.stannismod.stellurgy.satellite.SatelliteSpyTelescope;
import dev.stannismod.stellurgy.satellite.SatelliteWeatherController;
import dev.stannismod.stellurgy.stations.SpaceObjectManager;
import dev.stannismod.stellurgy.stations.SpaceStationObject;
import net.minecraft.block.state.IBlockState;
import net.minecraft.command.CommandBase;
import net.minecraft.command.CommandException;
import net.minecraft.command.ICommand;
import net.minecraft.command.ICommandSender;
import net.minecraft.entity.Entity;
import net.minecraft.entity.player.EntityPlayerMP;
import net.minecraft.server.MinecraftServer;
import net.minecraft.tileentity.TileEntity;
import net.minecraft.util.ResourceLocation;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.text.TextComponentString;
import net.minecraft.world.World;
import net.minecraft.world.WorldServer;
import net.minecraft.world.biome.Biome;
import net.minecraft.world.chunk.Chunk;
import net.minecraftforge.fluids.FluidRegistry;
import net.minecraftforge.fml.common.registry.ForgeRegistries;
import javax.annotation.Nonnull;
import javax.annotation.ParametersAreNonnullByDefault;
import java.util.*;

/**
 * Environment verbs of the stellurgytest probe command, split out of
 * TestProbeCommand as a packaging-only move: bodies and signatures are
 * unchanged, and the dispatcher reaches this family through its field
 * on TestProbeCommand.
 */
final class EnvironmentVerbs {
    private final TestProbeCommand probe;

    EnvironmentVerbs(TestProbeCommand probe) {
        this.probe = probe;
    }

    /**
     * Wireless transceiver probes.
     *
     * <p>{@code /stellurgytest pipe wireless-pair <dim> <x1> <y1> <z1> <x2> <y2> <z2>}
     * — drives the same network-merge logic
     * {@link dev.stannismod.stellurgy.tile.TileWirelessTransceiver#onLinkComplete}
     * runs when a player completes a linker-item handshake between two
     * transceivers, but without needing a player or linker item. Returns
     * the resulting shared {@code networkID} so tests can confirm both
     * tiles end up on the same dataNetwork.</p>
     *
     * <p>{@code /stellurgytest pipe wireless-info <dim> <x> <y> <z>} — reads the
     * tile's current {@code networkID}, {@code mode}
     * (extract/inject), {@code enabled}.</p>
     *
     * <p>{@code /stellurgytest pipe wireless-set-mode <dim> <x> <y> <z> <extract|inject>}
     * — mirrors the GUI toggle: writes {@code extractMode}, calls
     * {@code removeFromAll} on the network, re-registers as source or
     * sink.</p>
     *
     * <p>{@code /stellurgytest pipe wireless-set-enabled <dim> <x> <y> <z> <true|false>}
     * — writes the {@code enabled} field + {@code markDirty}.</p>
     *
     * <p>{@code /stellurgytest pipe wireless-role-on-network <dim> <x> <y> <z>}
     * — reads back the observed role of this tile in its
     * {@code dataNetwork}: {@code "isSource"} / {@code "isSink"}. The
     * tile's {@code extractMode} field is one thing; its actual
     * registration is the contract.</p>
     */
    void handlePipe(MinecraftServer server, ICommandSender sender, String[] args) {
        if (args.length >= 8 && "wireless-pair".equalsIgnoreCase(args[0])) {
            int dim = ProbeShared.parseIntOr(args[1], Integer.MIN_VALUE);
            int x1 = ProbeShared.parseIntOr(args[2], 0);
            int y1 = ProbeShared.parseIntOr(args[3], 0);
            int z1 = ProbeShared.parseIntOr(args[4], 0);
            int x2 = ProbeShared.parseIntOr(args[5], 0);
            int y2 = ProbeShared.parseIntOr(args[6], 0);
            int z2 = ProbeShared.parseIntOr(args[7], 0);
            net.minecraft.world.WorldServer world = server.getWorld(dim);
            if (world == null) {
                ProbeShared.send(sender, "{\"error\":\"world not loaded\",\"dim\":" + dim + "}");
                return;
            }
            TileEntity tile1 = world.getTileEntity(new BlockPos(x1, y1, z1));
            TileEntity tile2 = world.getTileEntity(new BlockPos(x2, y2, z2));
            if (!(tile1 instanceof dev.stannismod.stellurgy.tile.TileWirelessTransceiver)
                    || !(tile2 instanceof dev.stannismod.stellurgy.tile.TileWirelessTransceiver)) {
                ProbeShared.send(sender, "{\"error\":\"one or both tiles not TileWirelessTransceiver\","
                        + "\"tile1\":\"" + (tile1 == null ? "null" : tile1.getClass().getName())
                        + "\",\"tile2\":\"" + (tile2 == null ? "null" : tile2.getClass().getName())
                        + "\"}");
                return;
            }
            dev.stannismod.stellurgy.tile.TileWirelessTransceiver t1 =
                    (dev.stannismod.stellurgy.tile.TileWirelessTransceiver) tile1;
            dev.stannismod.stellurgy.tile.TileWirelessTransceiver t2 =
                    (dev.stannismod.stellurgy.tile.TileWirelessTransceiver) tile2;
            int id1 = t1.getWirelessNetworkId();
            int id2 = t2.getWirelessNetworkId();
            // Mirror onLinkComplete's branch logic: collapse both endpoints onto a
            // single shared network id. The wireless backend resolves merges through
            // its id-alias chain rather than an explicit mergeNetworks() call, so two
            // already-linked tiles simply unify onto id1.
            int shared;
            if (id1 == -1 && id2 == -1) {
                shared = Stellurgy.serverState().wirelessNetworks(world).getNewNetworkID();
            } else if (id1 == -1) {
                shared = id2;
            } else if (id2 == -1) {
                shared = id1;
            } else {
                shared = id1;
            }
            t1.setWirelessNetworkId(shared);
            t2.setWirelessNetworkId(shared);
            // Force both endpoints to (re)register on the shared network now, so a
            // follow-up role probe need not wait for a server tick.
            forceJoinWirelessNetwork(t1);
            forceJoinWirelessNetwork(t2);
            ProbeShared.send(sender, "{\"ok\":true,\"id1Before\":" + id1
                    + ",\"id2Before\":" + id2
                    + ",\"sharedNetworkId\":" + shared + "}");
            return;
        }
        if (args.length >= 5 && "wireless-info".equalsIgnoreCase(args[0])) {
            int dim = ProbeShared.parseIntOr(args[1], Integer.MIN_VALUE);
            int x = ProbeShared.parseIntOr(args[2], 0);
            int y = ProbeShared.parseIntOr(args[3], 0);
            int z = ProbeShared.parseIntOr(args[4], 0);
            net.minecraft.world.WorldServer world = server.getWorld(dim);
            if (world == null) {
                ProbeShared.send(sender, "{\"error\":\"world not loaded\",\"dim\":" + dim + "}");
                return;
            }
            TileEntity tile = world.getTileEntity(new BlockPos(x, y, z));
            if (!(tile instanceof dev.stannismod.stellurgy.tile.TileWirelessTransceiver)) {
                ProbeShared.send(sender, "{\"error\":\"tile not TileWirelessTransceiver\",\"tile\":\""
                        + (tile == null ? "null" : tile.getClass().getName()) + "\"}");
                return;
            }
            dev.stannismod.stellurgy.tile.TileWirelessTransceiver t =
                    (dev.stannismod.stellurgy.tile.TileWirelessTransceiver) tile;
            // What the buffer holds, per data type, read off the buffer itself: the tile's own
            // extractData answers 0 for a disabled transceiver, which is the decision a test of the
            // enabled flag is about and so cannot also be its reading.
            StringBuilder held = new StringBuilder("{");
            try {
                java.lang.reflect.Field buffer = dev.stannismod.stellurgy.tile.TileWirelessTransceiver.class
                        .getDeclaredField("data");
                buffer.setAccessible(true);
                dev.stannismod.stellurgy.world.util.MultiData data =
                        (dev.stannismod.stellurgy.world.util.MultiData) buffer.get(t);
                boolean firstType = true;
                for (dev.stannismod.stellurgy.api.DataStorage.DataType type
                        : dev.stannismod.stellurgy.api.DataStorage.DataType.values()) {
                    if (type == dev.stannismod.stellurgy.api.DataStorage.DataType.UNDEFINED) {
                        continue;
                    }
                    held.append(firstType ? "" : ",").append('"').append(type.name()).append("\":")
                            .append(data.getDataAmount(type));
                    firstType = false;
                }
            } catch (ReflectiveOperationException e) {
                ProbeShared.send(sender, "{\"error\":\"reflection failed\",\"msg\":\"" + ProbeShared.escapeJson(e.getMessage()) + "\"}");
                return;
            }
            held.append('}');
            net.minecraft.item.ItemStack recordStack = t.getRecordCarrierStack();
            int carrierRecords = 0;
            int carrierRawCount = 0;
            String carrierItem = null;
            if (recordStack != null && !recordStack.isEmpty()) {
                carrierItem = recordStack.getItem().getRegistryName() == null
                        ? null : recordStack.getItem().getRegistryName().toString();
                if (recordStack.getItem() instanceof dev.stannismod.stellurgy.item.IMeasurementCarrier) {
                    dev.stannismod.stellurgy.measurement.MeasurementLog log =
                            ((dev.stannismod.stellurgy.item.IMeasurementCarrier) recordStack.getItem())
                                    .measurementsOf(recordStack);
                    carrierRecords = log.size();
                    carrierRawCount = log.samplesOf(
                            dev.stannismod.stellurgy.measurement.HyperphysicsQuantities
                                    .GRAVITY_GRADIENT.key()).size();
                }
            }
            ProbeShared.send(sender, "{\"ok\":true,\"networkID\":" + t.getWirelessNetworkId()
                    + ",\"mode\":\"" + (t.isExtractModeWireless() ? "extract" : "inject") + "\""
                    + ",\"enabled\":" + t.isEnabledWireless()
                    + ",\"priority\":" + t.getWirelessPriority()
                    + ",\"carrierHasStick\":" + (carrierItem != null)
                    + ",\"carrierItem\":" + (carrierItem == null ? "null" : "\"" + ProbeShared.escapeJson(carrierItem) + "\"")
                    + ",\"carrierRecords\":" + carrierRecords
                    + ",\"carrierRawCount\":" + carrierRawCount
                    + ",\"data\":" + held + "}");
            return;
        }
        if (args.length >= 7 && "wireless-load".equalsIgnoreCase(args[0])) {
            // wireless-load <dim> <x> <y> <z> <dataType> <amount> — data put into the transceiver's
            // buffer through its own addData, the call a wired neighbour makes on the hop; replies
            // `added`, which is 0 for a disabled transceiver and never more than the buffer's room.
            int dim = ProbeShared.parseIntOr(args[1], Integer.MIN_VALUE);
            BlockPos at = new BlockPos(ProbeShared.parseIntOr(args[2], 0), ProbeShared.parseIntOr(args[3], 0), ProbeShared.parseIntOr(args[4], 0));
            dev.stannismod.stellurgy.api.DataStorage.DataType type;
            try {
                type = dev.stannismod.stellurgy.api.DataStorage.DataType.valueOf(
                        args[5].toUpperCase(java.util.Locale.ROOT));
            } catch (IllegalArgumentException e) {
                ProbeShared.send(sender, "{\"error\":\"unknown data type\",\"got\":\"" + ProbeShared.escapeJson(args[5]) + "\"}");
                return;
            }
            int amount = ProbeShared.parseIntOr(args[6], 0);
            net.minecraft.world.WorldServer world = server.getWorld(dim);
            if (world == null) {
                ProbeShared.send(sender, "{\"error\":\"world not loaded\",\"dim\":" + dim + "}");
                return;
            }
            TileEntity tile = world.getTileEntity(at);
            if (!(tile instanceof dev.stannismod.stellurgy.tile.TileWirelessTransceiver)) {
                ProbeShared.send(sender, "{\"error\":\"tile not TileWirelessTransceiver\",\"tile\":\""
                        + (tile == null ? "null" : tile.getClass().getName()) + "\"}");
                return;
            }
            int added = ((dev.stannismod.stellurgy.tile.TileWirelessTransceiver) tile)
                    .addData(amount, type, net.minecraft.util.EnumFacing.DOWN, true);
            ProbeShared.send(sender, "{\"ok\":true,\"added\":" + added + ",\"type\":\"" + type.name() + "\"}");
            return;
        }
        if (args.length >= 6 && "wireless-set-mode".equalsIgnoreCase(args[0])) {
            int dim = ProbeShared.parseIntOr(args[1], Integer.MIN_VALUE);
            int x = ProbeShared.parseIntOr(args[2], 0);
            int y = ProbeShared.parseIntOr(args[3], 0);
            int z = ProbeShared.parseIntOr(args[4], 0);
            String modeArg = args[5];
            boolean extract;
            if ("extract".equalsIgnoreCase(modeArg)) {
                extract = true;
            } else if ("inject".equalsIgnoreCase(modeArg)) {
                extract = false;
            } else {
                ProbeShared.send(sender, "{\"error\":\"mode must be extract|inject\",\"got\":\""
                        + ProbeShared.escapeJson(modeArg) + "\"}");
                return;
            }
            net.minecraft.world.WorldServer world = server.getWorld(dim);
            if (world == null) {
                ProbeShared.send(sender, "{\"error\":\"world not loaded\",\"dim\":" + dim + "}");
                return;
            }
            TileEntity tile = world.getTileEntity(new BlockPos(x, y, z));
            if (!(tile instanceof dev.stannismod.stellurgy.tile.TileWirelessTransceiver)) {
                ProbeShared.send(sender, "{\"error\":\"tile not TileWirelessTransceiver\",\"tile\":\""
                        + (tile == null ? "null" : tile.getClass().getName()) + "\"}");
                return;
            }
            try {
                dev.stannismod.stellurgy.tile.TileWirelessTransceiver t =
                        (dev.stannismod.stellurgy.tile.TileWirelessTransceiver) tile;
                java.lang.reflect.Field fMode = dev.stannismod.stellurgy.tile
                        .TileWirelessTransceiver.class.getDeclaredField("extractMode");
                fMode.setAccessible(true);
                fMode.setBoolean(tile, extract);
                int netId = t.getWirelessNetworkId();
                // Mirror the GUI mode toggle: re-register on the wireless data
                // network as source or sink under the new mode, if it exists.
                dev.stannismod.stellurgy.wirelessdata.DataNetwork network =
                        Stellurgy.serverState().wirelessNetworks(world).getNetwork(netId);
                if (network != null) {
                    network.removeFromAll(tile);
                    if (extract) {
                        network.addSource(tile, net.minecraft.util.EnumFacing.UP, t.getWirelessPriority());
                    } else {
                        network.addSink(tile, net.minecraft.util.EnumFacing.UP, t.getWirelessPriority());
                    }
                }
                tile.markDirty();
                ProbeShared.send(sender, "{\"ok\":true,\"mode\":\""
                        + (extract ? "extract" : "inject") + "\"}");
            } catch (ReflectiveOperationException e) {
                ProbeShared.send(sender, "{\"error\":\"reflection failed\",\"msg\":\""
                        + ProbeShared.escapeJson(e.getMessage()) + "\"}");
            }
            return;
        }
        if (args.length >= 6 && "wireless-set-enabled".equalsIgnoreCase(args[0])) {
            int dim = ProbeShared.parseIntOr(args[1], Integer.MIN_VALUE);
            int x = ProbeShared.parseIntOr(args[2], 0);
            int y = ProbeShared.parseIntOr(args[3], 0);
            int z = ProbeShared.parseIntOr(args[4], 0);
            boolean enabled = Boolean.parseBoolean(args[5]);
            net.minecraft.world.WorldServer world = server.getWorld(dim);
            if (world == null) {
                ProbeShared.send(sender, "{\"error\":\"world not loaded\",\"dim\":" + dim + "}");
                return;
            }
            TileEntity tile = world.getTileEntity(new BlockPos(x, y, z));
            if (!(tile instanceof dev.stannismod.stellurgy.tile.TileWirelessTransceiver)) {
                ProbeShared.send(sender, "{\"error\":\"tile not TileWirelessTransceiver\",\"tile\":\""
                        + (tile == null ? "null" : tile.getClass().getName()) + "\"}");
                return;
            }
            try {
                java.lang.reflect.Field fEnabled = dev.stannismod.stellurgy.tile
                        .TileWirelessTransceiver.class.getDeclaredField("enabled");
                fEnabled.setAccessible(true);
                fEnabled.setBoolean(tile, enabled);
                tile.markDirty();
                ProbeShared.send(sender, "{\"ok\":true,\"enabled\":" + enabled + "}");
            } catch (ReflectiveOperationException e) {
                ProbeShared.send(sender, "{\"error\":\"reflection failed\",\"msg\":\""
                        + ProbeShared.escapeJson(e.getMessage()) + "\"}");
            }
            return;
        }
        if (args.length >= 5 && "wireless-role-on-network".equalsIgnoreCase(args[0])) {
            int dim = ProbeShared.parseIntOr(args[1], Integer.MIN_VALUE);
            int x = ProbeShared.parseIntOr(args[2], 0);
            int y = ProbeShared.parseIntOr(args[3], 0);
            int z = ProbeShared.parseIntOr(args[4], 0);
            net.minecraft.world.WorldServer world = server.getWorld(dim);
            if (world == null) {
                ProbeShared.send(sender, "{\"error\":\"world not loaded\",\"dim\":" + dim + "}");
                return;
            }
            TileEntity tile = world.getTileEntity(new BlockPos(x, y, z));
            if (!(tile instanceof dev.stannismod.stellurgy.tile.TileWirelessTransceiver)) {
                ProbeShared.send(sender, "{\"error\":\"tile not TileWirelessTransceiver\",\"tile\":\""
                        + (tile == null ? "null" : tile.getClass().getName()) + "\"}");
                return;
            }
            try {
                dev.stannismod.stellurgy.tile.TileWirelessTransceiver t =
                        (dev.stannismod.stellurgy.tile.TileWirelessTransceiver) tile;
                int netId = t.getWirelessNetworkId();
                dev.stannismod.stellurgy.wirelessdata.DataNetwork network =
                        Stellurgy.serverState().wirelessNetworks(world).getNetwork(netId);
                boolean networkExists = network != null;
                BlockPos selfPos = tile.getPos();
                boolean isSource = networkExists && wirelessEndpointMatches(network, "sources", selfPos);
                boolean isSink = networkExists && wirelessEndpointMatches(network, "sinks", selfPos);
                ProbeShared.send(sender, "{\"ok\":true,\"networkID\":" + netId
                        + ",\"networkExists\":" + networkExists
                        + ",\"isSource\":" + isSource
                        + ",\"isSink\":" + isSink + "}");
            } catch (ReflectiveOperationException e) {
                ProbeShared.send(sender, "{\"error\":\"reflection failed\",\"msg\":\""
                        + ProbeShared.escapeJson(e.getMessage()) + "\"}");
            }
            return;
        }
        // Moves a measurement-carrier stack already held in the probe player's inventory (e.g. one
        // just retrieved from a machine dock by `block activate`) into the transceiver's slot 0
        // through the tile's own setInventorySlotContents — the SAME ItemStack instance with its own
        // NBT, never a synthesised copy.
        if (args.length >= 5 && "wireless-move-held-carrier".equalsIgnoreCase(args[0])) {
            int dim = ProbeShared.parseIntOr(args[1], Integer.MIN_VALUE);
            int x = ProbeShared.parseIntOr(args[2], 0);
            int y = ProbeShared.parseIntOr(args[3], 0);
            int z = ProbeShared.parseIntOr(args[4], 0);
            WorldServer moveWorld = server.getWorld(dim);
            if (moveWorld == null) {
                ProbeShared.send(sender, "{\"error\":\"world not loaded\",\"dim\":" + dim + "}");
                return;
            }
            TileEntity tile = moveWorld.getTileEntity(new BlockPos(x, y, z));
            if (!(tile instanceof dev.stannismod.stellurgy.tile.TileWirelessTransceiver)) {
                ProbeShared.send(sender, "{\"error\":\"tile not TileWirelessTransceiver\"}");
                return;
            }
            java.util.List<EntityPlayerMP> connected = server.getPlayerList().getPlayers();
            net.minecraft.entity.player.EntityPlayer carrierHolder = connected.isEmpty()
                    ? net.minecraftforge.common.util.FakePlayerFactory.getMinecraft(moveWorld)
                    : connected.get(0);
            int foundSlot = -1;
            net.minecraft.item.ItemStack moving = net.minecraft.item.ItemStack.EMPTY;
            for (int i = 0; i < carrierHolder.inventory.mainInventory.size(); i++) {
                net.minecraft.item.ItemStack st = carrierHolder.inventory.mainInventory.get(i);
                if (st != null && !st.isEmpty()
                        && st.getItem() instanceof dev.stannismod.stellurgy.item.IMeasurementCarrier) {
                    foundSlot = i;
                    moving = st;
                    break;
                }
            }
            if (foundSlot < 0) {
                ProbeShared.send(sender, "{\"ok\":true,\"moved\":false,\"reason\":\"no carrier in player inventory\"}");
                return;
            }
            dev.stannismod.stellurgy.tile.TileWirelessTransceiver t =
                    (dev.stannismod.stellurgy.tile.TileWirelessTransceiver) tile;
            t.setInventorySlotContents(0, moving);
            boolean accepted = t.getRecordCarrierStack() == moving && !moving.isEmpty();
            if (accepted) {
                carrierHolder.inventory.mainInventory.set(foundSlot, net.minecraft.item.ItemStack.EMPTY);
                carrierHolder.inventory.markDirty();
            }
            ProbeShared.send(sender, "{\"ok\":true,\"moved\":" + accepted
                    + ",\"count\":" + (accepted ? moving.getCount() : 0) + "}");
            return;
        }
        ProbeShared.send(sender, "{\"error\":\"unknown pipe subcommand — try wireless-pair <dim> <x1> <y1> <z1> <x2> <y2> <z2> | wireless-info <dim> <x> <y> <z> | wireless-set-mode <dim> <x> <y> <z> <extract|inject> | wireless-set-enabled <dim> <x> <y> <z> <true|false> | wireless-role-on-network <dim> <x> <y> <z> | wireless-move-held-carrier <dim> <x> <y> <z>\"}");
    }


    /**
     * Invoke the transceiver's private {@code joinNetwork()} so it registers as a
     * source/sink on its current wireless network immediately (rather than on the
     * next server tick). No-op if the method was renamed in a fork.
     */
    private static void forceJoinWirelessNetwork(
            dev.stannismod.stellurgy.tile.TileWirelessTransceiver tile) {
        try {
            java.lang.reflect.Method m = dev.stannismod.stellurgy.tile
                    .TileWirelessTransceiver.class.getDeclaredMethod("joinNetwork");
            m.setAccessible(true);
            m.invoke(tile);
        } catch (ReflectiveOperationException ignored) {
            // joinNetwork renamed/removed — leave registration to the next tick.
        }
    }


    /**
     * True if the DataNetwork's {@code sources}/{@code sinks} endpoint set holds a
     * tile at {@code pos}. The endpoint collections are private with no public
     * accessor, so reach them (and each EndpointRef's {@code tile}) reflectively.
     */
    private static boolean wirelessEndpointMatches(
            dev.stannismod.stellurgy.wirelessdata.DataNetwork network,
            String setFieldName, BlockPos pos) throws ReflectiveOperationException {
        java.lang.reflect.Field setField = dev.stannismod.stellurgy.wirelessdata
                .DataNetwork.class.getDeclaredField(setFieldName);
        setField.setAccessible(true);
        Object set = setField.get(network);
        if (!(set instanceof Iterable)) {
            return false;
        }
        for (Object endpoint : (Iterable<?>) set) {
            if (endpoint == null) {
                continue;
            }
            java.lang.reflect.Field tileField = endpoint.getClass().getDeclaredField("tile");
            tileField.setAccessible(true);
            Object endpointTile = tileField.get(endpoint);
            if (endpointTile instanceof TileEntity && pos.equals(((TileEntity) endpointTile).getPos())) {
                return true;
            }
        }
        return false;
    }

    // Atmosphere probe ---------------------------------------------------


    void handleAtmosphere(MinecraftServer server, ICommandSender sender, String[] args) {
        if (args.length == 1 && "poison-model".equals(args[0])) {
            try {
                Class<?> owner = dev.stannismod.stellurgy.atmosphere.hazard.Poisoning.class;
                java.lang.reflect.Field threshold = owner.getDeclaredField("DOSE_THRESHOLD");
                java.lang.reflect.Field period = owner.getDeclaredField("TICKS_PER_SECOND");
                threshold.setAccessible(true);
                period.setAccessible(true);
                ProbeShared.send(sender, "{\"ok\":true,\"doseThresholdLimitSeconds\":" + threshold.getDouble(null)
                        + ",\"periodTicks\":" + period.getInt(null) + "}");
            } catch (ReflectiveOperationException failure) {
                ProbeShared.send(sender, "{\"error\":\"cannot read native poison model: " + ProbeShared.escapeJson(failure.toString()) + "\"}");
            }
            return;
        }
        if (args.length >= 5 && "get".equalsIgnoreCase(args[0])) {
            int dim = ProbeShared.parseIntOr(args[1], Integer.MIN_VALUE);
            int x = ProbeShared.parseIntOr(args[2], 0);
            int y = ProbeShared.parseIntOr(args[3], 0);
            int z = ProbeShared.parseIntOr(args[4], 0);
            AtmosphereHandler handler = atmosphereOfLoaded(dim);
            Map<String, Object> info = new LinkedHashMap<>();
            info.put("dim", dim);
            info.put("pos", new int[]{x, y, z});
            // Whether the world is loaded at all, asked without loading it: a world that is not loaded has
            // no handler either, and "no handler" alone cannot tell the two apart.
            info.put("worldLoaded", net.minecraftforge.common.DimensionManager.getWorld(dim) != null);
            if (handler == null) {
                // No per-dim handler -> fall back to the planet's default atmosphere.
                DimensionProperties props = DimensionManager.getInstance().getDimensionProperties(dim);
                if (props == null) {
                    ProbeShared.send(sender, "{\"error\":\"dim not registered\",\"dim\":" + dim + "}");
                    return;
                }
                Atmosphere atm = props.getAtmosphere();
                info.put("source", "dimension-default");
                info.put("type", atm.getUnlocalizedName());
                info.put("breathable", atm.isBreathable());
            } else {
                BlockPos pos = new BlockPos(x, y, z);
                Atmosphere atm = handler.getAtmosphereType(pos);
                info.put("source", "block-handler");
                info.put("type", atm.getUnlocalizedName());
                info.put("breathable", atm.isBreathable());
                // What the AIR itself says, beside what its label says. The two are reported
                // separately on purpose: the label carries a hand-assigned combustion flag and the
                // air carries a measurement, and a test about which of them a mechanic obeys can
                // only be written if it can see both.
                info.put("labelCombustible", atm.allowsCombustion());
                info.put("combustible", handler.allowsCombustionAt(pos));
                // The statements production holds true here — what a detector and the readout see,
                // indoors or out — asked of production rather than rebuilt from the fields below.
                List<String> statements = new java.util.ArrayList<>();
                for (dev.stannismod.stellurgy.api.atmosphere.AtmosphereAssertion assertion
                        : dev.stannismod.stellurgy.api.atmosphere.AtmosphereAssertion.values()) {
                    if (dev.stannismod.stellurgy.atmosphere.AtmosphereAssertions.holdsAt(handler, pos, assertion)) {
                        statements.add(assertion.name());
                    }
                }
                info.put("statements", statements);
                dev.stannismod.stellurgy.atmosphere.AirState air = handler.getAirStateAt(pos);
                if (air != null) {
                    info.put("breathableAir", air.isBreathableAir());
                    info.put("toxic", air.isToxic());
                    info.put("corrosionMilli", Math.round(air.corrosionIndex() * 1000.0D));
                    Map<String, Object> gases = new LinkedHashMap<>();
                    for (Map.Entry<dev.stannismod.stellurgy.atmosphere.gas.Gas, Long> entry
                            : air.composition().entrySet()) {
                        gases.put(entry.getKey().name(), entry.getValue());
                    }
                    info.put("gases", gases);
                }
            }
            ProbeShared.send(sender, ProbeShared.jsonMap(info));
            return;
        }
        if (args.length >= 3 && "set-density".equalsIgnoreCase(args[0])) {
            int dim = ProbeShared.parseIntOr(args[1], Integer.MIN_VALUE);
            int density = ProbeShared.parseIntOr(args[2], -1);
            DimensionProperties props = DimensionManager.getInstance().getDimensionProperties(dim);
            if (props == null) {
                ProbeShared.send(sender, "{\"error\":\"dim not registered\",\"dim\":" + dim + "}");
                return;
            }
            int oldDensity = props.getAtmosphereDensity();
            props.setAtmosphereDensity(density);
            ProbeShared.send(sender, "{\"ok\":true,\"dim\":" + dim
                    + ",\"oldDensity\":" + oldDensity
                    + ",\"newDensity\":" + props.getAtmosphereDensity() + "}");
            return;
        }
        if (args.length >= 5 && "detector-output".equalsIgnoreCase(args[0])) {
            int dim = ProbeShared.parseIntOr(args[1], Integer.MIN_VALUE);
            int x = ProbeShared.parseIntOr(args[2], 0);
            int y = ProbeShared.parseIntOr(args[3], 0);
            int z = ProbeShared.parseIntOr(args[4], 0);
            net.minecraft.world.WorldServer world = server.getWorld(dim);
            if (world == null) {
                ProbeShared.send(sender, "{\"error\":\"world not loaded\",\"dim\":" + dim + "}");
                return;
            }
            BlockPos pos = new BlockPos(x, y, z);
            IBlockState state = world.getBlockState(pos);
            boolean isDetector = state.getBlock() instanceof dev.stannismod.stellurgy.block.BlockRedstoneEmitter;
            Map<String, Object> info = new LinkedHashMap<>();
            info.put("isDetector", isDetector);
            info.put("block", state.getBlock().getRegistryName() == null ? "null" : state.getBlock().getRegistryName().toString());
            if (isDetector) {
                boolean powered = state.getValue(dev.stannismod.stellurgy.block.BlockRedstoneEmitter.POWERED);
                info.put("powered", powered);
                info.put("strongPower", state.getBlock().getStrongPower(state, world, pos, net.minecraft.util.EnumFacing.UP));
                TileEntity tile = world.getTileEntity(pos);
                if (tile instanceof dev.stannismod.stellurgy.tile.atmosphere.TileAtmosphereDetector) {
                    try {
                        java.lang.reflect.Field f = dev.stannismod.stellurgy.tile.atmosphere
                                .TileAtmosphereDetector.class.getDeclaredField("assertionToDetect");
                        f.setAccessible(true);
                        Object mode = f.get(tile);
                        info.put("detectorMode", mode == null ? "null" : ((Enum<?>) mode).name());
                    } catch (ReflectiveOperationException ignored) {
                        info.put("detectorMode", "reflect-failed");
                    }
                }
            }
            ProbeShared.send(sender, ProbeShared.jsonMap(info));
            return;
        }
        if ("for-player".equalsIgnoreCase(args[0])) {
            // What the per-entity gate answers for the first connected player, RIGHT NOW: the same
            // call every effect path makes, asked live.
            //
            // It used to reflect into AtmosphereHandler.prevAtmosphere instead. That map existed
            // only to let an edge-triggered sync compare against the previous answer; once the sync
            // became periodic nothing read it, and a probe reading it was measuring an artefact of
            // its own instrument — a value written once a second, on a phase of the player's own
            // ticksExisted, which a poll could catch one send stale.
            java.util.List<net.minecraft.entity.player.EntityPlayerMP> ps =
                    server.getPlayerList().getPlayers();
            if (ps.isEmpty() && probe.fakePlayer != null) {
                ps = java.util.Collections.singletonList(probe.fakePlayer);
            }
            if (ps.isEmpty()) {
                ProbeShared.send(sender, "{\"error\":\"no players connected\"}");
                return;
            }
            net.minecraft.entity.player.EntityPlayerMP player = ps.get(0);
            dev.stannismod.stellurgy.atmosphere.AtmosphereHandler handler =
                    dev.stannismod.stellurgy.atmosphere.AtmosphereHandler
                            .getOxygenHandler(player.world);
            // A player a craft's deck holds has his living update run in the deck's frame, so every
            // effect path asks the gate about the cell at his deck point, in the craft's shipyard.
            // Asked here, outside that update, his position is the world point the frame was undone
            // to, and the gate would answer about the air outside the hull he stands in. So the
            // question is put to the cell the update puts it to: the same floor/ceil/floor rounding
            // the entity form applies to the position the frame installs.
            double[] deckPoint = dev.stannismod.stellurgy.integration.vs.DeckFrameTick.heldDeckPoint(player);
            dev.stannismod.stellurgy.api.atmosphere.Atmosphere atm = handler == null ? null
                    : deckPoint == null ? handler.getAtmosphereType(player)
                    : handler.getAtmosphereType(new net.minecraft.util.math.BlockPos(
                            (int) Math.floor(deckPoint[0]), (int) Math.ceil(deckPoint[1]),
                            (int) Math.floor(deckPoint[2])));
            ProbeShared.send(sender, "{\"ok\":true,\"player\":\"" + ProbeShared.escapeJson(player.getName()) + "\""
                    + ",\"dim\":" + player.world.provider.getDimension()
                    + ",\"deckFrame\":" + (deckPoint != null)
                    + ",\"hasHandler\":" + (handler != null)
                    + ",\"hasAtmosphere\":" + (atm != null)
                    + ",\"atmosphere\":\""
                    + ProbeShared.escapeJson(atm == null ? "" : atm.getUnlocalizedName()) + "\""
                    // The name AND what it means, so a test about whether the player can breathe
                    // where he stands does not have to be written against a label.
                    + ",\"breathable\":" + (atm != null && atm.isBreathable())
                    + "}");
            return;
        }
        if (args.length >= 5 && "detector-force-sample".equalsIgnoreCase(args[0])) {
            // Bypasses TileAtmosphereDetector.update()'s
            // world.getTotalWorldTime() % 10 == 0 gate so headless tests don't
            // depend on the server's total time being a multiple of 10 at the
            // moment the command runs. Runs the same sample loop + setState
            // call as production.
            int dim = ProbeShared.parseIntOr(args[1], Integer.MIN_VALUE);
            int x = ProbeShared.parseIntOr(args[2], 0);
            int y = ProbeShared.parseIntOr(args[3], 0);
            int z = ProbeShared.parseIntOr(args[4], 0);
            net.minecraft.world.WorldServer world = server.getWorld(dim);
            if (world == null) {
                ProbeShared.send(sender, "{\"error\":\"world not loaded\",\"dim\":" + dim + "}");
                return;
            }
            BlockPos pos = new BlockPos(x, y, z);
            IBlockState state = world.getBlockState(pos);
            if (!(state.getBlock() instanceof dev.stannismod.stellurgy.block.BlockRedstoneEmitter)) {
                ProbeShared.send(sender, "{\"error\":\"block not BlockRedstoneEmitter\",\"block\":\""
                        + (state.getBlock().getRegistryName() == null ? "null" : state.getBlock().getRegistryName().toString())
                        + "\"}");
                return;
            }
            TileEntity tile = world.getTileEntity(pos);
            if (!(tile instanceof dev.stannismod.stellurgy.tile.atmosphere.TileAtmosphereDetector)) {
                ProbeShared.send(sender, "{\"error\":\"tile not TileAtmosphereDetector\"}");
                return;
            }
            // Asks the DETECTOR, rather than carrying a second copy of its sampling loop. The copy
            // that used to live here is exactly the kind that survives a refactor by compiling.
            boolean detected = ((dev.stannismod.stellurgy.tile.atmosphere.TileAtmosphereDetector) tile)
                    .statementHolds();
            dev.stannismod.stellurgy.block.BlockRedstoneEmitter emitter =
                    (dev.stannismod.stellurgy.block.BlockRedstoneEmitter) state.getBlock();
            boolean was = emitter.getState(world, state, pos);
            if (was != detected) {
                emitter.setState(world, state, pos, detected);
            }
            ProbeShared.send(sender, "{\"ok\":true,\"detected\":" + detected
                    + ",\"wasPowered\":" + was
                    + ",\"isNowPowered\":" + detected + "}");
            return;
        }
        if (args.length >= 6 && "detector-set-mode".equalsIgnoreCase(args[0])) {
            int dim = ProbeShared.parseIntOr(args[1], Integer.MIN_VALUE);
            int x = ProbeShared.parseIntOr(args[2], 0);
            int y = ProbeShared.parseIntOr(args[3], 0);
            int z = ProbeShared.parseIntOr(args[4], 0);
            String assertionName = args[5];
            net.minecraft.world.WorldServer world = server.getWorld(dim);
            if (world == null) {
                ProbeShared.send(sender, "{\"error\":\"world not loaded\",\"dim\":" + dim + "}");
                return;
            }
            TileEntity tile = world.getTileEntity(new BlockPos(x, y, z));
            if (!(tile instanceof dev.stannismod.stellurgy.tile.atmosphere.TileAtmosphereDetector)) {
                ProbeShared.send(sender, "{\"error\":\"tile not TileAtmosphereDetector\",\"tile\":\""
                        + (tile == null ? "null" : tile.getClass().getName()) + "\"}");
                return;
            }
            // The detector watches a STATEMENT about the air now, not a named atmosphere. Rejecting
            // an unknown one loudly matters more here than anywhere: this reflects straight into the
            // field, so a silent default would leave a test asserting against a detector watching
            // something else entirely.
            dev.stannismod.stellurgy.api.atmosphere.AtmosphereAssertion target = null;
            for (dev.stannismod.stellurgy.api.atmosphere.AtmosphereAssertion candidate
                    : dev.stannismod.stellurgy.api.atmosphere.AtmosphereAssertion.values()) {
                if (candidate.name().equalsIgnoreCase(assertionName)) {
                    target = candidate;
                    break;
                }
            }
            if (target == null) {
                ProbeShared.send(sender, "{\"error\":\"unknown assertion\",\"name\":\""
                        + ProbeShared.escapeJson(assertionName) + "\",\"known\":"
                        + ProbeShared.jsonStringArray(java.util.Arrays.asList(
                        java.util.Arrays.stream(
                                        dev.stannismod.stellurgy.api.atmosphere.AtmosphereAssertion.values())
                                .map(Enum::name).toArray(String[]::new)))
                        + "}");
                return;
            }
            try {
                java.lang.reflect.Field f = dev.stannismod.stellurgy.tile.atmosphere
                        .TileAtmosphereDetector.class.getDeclaredField("assertionToDetect");
                f.setAccessible(true);
                f.set(tile, target);
                tile.markDirty();
                ProbeShared.send(sender, "{\"ok\":true,\"detectorMode\":\"" + ProbeShared.escapeJson(target.name()) + "\"}");
            } catch (ReflectiveOperationException e) {
                ProbeShared.send(sender, "{\"error\":\"reflection failed\",\"msg\":\""
                        + ProbeShared.escapeJson(e.getMessage()) + "\"}");
            }
            return;
        }
        if (args.length >= 5 && "extinguish-at".equalsIgnoreCase(args[0])) {
            // Drives AtmosphereBlob.runEffectOnWorldBlocks's per-block branch
            // (vanilla TORCH -> blockUnlitTorch; torchBlocks-listed block ->
            // dropped as item + cleared to air) for a SINGLE position. Bypasses
            // the blob/flood-fill so tests can verify the conversion logic
            // deterministically without constructing a non-combustion dim.
            int dim = ProbeShared.parseIntOr(args[1], Integer.MIN_VALUE);
            int x = ProbeShared.parseIntOr(args[2], 0);
            int y = ProbeShared.parseIntOr(args[3], 0);
            int z = ProbeShared.parseIntOr(args[4], 0);
            net.minecraft.world.WorldServer world = server.getWorld(dim);
            if (world == null) {
                ProbeShared.send(sender, "{\"error\":\"world not loaded\",\"dim\":" + dim + "}");
                return;
            }
            BlockPos pos = new BlockPos(x, y, z);
            IBlockState state = world.getBlockState(pos);
            net.minecraft.block.Block before = state.getBlock();
            String action = "unchanged";
            if (before == net.minecraft.init.Blocks.TORCH) {
                world.setBlockState(pos, dev.stannismod.stellurgy.api.StellurgyBlocks.blockUnlitTorch
                        .getDefaultState().withProperty(net.minecraft.block.BlockTorch.FACING,
                                state.getValue(net.minecraft.block.BlockTorch.FACING)));
                action = "extinguished";
            } else if (dev.stannismod.stellurgy.api.StellurgyConfiguration.getCurrentConfig().torchBlocks.contains(before)) {
                net.minecraft.entity.item.EntityItem item = new net.minecraft.entity.item.EntityItem(
                        world, x, y, z, new net.minecraft.item.ItemStack(before));
                world.setBlockToAir(pos);
                world.spawnEntity(item);
                action = "dropped";
            }
            IBlockState after = world.getBlockState(pos);
            net.minecraft.util.ResourceLocation beforeRn = before.getRegistryName();
            net.minecraft.util.ResourceLocation afterRn = after.getBlock().getRegistryName();
            ProbeShared.send(sender, "{\"ok\":true,\"action\":\"" + action + "\","
                    + "\"before\":\"" + ProbeShared.escapeJson(beforeRn == null ? "null" : beforeRn.toString()) + "\","
                    + "\"after\":\"" + ProbeShared.escapeJson(afterRn == null ? "null" : afterRn.toString()) + "\"}");
            return;
        }
        if (args.length >= 2 && "torch-block-add".equalsIgnoreCase(args[0])) {
            String blockId = args[1];
            net.minecraft.block.Block block = ProbeShared.resolveBlock(blockId);
            if (block == null) {
                ProbeShared.send(sender, "{\"error\":\"unknown block id\",\"id\":\"" + ProbeShared.escapeJson(blockId) + "\"}");
                return;
            }
            java.util.LinkedList<net.minecraft.block.Block> list =
                    dev.stannismod.stellurgy.api.StellurgyConfiguration.getCurrentConfig().torchBlocks;
            boolean alreadyPresent = list.contains(block);
            if (!alreadyPresent) list.add(block);
            ProbeShared.send(sender, "{\"ok\":true,\"added\":" + (!alreadyPresent)
                    + ",\"size\":" + list.size() + "}");
            return;
        }
        if (args.length >= 1 && "torch-block-clear".equalsIgnoreCase(args[0])) {
            java.util.LinkedList<net.minecraft.block.Block> list =
                    dev.stannismod.stellurgy.api.StellurgyConfiguration.getCurrentConfig().torchBlocks;
            int n = list.size();
            list.clear();
            ProbeShared.send(sender, "{\"ok\":true,\"cleared\":" + n + "}");
            return;
        }
        ProbeShared.send(sender, "{\"error\":\"unknown atmosphere subcommand — try get <dim> <x> <y> <z> | set-density <dim> <value> | detector-output <dim> <x> <y> <z> | detector-set-mode <dim> <x> <y> <z> <assertion> | extinguish-at <dim> <x> <y> <z> | torch-block-add <blockId> | torch-block-clear\"}");
    }

    // Oxygen probe -------------------------------------------------------


    void handleOxygen(MinecraftServer server, ICommandSender sender, String[] args) {
        if (args.length >= 2 && "player".equalsIgnoreCase(args[0])) {
            String name = args[1];
            EntityPlayerMP player = server.getPlayerList().getPlayerByUsername(name);
            if (player == null) {
                ProbeShared.send(sender, "{\"error\":\"player not found\",\"name\":\"" + ProbeShared.escapeJson(name) + "\"}");
                return;
            }
            AtmosphereHandler handler = AtmosphereHandler.getOxygenHandler(player.world);
            Map<String, Object> info = new LinkedHashMap<>();
            info.put("name", name);
            info.put("dim", player.world.provider.getDimension());
            info.put("posX", player.posX);
            info.put("posY", player.posY);
            info.put("posZ", player.posZ);
            if (handler != null) {
                Atmosphere atm = handler.getAtmosphereType(player);
                info.put("atmosphere", atm.getUnlocalizedName());
                info.put("breathable", atm.isBreathable());
                info.put("pressure", handler.getAtmospherePressure(player));
            } else {
                info.put("atmosphere", "no-handler");
            }
            ProbeShared.send(sender, ProbeShared.jsonMap(info));
            return;
        }
        ProbeShared.send(sender, "{\"error\":\"unknown oxygen subcommand — try player <name>\"}");
    }

    // Machine probes -----------------------------------------------------


    /**
     * The atmosphere handler of dimension {@code dim}'s world, or {@code null} when it is not loaded or has none.
     */
    static AtmosphereHandler atmosphereOfLoaded(int dim) {
        WorldServer world = net.minecraftforge.common.DimensionManager.getWorld(dim);
        return world == null ? null : AtmosphereHandler.getOxygenHandler(world);
    }


    /**
     * {@code /stellurgytest subnet info <domain> <dim> <x> <y> <z>} — the network the block at this
     * position belongs to, in whichever domain was named ({@code lifesupport}, {@code shield},
     * {@code heat}).
     *
     * <p>Naming the domain is the point: it is how a test can ask whether two subsystems laid
     * through the same wall stayed apart, which is otherwise only inferable from gas that did or
     * did not move. {@code inNetwork:false} means this position is in no network of that domain —
     * emitted as a value, with the counters at zero beside it, so the reply parses the same either
     * way.
     *
     * <pre>
     * {"ok":true,"domain":"lifesupport","inNetwork":true,"connected":true,"status":5,
     *  "cables":3,"sources":1,"sinks":1,"sourceAvailable":12000,"sinkRequested":2700000,
     *  "cableCapacity":18000,"deliveredFlow":6000,"saturatedCables":1,"members":5,
     *  "heatStored":0,"heatCapacity":0,"heatGeneration":0,"temperatureMilliK":0}
     * </pre>
     *
     * <p>The four heat fields describe a coolant loop's reservoir and are zero in every other
     * domain. A loop does not distribute anything the way the other two do — it is one body at one
     * temperature — so what a heat test reads out of this verb is {@code temperatureMilliK} and the
     * {@code heatStored}/{@code heatCapacity} it came from, rather than {@code deliveredFlow}.
     */
    void handleSubsystemNetwork(MinecraftServer server, ICommandSender sender, String[] args) {
        if (args.length < 3
                || !("info".equalsIgnoreCase(args[0]) || "solve".equalsIgnoreCase(args[0]))) {
            ProbeShared.send(sender, "{\"error\":\"unknown subnet subcommand — try info <domain> <dim> <x> <y> <z>"
                    + " | solve <domain> <dim> <ticks>\"}");
            return;
        }
        String domainName = args[1].toLowerCase(java.util.Locale.ROOT);
        dev.stannismod.stellurgy.subsystem.network.SubsystemNetworkDomain domain;
        // "all" solves EVERY domain once per tick, which is what the game does. Solving one domain
        // N times and then another N times is a different experiment wherever two subsystems feed
        // each other within a tick — a machine hands its waste heat to a coolant loop, and a buffer
        // that only holds a moment's worth loses the rest to the air if nothing collects it in time.
        boolean everyDomain = "all".equals(domainName);
        if (everyDomain) {
            domain = null;
        } else if ("lifesupport".equals(domainName)) {
            domain = dev.stannismod.stellurgy.atmosphere.LifeSupportNetwork.DOMAIN;
        } else if ("shield".equals(domainName)) {
            domain = dev.stannismod.stellurgy.affs.world.shield.ShieldNetworkManager.DOMAIN;
        } else if ("heat".equals(domainName)) {
            domain = dev.stannismod.stellurgy.subsystem.heat.HeatNetwork.DOMAIN;
        } else if ("knowledge".equals(domainName)) {
            domain = dev.stannismod.stellurgy.hyperdrive.KnowledgeNetworkDomain.INSTANCE;
        } else {
            ProbeShared.send(sender, "{\"error\":\"unknown domain\",\"domain\":\"" + ProbeShared.escapeJson(domainName)
                    + "\",\"known\":[\"lifesupport\",\"shield\",\"heat\",\"knowledge\",\"all\"]}");
            return;
        }
        if (everyDomain && !"solve".equalsIgnoreCase(args[0])) {
            ProbeShared.send(sender, "{\"error\":\"'all' names no single network to report on — use it with solve\"}");
            return;
        }
        int dim = ProbeShared.parseIntOr(args[2], Integer.MIN_VALUE);
        net.minecraft.world.WorldServer solveWorld = server.getWorld(dim);
        if (solveWorld == null) {
            ProbeShared.send(sender, "{\"error\":\"world not loaded\",\"dim\":" + dim + "}");
            return;
        }

        // /stellurgytest subnet solve <domain> <dim> <ticks> — run the network's own per-tick work N times.
        //
        // A probe executes ON the server thread, so it holds the tick loop while it runs: waiting on
        // wall-clock does not buy world ticks, and a network solved in a WorldTickEvent is therefore
        // unreachable from a test the way a force-ticked tile is not. Measured before this verb
        // existed: 300 requested ticks of waiting produced FOUR solves. This drives the same public
        // entry point the event handler calls, so it exercises production and not a copy of it.
        if ("solve".equalsIgnoreCase(args[0])) {
            int ticks = args.length >= 4 ? ProbeShared.parseIntOr(args[3], 1) : 1;
            ticks = Math.max(0, Math.min(20000, ticks));
            dev.stannismod.stellurgy.subsystem.network.SubsystemNetworkManager networks =
                    dev.stannismod.stellurgy.subsystem.network.SubsystemNetworkManager.of(solveWorld);
            int domainsSolved = everyDomain ? networks.domains().size() : 1;
            for (int i = 0; i < ticks; i++) {
                if (everyDomain) {
                    for (dev.stannismod.stellurgy.subsystem.network.SubsystemNetworkDomain each
                            : networks.domains()) {
                        networks.tick(each, solveWorld);
                    }
                } else {
                    networks.tick(domain, solveWorld);
                }
            }
            ProbeShared.send(sender, "{\"ok\":true,\"domain\":\"" + ProbeShared.escapeJson(domainName)
                    + "\",\"ticksSolved\":" + ticks + ",\"domainsSolved\":" + domainsSolved + "}");
            return;
        }

        if (args.length < 6) {
            ProbeShared.send(sender, "{\"error\":\"usage: info <domain> <dim> <x> <y> <z>\"}");
            return;
        }
        int x = ProbeShared.parseIntOr(args[3], 0);
        int y = ProbeShared.parseIntOr(args[4], 0);
        int z = ProbeShared.parseIntOr(args[5], 0);
        net.minecraft.world.WorldServer world = solveWorld;
        dev.stannismod.stellurgy.subsystem.network.SubsystemNetworkState state =
                dev.stannismod.stellurgy.subsystem.network.SubsystemNetworkManager
                        .getState(domain, world, new BlockPos(x, y, z));

        StringBuilder out = new StringBuilder("{\"ok\":true");
        out.append(",\"domain\":\"").append(ProbeShared.escapeJson(domainName)).append('"');
        out.append(",\"inNetwork\":").append(state != null);
        out.append(",\"connected\":").append(state != null && state.isConnected());
        out.append(",\"status\":").append(state == null ? 0 : state.getStatus());
        out.append(",\"cables\":").append(state == null ? 0 : state.getCableCount());
        out.append(",\"sources\":").append(state == null ? 0 : state.getSourceCount());
        out.append(",\"sinks\":").append(state == null ? 0 : state.getSinkCount());
        out.append(",\"sourceAvailable\":").append(state == null ? 0 : state.getSourceAvailable());
        out.append(",\"sinkRequested\":").append(state == null ? 0 : state.getSinkRequested());
        out.append(",\"cableCapacity\":").append(state == null ? 0 : state.getCableCapacity());
        out.append(",\"deliveredFlow\":").append(state == null ? 0 : state.getDeliveredFlow());
        out.append(",\"saturatedCables\":").append(state == null ? 0 : state.getSaturatedCables());
        out.append(",\"members\":").append(state == null ? 0 : state.getMemberPositions().size());
        // The thermal reservoir, in every state and never as a dropped key: a loop that is holding
        // nothing and a position that is in no loop are both legitimate answers, and a test that
        // parses one of them must not throw on the other. Temperature is emitted in milli-kelvin
        // because the envelope's numbers are read as integers, and beside the two quantities it was
        // computed from, so a temperature that will not move can be attributed to Q or to C.
        dev.stannismod.stellurgy.subsystem.heat.HeatNetworkState heatState =
                state instanceof dev.stannismod.stellurgy.subsystem.heat.HeatNetworkState
                        ? (dev.stannismod.stellurgy.subsystem.heat.HeatNetworkState) state
                        : null;
        out.append(",\"heatStored\":").append(heatState == null ? 0L : heatState.getStoredHeat());
        out.append(",\"heatCapacity\":").append(heatState == null ? 0L : heatState.getHeatCapacity());
        out.append(",\"heatGeneration\":").append(heatState == null ? 0 : heatState.getGenerationThisTick());
        out.append(",\"temperatureMilliK\":").append(heatState == null
                ? 0L
                : Math.round(heatState.getTemperatureKelvin() * 1000.0D));
        // Rejection, and the two numbers that make the blocked state readable: how many machines on
        // the loop CAN shed heat, and how much working surface they actually have between them. Three
        // exchangers reporting two cells is one obstructed cell, which is a degradation and not a
        // failure — and `heat read` on the cell itself says how far away the obstruction is.
        // `pumpedOut` and `pumpedIn` are the two ends of a chiller, deliberately reported per LOOP: a
        // pump's defect is that the second is not larger than the first by the work it paid.
        out.append(",\"heatRejected\":").append(heatState == null ? 0L : heatState.getRejectedThisTick());
        out.append(",\"exchangers\":").append(heatState == null ? 0 : heatState.getExchangerCount());
        out.append(",\"radiatingCells\":").append(heatState == null ? 0 : heatState.getRadiatingCells());

        out.append(",\"pumpedOut\":").append(heatState == null ? 0L : heatState.getPumpedOutThisTick());
        out.append(",\"delivered\":").append(heatState == null ? 0L : heatState.getDeliveredThisTick());
        out.append(",\"pumpedIn\":").append(heatState == null ? 0L : heatState.getPumpedInThisTick());
        out.append(",\"heatWork\":").append(heatState == null ? 0L : heatState.getWorkThisTick());
        out.append(",\"pumps\":").append(heatState == null ? 0 : heatState.getPumpPositions().size());
        // What the outside is putting into ONE radiating cell, in thousandths of a heat unit per tick,
        // BEFORE any shield. Reported per cell rather than per loop so it can be compared straight
        // against what a cell radiates, and unshielded so that a shielded ship and a ship parked
        // somewhere cold are distinguishable — the shield's effect is `heatRejected` minus this.
        out.append(",\"incidentFluxMilli\":").append(heatState == null
                ? 0L
                : Math.round(heatState.getIncidentFluxPerCell() * 1000.0D));
        // Heat taken out of compartment AIR this tick — the third figure a conservation check across
        // the air/coolant boundary needs, beside `delivered` and `work`, all from one tick.
        out.append(",\"airTaken\":").append(heatState == null ? 0L : heatState.getAirTakenThisTick());
        out.append('}');
        ProbeShared.send(sender, out.toString());
    }

    // Coolant-loop block probe -----------------------------------------


    /**
     * {@code /stellurgytest heat set|read <dim> <x> <y> <z> [amount]} — the energy written down on ONE
     * block of a coolant loop.
     *
     * <p>Deliberately per BLOCK, where {@code subnet info heat} answers per LOOP. That is the split
     * the design makes: a loop is the thing with a temperature, and a block is the thing with a
     * name and therefore the thing that gets saved. A test about persistence has to address the
     * side that persists, and reading the loop would not distinguish "the energy came back from the
     * blocks" from "the loop happened to be re-derived".</p>
     *
     * <p>{@code set} goes through the tile's own {@code setStoredHeat}, which is the same call the
     * per-tick physics makes — the probe supplies a starting state, it does not implement one.</p>
     *
     * <pre>
     * {"ok":true,"isLoopBlock":true,"heatStored":4530,"heatCapacity":20,"isRadiator":true,
     *  "obstruction":0,"radiatingCells":1,"facing":"up","rejected":264}
     * </pre>
     */
    void handleHeat(MinecraftServer server, ICommandSender sender, String[] args) {
        if (args.length >= 5 && "emitter".equalsIgnoreCase(args[0])) {
            handleHeatEmitter(server, sender, args);
            return;
        }
        if (args.length >= 6 && "cycle".equalsIgnoreCase(args[0])) {
            handleHeatCycle(server, sender, args);
            return;
        }
        if (args.length >= 5 && "signature".equalsIgnoreCase(args[0])) {
            handleHeatSignature(server, sender, args);
            return;
        }
        if (args.length >= 5 && "silent".equalsIgnoreCase(args[0])) {
            handleHeatSilent(server, sender, args);
            return;
        }
        if (args.length >= 5 && "dump".equalsIgnoreCase(args[0])) {
            // The emergency dump's own state: what the slug it holds has taken, what it can still
            // take, and whether the port is clear. Reported separately because "charge went to zero"
            // is BOTH "nothing happened" and "it fired", and a test must be able to tell those apart.
            int dim = ProbeShared.parseIntOr(args[1], Integer.MIN_VALUE);
            net.minecraft.world.WorldServer world = server.getWorld(dim);
            if (world == null) {
                ProbeShared.send(sender, "{\"error\":\"world not loaded\",\"dim\":" + dim + "}");
                return;
            }
            BlockPos pos = new BlockPos(ProbeShared.parseIntOr(args[2], 0), ProbeShared.parseIntOr(args[3], 0),
                    ProbeShared.parseIntOr(args[4], 0));
            net.minecraft.tileentity.TileEntity tile = world.getTileEntity(pos);
            if (!(tile instanceof dev.stannismod.stellurgy.tile.heat.TileHeatDump)) {
                ProbeShared.send(sender, "{\"ok\":true,\"isDump\":false,\"charge\":0,\"headroom\":0,"
                        + "\"hasStack\":false,\"obstruction\":0}");
                return;
            }
            dev.stannismod.stellurgy.tile.heat.TileHeatDump dump =
                    (dev.stannismod.stellurgy.tile.heat.TileHeatDump) tile;
            net.minecraft.item.ItemStack held = dump.getStackInSlot(0);
            if (args.length >= 7 && "load".equalsIgnoreCase(args[5])) {
                net.minecraft.item.Item item = net.minecraft.item.Item.getByNameOrId(args[6]);
                if (item == null) {
                    ProbeShared.send(sender, "{\"error\":\"unknown item id\",\"id\":\"" + ProbeShared.escapeJson(args[6]) + "\"}");
                    return;
                }
                dump.setInventorySlotContents(0, new net.minecraft.item.ItemStack(item, 1));
                held = dump.getStackInSlot(0);
            }
            ProbeShared.send(sender, "{\"ok\":true,\"isDump\":true,\"charge\":"
                    + dev.stannismod.stellurgy.tile.heat.TileHeatDump.chargeOf(held)
                    + ",\"headroom\":" + dump.headroom()
                    + ",\"hasStack\":" + (!held.isEmpty())
                    + ",\"obstruction\":" + dump.getObstruction()
                    + ",\"chargedThisTick\":" + dump.getChargedThisTick()
                    + ",\"powered\":" + dump.isPowered()
                    + ",\"request\":" + dump.getSinkRequestPerTick(9999.0D) + "}");
            return;
        }
        if (args.length >= 2 && "item".equalsIgnoreCase(args[0])) {
            // The same question asked of an ITEM rather than a position: an item has no collision
            // boxes, so this is the path that falls back to the shape of the block it would place.
            net.minecraft.item.Item item = net.minecraft.item.Item.getByNameOrId(args[1]);
            int meta = args.length >= 3 ? ProbeShared.parseIntOr(args[2], 0) : 0;
            if (item == null) {
                ProbeShared.send(sender, "{\"error\":\"unknown item id\",\"id\":\"" + ProbeShared.escapeJson(args[1]) + "\"}");
                return;
            }
            net.minecraft.item.ItemStack stack = new net.minecraft.item.ItemStack(item, 1, meta);
            dev.stannismod.stellurgy.subsystem.heat.ThermalMaterial material =
                    dev.stannismod.stellurgy.subsystem.heat.ThermalMaterials.INSTANCE.of(stack);
            long volume = dev.stannismod.stellurgy.subsystem.heat.ThermalMaterials
                    .volumeMillilitres(stack);
            ProbeShared.send(sender, "{\"ok\":true,\"item\":\"" + ProbeShared.escapeJson(args[1])
                    + "\",\"material\":\"" + ProbeShared.escapeJson(material == null ? "" : material.name())
                    + "\",\"volumeMilliLitres\":" + volume
                    + ",\"capacity\":" + dev.stannismod.stellurgy.subsystem.heat.ThermalMaterials
                    .slugCapacity(material, volume) + "}");
            return;
        }
        if (args.length >= 5 && "material".equalsIgnoreCase(args[0])) {
            // What the block at this position IS, thermally: which substance, how much of it, and
            // therefore how much heat it can take. Volume is reported separately from capacity on
            // purpose - a block whose substance is unknown still has a size, and reading one number
            // could not tell "nothing there" from "nobody described this metal".
            int dim = ProbeShared.parseIntOr(args[1], Integer.MIN_VALUE);
            net.minecraft.world.WorldServer world = server.getWorld(dim);
            if (world == null) {
                ProbeShared.send(sender, "{\"error\":\"world not loaded\",\"dim\":" + dim + "}");
                return;
            }
            BlockPos pos = new BlockPos(ProbeShared.parseIntOr(args[2], 0), ProbeShared.parseIntOr(args[3], 0),
                    ProbeShared.parseIntOr(args[4], 0));
            net.minecraft.block.Block block = world.getBlockState(pos).getBlock();
            dev.stannismod.stellurgy.subsystem.heat.ThermalMaterial material =
                    dev.stannismod.stellurgy.subsystem.heat.ThermalMaterials.INSTANCE.of(
                            new net.minecraft.item.ItemStack(block));
            ProbeShared.send(sender, "{\"ok\":true,\"block\":\"" + ProbeShared.escapeJson(String.valueOf(block.getRegistryName()))
                    + "\",\"material\":\"" + ProbeShared.escapeJson(material == null ? "" : material.name())
                    + "\",\"volumeMilliLitres\":"
                    + dev.stannismod.stellurgy.subsystem.heat.ThermalMaterials
                    .volumeMillilitres(world, pos)
                    + ",\"capacity\":"
                    + dev.stannismod.stellurgy.subsystem.heat.ThermalMaterials.INSTANCE
                    .blockCapacity(world, pos)
                    + ",\"ceilingKelvin\":" + (material == null ? 0 : material.ceilingKelvin()) + "}");
            return;
        }
        if (args.length >= 5 && "material".equalsIgnoreCase(args[0])) {
            handleHeatMaterial(server, sender, args);
            return;
        }
        if (args.length < 5
                || !("set".equalsIgnoreCase(args[0]) || "read".equalsIgnoreCase(args[0]))) {
            ProbeShared.send(sender, "{\"error\":\"unknown heat subcommand — try set <dim> <x> <y> <z> <amount>"
                    + " | read <dim> <x> <y> <z> | cycle <dim> <x> <y> <z> <charge> [ticks] | material <dim> <x> <y> <z>\"}");
            return;
        }
        int dim = ProbeShared.parseIntOr(args[1], Integer.MIN_VALUE);
        net.minecraft.world.WorldServer world = server.getWorld(dim);
        if (world == null) {
            ProbeShared.send(sender, "{\"error\":\"world not loaded\",\"dim\":" + dim + "}");
            return;
        }
        BlockPos pos = new BlockPos(ProbeShared.parseIntOr(args[2], 0), ProbeShared.parseIntOr(args[3], 0), ProbeShared.parseIntOr(args[4], 0));
        net.minecraft.tileentity.TileEntity tile = world.getTileEntity(pos);
        // Absence is a VALUE here, with the quantities zero beside it: "there is no loop block at
        // this position" and "the loop block here is holding nothing" are both real answers and a
        // test must be able to parse either without the reply changing shape.
        if (!(tile instanceof dev.stannismod.stellurgy.tile.heat.TileHeatLoopBlock)) {
            ProbeShared.send(sender, "{\"ok\":true,\"isLoopBlock\":false,\"heatStored\":0,\"heatCapacity\":0}");
            return;
        }
        dev.stannismod.stellurgy.tile.heat.TileHeatLoopBlock loopBlock =
                (dev.stannismod.stellurgy.tile.heat.TileHeatLoopBlock) tile;
        if ("set".equalsIgnoreCase(args[0])) {
            if (args.length < 6) {
                ProbeShared.send(sender, "{\"error\":\"usage: set <dim> <x> <y> <z> <amount>\"}");
                return;
            }
            loopBlock.setStoredHeat(ProbeShared.parseLongOr(args[5], 0L));
        }
        // A radiating cell answers two more things, and every loop block answers them so the reply
        // keeps one shape: a plain pipe is simply never obstructed and never sheds anything.
        boolean isRadiator = loopBlock instanceof dev.stannismod.stellurgy.tile.heat.TileHeatRadiator;
        dev.stannismod.stellurgy.tile.heat.TileHeatRadiator radiator = isRadiator
                ? (dev.stannismod.stellurgy.tile.heat.TileHeatRadiator) loopBlock
                : null;
        ProbeShared.send(sender, "{\"ok\":true,\"isLoopBlock\":true,\"heatStored\":" + loopBlock.getStoredHeat()
                + ",\"heatCapacity\":" + loopBlock.getHeatCapacity()
                + ",\"isRadiator\":" + isRadiator
                + ",\"obstruction\":" + (radiator == null ? 0 : radiator.getObstruction())
                + ",\"radiatingCells\":" + (radiator == null ? 0 : radiator.getExchangeCells())
                + ",\"facing\":\"" + (radiator == null ? "none" : radiator.getRadiatingFacing().getName())
                + "\",\"rejected\":" + (radiator == null ? 0L : radiator.getRejectedThisTick()) + "}");
    }


    /**
     * {@code /stellurgytest heat material <dim> <x> <y> <z>} - what the block standing there is worth
     * thermally: which material the table resolved it to, how much SUBSTANCE is actually there, and
     * the capacity those two produce.
     *
     * <p>The volume is the interesting field and it is why this verb exists. It comes off the block's
     * own collision boxes, so a slab answers half a cubic metre and a staircase three quarters, while
     * the block's bounding box would say "one" for both. A test that could only see the capacity could
     * not tell a wrong material from a wrong volume - they multiply.</p>
     *
     * <pre>
     * {"ok":true,"block":"minecraft:iron_block","material":"iron","volumeMilliLitres":1000000,
     *  "capacity":5384,"ceilingKelvin":1811}
     * </pre>
     *
     * <p>{@code material} is the empty string where the table knows nothing about the block, and the
     * capacity is then 0 - absence is a value here, not an error.</p>
     */
    private void handleHeatMaterial(MinecraftServer server, ICommandSender sender, String[] args) {
        int dim = ProbeShared.parseIntOr(args[1], Integer.MIN_VALUE);
        net.minecraft.world.WorldServer world = server.getWorld(dim);
        if (world == null) {
            ProbeShared.send(sender, "{\"error\":\"world not loaded\",\"dim\":" + dim + "}");
            return;
        }
        BlockPos pos = new BlockPos(ProbeShared.parseIntOr(args[2], 0), ProbeShared.parseIntOr(args[3], 0), ProbeShared.parseIntOr(args[4], 0));
        dev.stannismod.stellurgy.subsystem.heat.ThermalMaterial material =
                dev.stannismod.stellurgy.subsystem.heat.ThermalMaterials.INSTANCE.of(
                        new net.minecraft.item.ItemStack(world.getBlockState(pos).getBlock()));
        long volume = dev.stannismod.stellurgy.subsystem.heat.ThermalMaterials
                .volumeMillilitres(world, pos);
        long capacity = dev.stannismod.stellurgy.subsystem.heat.ThermalMaterials.INSTANCE
                .blockCapacity(world, pos);
        ProbeShared.send(sender, "{\"ok\":true,\"material\":\"" + (material == null ? "" : material.name())
                + "\",\"volumeMillilitres\":" + volume
                + ",\"capacity\":" + capacity
                + ",\"ceilingKelvin\":" + (material == null ? 0 : material.ceilingKelvin()) + "}");
    }


    /**
     * {@code /stellurgytest heat cycle <dim> <x> <y> <z> <charge> [ticks]} — charge a whole coolant loop to
     * exactly {@code charge} and advance it, in ONE call.
     *
     * <p>It has to be one call. A probe holds the server thread while it runs, but <b>between</b>
     * calls the world ticks normally, and the heat domain is ticked by the ordinary
     * {@code WorldTickEvent} like everything else — so a test that charged a loop with one command
     * and measured it with the next was measuring whatever was left after some natural ticks had
     * already shed heat. That is not a small error: two loops with different radiating area cool at
     * different rates in the gap, so the very ratio such a test exists to measure is the thing the
     * gap corrupts. Measured 2026-08-17, and it read exactly like a broken area law.</p>
     *
     * <p>Charging is per LOOP, not per block: the queried block takes all of it and every other
     * member is zeroed, so the loop holds the stated number and nothing else. Then the domain's own
     * public tick runs {@code ticks} times — production, not a copy of it.</p>
     *
     * <pre>
     * {"ok":true,"inLoop":true,"charged":8000,"ticks":1,"rejected":79,"heatStored":7921,
     *  "heatCapacity":80,"temperatureMilliK":392012,"exchangers":1,"radiatingCells":1,
     *  "pumpedOut":0,"pumpedIn":0,"work":0,"pumps":0,"incidentFluxMilli":60712}
     * </pre>
     *
     * <p>{@code rejected} is SIGNED. Negative means the cells took heat in rather than shedding it,
     * which is what a radiator under a star does, and a test reading it must not assume otherwise.</p>
     */
    private void handleHeatCycle(MinecraftServer server, ICommandSender sender, String[] args) {
        int dim = ProbeShared.parseIntOr(args[1], Integer.MIN_VALUE);
        net.minecraft.world.WorldServer world = server.getWorld(dim);
        if (world == null) {
            ProbeShared.send(sender, "{\"error\":\"world not loaded\",\"dim\":" + dim + "}");
            return;
        }
        BlockPos pos = new BlockPos(ProbeShared.parseIntOr(args[2], 0), ProbeShared.parseIntOr(args[3], 0), ProbeShared.parseIntOr(args[4], 0));
        long charge = ProbeShared.parseLongOr(args[5], 0L);
        int ticks = args.length >= 7 ? Math.max(0, Math.min(20000, ProbeShared.parseIntOr(args[6], 1))) : 1;

        dev.stannismod.stellurgy.subsystem.network.SubsystemNetworkState raw =
                dev.stannismod.stellurgy.subsystem.network.SubsystemNetworkManager.getState(
                        dev.stannismod.stellurgy.subsystem.heat.HeatNetwork.DOMAIN, world, pos);
        if (!(raw instanceof dev.stannismod.stellurgy.subsystem.heat.HeatNetworkState)) {
            ProbeShared.send(sender, "{\"ok\":true,\"inLoop\":false,\"charged\":0,\"ticks\":0,\"rejected\":0,"
                    + "\"heatStored\":0,\"heatCapacity\":0,\"temperatureMilliK\":0,\"exchangers\":0,"
                    + "\"radiatingCells\":0}");
            return;
        }

        for (BlockPos member : raw.getMemberPositions()) {
            net.minecraft.tileentity.TileEntity tile = world.getTileEntity(member);
            if (tile instanceof dev.stannismod.stellurgy.tile.heat.TileHeatLoopBlock) {
                ((dev.stannismod.stellurgy.tile.heat.TileHeatLoopBlock) tile)
                        .setStoredHeat(member.equals(pos) ? charge : 0L);
            }
        }
        // A BOLTED machine is part of the loop's thermal mass without being a member of its graph
        // (a chiller is a lump of metal in contact with the coolant), so a sweep over members alone
        // leaves it holding whatever it accumulated during the ticks that ran between two probe
        // calls — and the loop then starts at `charge` PLUS that, which is not what this verb says
        // it does. Measured 2026-08-17: a loop charged to 0 reported 10700, of which 4460 was the
        // chiller's own share carried over.
        for (BlockPos pumpPos : ((dev.stannismod.stellurgy.subsystem.heat.HeatNetworkState) raw)
                .getPumpPositions()) {
            net.minecraft.tileentity.TileEntity bolted = world.getTileEntity(pumpPos);
            if (bolted instanceof dev.stannismod.stellurgy.subsystem.heat.IHeatNode) {
                ((dev.stannismod.stellurgy.subsystem.heat.IHeatNode) bolted).setStoredHeat(0L);
            }
        }
        for (int i = 0; i < ticks; i++) {
            dev.stannismod.stellurgy.subsystem.network.SubsystemNetworkManager.of(world).tick(
                    dev.stannismod.stellurgy.subsystem.heat.HeatNetwork.DOMAIN, world);
        }

        dev.stannismod.stellurgy.subsystem.heat.HeatNetworkState after =
                (dev.stannismod.stellurgy.subsystem.heat.HeatNetworkState)
                        dev.stannismod.stellurgy.subsystem.network.SubsystemNetworkManager.getState(
                                dev.stannismod.stellurgy.subsystem.heat.HeatNetwork.DOMAIN, world, pos);
        if (after == null) {
            ProbeShared.send(sender, "{\"ok\":true,\"inLoop\":false,\"charged\":" + charge + ",\"ticks\":" + ticks
                    + ",\"rejected\":0,\"heatStored\":0,\"heatCapacity\":0,\"temperatureMilliK\":0,"
                    + "\"exchangers\":0,\"radiatingCells\":0}");
            return;
        }
        ProbeShared.send(sender, "{\"ok\":true,\"inLoop\":true,\"charged\":" + charge + ",\"ticks\":" + ticks
                + ",\"rejected\":" + after.getRejectedThisTick()
                + ",\"heatStored\":" + after.getStoredHeat()
                + ",\"heatCapacity\":" + after.getHeatCapacity()
                + ",\"sunk\":" + after.getSunkThisTick()
                + ",\"temperatureMilliK\":" + Math.round(after.getTemperatureKelvin() * 1000.0D)
                + ",\"exchangers\":" + after.getExchangerCount()
                + ",\"radiatingCells\":" + after.getRadiatingCells()
                + ",\"pumpedOut\":" + after.getPumpedOutThisTick()
                + ",\"delivered\":" + after.getDeliveredThisTick()
                + ",\"pumpedIn\":" + after.getPumpedInThisTick()
                + ",\"work\":" + after.getWorkThisTick()
                + ",\"pumps\":" + after.getPumpPositions().size()
                + ",\"incidentFluxMilli\":" + Math.round(after.getIncidentFluxPerCell() * 1000.0D)
                + ",\"airTaken\":" + after.getAirTakenThisTick() + "}");
    }


    /**
     * {@code /stellurgytest heat signature <dim> <x> <y> <z> [sensorRange]} — what a passive sensor sees of
     * the whole ship this block belongs to.
     *
     * <p>Both terms are reported separately and neither is derived from the other, because that is
     * the clause: total radiated power drives the range a ship is DETECTED from, radiance drives how
     * well a seeker can LOCK it, and the two are different questions about the same object. A test
     * that could only read one of them could not tell a compact hot array from a large cool one.</p>
     *
     * <p>{@code sensorRange} is the range at which the asking sensor would find the reference ship;
     * the reported range is what THIS signature gives that same sensor. It is an argument rather than
     * a constant because sensor quality belongs to the sensor, not to the thermal model.</p>
     *
     * <pre>
     * {"ok":true,"isBody":true,"loops":2,"radiatingCells":9,"sizeBlocks":214,"hullCellsMilli":214000,
     *  "cabinMilliK":293000,"skinMilliK":102550,"peakMilliK":500000,"radiatedPowerMilli":300000,
     *  "radianceMilli":300000,"detectionRangeMilli":1000000,"referencePowerMilli":19200000,
     *  "silent":false,"radiators":9}
     * </pre>
     */
    /**
     * {@code heat emitter <dim> <x> <y> <z>} — does the machine at this position OFFER a coolant loop
     * the heat its work leaves behind, and how much is it holding right now.
     *
     * <p>The question is about WIRING rather than thermodynamics, and it has to be asked in a world
     * because the capability object is populated by the mod's own load: a unit context has a null
     * `HEAT_EMITTER`, where `hasCapability` answers TRUE by accident and the cast then throws.</p>
     *
     * <pre>{"ok":true,"present":true,"pending":0}</pre>
     */
    private void handleHeatEmitter(MinecraftServer server, ICommandSender sender, String[] args) {
        int dim = ProbeShared.parseIntOr(args[1], Integer.MIN_VALUE);
        net.minecraft.world.WorldServer world = server.getWorld(dim);
        if (world == null) {
            ProbeShared.send(sender, "{\"ok\":false,\"error\":\"world not loaded\",\"dim\":" + dim + "}");
            return;
        }
        BlockPos pos = new BlockPos(Integer.parseInt(args[2]), Integer.parseInt(args[3]),
                Integer.parseInt(args[4]));
        net.minecraft.tileentity.TileEntity tile = world.getTileEntity(pos);
        if (tile == null) {
            ProbeShared.send(sender, "{\"ok\":true,\"present\":false,\"pending\":0,\"tile\":\"none\"}");
            return;
        }
        dev.stannismod.stellurgy.api.capability.IHeatEmitter emitter =
                dev.stannismod.stellurgy.api.capability.CapabilityHeatEmitter.get(tile);
        ProbeShared.send(sender, "{\"ok\":true,\"present\":" + (emitter != null)
                + ",\"pending\":" + (emitter == null ? 0 : emitter.getPendingHeat())
                + ",\"tile\":\"" + tile.getClass().getSimpleName() + "\"}");
    }


    private void handleHeatSignature(MinecraftServer server, ICommandSender sender, String[] args) {
        int dim = ProbeShared.parseIntOr(args[1], Integer.MIN_VALUE);
        net.minecraft.world.WorldServer world = server.getWorld(dim);
        if (world == null) {
            ProbeShared.send(sender, "{\"error\":\"world not loaded\",\"dim\":" + dim + "}");
            return;
        }
        BlockPos pos = new BlockPos(ProbeShared.parseIntOr(args[2], 0), ProbeShared.parseIntOr(args[3], 0), ProbeShared.parseIntOr(args[4], 0));
        double sensorRange = args.length >= 6 ? ProbeShared.parseIntOr(args[5], 2000) : 2000;
        dev.stannismod.stellurgy.subsystem.heat.ThermalBody body =
                dev.stannismod.stellurgy.subsystem.heat.ThermalBody.at(world, pos);
        if (body == null) {
            ProbeShared.send(sender, "{\"ok\":true,\"isBody\":false,\"loops\":0,\"radiatingCells\":0,"
                    + "\"sizeBlocks\":0,\"hullCellsMilli\":0,\"cabinMilliK\":0,\"skinMilliK\":0,"
                    + "\"peakMilliK\":0,\"radiatedPowerMilli\":0,\"radianceMilli\":0,"
                    + "\"detectionRangeMilli\":0,\"silent\":false,\"radiators\":0}");
            return;
        }
        dev.stannismod.stellurgy.subsystem.heat.ThermalSignature signature = body.signature();
        int cells = 0;
        for (dev.stannismod.stellurgy.subsystem.heat.HeatNetworkState loop : body.loops()) {
            cells += loop.getRadiatingCells();
        }
        ProbeShared.send(sender, "{\"ok\":true,\"isBody\":true,\"loops\":" + body.loops().size()
                + ",\"radiatingCells\":" + cells
                + ",\"sizeBlocks\":" + body.sizeBlocks()
                + ",\"hullCellsMilli\":" + Math.round(body.hullCells() * 1000.0D)
                + ",\"cabinMilliK\":" + Math.round(body.cabinKelvin() * 1000.0D)
                + ",\"skinMilliK\":" + Math.round(body.skinKelvin() * 1000.0D)
                + ",\"peakMilliK\":" + Math.round(signature.peakKelvin() * 1000.0D)
                + ",\"radiatedPowerMilli\":" + Math.round(signature.radiatedPower() * 1000.0D)
                + ",\"radianceMilli\":" + Math.round(signature.radiance() * 1000.0D)
                + ",\"detectionRangeMilli\":"
                + Math.round(signature.detectionRangeBlocks(sensorRange) * 1000.0D)
                + ",\"referencePowerMilli\":"
                + Math.round(dev.stannismod.stellurgy.subsystem.heat.ThermalSignature
                .referencePower() * 1000.0D)
                + ",\"silent\":" + body.isRunningSilent()
                + ",\"radiators\":" + body.radiators().size() + "}");
    }


    /**
     * {@code /stellurgytest heat silent <dim> <x> <y> <z> <on|off>} — shut every sink on this ship, or open
     * them again.
     *
     * <p>Ship-wide and in one call, because that is what the control is: a pilot decides to go dark,
     * not to shut cell 34. The verb exists because the station that will carry that control is not
     * built yet and the MECHANIC is — a test may not wait on a GUI to pin what closing the sinks
     * does.</p>
     *
     * <pre>
     * {"ok":true,"isBody":true,"changed":9,"silent":true,"radiators":9}
     * </pre>
     */
    private void handleHeatSilent(MinecraftServer server, ICommandSender sender, String[] args) {
        int dim = ProbeShared.parseIntOr(args[1], Integer.MIN_VALUE);
        net.minecraft.world.WorldServer world = server.getWorld(dim);
        if (world == null) {
            ProbeShared.send(sender, "{\"error\":\"world not loaded\",\"dim\":" + dim + "}");
            return;
        }
        BlockPos pos = new BlockPos(ProbeShared.parseIntOr(args[2], 0), ProbeShared.parseIntOr(args[3], 0), ProbeShared.parseIntOr(args[4], 0));
        boolean closed = args.length < 6 || "on".equalsIgnoreCase(args[5])
                || "true".equalsIgnoreCase(args[5]);
        dev.stannismod.stellurgy.subsystem.heat.ThermalBody body =
                dev.stannismod.stellurgy.subsystem.heat.ThermalBody.at(world, pos);
        if (body == null) {
            ProbeShared.send(sender, "{\"ok\":true,\"isBody\":false,\"changed\":0,\"silent\":false,\"radiators\":0}");
            return;
        }
        int changed = body.setSinksClosed(closed);
        ProbeShared.send(sender, "{\"ok\":true,\"isBody\":true,\"changed\":" + changed
                + ",\"silent\":" + body.isRunningSilent()
                + ",\"radiators\":" + body.radiators().size() + "}");
    }

    // Gas separator state probe ---------------------------------------


    /**
     * {@code /stellurgytest separator info <dim> <x> <y> <z>} — the gas separator's direction, its tank
     * and the air cell it has resolved.
     *
     * <p>The direction matters to a test as a PREMISE: a combine-path assertion that fails
     * without it cannot say whether the machine refused to act or was never flipped in the first
     * place. {@code hasServedCell} is the same distinction one step further down — a machine
     * walled in by solid blocks and a machine whose governor is holding the line both move no gas.
     *
     * <pre>
     * {
     *   "ok": true,
     *   "isSeparator": true,
     *   "combining": true|false,       // false = split (room to tank), true = combine (tank to room)
     *   "hasServedCell": true|false,
     *   "servedCell": [x,y,z],         // all zeroes when hasServedCell is false
     *   "tankFluid": "oxygen"|"none",
     *   "tankAmount": &lt;int&gt;,
     *   "tankCapacity": &lt;int&gt;,
     *   "energyStored": &lt;int&gt;
     * }
     * </pre>
     */
    void handleSeparator(MinecraftServer server, ICommandSender sender, String[] args) {
        if (args.length < 5 || !"info".equalsIgnoreCase(args[0])) {
            ProbeShared.send(sender, "{\"error\":\"unknown separator subcommand — try info <dim> <x> <y> <z>\"}");
            return;
        }
        int dim = ProbeShared.parseIntOr(args[1], Integer.MIN_VALUE);
        int x = ProbeShared.parseIntOr(args[2], 0);
        int y = ProbeShared.parseIntOr(args[3], 0);
        int z = ProbeShared.parseIntOr(args[4], 0);
        net.minecraft.world.WorldServer world = server.getWorld(dim);
        if (world == null) {
            ProbeShared.send(sender, "{\"error\":\"world not loaded\",\"dim\":" + dim + "}");
            return;
        }
        TileEntity tile = world.getTileEntity(new BlockPos(x, y, z));
        if (!(tile instanceof dev.stannismod.stellurgy.tile.atmosphere.TileGasSeparator)) {
            ProbeShared.send(sender, "{\"error\":\"not a TileGasSeparator\",\"tile\":\""
                    + (tile == null ? "null" : tile.getClass().getName()) + "\"}");
            return;
        }
        dev.stannismod.stellurgy.tile.atmosphere.TileGasSeparator separator =
                (dev.stannismod.stellurgy.tile.atmosphere.TileGasSeparator) tile;

        BlockPos served = separator.findServedCell();
        boolean hasServed = served != null;
        BlockPos reported = hasServed ? served : BlockPos.ORIGIN;

        // Tank. Reported as "none" with a zero amount rather than a dropped field, so an empty
        // tank parses the same way a full one does.
        String tankFluid = "none";
        int tankAmount = 0, tankCapacity = 0;
        net.minecraftforge.fluids.capability.IFluidHandler fluidH = ProbeShared.findFluidHandler(tile);
        if (fluidH != null) {
            for (net.minecraftforge.fluids.capability.IFluidTankProperties p : fluidH.getTankProperties()) {
                tankCapacity += p.getCapacity();
                if (p.getContents() != null) {
                    tankAmount += p.getContents().amount;
                    tankFluid = p.getContents().getFluid().getName();
                }
            }
        }

        int energyStored = 0;
        net.minecraftforge.energy.IEnergyStorage es = null;
        for (net.minecraft.util.EnumFacing dir : net.minecraft.util.EnumFacing.values()) {
            if (tile.hasCapability(net.minecraftforge.energy.CapabilityEnergy.ENERGY, dir)) {
                es = tile.getCapability(net.minecraftforge.energy.CapabilityEnergy.ENERGY, dir);
                break;
            }
        }
        if (es == null && tile.hasCapability(net.minecraftforge.energy.CapabilityEnergy.ENERGY, null)) {
            es = tile.getCapability(net.minecraftforge.energy.CapabilityEnergy.ENERGY, null);
        }
        if (es != null) energyStored = es.getEnergyStored();

        ProbeShared.send(sender, "{\"ok\":true,\"isSeparator\":true"
                + ",\"combining\":" + separator.isCombining()
                + ",\"hasServedCell\":" + hasServed
                + ",\"servedCell\":[" + reported.getX() + "," + reported.getY() + ","
                + reported.getZ() + "]"
                + ",\"tankFluid\":\"" + ProbeShared.escapeJson(tankFluid) + "\""
                + ",\"tankAmount\":" + tankAmount
                + ",\"tankCapacity\":" + tankCapacity
                + ",\"energyStored\":" + energyStored + "}");
    }

    // Oxygen vent state probe -----------------------------------------


    /**
     * {@code /stellurgytest vent info <dim> <x> <y> <z>} — a zone port's seal state, zone size, and
     * the atmosphere its zone publishes; the port is an oxygen vent or a ventilation port.
     * <p>
     * Returns:
     * <pre>
     * {
     *   "isVent": true,                // the block anchors a zone (either kind)
     *   "isSealed": true|false,        // IZonePort.isSealed()
     *   "blobSize": &lt;int&gt;,             // AtmosphereHandler.getBlobSize(vent)
     *   "blobAtmosphere": "...",       // current AreaBlob atmosphere unlocalized name
     *   "airN2": &lt;long&gt;,              // zone gas partial pressures, BILLIONTHS of an atm;
     *   "airO2": &lt;long&gt;,              //   -1 means the position is in no zone at all
     *   "airCO2": &lt;long&gt;,
     *   "airPressure": &lt;int&gt;,          // their sum in hundredths of an atm (100 = 1.00 atm)
     *   "airTempMilliK": &lt;int&gt;,        // the zone air's temperature, thousandths of a kelvin
     *   "airHeatCapacity": &lt;long&gt;,     // heat units per kelvin: pressure x volume, the mixing weight
     *   "hasFluid": true|false,        // vent only: TileOxygenVent.hasFluid()
     *   "fluidAmount": &lt;int&gt;,          // vent only: tank contents
     *   "powered": true|false,         // port only: its network paid its running cost
     *   "energyStored": &lt;int&gt;
     * }
     * </pre>
     */
    void handleVent(MinecraftServer server, ICommandSender sender, String[] args) {
        // /stellurgytest vent setair <dim> <x> <y> <z> <n2> <o2> <co2> [milliK] — overwrite the gas
        // contents of the zone containing this position, and optionally its TEMPERATURE. Nothing in
        // production can put a chosen amount of CO2 into a room short of parking crew in it for
        // minutes, so a test that wants to drive the regeneration path needs this the same way it
        // needs `energy inject`. The temperature is optional and defaults to ambient: a mixing test
        // has to be able to arrange two zones that genuinely differ, and no production path sets a
        // compartment's temperature directly.
        if (args.length >= 8 && ("setair".equalsIgnoreCase(args[0]) || "setair-input".equalsIgnoreCase(args[0]))) {
            int dim = ProbeShared.parseIntOr(args[1], Integer.MIN_VALUE);
            int x = ProbeShared.parseIntOr(args[2], 0);
            int y = ProbeShared.parseIntOr(args[3], 0);
            int z = ProbeShared.parseIntOr(args[4], 0);
            // The composition's own unit — nano-atmospheres — not the millionths a config file is
            // written in. A probe reports what the state holds and must be able to write the same
            // thing back, and a gas giant's partial pressures do not fit an int.
            long n2 = ProbeShared.parseLongOr(args[5], 0L);
            long o2 = ProbeShared.parseLongOr(args[6], 0L);
            long co2 = ProbeShared.parseLongOr(args[7], 0L);
            net.minecraft.world.WorldServer world = server.getWorld(dim);
            if (world == null) {
                ProbeShared.send(sender, "{\"error\":\"world not loaded\",\"dim\":" + dim + "}");
                return;
            }
            TileEntity tile = world.getTileEntity(new BlockPos(x, y, z));
            if (!(tile instanceof dev.stannismod.stellurgy.tile.atmosphere.IZonePort)) {
                ProbeShared.send(sender, "{\"error\":\"not a zone port (oxygen vent or ventilation port)\"}");
                return;
            }
            dev.stannismod.stellurgy.atmosphere.AtmosphereHandler handler = atmosphereOfLoaded(dim);
            if (handler == null) {
                ProbeShared.send(sender, "{\"error\":\"no atmosphere handler for dim\"}");
                return;
            }
            dev.stannismod.stellurgy.atmosphere.AirState written =
                    args.length >= 9 && args[8].indexOf('=') < 0
                            ? new dev.stannismod.stellurgy.atmosphere.AirState(n2, o2, co2,
                            ProbeShared.parseIntOr(args[8], 0))
                            : new dev.stannismod.stellurgy.atmosphere.AirState(n2, o2, co2);
            // Any further argument of the form <gas>=<amount> puts that SUBSTANCE in the room. The
            // three named gases cover what life support moves around; a poison or an acid is a gas
            // like any other to the model, and nothing in production can put one in a room on demand.
            for (int i = 8; i < args.length; i++) {
                int split = args[i].indexOf('=');
                if (split <= 0) {
                    continue;
                }
                dev.stannismod.stellurgy.atmosphere.gas.Gas gas =
                        dev.stannismod.stellurgy.atmosphere.gas.GasRegistry
                                .byName(args[i].substring(0, split));
                if (gas == null) {
                    ProbeShared.send(sender, "{\"error\":\"unknown gas\",\"name\":\""
                            + ProbeShared.escapeJson(args[i].substring(0, split)) + "\"}");
                    return;
                }
                written.add(gas, ProbeShared.parseLongOr(args[i].substring(split + 1), 0L),
                        written.getTemperatureKelvin());
            }
            boolean ok = handler.setAirState(
                    (dev.stannismod.stellurgy.api.util.IBlobHandler) tile, written);
            // Input-only staging leaves the published label to the native lifecycle. A classifier
            // scenario must not receive its subject's answer from its own fixture command.
            if (ok && "setair".equalsIgnoreCase(args[0]))
                handler.refreshDerivedAtmosphereAt(new BlockPos(x, y + 1, z));
            ProbeShared.send(sender, "{\"ok\":" + ok + "}");
            return;
        }

        // /stellurgytest vent priority <dim> <x> <y> <z> <value> — set a zone's ventilation priority
        // through the SERVER half of the production path: the same useNetworkData branch the GUI
        // button's packet lands in, clamp included. The button itself is a client concern; this
        // drives what the server does when it arrives.
        if (args.length >= 5 && "priority".equalsIgnoreCase(args[0])) {
            int dim = ProbeShared.parseIntOr(args[1], Integer.MIN_VALUE);
            int x = ProbeShared.parseIntOr(args[2], 0);
            int y = ProbeShared.parseIntOr(args[3], 0);
            int z = ProbeShared.parseIntOr(args[4], 0);
            // With no value this READS instead of writing — a restart test needs to ask what
            // survived without first overwriting it.
            boolean write = args.length >= 6;
            int value = write ? ProbeShared.parseIntOr(args[5], 0) : 0;
            net.minecraft.world.WorldServer world = server.getWorld(dim);
            if (world == null) {
                ProbeShared.send(sender, "{\"error\":\"world not loaded\",\"dim\":" + dim + "}");
                return;
            }
            TileEntity tile = world.getTileEntity(new BlockPos(x, y, z));
            if (!(tile instanceof dev.stannismod.stellurgy.tile.atmosphere.TileVentilationPort)) {
                ProbeShared.send(sender, "{\"error\":\"not a TileVentilationPort\"}");
                return;
            }
            dev.stannismod.stellurgy.tile.atmosphere.TileVentilationPort vent =
                    (dev.stannismod.stellurgy.tile.atmosphere.TileVentilationPort) tile;
            if (write) {
                net.minecraft.nbt.NBTTagCompound payload = new net.minecraft.nbt.NBTTagCompound();
                payload.setInteger("zonePriority", value);
                vent.useNetworkData(null, net.minecraftforge.fml.relauncher.Side.SERVER, (byte) 4, payload);
            }
            ProbeShared.send(sender, "{\"ok\":true,\"wrote\":" + write
                    + ",\"priority\":" + vent.getZonePriority() + "}");
            return;
        }

        // /stellurgytest vent reseal <dim> <x> <y> <z> — force a one-shot
        // /stellurgytest vent reseal <dim> <x> <y> <z> — force a one-shot
        // addBlock(handler, pos) on a vent's blob. Production runs the same
        // call inside performFunction every 100 world-time ticks, but
        // force-tick doesn't advance world time, so tests need an explicit
        // probe to drive the seal cycle.
        if (args.length >= 4 && "reseal".equalsIgnoreCase(args[0])) {
            int dim = ProbeShared.parseIntOr(args[1], Integer.MIN_VALUE);
            int x = ProbeShared.parseIntOr(args[2], 0);
            int y = ProbeShared.parseIntOr(args[3], 0);
            int z = args.length >= 5 ? ProbeShared.parseIntOr(args[4], 0) : 0;
            net.minecraft.world.WorldServer world = server.getWorld(dim);
            if (world == null) {
                ProbeShared.send(sender, "{\"error\":\"world not loaded\",\"dim\":" + dim + "}");
                return;
            }
            TileEntity tile = world.getTileEntity(new BlockPos(x, y, z));
            if (!(tile instanceof dev.stannismod.stellurgy.tile.atmosphere.IZonePort)) {
                ProbeShared.send(sender, "{\"error\":\"not a zone port (oxygen vent or ventilation port)\"}");
                return;
            }
            dev.stannismod.stellurgy.tile.atmosphere.IZonePort vent =
                    (dev.stannismod.stellurgy.tile.atmosphere.IZonePort) tile;
            AtmosphereHandler handler = atmosphereOfLoaded(dim);
            if (handler == null) {
                ProbeShared.send(sender, "{\"error\":\"no atmosphere handler for dim\"}");
                return;
            }
            // The zone is registered on the block's own first tick; a reseal before it is a test
            // that has not ticked its block, and saying so beats registering it from here.
            if (handler.getAirState(vent) == null) {
                ProbeShared.send(sender, "{\"error\":\"zone not registered — tick the block first\"}");
                return;
            }

            // A vent's canFormBlob() returns isTurnedOn(); its default redstone state is ON, which
            // runs it only on a redstone signal — useless for headless tests. Force state to OFF
            // (the "always running, suppressed by redstone" mode in production). A port has no
            // redstone control.
            if (tile instanceof dev.stannismod.stellurgy.tile.atmosphere.TileOxygenVent) {
                try {
                    java.lang.reflect.Field stateF = dev.stannismod.stellurgy.tile.atmosphere
                            .TileOxygenVent.class.getDeclaredField("state");
                    stateF.setAccessible(true);
                    stateF.set(tile, dev.stannismod.stellurgy.libvulpes.util.ZUtils.RedstoneState.OFF);
                } catch (ReflectiveOperationException ignore) {
                    // Not fatal — the check will simply not seal, and the reply says sealed=false.
                }
            }
            // The flood fill is a no-op when its seed is already in the graph (production re-checks
            // a seal only once the zone is empty). Clear it first so the fill measures the world as
            // it stands — critical for "wall just got broken, recheck seal" assertions.
            handler.clearBlob(vent);

            // The block's own seal check. The fill runs ASYNC when atmosphereHandleBitMask&1==1
            // (default 3), so the first check schedules it and answers "not yet"; wait up to 2 s for
            // the worker, then check again for the answer.
            vent.checkSealNow();
            long deadline = System.currentTimeMillis() + 2000L;
            while (System.currentTimeMillis() < deadline) {
                try {
                    java.lang.reflect.Field execF = dev.stannismod.stellurgy.util.AtmosphereBlob
                            .class.getDeclaredField("executing");
                    execF.setAccessible(true);
                    Object blob = null;
                    try {
                        java.lang.reflect.Field blobsF =
                                AtmosphereHandler
                                        .class.getDeclaredField("blobs");
                        blobsF.setAccessible(true);
                        @SuppressWarnings("unchecked")
                        java.util.HashMap<Object, Object> blobs =
                                (java.util.HashMap<Object, Object>) blobsF.get(handler);
                        blob = blobs.get(vent);
                    } catch (Exception ignore) {
                    }
                    if (blob != null && !execF.getBoolean(blob)) break;
                } catch (Exception ignore) {
                    break;
                }
                try {
                    Thread.sleep(10);
                } catch (InterruptedException ie) {
                    Thread.currentThread().interrupt();
                    break;
                }
            }
            boolean newlySealed = vent.checkSealNow();
            int finalBlobSize = handler.getBlobSize(vent);
            ProbeShared.send(sender, "{\"ok\":true,\"sealed\":" + newlySealed
                    + ",\"blobSize\":" + finalBlobSize + "}");
            return;
        }
        if (args.length < 4 || !"info".equalsIgnoreCase(args[0])) {
            ProbeShared.send(sender, "{\"error\":\"unknown vent subcommand — try info <dim> <x> <y> <z> | reseal <dim> <x> <y> <z>\"}");
            return;
        }
        int dim = ProbeShared.parseIntOr(args[1], Integer.MIN_VALUE);
        int x = ProbeShared.parseIntOr(args[2], 0);
        int y = ProbeShared.parseIntOr(args[3], 0);
        int z = args.length >= 5 ? ProbeShared.parseIntOr(args[4], 0) : 0;
        net.minecraft.world.WorldServer world = server.getWorld(dim);
        if (world == null) {
            ProbeShared.send(sender, "{\"error\":\"world not loaded\",\"dim\":" + dim + "}");
            return;
        }
        TileEntity tile = world.getTileEntity(new BlockPos(x, y, z));
        if (!(tile instanceof dev.stannismod.stellurgy.tile.atmosphere.IZonePort)) {
            ProbeShared.send(sender, "{\"isVent\":false,\"tile\":\""
                    + (tile == null ? "null" : tile.getClass().getName()) + "\"}");
            return;
        }
        dev.stannismod.stellurgy.tile.atmosphere.IZonePort vent =
                (dev.stannismod.stellurgy.tile.atmosphere.IZonePort) tile;
        boolean isSealed = vent.isSealed();

        AtmosphereHandler handler = atmosphereOfLoaded(dim);
        // Blob lookup throws NPE if the vent hasn't yet had performFunction
        // called once (which is what registers the blob). Guard for that.
        int blobSize;
        if (handler == null) {
            blobSize = -1;
        } else {
            try {
                blobSize = handler.getBlobSize(vent);
            } catch (NullPointerException notRegisteredYet) {
                blobSize = -2; // sentinel: blob not registered
            }
        }
        String blobAtm = "no-handler";
        if (handler != null) {
            dev.stannismod.stellurgy.api.atmosphere.Atmosphere atm =
                    handler.getAtmosphereType(new BlockPos(x, y + 1, z));
            blobAtm = atm == null ? "null" : atm.getUnlocalizedName();
        }

        // Gas contents of the zone this vent anchors. Reported as -1 where the position is in no
        // zone at all, so a caller can tell "no zone" from "a zone holding nothing".
        long airN2 = -1L, airO2 = -1L, airCo2 = -1L;
        int airPressure = -1, airTempMilliK = -1;
        long airHeatCapacity = -1L;
        // "zone" when the position is in a live zone, "none" otherwise. This field describes the
        // POSITION fields below and nothing else: -1 has meant "in no zone" since INV-ATM-19 was
        // pinned, and a probe may not quietly widen what an existing field answers. The vent's own
        // held gases are reported SEPARATELY (ventAir*), because a vent holding air is not the same
        // claim as a position being in a zone — a blob starts out earth-like whether or not it has
        // ever sealed.
        String airSource = "none";
        java.util.Map<String, Long> airGasPartialPressureUnits = new java.util.LinkedHashMap<>();
        if (handler != null) {
            dev.stannismod.stellurgy.atmosphere.AirState air =
                    handler.getAirStateAt(new BlockPos(x, y + 1, z));
            if (air != null) {
                airSource = "zone";
                for (dev.stannismod.stellurgy.atmosphere.gas.Gas gas : dev.stannismod.stellurgy.atmosphere.gas.GasRegistry.all()) {
                    airGasPartialPressureUnits.put(gas.name(), air.partialPressure(gas));
                }
            }
            if (air != null) {
                airN2 = air.getNitrogen();
                airO2 = air.getOxygen();
                airCo2 = air.getCarbonDioxide();
                airPressure = air.getPressureCentiAtm();
                airTempMilliK = air.getTemperatureMilliK();
                // The zone's own volume decides its capacity, so the readout has to ask the handler
                // for it rather than report a figure per block that no test could compare.
                airHeatCapacity = air.getHeatCapacity(handler.getBlobSizeAt(new BlockPos(x, y + 1, z)));
            }
        }

        // Tank contents.
        net.minecraftforge.fluids.capability.IFluidHandler fluidH = ProbeShared.findFluidHandler(tile);
        int fluidAmount = 0;
        if (fluidH != null) {
            for (net.minecraftforge.fluids.capability.IFluidTankProperties p : fluidH.getTankProperties()) {
                if (p.getContents() != null) fluidAmount += p.getContents().amount;
            }
        }

        // Energy.
        int energyStored = 0;
        net.minecraftforge.energy.IEnergyStorage es = null;
        for (net.minecraft.util.EnumFacing dir : net.minecraft.util.EnumFacing.values()) {
            if (tile.hasCapability(net.minecraftforge.energy.CapabilityEnergy.ENERGY, dir)) {
                es = tile.getCapability(net.minecraftforge.energy.CapabilityEnergy.ENERGY, dir);
                break;
            }
        }
        if (es == null && tile.hasCapability(net.minecraftforge.energy.CapabilityEnergy.ENERGY, null)) {
            es = tile.getCapability(net.minecraftforge.energy.CapabilityEnergy.ENERGY, null);
        }
        if (es != null) energyStored = es.getEnergyStored();

        StringBuilder out = new StringBuilder("{");
        out.append("\"isVent\":true");
        out.append(",\"isSealed\":").append(isSealed);
        out.append(",\"blobSize\":").append(blobSize);
        out.append(",\"blobAtmosphere\":\"").append(ProbeShared.escapeJson(blobAtm)).append('"');
        out.append(",\"airN2\":").append(airN2);
        out.append(",\"airO2\":").append(airO2);
        out.append(",\"airCO2\":").append(airCo2);
        out.append(",\"airPressure\":").append(airPressure);
        out.append(",\"airSource\":\"").append(airSource).append('"');
        out.append(",\"airGasPartialPressureUnits\":").append(new com.google.gson.Gson().toJson(airGasPartialPressureUnits));
        // Air as a RESERVOIR: what it is at, and how much it takes to move it. The capacity is the
        // half a mixing test needs, because two zones at the same pressure and different volumes mix
        // by their capacities and would otherwise look like they should meet in the middle.
        // The price the vent asks of its store per tick right now — the fan plus each scrubber that
        // absorbed at its last scrub. -1 for a port that is not an oxygen vent.
        out.append(",\"powerPerOperation\":").append(tile instanceof dev.stannismod.stellurgy.tile.atmosphere.TileOxygenVent
                ? ((dev.stannismod.stellurgy.tile.atmosphere.TileOxygenVent) tile).getPowerPerOperation() : -1);
        out.append(",\"airTempMilliK\":").append(airTempMilliK);
        out.append(",\"airHeatCapacity\":").append(airHeatCapacity);
        // The gases this VENT holds, independent of whether its position resolves to a zone. While
        // a breached room is losing its air the graph is already empty, so the position fields
        // above say -1 and only these can see the loss happening. Zeros once it is vacuum, which is
        // a state and not an absence; ventHasAir separates "no air left" from "no state at all".
        long ventN2 = 0L, ventO2 = 0L, ventCo2 = 0L;
        int ventPressure = 0;
        boolean ventHasAir = false;
        if (handler != null) {
            dev.stannismod.stellurgy.atmosphere.AirState held = handler.getAirState(vent);
            if (held != null) {
                ventHasAir = true;
                ventN2 = held.getNitrogen();
                ventO2 = held.getOxygen();
                ventCo2 = held.getCarbonDioxide();
                ventPressure = held.getPressureCentiAtm();
            }
        }
        out.append(",\"ventHasAir\":").append(ventHasAir);
        out.append(",\"ventAirN2\":").append(ventN2);
        out.append(",\"ventAirO2\":").append(ventO2);
        out.append(",\"ventAirCO2\":").append(ventCo2);
        out.append(",\"ventAirPressure\":").append(ventPressure);
        // A port has no tank, so it reports no tank fields rather than a tank that is empty; it
        // reports whether its network paid its running cost instead.
        if (tile instanceof dev.stannismod.stellurgy.tile.atmosphere.TileOxygenVent) {
            out.append(",\"hasFluid\":").append(
                    ((dev.stannismod.stellurgy.tile.atmosphere.TileOxygenVent) tile).hasFluid());
            out.append(",\"fluidAmount\":").append(fluidAmount);
        }
        if (tile instanceof dev.stannismod.stellurgy.tile.atmosphere.TileVentilationPort) {
            out.append(",\"powered\":").append(
                    ((dev.stannismod.stellurgy.tile.atmosphere.TileVentilationPort) tile).isPowered());
        }
        out.append(",\"energyStored\":").append(energyStored);
        out.append('}');
        ProbeShared.send(sender, out.toString());
    }

    // Beacon location probe -------------------------------------------


    /**
     * {@code /stellurgytest beacon list <dim>} — returns the dim's registered beacon
     * locations. Beacons add themselves to
     * {@code DimensionProperties.beaconLocations} when their multiblock is
     * enabled (via {@code TileBeacon.setMachineEnabled(true)}).
     */
    void handleBeacon(MinecraftServer server, ICommandSender sender, String[] args) {
        if (args.length < 2 || !"list".equalsIgnoreCase(args[0])) {
            ProbeShared.send(sender, "{\"error\":\"unknown beacon subcommand — try list <dim>\"}");
            return;
        }
        int dim = ProbeShared.parseIntOr(args[1], Integer.MIN_VALUE);
        // getDimensionProperties has an overworld-fallback for unknown ids —
        // use isDimensionCreated to detect "truly registered Stellurgy dim".
        if (!dev.stannismod.stellurgy.dimension.DimensionManager.getInstance()
                .isDimensionCreated(dim)) {
            ProbeShared.send(sender, "{\"error\":\"dim not registered\",\"dim\":" + dim + "}");
            return;
        }
        dev.stannismod.stellurgy.dimension.DimensionProperties props =
                dev.stannismod.stellurgy.dimension.DimensionManager.getInstance()
                        .getDimensionProperties(dim);
        java.util.Set<dev.stannismod.stellurgy.libvulpes.util.HashedBlockPosition> locs =
                props.getBeacons();
        StringBuilder out = new StringBuilder("{\"dim\":").append(dim);
        out.append(",\"count\":").append(locs == null ? -1 : locs.size());
        out.append(",\"locations\":[");
        if (locs != null) {
            boolean first = true;
            for (dev.stannismod.stellurgy.libvulpes.util.HashedBlockPosition p : locs) {
                if (!first) out.append(',');
                first = false;
                out.append('[').append(p.x).append(',').append(p.y).append(',').append(p.z).append(']');
            }
        }
        out.append("]}");
        ProbeShared.send(sender, out.toString());
    }

}