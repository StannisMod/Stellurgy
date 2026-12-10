package dev.stannismod.stellurgy.sensor;

import dev.stannismod.stellurgy.api.sensor.ContactTolerance;
import dev.stannismod.stellurgy.api.sensor.InstallationId;
import dev.stannismod.stellurgy.api.event.ShipConditionEvent;
import dev.stannismod.stellurgy.api.event.PictureEvent;
import dev.stannismod.stellurgy.integration.vs.VSIntegration;
import dev.stannismod.stellurgy.weapon.WeaponNetworkState;
import dev.stannismod.stellurgy.weapon.TurretFireControl;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.AxisAlignedBB;
import net.minecraft.util.math.Vec3d;
import net.minecraft.world.World;
import net.minecraftforge.common.MinecraftForge;

import java.util.HashMap;
import java.util.Map;
import java.util.UUID;
import java.util.Set;
import java.util.HashSet;
import java.util.ArrayList;

/**
 * Installation state owned by the running server's network manager, released with its worlds.
 */
public final class TacticalPictures {
    private static final String MEMORY_ID_TAG = "stellurgy:tactical_memory_id";
    private final Map<InstallationId, TacticalPicture> pictures = new HashMap<>();
    private final Map<InstallationId, InstallationHardware> hardware = new HashMap<>();
    private final Map<InstallationId, Set<BlockPos>> groundMembers = new HashMap<>();
    private final Map<InstallationId, Long> lastBound = new HashMap<>();
    private final Set<InstallationId> missingStrengthReported = new HashSet<>();
    private final Map<InstallationId, String> memoryKeys = new HashMap<>();
    private final Map<InstallationId, TacticalPictureData> archives = new HashMap<>();
    private final Map<String, GroundOwner> groundOwners = new HashMap<>();

    private static final class GroundOwner {
        private final WeaponNetworkState state;
        private final int dimension;
        private final InstallationId observer;

        private GroundOwner(WeaponNetworkState state, int dimension) {
            this.state = state;
            this.dimension = dimension;
            this.observer = InstallationId.ground(dimension, state.getRoot());
        }
    }

    private boolean ownerIsActive(World world, GroundOwner owner) {
        for (net.minecraft.world.WorldServer loaded : world.getMinecraftServer().worlds) {
            if (loaded != null && loaded.provider.getDimension() == owner.dimension) {
                return dev.stannismod.stellurgy.subsystem.network.SubsystemNetworkManager.getState(
                        dev.stannismod.stellurgy.weapon.WeaponNetworkDomain.INSTANCE, loaded, owner.state.getRoot()) == owner.state;
            }
        }
        return false;
    }

    private java.util.Set<String> inheritedOwners(World world, WeaponNetworkState state) {
        java.util.Set<String> owners = new java.util.TreeSet<>();
        if (state.inheritedContactMemoryId() != null) {
            owners.add("ground:" + state.inheritedContactMemoryId());
        }
        for (BlockPos position : state.getMemberPositions()) {
            net.minecraft.tileentity.TileEntity tile = world.getTileEntity(position);
            if (tile != null && tile.getTileData().hasKey(MEMORY_ID_TAG)) {
                owners.add("ground:" + tile.getTileData().getString(MEMORY_ID_TAG));
            }
            if (tile instanceof dev.stannismod.stellurgy.tile.weapon.TileWeaponConsole) {
                net.minecraft.nbt.NBTTagCompound saved =
                        ((dev.stannismod.stellurgy.tile.weapon.TileWeaponConsole) tile).getSavedOrders();
                if (saved != null && saved.hasKey("contactMemoryId")) {
                    owners.add("ground:" + saved.getString("contactMemoryId"));
                }
            }
        }
        return owners;
    }

    private void retire(InstallationId observer, long tick) {
        TacticalPicture picture = pictures.remove(observer);
        String key = memoryKeys.remove(observer);
        TacticalPictureData archive = archives.remove(observer);
        if (picture != null) {
            picture.dropSources(tick);
            archive.detach(key, picture);
        }
        hardware.remove(observer);
        groundMembers.remove(observer);
        lastBound.remove(observer);
        missingStrengthReported.remove(observer);
        if (key != null && key.startsWith("ground:")) {
            String id = key.substring("ground:".length());
            GroundOwner owner = groundOwners.get(id);
            if (owner != null && owner.observer.equals(observer)) {
                groundOwners.remove(id);
            }
        }
    }

    /**
     * One persistent server game clock, independent of a cell world's load time or slot number.
     */
    public static long clock(World world) {
        return world.getMinecraftServer().getWorld(0).getTotalWorldTime();
    }

    /** A physical driver's own picture, including a craft with no weapon circuit yet. */
    public TacticalPicture forDriver(World world, String ship, ContactTolerance initial) {
        InstallationId observer = InstallationId.aboard(world.provider.getDimension(), ship);
        String key = "ship:" + ship;
        for (InstallationId previous : new ArrayList<>(memoryKeys.keySet()))
            if (!previous.equals(observer) && key.equals(memoryKeys.get(previous))) retire(previous, clock(world));
        TacticalPicture picture = pictures.get(observer);
        if (picture == null) {
            TacticalPictureData archive = TacticalPictureData.of(world);
            picture = archive.open(key, observer, initial, event -> MinecraftForge.EVENT_BUS.post(event), clock(world));
            pictures.put(observer, picture);
            archives.put(observer, archive);
            memoryKeys.put(observer, key);
        }
        InstallationHardware own = hardware.get(observer);
        if (own != null) picture.updateOwnState(own.measure(world), own.strength());
        return picture;
    }

    public Map<ShipConditionEvent.Subsystem, java.util.List<Double>> ownParts(World world, String ship) {
        InstallationHardware own = hardware.get(InstallationId.aboard(world.provider.getDimension(), ship));
        return own == null ? java.util.Collections.emptyMap() : own.measureParts(world);
    }

    public static final class ConditionsBeforeHit {
        private final Map<InstallationId, Map<ShipConditionEvent.Subsystem, ShipConditionEvent.Condition>> readings;

        private ConditionsBeforeHit(Map<InstallationId, Map<ShipConditionEvent.Subsystem, ShipConditionEvent.Condition>> readings) {
            this.readings = readings;
        }
    }

    /**
     * Physical pre-state belongs to this impact, rather than to the previous tick or a nested impact.
     */
    public ConditionsBeforeHit beforeHit(World world, String ship) {
        Map<InstallationId, Map<ShipConditionEvent.Subsystem, ShipConditionEvent.Condition>> readings = new HashMap<>();
        for (Map.Entry<InstallationId, InstallationHardware> entry : hardware.entrySet()) {
            InstallationId observer = entry.getKey();
            if (observer.dimension == world.provider.getDimension()
                    && java.util.Objects.equals(ship, observer.ship)) {
                readings.put(observer, entry.getValue().measure(world));
            }
        }
        return new ConditionsBeforeHit(readings);
    }

    /**
     * Every weapon component binds, including one with no local sensor aboard a sensed ship.
     */
    public TacticalPicture bind(World world, WeaponNetworkState state, BlockPos node) {
        String ship = TurretFireControl.shipIdAt(world, node);
        java.util.Set<String> inheritance = ship == null ? inheritedOwners(world, state) : java.util.Collections.emptySet();
        String key;
        if (ship == null) {
            String memoryId = state.contactMemoryId(() -> inheritance.isEmpty()
                    ? null : inheritance.iterator().next().substring("ground:".length()));
            GroundOwner previousOwner = groundOwners.get(memoryId);
            if (previousOwner != null && previousOwner.state != state && ownerIsActive(world, previousOwner)) {
                state.forkContactMemory();
                memoryId = state.contactMemoryId(() -> null);
            }
            if (state.inheritedContactMemoryId() != null) {
                inheritance.add("ground:" + state.inheritedContactMemoryId());
            }
            String retainedId = memoryId;
            groundOwners.entrySet().removeIf(entry -> entry.getValue().state == state && !entry.getKey().equals(retainedId));
            groundOwners.put(memoryId, new GroundOwner(state, world.provider.getDimension()));
            key = "ground:" + memoryId;
        } else {
            key = "ship:" + ship;
        }
        InstallationId observer = ship == null
                ? InstallationId.ground(world.provider.getDimension(), state.groundPictureAnchor())
                : InstallationId.aboard(world.provider.getDimension(), ship);
        InstallationHardware carried = null;
        for (InstallationId previous : new ArrayList<>(memoryKeys.keySet())) {
            if (!previous.equals(observer) && key.equals(memoryKeys.get(previous))) {
                if (ship == null && previous.dimension == observer.dimension && groundMembers.containsKey(previous)
                        && !java.util.Collections.disjoint(groundMembers.get(previous), state.getMemberPositions())) {
                    carried = hardware.get(previous);
                }
                retire(previous, clock(world));
            }
        }
        if (pictures.containsKey(observer) && !key.equals(memoryKeys.get(observer))) {
            retire(observer, clock(world));
        }
        if (carried != null) {
            hardware.put(observer, carried);
        }
        boolean topologyChanged = ship == null && !state.getMemberPositions().equals(groundMembers.get(observer));
        if (ship == null) {
            InstallationHardware own = hardware.get(observer);
            if (own == null) {
                own = new InstallationHardware();
                hardware.put(observer, own);
            }
            if (topologyChanged) {
                own.scope(state.getMemberPositions());
                for (BlockPos position : state.getMemberPositions()) {
                    own.include(world, position);
                }
                groundMembers.put(observer, new HashSet<>(state.getMemberPositions()));
            }
        }
        lastBound.put(observer, clock(world));
        TacticalPicture picture = pictures.get(observer);
        boolean created = picture == null;
        if (picture == null) {
            TacticalPictureData archive = TacticalPictureData.of(world);
            picture = archive.open(key, observer, state.getTolerance(),
                    event -> MinecraftForge.EVENT_BUS.post(event), clock(world));
            pictures.put(observer, picture);
            archives.put(observer, archive);
            memoryKeys.put(observer, key);
        }
        if (ship == null) {
            String memoryId = memoryKeys.get(observer).substring("ground:".length());
            boolean identityChanged = state.rememberContactMemoryId(memoryId);
            boolean receivedMemory = created || topologyChanged || identityChanged || state.inheritedContactMemoryId() != null;
            for (BlockPos position : state.getMemberPositions()) {
                net.minecraft.tileentity.TileEntity tile = world.getTileEntity(position);
                if (tile != null && !memoryId.equals(tile.getTileData().getString(MEMORY_ID_TAG))) {
                    if (tile.getTileData().hasKey(MEMORY_ID_TAG)) {
                        receivedMemory = true;
                    }
                    tile.getTileData().setString(MEMORY_ID_TAG, memoryId);
                    tile.markDirty();
                }
            }
            if (receivedMemory) {
                archives.get(observer).inherit(picture, inheritance, clock(world));
                state.finishContactMemoryInheritance();
            }
        }
        picture.adoptTolerance(state.getTolerance(), state.getToleranceStamp(), clock(world));
        state.adoptPictureTolerance(picture.tolerance(), picture.toleranceStamp());
        InstallationHardware own = hardware.get(observer);
        if (own != null) {
            Map<ShipConditionEvent.Subsystem, ShipConditionEvent.Condition> measured = own.measure(world);
            own.initializeConditions(measured);
            picture.updateOwnState(measured, own.strength());
        }
        Vec3d origin = TurretFireControl.worldPositionOf(world, node, ship);
        double[] motion = ship == null || origin == null ? null
                : VSIntegration.shipVelocityAtPointFor(world, ship, origin.x, origin.y, origin.z);
        if (origin != null && (ship == null || motion != null)) {
            Vec3d velocity = motion == null ? Vec3d.ZERO : new Vec3d(motion[0], motion[1], motion[2]);
            dev.stannismod.stellurgy.api.StellurgyConfiguration config =
                    dev.stannismod.stellurgy.api.StellurgyConfiguration.getCurrentConfig();
            state.bindPicture(picture, ThreatOrder.of(origin, velocity, config.fireControlSensorLockQualityToFire),
                    !config.fireControlSensorAcquireHostilesOnly, config.fireControlSensorLockQualityToFire);
        } else {
            dev.stannismod.stellurgy.api.StellurgyConfiguration config =
                    dev.stannismod.stellurgy.api.StellurgyConfiguration.getCurrentConfig();
            state.bindPicture(picture, null, !config.fireControlSensorAcquireHostilesOnly,
                    config.fireControlSensorLockQualityToFire);
        }
        for (BlockPos position : state.getMemberPositions()) {
            net.minecraft.tileentity.TileEntity tile = world.getTileEntity(position);
            if (tile instanceof dev.stannismod.stellurgy.tile.sensor.TileFireControlSensor) {
                ((dev.stannismod.stellurgy.tile.sensor.TileFireControlSensor) tile).publishRecordedTo(picture, clock(world));
            }
        }
        return picture;
    }

    public void usable(World world, UUID ship) {
        InstallationHardware own = new InstallationHardware();
        if (!VSIntegration.visitShipBlocks(world, ship, position -> own.include(world, position))) {
            throw new IllegalStateException("usable craft has no own block survey: " + ship);
        }
        own.replaceConditions(own.measure(world));
        hardware.put(InstallationId.aboard(world.provider.getDimension(), ship.toString()), own);
    }

    public void partChanged(World world, UUID ship, BlockPos position) {
        InstallationHardware own = hardware.get(InstallationId.aboard(world.provider.getDimension(), ship.toString()));
        if (own != null) {
            own.include(world, position);
        }
    }

    public void released(World world, UUID ship) {
        InstallationId observer = InstallationId.aboard(world.provider.getDimension(), ship.toString());
        hardware.remove(observer);
        TacticalPicture picture = pictures.remove(observer);
        if (picture != null) {
            picture.dropSources(clock(world));
            archives.remove(observer).detach(memoryKeys.remove(observer), picture);
        }
    }

    public void tick(World world) {
        int dimension = world.provider.getDimension();
        long tick = clock(world);
        for (Map.Entry<InstallationId, TacticalPicture> entry : new ArrayList<>(pictures.entrySet())) {
            if (entry.getKey().dimension == dimension) {
                entry.getValue().advance(tick);
            }
        }
        for (Map.Entry<InstallationId, InstallationHardware> entry : new ArrayList<>(hardware.entrySet())) {
            if (entry.getKey().dimension == dimension) {
                if (entry.getKey().ship == null && lastBound.getOrDefault(entry.getKey(), -1L) < tick) {
                    retire(entry.getKey(), tick);
                    continue;
                }
                refresh(world, entry.getKey(), entry.getValue());
            }
        }
    }

    public void release(int dimension) {
        for (InstallationId observer : new ArrayList<>(pictures.keySet())) {
            if (observer.dimension == dimension) {
                archives.remove(observer).detach(memoryKeys.remove(observer), pictures.get(observer));
            }
        }
        pictures.keySet().removeIf(observer -> observer.dimension == dimension);
        hardware.keySet().removeIf(observer -> observer.dimension == dimension);
        groundMembers.keySet().removeIf(observer -> observer.dimension == dimension);
        lastBound.keySet().removeIf(observer -> observer.dimension == dimension);
        missingStrengthReported.removeIf(observer -> observer.dimension == dimension);
        groundOwners.entrySet().removeIf(entry -> entry.getValue().dimension == dimension);
    }

    public void launched(World world, Vec3d origin, Vec3d velocity, double energy) {
        if (pictures.isEmpty()) {
            return;
        }
        Map<String, AxisAlignedBB> hulls = VSIntegration.loadedShipBoxes(world);
        for (Map.Entry<InstallationId, TacticalPicture> entry : new ArrayList<>(pictures.entrySet())) {
            InstallationId observer = entry.getKey();
            if (observer.dimension != world.provider.getDimension()) {
                continue;
            }
            InstallationHardware own = hardware.get(observer);
            AxisAlignedBB extent = observer.ship == null ? own == null ? null : own.bounds()
                    : hulls.get(observer.ship);
            if (extent != null) {
                entry.getValue().observeLaunch(origin, velocity, extent, energy, clock(world));
            }
        }
    }

    public void hit(World world, String ship, BlockPos block, Vec3d launchOrigin, Vec3d point,
                    double energy, double shieldSpent, double structureSpent, ConditionsBeforeHit before) {
        if (ship != null) {
            InstallationId observer = InstallationId.aboard(world.provider.getDimension(), ship);
            reportHit(world, observer, hardware.get(observer), launchOrigin, point, energy,
                    shieldSpent, structureSpent, before);
            return;
        }
        for (Map.Entry<InstallationId, InstallationHardware> entry : new ArrayList<>(hardware.entrySet())) {
            InstallationId observer = entry.getKey();
            if (observer.dimension == world.provider.getDimension() && observer.ship == null
                    && groundMembers.get(observer).contains(block)) {
                reportHit(world, observer, entry.getValue(), launchOrigin, point, energy,
                        shieldSpent, structureSpent, before);
            }
        }
    }

    /**
     * Allocate actual ordered walk receipts to the installation that owns each affected part.
     */
    public void structureHit(World world, String ship,
                             java.util.List<dev.stannismod.stellurgy.damage.StructureDamageEngine.Touched> touched,
                             Vec3d origin, Vec3d point, int energy, ConditionsBeforeHit before) {
        if (touched.isEmpty()) {
            return;
        }
        if (ship != null) {
            int spent = 0;
            for (dev.stannismod.stellurgy.damage.StructureDamageEngine.Touched touch : touched) {
                spent += touch.budgetSpent;
            }
            InstallationId observer = InstallationId.aboard(world.provider.getDimension(), ship);
            reportHit(world, observer, hardware.get(observer), origin, point, energy, 0, spent, before);
            return;
        }
        for (Map.Entry<InstallationId, InstallationHardware> entry : new ArrayList<>(hardware.entrySet())) {
            InstallationId observer = entry.getKey();
            if (observer.dimension != world.provider.getDimension() || observer.ship != null) {
                continue;
            }
            int remaining = energy;
            int arrival = 0;
            int ownSpent = 0;
            boolean affected = false;
            for (dev.stannismod.stellurgy.damage.StructureDamageEngine.Touched touch : touched) {
                if (groundMembers.get(observer).contains(touch.pos)) {
                    if (!affected) {
                        arrival = remaining;
                    }
                    affected = true;
                    ownSpent += touch.budgetSpent;
                }
                remaining -= touch.budgetSpent;
            }
            if (affected) {
                reportHit(world, observer, entry.getValue(), origin, point, arrival, 0, ownSpent, before);
            }
        }
    }

    private void reportHit(World world, InstallationId observer, InstallationHardware own,
                           Vec3d origin, Vec3d point, double energy, double shieldSpent, double hullSpent,
                           ConditionsBeforeHit before) {
        TacticalPicture picture = pictures.get(observer);
        int lost = 0;
        if (own != null) {
            Map<ShipConditionEvent.Subsystem, ShipConditionEvent.Condition> after = refresh(world, observer, own);
            Map<ShipConditionEvent.Subsystem, ShipConditionEvent.Condition> previous = before.readings.get(observer);
            if (previous != null) {
                for (Map.Entry<ShipConditionEvent.Subsystem, ShipConditionEvent.Condition> entry : previous.entrySet()) {
                    if (entry.getValue() != ShipConditionEvent.Condition.LOST
                            && after.get(entry.getKey()) == ShipConditionEvent.Condition.LOST) {
                        lost++;
                    }
                }
            }
        }
        MinecraftForge.EVENT_BUS.post(new ShipConditionEvent.HitTaken(observer, point, origin, energy,
                shieldSpent, hullSpent));
        if (picture != null) {
            if (own == null || own.strength() <= 0) {
                if (missingStrengthReported.add(observer)) {
                    dev.stannismod.stellurgy.Stellurgy.logger.warn("[TacticalPicture] no own strength measured for "
                            + "installation ship={} anchor={} dim={}; hit is announced but its tolerance budget "
                            + "cannot be classified", observer.ship, observer.anchor, observer.dimension);
                }
                return;
            }
            picture.observe(PictureEvent.Act.HIT_TAKEN, origin, point, energy,
                    (shieldSpent + hullSpent) / own.strength(), lost, clock(world));
        }
    }

    private Map<ShipConditionEvent.Subsystem, ShipConditionEvent.Condition> refresh(World world,
                                                                                    InstallationId observer, InstallationHardware own) {
        Map<ShipConditionEvent.Subsystem, java.util.List<Double>> parts = own.measureParts(world);
        for (ShipConditionEvent.Subsystem changed : own.replacePartSurvey(parts))
            MinecraftForge.EVENT_BUS.post(new ShipConditionEvent.PartsChanged(observer, changed, parts.get(changed)));
        Map<ShipConditionEvent.Subsystem, ShipConditionEvent.Condition> measured = own.playerConditions(parts);
        Map<ShipConditionEvent.Subsystem, ShipConditionEvent.Condition> previous = own.replaceConditions(measured);
        TacticalPicture picture = pictures.get(observer);
        if (picture != null) {
            picture.updateOwnState(measured, own.strength());
        }
        for (Map.Entry<ShipConditionEvent.Subsystem, ShipConditionEvent.Condition> entry : measured.entrySet()) {
            ShipConditionEvent.Condition before = previous.get(entry.getKey());
            if (before != null && before != entry.getValue()) {
                MinecraftForge.EVENT_BUS.post(new ShipConditionEvent.SubsystemChanged(observer,
                        entry.getKey(), before, entry.getValue()));
            }
        }
        return measured;
    }
}
