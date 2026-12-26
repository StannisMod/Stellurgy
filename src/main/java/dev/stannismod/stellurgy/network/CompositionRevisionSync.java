package dev.stannismod.stellurgy.network;

import dev.stannismod.stellurgy.api.StellurgyBlocks;
import dev.stannismod.stellurgy.client.render.socket.variable.CompositionHash;
import dev.stannismod.stellurgy.client.render.socket.variable.CompositionMemberCell;
import dev.stannismod.stellurgy.client.render.socket.variable.RevisionProducer;
import dev.stannismod.stellurgy.client.render.socket.variable.VariableFamily;
import dev.stannismod.stellurgy.hyperdrive.ComponentScan;
import dev.stannismod.stellurgy.libvulpes.network.PacketHandler;
import dev.stannismod.stellurgy.tile.hyperdrive.TileHyperdriveGenerator;
import dev.stannismod.stellurgy.tile.hyperdrive.TileJumpCapacitor;
import dev.stannismod.stellurgy.tile.weapon.TileTurret;
import dev.stannismod.stellurgy.world.WorldRuntime;
import net.minecraft.block.Block;
import net.minecraft.entity.player.EntityPlayerMP;
import net.minecraft.server.management.PlayerChunkMapEntry;
import net.minecraft.tileentity.TileEntity;
import net.minecraft.util.EnumFacing;
import net.minecraft.util.math.BlockPos;
import net.minecraft.world.World;
import net.minecraft.world.WorldServer;
import net.minecraft.world.chunk.Chunk;
import net.minecraft.util.math.ChunkPos;
import net.minecraftforge.event.world.BlockEvent;
import net.minecraftforge.event.world.ChunkEvent;
import net.minecraftforge.event.world.ChunkWatchEvent;
import net.minecraftforge.fml.common.Mod;
import net.minecraftforge.fml.common.eventhandler.EventPriority;
import net.minecraftforge.fml.common.eventhandler.SubscribeEvent;
import net.minecraftforge.fml.common.gameevent.TickEvent;
import net.minecraftforge.fml.relauncher.Side;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.Supplier;

/**
 * Server producer of variable-composition revision/hash notices.
 *
 * <p>Turrets publish from their existing dirty assembly walk (no extra walk, no NBT). Non-ticking
 * hyperdrive and jump-capacitor banks publish from a coalesced per-world dirty set flushed once at
 * server tick end, with reverse connectivity floods finding every bank controller affected by a
 * placed or removed member block. Revisions are monotonic per controller position for the lifetime
 * of the world's runtime (so replacing a controller block never restarts at 1 against a live client
 * gate) and never touch NBT or tile snapshots. Late watchers receive current notices for watched
 * chunks through {@link ChunkWatchEvent.Watch}; newly loaded bank chunks are announced after load.</p>
 */
@Mod.EventBusSubscriber(Side.SERVER)
public final class CompositionRevisionSync {

    private CompositionRevisionSync() {
    }

    /** Per-world server state, owned by {@link WorldRuntime} and dropped with the world. */
    public static final class ServerState {
        private final Map<Long, RevisionProducer> producers = new HashMap<Long, RevisionProducer>();
        private final Map<Long, long[]> published = new HashMap<Long, long[]>();
        private final Set<Long> dirtySeeds = new HashSet<Long>();
        private final Set<Long> initialBanks = new HashSet<Long>();

        ServerState() {
        }
    }

    /**
     * Called from {@link TileTurret}'s existing server dirty assembly walk with the cells that walk
     * already counted. Advances the controller position's monotonic producer and notifies watching
     * players when the revision advances.
     */
    public static void onTurretAssembly(TileTurret turret, List<BlockPos> memberCells) {
        if (turret == null || turret.getWorld() == null || turret.getWorld().isRemote) {
            return;
        }
        WorldServer world = (WorldServer) turret.getWorld();
        BlockPos pos = turret.getPos();
        List<CompositionMemberCell> cells = turretCells(world, pos, memberCells);
        long hash = CompositionHash.hash(cells);
        ServerState state = stateOf(world);
        RevisionProducer producer = producerFor(state, pos);
        long before = producer.currentRevision();
        long revision = producer.observe(hash);
        state.published.put(Long.valueOf(pos.toLong()), new long[]{revision, hash});
        if (revision != before) {
            sendNotice(world, pos, revision, hash, null);
        }
    }

    /** Canonical member list of a turret walk relative to controller, in shared server/client form. */
    public static List<CompositionMemberCell> turretCells(World world, BlockPos origin,
                                                         List<BlockPos> memberPositions) {
        List<CompositionMemberCell> out = new ArrayList<CompositionMemberCell>();
        if (world == null || origin == null || memberPositions == null) {
            return out;
        }
        for (BlockPos p : memberPositions) {
            if (p == null || origin.equals(p)) {
                continue;
            }
            out.add(cellAt(world, origin, p, VariableFamily.TURRET.getDetailVariant()));
        }
        return out;
    }

    /** Canonical member list of a bank {@link ComponentScan.Result} in shared server/client form. */
    public static List<CompositionMemberCell> bankCells(World world, BlockPos origin,
                                                       ComponentScan.Result scan,
                                                       VariableFamily family) {
        List<CompositionMemberCell> out = new ArrayList<CompositionMemberCell>();
        if (world == null || origin == null || scan == null || family == null) {
            return out;
        }
        for (ComponentScan.Member member : scan.members()) {
            BlockPos p = member.getPos();
            if (p == null || origin.equals(p)) {
                continue;
            }
            out.add(cellAt(world, origin, p, family.getDetailVariant()));
        }
        return out;
    }

    /** Shared walk by family for non-ticking banks, used by server sync and client replica check. */
    public static ComponentScan.Result scanBank(World world, BlockPos controllerPos,
                                               VariableFamily family) {
        if (family == VariableFamily.HYPERDRIVE) {
            return TileHyperdriveGenerator.scanAt(world, controllerPos);
        }
        if (family == VariableFamily.JUMP_CAPACITOR) {
            return TileJumpCapacitor.scanAt(world, controllerPos);
        }
        return ComponentScan.from(null, null, 0);
    }

    private static CompositionMemberCell cellAt(World world, BlockPos origin, BlockPos p,
                                                String variant) {
        Block block = world.getBlockState(p).getBlock();
        String registryId = block.getRegistryName().toString();
        return new CompositionMemberCell(p.getX() - origin.getX(), p.getY() - origin.getY(),
                p.getZ() - origin.getZ(), registryId, variant);
    }

    private static ServerState stateOf(World world) {
        return WorldRuntime.of(world, ServerState.class, new Supplier<ServerState>() {
            @Override
            public ServerState get() {
                return new ServerState();
            }
        });
    }

    private static RevisionProducer producerFor(ServerState state, BlockPos controllerPos) {
        Long key = Long.valueOf(controllerPos.toLong());
        RevisionProducer producer = state.producers.get(key);
        if (producer == null) {
            producer = new RevisionProducer();
            state.producers.put(key, producer);
        }
        return producer;
    }

    /** Single dispatch point to one player or all watching players of the controller's chunk. */
    static void sendNotice(WorldServer world, BlockPos controllerPos, long revision, long hash,
                           EntityPlayerMP onlyPlayer) {
        if (onlyPlayer != null) {
            PacketHandler.sendToRealPlayer(
                    PacketCompositionRevision.of(world, controllerPos, revision, hash), onlyPlayer);
            return;
        }
        PlayerChunkMapEntry entry = world.getPlayerChunkMap()
                .getEntry(controllerPos.getX() >> 4, controllerPos.getZ() >> 4);
        if (entry == null) {
            return;
        }
        PacketCompositionRevision packet = PacketCompositionRevision.of(world, controllerPos,
                revision, hash);
        for (EntityPlayerMP player : entry.getWatchingPlayers()) {
            PacketHandler.sendToRealPlayer(packet, player);
        }
    }

    private static VariableFamily bankFamilyAt(World world, BlockPos pos) {
        if (pos == null || !world.isBlockLoaded(pos)) {
            return null;
        }
        Block block = world.getBlockState(pos).getBlock();
        if (block == StellurgyBlocks.blockHyperdriveGenerator) {
            return VariableFamily.HYPERDRIVE;
        }
        if (block == StellurgyBlocks.blockJumpCapacitor) {
            return VariableFamily.JUMP_CAPACITOR;
        }
        return null;
    }

    private static boolean isBankMemberBlock(Block block, VariableFamily family) {
        if (family == VariableFamily.HYPERDRIVE) {
            return block == StellurgyBlocks.blockHyperdriveCoil;
        }
        if (family == VariableFamily.JUMP_CAPACITOR) {
            return block == StellurgyBlocks.blockJumpCapacitorCell
                    || block == StellurgyBlocks.blockJumpHeatSink;
        }
        return false;
    }

    private static boolean isBankBlock(Block block) {
        return block == StellurgyBlocks.blockHyperdriveCoil
                || block == StellurgyBlocks.blockHyperdriveGenerator
                || block == StellurgyBlocks.blockJumpCapacitorCell
                || block == StellurgyBlocks.blockJumpHeatSink
                || block == StellurgyBlocks.blockJumpCapacitor;
    }

    private static boolean hasBankNear(World world, BlockPos pos) {
        if (isBankBlock(world.getBlockState(pos).getBlock())) {
            return true;
        }
        for (EnumFacing face : EnumFacing.VALUES) {
            BlockPos next = pos.offset(face);
            if (world.isBlockLoaded(next) && isBankBlock(world.getBlockState(next).getBlock())) {
                return true;
            }
        }
        return false;
    }

    private static void markDirtySeed(World world, BlockPos pos, boolean force) {
        if (world == null || world.isRemote || pos == null) {
            return;
        }
        if (!force && !hasBankNear(world, pos)) {
            return;
        }
        stateOf(world).dirtySeeds.add(Long.valueOf(pos.toLong()));
    }

    @SubscribeEvent
    public static void onNeighborNotify(BlockEvent.NeighborNotifyEvent event) {
        World world = event.getWorld();
        if (world != null && !world.isRemote) {
            markDirtySeed(world, event.getPos(), false);
        }
    }

    @SubscribeEvent(priority = EventPriority.LOWEST)
    public static void onBreak(BlockEvent.BreakEvent event) {
        if (event.isCanceled()) {
            return;
        }
        World world = event.getWorld();
        if (world != null && !world.isRemote) {
            markDirtySeed(world, event.getPos(), true);
        }
    }

    @SubscribeEvent(priority = EventPriority.LOWEST)
    public static void onPlace(BlockEvent.PlaceEvent event) {
        if (event.isCanceled()) {
            return;
        }
        World world = event.getWorld();
        if (world != null && !world.isRemote) {
            markDirtySeed(world, event.getPos(), false);
        }
    }

    @SubscribeEvent
    public static void onChunkLoad(ChunkEvent.Load event) {
        World world = event.getWorld();
        if (world == null || world.isRemote || event.getChunk() == null) {
            return;
        }
        ServerState state = stateOf(world);
        for (TileEntity tile : event.getChunk().getTileEntityMap().values()) {
            if (tile instanceof TileHyperdriveGenerator || tile instanceof TileJumpCapacitor) {
                state.initialBanks.add(Long.valueOf(tile.getPos().toLong()));
            }
        }
    }

    @SubscribeEvent
    public static void onWatch(ChunkWatchEvent.Watch event) {
        Chunk chunk = event.getChunkInstance();
        EntityPlayerMP player = event.getPlayer();
        if (chunk == null || player == null) {
            return;
        }
        World world = chunk.getWorld();
        if (world == null || world.isRemote) {
            return;
        }
        ServerState state = WorldRuntime.existing(world, ServerState.class);
        ChunkPos cp = chunk.getPos();
        int minX = cp.x << 4;
        int minZ = cp.z << 4;
        for (Map.Entry<BlockPos, TileEntity> e : chunk.getTileEntityMap().entrySet()) {
            BlockPos pos = e.getKey();
            TileEntity tile = e.getValue();
            if (pos.getX() < minX || pos.getX() >= minX + 16
                    || pos.getZ() < minZ || pos.getZ() >= minZ + 16 || tile == null) {
                continue;
            }
            if (tile instanceof TileTurret) {
                long[] cur = state != null ? state.published.get(Long.valueOf(pos.toLong())) : null;
                if (cur != null) {
                    sendNotice((WorldServer) world, pos, cur[0], cur[1], player);
                }
            } else if (tile instanceof TileHyperdriveGenerator) {
                announceBankNow(world, pos, VariableFamily.HYPERDRIVE, player, false);
            } else if (tile instanceof TileJumpCapacitor) {
                announceBankNow(world, pos, VariableFamily.JUMP_CAPACITOR, player, false);
            }
        }
    }

    @SubscribeEvent
    public static void onServerTick(TickEvent.WorldTickEvent event) {
        World world = event.world;
        if (event.phase != TickEvent.Phase.END || world == null || world.isRemote) {
            return;
        }
        ServerState state = WorldRuntime.existing(world, ServerState.class);
        if (state == null) {
            return;
        }

        if (!state.initialBanks.isEmpty()) {
            List<Long> initial = new ArrayList<Long>(state.initialBanks);
            state.initialBanks.clear();
            for (Long key : initial) {
                BlockPos pos = BlockPos.fromLong(key.longValue());
                VariableFamily family = bankFamilyAt(world, pos);
                if (family != null) {
                    announceBankNow(world, pos, family, null, true);
                }
            }
        }

        if (state.dirtySeeds.isEmpty()) {
            return;
        }
        List<Long> seeds = new ArrayList<Long>(state.dirtySeeds);
        state.dirtySeeds.clear();

        findAndAnnounceDirtyBanks(world, state, seeds, VariableFamily.HYPERDRIVE);
        findAndAnnounceDirtyBanks(world, state, seeds, VariableFamily.JUMP_CAPACITOR);
    }

    private static void findAndAnnounceDirtyBanks(World world, ServerState state, List<Long> seeds,
                                                 VariableFamily family) {
        Set<Long> controllers = new HashSet<Long>();
        Set<Long> visited = new HashSet<Long>();
        Deque<BlockPos> frontier = new ArrayDeque<BlockPos>();
        for (Long seed : seeds) {
            BlockPos s = BlockPos.fromLong(seed.longValue());
            enqueueBankNeighbour(world, s, family, controllers, visited, frontier);
            for (EnumFacing face : EnumFacing.VALUES) {
                enqueueBankNeighbour(world, s.offset(face), family, controllers, visited, frontier);
            }
        }

        while (!frontier.isEmpty()) {
            BlockPos cur = frontier.poll();
            for (EnumFacing face : EnumFacing.VALUES) {
                enqueueBankNeighbour(world, cur.offset(face), family, controllers, visited, frontier);
            }
        }

        for (Long controllerKey : controllers) {
            BlockPos pos = BlockPos.fromLong(controllerKey.longValue());
            announceBankNow(world, pos, family, null, false);
        }
    }

    private static void enqueueBankNeighbour(World world, BlockPos pos, VariableFamily family,
                                             Set<Long> controllers, Set<Long> visited,
                                             Deque<BlockPos> frontier) {
        if (pos == null || !world.isBlockLoaded(pos)) {
            return;
        }
        Block block = world.getBlockState(pos).getBlock();
        if (isBankMemberBlock(block, family)) {
            Long key = Long.valueOf(pos.toLong());
            if (visited.add(key)) {
                frontier.add(pos);
            }
            return;
        }
        if (family == VariableFamily.HYPERDRIVE && block == StellurgyBlocks.blockHyperdriveGenerator
                || family == VariableFamily.JUMP_CAPACITOR
                && block == StellurgyBlocks.blockJumpCapacitor) {
            controllers.add(Long.valueOf(pos.toLong()));
        }
    }

    private static void announceBankNow(World world, BlockPos pos, VariableFamily family,
                                        EntityPlayerMP singlePlayer, boolean forceSend) {
        TileEntity tile = world.getTileEntity(pos);
        boolean tileMatches = family == VariableFamily.HYPERDRIVE
                ? tile instanceof TileHyperdriveGenerator : tile instanceof TileJumpCapacitor;
        if (!tileMatches || !(world instanceof WorldServer)) {
            return;
        }
        ComponentScan.Result scan = scanBank(world, pos, family);
        List<CompositionMemberCell> cells = bankCells(world, pos, scan, family);
        long hash = CompositionHash.hash(cells);
        ServerState state = stateOf(world);
        RevisionProducer producer = producerFor(state, pos);
        long before = producer.currentRevision();
        long revision = producer.observe(hash);
        state.published.put(Long.valueOf(pos.toLong()), new long[]{revision, hash});
        if (singlePlayer != null) {
            sendNotice((WorldServer) world, pos, revision, hash, singlePlayer);
        } else if (forceSend || revision != before) {
            sendNotice((WorldServer) world, pos, revision, hash, null);
        }
    }
}
