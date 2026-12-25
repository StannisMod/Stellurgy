package dev.stannismod.stellurgy;

import dev.stannismod.stellurgy.api.StellurgyConfiguration;
import dev.stannismod.stellurgy.api.StellurgyItems;
import dev.stannismod.stellurgy.api.satellite.SatelliteBase;
import dev.stannismod.stellurgy.dimension.DimensionManager;
import dev.stannismod.stellurgy.dimension.DimensionProperties;
import dev.stannismod.stellurgy.entity.EntitySatellite;
import dev.stannismod.stellurgy.environment.BodyRotation;
import dev.stannismod.stellurgy.event.PlanetEventHandler;
import dev.stannismod.stellurgy.integration.vs.DeckHold;
import dev.stannismod.stellurgy.integration.vs.DeckMovementBound;
import dev.stannismod.stellurgy.integration.vs.ShipLocalMoveControl;
import dev.stannismod.stellurgy.probe.ItemFlightRecorder;
import dev.stannismod.stellurgy.probe.ProbeRecord;
import dev.stannismod.stellurgy.satellite.SatellitePlacement;
import dev.stannismod.stellurgy.space.HyperspaceWorld;
import dev.stannismod.stellurgy.space.SpaceSlotPool;
import dev.stannismod.stellurgy.stations.SpaceObjectManager;
import dev.stannismod.stellurgy.unit.IngameTestOrchestrator;
import dev.stannismod.stellurgy.util.*;
import dev.stannismod.stellurgy.wirelessdata.HandlerDataNetwork;
import dev.stannismod.stellurgy.wirelessdata.WirelessNetworkSavedData;
import dev.stannismod.stellurgy.libvulpes.util.InputSyncHandler;
import net.minecraft.entity.item.EntityItem;
import net.minecraft.entity.player.EntityPlayerMP;
import net.minecraft.item.ItemStack;
import net.minecraft.nbt.NBTTagCompound;
import net.minecraft.world.World;
import net.minecraftforge.common.ForgeChunkManager;
import net.minecraftforge.common.ForgeChunkManager.Ticket;

import java.util.HashMap;
import java.util.Iterator;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ThreadPoolExecutor;

/**
 * What one running server owns and nothing more specific does: its galaxy, its stations, its space
 * clock, its hyperspace world and its space-slot pool. Built when a server is about to start and
 * dropped when it has stopped; everything inside is this object's own state, so nothing of one server
 * is reachable from the next.
 */
public final class ServerState {

    /** Loaded for this server; neither descriptions nor addon registrations survive its lifetime. */
    public final dev.stannismod.stellurgy.ship.archetype.CraftArchetypes craftArchetypes =
            new dev.stannismod.stellurgy.ship.archetype.CraftArchetypes();

    public final DimensionManager dimensions;
    public final SpaceObjectManager spaceObjects;
    public final HyperspaceWorld hyperspace = new HyperspaceWorld();
    public final SpaceSlotPool slots = new SpaceSlotPool();
    /** The ore palette per climate cell, filled from {@code oreConfig.xml} when the server starts. */
    public final OreGenTable oreTable = new OreGenTable();
    /** Action-bar lines queued a few ticks out. */
    public final DelayedActionBar actionBar = new DelayedActionBar();
    /** Tile screens whose local coordinates are resolved against their owning rocket. */
    public final RocketInventoryHelper rocketInventory = new RocketInventoryHelper();
    /** Where each player stepped from a rocket's GUI into one of its tiles' GUIs. */
    public final RocketGuiNavigation rocketGuiReturns = new RocketGuiNavigation();
    /**
     * Every subsystem network node this server holds — shields, weapons, ventilation, heat — and
     * each world's solved topology. Built here, before the first world loads and its tiles register.
     */
    public final dev.stannismod.stellurgy.subsystem.network.SubsystemNetworkManager subsystemNetworks =
            new dev.stannismod.stellurgy.subsystem.network.SubsystemNetworkManager();
    /** The impact identities this server's damage service has applied recently. */
    public final dev.stannismod.stellurgy.damage.ShipDamageService.ImpactMemory impactMemory =
            new dev.stannismod.stellurgy.damage.ShipDamageService.ImpactMemory();
    /** The deck holds pinning returning and carried crew to their ships. */
    public final DeckHold.Holds deckHolds = new DeckHold.Holds();
    /** The {@code Entity.move} takeover experiment, armed by the test probe for one entity. */
    public final ShipLocalMoveControl shipLocalMove = new ShipLocalMoveControl();
    /** When each player's deck movement was last judged. */
    public final DeckMovementBound deckMovement = new DeckMovementBound();
    /** The planet event handler's tick count and owed delayed transitions. */
    public final PlanetEventHandler.ServerPart planetEvents = new PlanetEventHandler.ServerPart();
    /** Login seatings, held slot cells and ship-lost notices queued for this server's players. */
    public final dev.stannismod.stellurgy.space.SpaceEventHandler.ServerPart spaceEvents =
            new dev.stannismod.stellurgy.space.SpaceEventHandler.ServerPart();
    /** How long each player has been adrift in this server's hyperspace. */
    public final dev.stannismod.stellurgy.space.HyperspaceVoid.ServerPart hyperspaceVoid =
            new dev.stannismod.stellurgy.space.HyperspaceVoid.ServerPart();
    /** The pending steps of the developer command {@code runtests}. */
    public final IngameTestOrchestrator ingameTests = new IngameTestOrchestrator();
    /** The executor the threaded atmosphere fill runs on; shut down by {@link #release()}. */
    public final ThreadPoolExecutor atmosphereFillPool = AtmosphereBlob.newFillPool();

    /**
     * The space clock, in ticks: advanced once per server tick, restored from the save on server
     * start. Not any world's counter — the overworld's is the only one that advances unconditionally,
     * and none is resolvable around server start and stop.
     */
    private long spaceTick;

    /** Server ticks of grace a restored comparator ticket gets before an unadopted one is released. */
    private static final long COMPARATOR_HOLD_GRACE_TICKS = 200L;

    /** Restored comparator chunk tickets not yet adopted by their controller, keyed by dim:x:y:z. */
    private final Map<String, PendingComparatorHold> restoredComparatorHolds = new HashMap<>();
    /** Own monotonic server-tick counter for hold grace, never moved by {@code /time} skips. */
    private long holdClockTicks;

    /** Rescue hold episodes per player UUID; server thread only, cleared on logout and release. */
    private final Map<UUID, RescueHoldState> satelliteRescueHolds = new HashMap<>();

    /** One player's proximity-rescue hold state toward one satellite visit. */
    private static final class RescueHoldState {
        long heldTicks;
        long targetSatelliteId = Long.MIN_VALUE;
        boolean delivered;
    }

    /** One comparator chunk ticket reloaded by Forge, with the server-tick stamp it entered grace. */
    public static final class PendingComparatorHold {
        public final Ticket ticket;
        public final long registeredAtHoldTick;

        PendingComparatorHold(Ticket ticket, long registeredAtHoldTick) {
            this.ticket = ticket;
            this.registeredAtHoldTick = registeredAtHoldTick;
        }
    }

    /** The wireless data networks, over the overworld's saved data; built when the overworld loads. */
    private HandlerDataNetwork wirelessNetworks;

    ServerState(int minDimension) {
        this.dimensions = new DimensionManager(minDimension);
        this.spaceObjects = new SpaceObjectManager();
    }

    public long spaceTick() {
        return spaceTick;
    }

    /**
     * One server tick of the space clock. Called from exactly one place, the space subsystem's server
     * tick handler — two writers on the same event would run the clock at twice the tick rate and
     * nothing would report it.
     */
    public void advanceSpaceClock() {
        spaceTick++;
    }

    /**
     * The time skip: the clock's second writer (C16 CLOCK-5.2), moving the universe {@code ticks} forward at
     * once — a sleep, or {@code /time}. Never backwards.
     */
    public void skipSpaceClock(long ticks) {
        if (ticks < 0L) {
            throw new IllegalArgumentException("the space clock never moves back: " + ticks);
        }
        spaceTick += ticks;
    }

    /**
     * Put the space clock at {@code tick}: the restore on server start, and a test aging the universe
     * by arithmetic instead of by waiting — which, unlike a world's counter, moves no world, so a
     * shared server's day cycle and every {@code totalTime % N} gate stay where they were.
     */
    public void setSpaceClock(long tick) {
        spaceTick = tick;
    }

    /**
     * This server's wireless data networks. {@code world} is any of its server worlds: the networks
     * live on the overworld's saved data whichever world asks first.
     */
    public HandlerDataNetwork wirelessNetworks(World world) {
        if (wirelessNetworks == null) {
            wirelessNetworks = new HandlerDataNetwork(WirelessNetworkSavedData.get(world));
        }
        return wirelessNetworks;
    }

    /** One server tick of the wireless networks, once the overworld has brought them up. */
    public void tickWirelessNetworks() {
        if (wirelessNetworks != null) {
            wirelessNetworks.tickAllNetworks();
        }
    }

    /** The pending-hold map key for a comparator controller at {@code (x, y, z)} in {@code dim}. */
    public static String comparatorHoldKey(int dim, int x, int y, int z) {
        return dim + ":" + x + ":" + y + ":" + z;
    }

    /**
     * Parks a comparator ticket reloaded from {@code forcedchunks.dat} until its controller adopts it.
     * Replacing a pending ticket at the same address releases the superseded one so it cannot leak.
     */
    public void registerRestoredComparatorHold(int dim, int x, int y, int z, Ticket ticket) {
        if (ticket == null) {
            return;
        }
        String key = comparatorHoldKey(dim, x, y, z);
        PendingComparatorHold previous = restoredComparatorHolds.get(key);
        if (previous != null && previous.ticket != ticket) {
            ForgeChunkManager.releaseTicket(previous.ticket);
        }
        restoredComparatorHolds.put(key, new PendingComparatorHold(ticket, holdClockTicks));
    }

    /**
     * Hands a restored comparator ticket to the controller at this address (removing it from the grace
     * pool), or returns {@code null} when no restored ticket is waiting for that address. The adopted
     * ticket stays registered with Forge and keeps the chunks it already forced.
     */
    public Ticket adoptRestoredComparatorHold(int dim, int x, int y, int z) {
        PendingComparatorHold pending = restoredComparatorHolds.remove(comparatorHoldKey(dim, x, y, z));
        return pending == null ? null : pending.ticket;
    }

    /**
     * One server tick of comparator-hold grace, advanced once per server tick. A restored ticket that
     * no controller has adopted after {@link #COMPARATOR_HOLD_GRACE_TICKS} server ticks is released
     * (unforcing its chunks and removing it from Forge's live ticket table).
     */
    public void tickComparatorHoldGrace() {
        holdClockTicks++;
        if (restoredComparatorHolds.isEmpty()) {
            return;
        }
        Iterator<Map.Entry<String, PendingComparatorHold>> it = restoredComparatorHolds.entrySet().iterator();
        while (it.hasNext()) {
            PendingComparatorHold pending = it.next().getValue();
            if (holdClockTicks - pending.registeredAtHoldTick >= COMPARATOR_HOLD_GRACE_TICKS) {
                ForgeChunkManager.releaseTicket(pending.ticket);
                it.remove();
            }
        }
    }

    /** Advance proximity rescue holds on real server ticks (20 real ticks per second), independent of spaceClock. */
    /** Advances proximity R-hold rescue on real server ticks: one non-consuming recorder copy per visit. */
    public void tickSatelliteRescue(net.minecraft.server.MinecraftServer server) {
        StellurgyConfiguration cfg = StellurgyConfiguration.getCurrentConfig();
        long requiredHoldTicks = Math.max(1L, Math.round(cfg.satelliteRescueHoldSeconds * 20.0d));
        double radiusBlocks = cfg.satelliteRescueRadiusBlocks;
        double radiusSq = radiusBlocks * radiusBlocks;
        for (EntityPlayerMP player : server.getPlayerList().getPlayers()) {
            UUID playerId = player.getUniqueID();
            RescueHoldState state = satelliteRescueHolds.get(playerId);
            if (radiusBlocks <= 0d || !player.isEntityAlive() || player.isDead) {
                if (state != null) {
                    satelliteRescueHolds.remove(playerId);
                }
                continue;
            }
            EntitySatellite best = null;
            double bestDistSq = Double.MAX_VALUE;
            for (EntitySatellite cand : player.world.getEntitiesWithinAABB(
                    EntitySatellite.class, player.getEntityBoundingBox().grow(radiusBlocks))) {
                if (cand == null || !cand.satellite().isPresent() || !cand.satellite().get().getOrbit().isPresent()) {
                    continue;
                }
                double dx = cand.posX - player.posX, dy = cand.posY - player.posY, dz = cand.posZ - player.posZ;
                double dSq = dx * dx + dy * dy + dz * dz;
                if (dSq <= radiusSq && dSq < bestDistSq) {
                    best = cand;
                    bestDistSq = dSq;
                }
            }
            if (best == null) {
                if (state != null) {
                    satelliteRescueHolds.remove(playerId);
                }
                continue;
            }
            if (state == null) {
                state = new RescueHoldState();
                satelliteRescueHolds.put(playerId, state);
            }
            long targetId = best.satellite().get().getId();
            if (state.targetSatelliteId != targetId) {
                state.targetSatelliteId = targetId;
                state.heldTicks = 0L;
                state.delivered = false;
            }
            boolean qualifying = InputSyncHandler.isRDown(player) && player.openContainer == player.inventoryContainer;
            if (qualifying) {
                if (!state.delivered) {
                    state.heldTicks++;
                    if (state.heldTicks >= requiredHoldTicks && !state.delivered) {
                        if (deliverRescueCopy(player, best.satellite().get())) {
                            state.delivered = true;
                        }
                    }
                }
            } else {
                state.heldTicks = 0L;
            }
        }
    }

    private boolean deliverRescueCopy(EntityPlayerMP player, SatelliteBase sat) {
        DimensionProperties props = DimensionManager.getInstance()
                .getDimensionPropertiesOrNull(sat.getDimensionId());
        if (props == null || !sat.getOrbit().isPresent()) {
            return false;
        }
        BodyRotation turn = SatellitePlacement.rotationOf(props);
        ProbeRecord record = ProbeRecord.snapshot(
                sat.getOrbit().get(), turn, sat.lifeProgress().journal(), sat.doseReadings(), sat.differentialReadings());
        NBTTagCompound recordNbt = new NBTTagCompound();
        record.writeToNBT(recordNbt);
        ItemFlightRecorder recorder = (ItemFlightRecorder) StellurgyItems.itemFlightRecorder;
        int beforeCount = countRecordersInMainInventory(player);
        player.addItemStackToInventory(recorder.holding(recordNbt));
        int afterCount = countRecordersInMainInventory(player);
        if (afterCount > beforeCount) {
            return true;
        }
        // Full inventory: the copy still reaches the player, dropped at his feet with a log line saying so.
        ItemStack dropStack = recorder.holding(recordNbt);
        EntityItem drop = new EntityItem(player.world, player.posX, player.posY, player.posZ, dropStack);
        boolean spawned = player.world.spawnEntity(drop);
        Stellurgy.logger.warn("Satellite rescue recorder for player {} could not fit in inventory (full inventory); "
                + "dropped at player position {}, spawned={}", player.getName(), player.getPosition(), spawned);
        return spawned;
    }

    private static int countRecordersInMainInventory(EntityPlayerMP player) {
        int count = 0;
        for (ItemStack s : player.inventory.mainInventory) {
            if (!s.isEmpty() && s.getItem() instanceof ItemFlightRecorder) {
                count++;
            }
        }
        return count;
    }

    /** The player has left this server: drop what it keeps keyed by him. */
    void playerLoggedOut(UUID playerId) {
        rocketGuiReturns.forget(playerId);
        deckMovement.forget(playerId);
        satelliteRescueHolds.remove(playerId);
    }

    /** Release pending comparator chunk tickets and withdraw this server's Forge dimension registrations. */
    void release() {
        for (PendingComparatorHold pending : restoredComparatorHolds.values()) {
            ForgeChunkManager.releaseTicket(pending.ticket);
        }
        restoredComparatorHolds.clear();
        satelliteRescueHolds.clear();
        atmosphereFillPool.shutdownNow();
        dimensions.unregisterAllDimensions();
        slots.release();
        hyperspace.release();
    }
}
