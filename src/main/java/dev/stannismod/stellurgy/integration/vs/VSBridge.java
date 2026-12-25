package dev.stannismod.stellurgy.integration.vs;

import dev.stannismod.stellurgy.api.FreeFlightPhysics;
import dev.stannismod.stellurgy.api.event.ShipLifecycleEvent;
import dev.stannismod.stellurgy.entity.EntityDummy;
import net.minecraft.entity.Entity;
import net.minecraft.tileentity.TileEntity;
import net.minecraft.util.math.AxisAlignedBB;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.ChunkPos;
import net.minecraft.util.math.Vec3d;
import net.minecraft.world.World;
import org.apache.logging.log4j.Logger;
import org.joml.Quaterniond;
import org.joml.Vector3d;
import org.joml.Vector3dc;
import org.valkyrienskies.mod.common.entity.EntityShipMovementData;
import org.valkyrienskies.mod.common.ships.ShipData;
import org.valkyrienskies.mod.common.config.VSConfig;
import org.valkyrienskies.mod.common.ships.block_relocation.BlockFinder;
import org.valkyrienskies.mod.common.ships.block_relocation.SpatialDetector;
import org.valkyrienskies.mod.common.ships.entity_interaction.EntityShipMountData;
import org.valkyrienskies.mod.common.ships.entity_interaction.IDraggable;
import org.valkyrienskies.mod.common.ships.ship_transform.ShipTransform;
import org.valkyrienskies.mod.common.ships.ship_world.PhysicsObject;
import org.valkyrienskies.mod.common.ships.ship_world.WorldServerShipManager;
import org.valkyrienskies.mod.common.util.ValkyrienUtils;
import org.valkyrienskies.api.TransformType;

import java.util.LinkedHashMap;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

/**
 * The Valkyrien Skies-facing side of the integration. Every reference to an
 * {@code org.valkyrienskies.*} type lives in this package's bridge classes,
 * never in {@link VSIntegration}.
 *
 * <p><b>This class no longer promises what it used to, and the promise is removed rather than
 * quietly left standing.</b> It said the JVM loads it only when
 * {@code VSIntegration.isAvailable()} is true, "so its VS imports never need to resolve on a Stellurgy
 * install without VS". There is no such install — the substrate is compiled into this jar — and as
 * of 2026-09-22 no caller gates on that method at all, so the sentence described a discipline
 * nobody was keeping. The split survives because it is a clean seam and a unit test pins it: Stellurgy's
 * own types stay loadable without touching a physics type, which keeps the dependency legible and
 * keeps one place to look when the substrate's API moves.</p>
 */
final class VSBridge {

    private VSBridge() {}

    static void onValkyrienSkiesPresent(Logger logger) {
        // Touch a stable VS API type to anchor the compile dependency and to
        // prove, at runtime, that the VS classpath actually resolved.
        logger.info("Valkyrien Skies detected — true-spaceship integration active (API root: {}).",
                ValkyrienUtils.class.getName());
    }

    /** How a tier-2 craft's blocks are found — one answer, because the refusal question below must ask
     *  exactly what the queued spawn will do. A method, not a field: nothing here is state. */
    private static BlockFinder.BlockFinderType tier2BlockSearch() {
        return BlockFinder.BlockFinderType.FIND_ALL_BLOCKS;
    }

    /**
     * Would the substrate drop the tier-2 craft whose flight computer is at {@code afcPos}, inside
     * {@code footprint}, if it were queued now? {@code null} when it would build it. The same search and
     * the same rule as the spawn drain, run on the world as it stands.
     */
    static VSIntegration.AssemblyRefusal assemblyRefusal(World world, BlockPos afcPos,
                                                        net.minecraft.world.gen.structure.StructureBoundingBox footprint) {
        WorldServerShipManager.SpawnRefusal refusal = ValkyrienUtils.getServerShipManager(world)
                .refusalFor(afcPos, tier2BlockSearch(), footprint);
        if (refusal == null) {
            return null;
        }
        // TOO_LARGE and REACH_EXCEEDED are the only refusals this search can produce: the substrate's
        // bedrock refusal is raised only by its FIND_ALLOWED_BLOCKS detector, and FIND_ALL_BLOCKS takes
        // every block but air and fluid.
        if (refusal == WorldServerShipManager.SpawnRefusal.TOO_LARGE) {
            return VSIntegration.AssemblyRefusal.TOO_LARGE;
        }
        if (refusal == WorldServerShipManager.SpawnRefusal.REACH_EXCEEDED) {
            return VSIntegration.AssemblyRefusal.REACH_EXCEEDED;
        }
        throw new IllegalStateException("a spawn refusal the tier-2 search cannot produce: " + refusal);
    }

    /**
     * Assemble the connected structure seeded at {@code afcPos} into a movable
     * ship. This is the player-less equivalent of VS's
     * {@code assembleShipAsOrderedByPlayer}: create a ship keyed on the anchor
     * block, then queue VS to relocate every connected block into it. Called
     * server-side; the ship does not exist when this returns, but NOT because the
     * work happens on another thread — it does not. The queue is drained
     * synchronously on the game thread, in the physics mod's own world tick at
     * {@code WorldTickEvent} phase END, so the relocation lands on the NEXT tick of
     * this world and never later: a spawn that is refused there is dropped, not
     * retried. Anything waiting on the assembly should therefore expect it within a
     * tick or two, and treat a longer wait as a failure rather than as slowness.
     *
     * <p>Scope note: this queues the block relocation only. Making the resulting
     * ship pilotable (thrust, attitude) is handled by the flight-control layer;
     * runtime behaviour can only be exercised with VS actually installed, not in a
     * headless test.</p>
     */
    static UUID assembleTier2Ship(World world, BlockPos afcPos, Logger logger, UUID name,
                                  ShipLifecycleEvent.Cause cause,
                                  net.minecraft.world.gen.structure.StructureBoundingBox footprint) {
        // ONE SHIP, ONE IDENTITY, and this signature is the last place it could have been broken.
        // There used to be three overloads here: one with no identity at all, one with an identity
        // and no durable name, and one with both as separate values. The first two ASSEMBLED A
        // NAMELESS SHIP — the substrate minted its own uuid and nothing else in the game could name
        // the craft — and being package-private made them reachable from anywhere in this package,
        // which is the whole port. The facade's enforcement (scan the footprint for the flight
        // computer, take its name) is worth nothing while a door beside it opens on the same room.
        //
        // So: ONE form, and the name is REQUIRED. Refused rather than defaulted, because a default
        // here is precisely the silent divergence the rule exists to abolish.
        //
        // `cause` is not an identity and is not defaulted either: it is WHY the craft is appearing,
        // and only the caller knows it. A paste and a new build arrive here as the same blocks
        // through the same call, and the ship-was-named announcement must still tell a consumer
        // whether to mint a durable record for a new vessel or reattach to the one it already had.
        if (name == null) {
            logger.error("[SPACE] refusing to assemble a tier-2 ship at {}: no durable name was"
                    + " given, and a nameless craft takes a substrate-minted id that nothing else"
                    + " in the game knows. The name comes from the craft's own flight computer.",
                    afcPos);
            return null;
        }
        // The identity IS the name. `adoptOwnRemnant` still runs on it: a crossing cuts the blocks
        // out of the source world and the substrate's registry entry can outlive them, blockless.
        // That remnant IS this ship, so it is dropped here and the assembly re-registers the same
        // identity around the blocks that actually arrived. See {@link #adoptOwnRemnant}.
        // A refused identity refuses the ASSEMBLY: the alternative is a substrate-minted uuid beside the
        // name, two ids for one craft, which PORT-13 forbids. Not reached from a correct build — the
        // facade re-mints the name on the same predicate before it gets here.
        if (adoptOwnRemnant(world, name, logger) == null) {
            return null;
        }
        ShipData ship = ValkyrienUtils.createNewShip(world, afcPos, name);
        WorldServerShipManager manager = ValkyrienUtils.getServerShipManager(world);
        manager.queueShipSpawn(ship, afcPos, tier2BlockSearch(), cause, footprint);
        logger.info("Queued tier-2 ship assembly at {} (ship '{}', {}).", afcPos, ship.getName(), ship.getUuid());
        return ship.getUuid();
    }

    /**
     * The footprint a craft already flying has in its shipyard: the chunk claim of the ship managing
     * {@code afcPos}, over the full column — the claim holds that craft and nothing else. {@code null}
     * when no ship manages that block.
     */
    static net.minecraft.world.gen.structure.StructureBoundingBox shipyardFootprint(World world, BlockPos afcPos) {
        AxisAlignedBB claim = claimBounds(ValkyrienUtils.getShipManagingBlock(world, afcPos).orElse(null));
        return claim == null ? null : new net.minecraft.world.gen.structure.StructureBoundingBox(
                (int) claim.minX, 0, (int) claim.minZ, (int) claim.maxX - 1, 255, (int) claim.maxZ - 1);
    }

    /** What a refusal means, for a log line or a player: the substrate's limits are only readable here. */
    static String describe(VSIntegration.AssemblyRefusal refusal) {
        switch (refusal) {
            case TOO_LARGE:
                return "it has more than " + VSConfig.maxDetectedShipSize + " blocks";
            case REACH_EXCEEDED:
                return "it extends more than " + SpatialDetector.MAX_REACH + " blocks from its flight computer";
            case NO_FLIGHT_COMPUTER:
                return "the hull carries no flight computer";
            default:
                throw new IllegalStateException("an assembly refusal with no description: " + refusal);
        }
    }

    /**
     * Decide whether {@code wanted} may be used as the identity of a ship about to be assembled in
     * {@code world}, clearing this ship's own remnant if one is in the way. Returns the identity to
     * assemble with, or {@code null} to mint a fresh one.
     *
     * <p>What may hold the identity, and what each case means:</p>
     * <ul>
     *   <li><b>Nothing</b> — the ordinary case for a crossing into another world. Keep it.</li>
     *   <li><b>A BLOCKLESS registry entry</b> — this same ship's remnant, left registered after its
     *       blocks were cut out of this world. It owns nothing and still answers position lookups,
     *       which is the state that misdirects an arrival. Drop it and keep the identity; the
     *       assembly re-registers it around the blocks that actually arrived. A physics object may
     *       still be loaded for such a remnant on a SAME-WORLD crossing: that one is not touched
     *       here, because the physics mod collects a blockless ship in its own destroy pass, which
     *       runs immediately before the spawn queue is drained.</li>
     *   <li><b>A ship with BLOCKS, or a loaded physics object with no registry entry</b> — a real,
     *       live ship (or a stranded object), and re-using its identity would put two ships under one
     *       name; the physics mod throws on the second, out of the world tick. Refuse: log loudly,
     *       naming both sides; the caller refuses the assembly. A fresh identity is not an option — it
     *       would give one craft two ids (PORT-13).</li>
     * </ul>
     */
    private static UUID adoptOwnRemnant(World world, UUID wanted, Logger logger) {
        if (wanted == null) {
            return null;
        }
        ShipData existing = shipByUuid(world, wanted);
        PhysicsObject loaded = ValkyrienUtils.getServerShipManager(world).getPhysObjectFromUUID(wanted);
        if (existing == null && loaded == null) {
            return wanted;
        }
        int blocks = existing == null || existing.getBlockPositions() == null
                ? -1 : existing.getBlockPositions().size();
        if (blocks == 0) {
            // Through the manager, which announces the removal and gives the claim back: this record's
            // registration ends here.
            ValkyrienUtils.getServerShipManager(world).deregisterBlocklessRemnant(wanted);
            logger.info("[SPACE] adopted this ship's own blockless remnant in dim {} ({} '{}',{} still "
                            + "loaded) - the arriving ship keeps its identity",
                    world.provider.getDimension(), wanted, existing.getName(),
                    loaded == null ? " not" : "");
            return wanted;
        }
        logger.error("[SPACE] refusing to keep ship identity {} in dim {}: it is held by a LIVE ship "
                        + "('{}', {} blocks, {} loaded) - the assembly is refused: a fresh identity would "
                        + "give one craft two ids",
                wanted, world.provider.getDimension(),
                existing == null ? "not registered" : existing.getName(), blocks,
                loaded == null ? "not" : "IS");
        return null;
    }

    /**
     * The registered ship with this {@code uuid}, or {@code null}. Identity, not proximity: the
     * caller that knows WHICH ship it means must never go through
     * {@link #nearestQueryableShip} — that one answers for whatever craft happens to be closest,
     * including a stranger parked in the same world.
     */
    private static ShipData shipByUuid(World world, UUID uuid) {
        if (uuid == null) {
            return null;
        }
        return ValkyrienUtils.getQueryableData(world).getShip(uuid).orElse(null);
    }

    /**
     * The same identity lookup, for the one collaborator inside this package that needs the physics
     * record itself rather than a copy of some field from it: {@link ShipInertiaWriter}. Package-
     * private on purpose — a physics-engine type must not travel further than this package, which is
     * the whole point of keeping the boundary here.
     */
    static ShipData shipDataByUuid(World world, UUID uuid) {
        return world == null ? null : shipByUuid(world, uuid);
    }

    /**
     * Whether {@code world}'s ship registry holds the ship {@code uuid}, loaded or not. Answers a boolean
     * so the facade can expose it without naming the physics record type.
     */
    static boolean isShipRegistered(World world, UUID uuid) {
        return world != null && uuid != null && shipByUuid(world, uuid) != null;
    }

    /**
     * Sends {@code to} the substrate's ship-index message naming {@code ship} as loaded (or, with
     * {@code load} false, unloaded) in {@code dimension} — the message the substrate's server sends when a
     * ship enters or leaves a player's view.
     */
    static void sendShipIndexEntry(net.minecraft.entity.player.EntityPlayerMP to, int dimension, UUID ship,
                                   boolean load) {
        org.valkyrienskies.mod.common.network.ShipIndexDataMessage index =
                new org.valkyrienskies.mod.common.network.ShipIndexDataMessage();
        index.setDimensionID(dimension);
        if (load) {
            index.addLoadUUID(ship);
        } else {
            index.addUnloadUUID(ship);
        }
        dev.stannismod.stellurgy.Stellurgy.instance.valkyrienSkies.physWrapperNetwork.sendTo(index, to);
    }

    /**
     * The physics record of the ship NAMED by {@code uuid}, as
     * {@code [mass, comX, comY, comZ]} in the ship's own frame, or {@code null} when this world holds
     * no such ship.
     *
     * <p>Exists so a test can see the number the mass model wrote. Without it the substitution of Stellurgy's
     * per-block table for the engine's flat one is invisible to every tier: the whole server suite went
     * green before and after that change, because nothing in it ever asked a ship what it weighed.</p>
     */
    static double[] shipInertiaById(World world, String shipId) {
        if (world == null || shipId == null) {
            return null;
        }
        UUID uuid;
        try {
            uuid = UUID.fromString(shipId);
        } catch (IllegalArgumentException notAUuid) {
            return null;
        }
        ShipData ship = shipByUuid(world, uuid);
        if (ship == null) {
            return null;
        }
        return new double[] {
                ship.getInertiaData().getGameTickMass(),
                ship.getInertiaData().getGameTickCenterOfMass().x(),
                ship.getInertiaData().getGameTickCenterOfMass().y(),
                ship.getInertiaData().getGameTickCenterOfMass().z()
        };
    }

    /**
     * The subspace shipyard box of the ship NAMED by {@code uuid}, or {@code null} when this world
     * holds no such ship. The identity-keyed twin of {@link #shipyardBoundsAt}: same box, but it
     * cannot answer for a neighbour's craft.
     */
    static AxisAlignedBB shipyardBoundsOf(World world, UUID uuid) {
        return claimBounds(shipByUuid(world, uuid));
    }

    /**
     * The subspace position of the flight computer aboard the LOADED ship named by {@code uuid}, or
     * {@code null} when this world has no such ship loaded or it carries none.
     *
     * <p>Read from the physics engine's own set of the ship's force controllers, which is the set its
     * physics tick drives: the flight computer is one of them, registered as its tile is set into the
     * ship's chunks — before the ship is announced as assembled or loaded — and replaced, not
     * duplicated, when a chunk reload rebuilds it. So "which computer flies this ship" and "which
     * computer this answers" are one fact. An unloaded ship has no such set and gets {@code null}: the
     * question is about a craft the physics is running.</p>
     *
     * <p>Where a hull carries more than one computer, the lowest position by x, then y, then z — the
     * order the shipyard scan this replaced visited them in.</p>
     */
    static BlockPos flightComputerOfLoadedShip(World world, UUID uuid) {
        if (world == null || world.isRemote || uuid == null) {
            return null;
        }
        PhysicsObject physo = ValkyrienUtils.getServerShipManager(world).getPhysObjectFromUUID(uuid);
        if (physo == null) {
            return null;
        }
        BlockPos first = null;
        for (org.valkyrienskies.mod.common.physics.IPhysicsBlockController controller
                : physo.getPhysicsControllersInShip()) {
            if (!(controller instanceof dev.stannismod.stellurgy.tile.TileAdvancedFlightComputer)
                    || ((dev.stannismod.stellurgy.tile.TileAdvancedFlightComputer) controller).isInvalid()) {
                continue;
            }
            BlockPos at = controller.getNodePos();
            if (first == null || at.getX() < first.getX()
                    || (at.getX() == first.getX() && (at.getY() < first.getY()
                    || (at.getY() == first.getY() && at.getZ() < first.getZ())))) {
                first = at;
            }
        }
        return first;
    }

    /**
     * {@code shipId} when this world's registry holds the record of that ship, else {@code null}. The
     * record's uuid IS the craft's durable name (PORT-13), so this is a registry lookup by id and
     * nothing more.
     */
    static UUID registeredShipUuid(World world, UUID shipId) {
        return ValkyrienUtils.getQueryableData(world).getShip(shipId).isPresent() ? shipId : null;
    }

    /**
     * The body&rarr;world attitude of the ship managing the block at {@code pos}, as
     * a Stellurgy-core {@link FreeFlightPhysics.Quat}, or {@code null} if no ship manages
     * it yet. This is the ship's own transform (VS is the source of truth); Free
     * Flight integrates the pilot's body rates over it each tick.
     */
    static FreeFlightPhysics.Quat getShipAttitude(World world, BlockPos pos) {
        Optional<PhysicsObject> managing = ValkyrienUtils.getPhysoManagingBlock(world, pos);
        if (!managing.isPresent()) {
            return null;
        }
        Quaterniond q = managing.get().getShipData().getShipTransform()
                .rotationQuaternion(TransformType.SUBSPACE_TO_GLOBAL);
        return new FreeFlightPhysics.Quat(q.w, q.x, q.y, q.z);
    }

    /**
     * The attitude the ship managing the block at {@code pos} had at the PREVIOUS game tick, as
     * {@code {w,x,y,z}}, or {@code null} if no ship manages it. With {@link #getShipAttitude} it is the
     * pair a frame interpolates between; the ship advances both together once per tick.
     */
    static double[] shipPrevAttitude(World world, BlockPos pos) {
        Optional<PhysicsObject> managing = ValkyrienUtils.getPhysoManagingBlock(world, pos);
        return managing.isPresent() ? prevTickRotation(managing.get()) : null;
    }

    /** {@link #shipPrevAttitude}'s by-id sibling: the previous-tick attitude of ship {@code shipId}. */
    static double[] shipPrevAttitudeForId(World world, String shipId) {
        try {
            PhysicsObject physo = physoById(world, shipId);
            return physo == null ? null : prevTickRotation(physo);
        } catch (Throwable ignored) {
            return null;
        }
    }

    /** The previous tick's rotation; a ship that has not ticked yet has no previous tick and answers
     *  its current one, which is what an interpolation over a ship that has not moved means. */
    private static double[] prevTickRotation(PhysicsObject physo) {
        ShipTransform prev = physo.getShipData().getPrevTickShipTransform();
        Quaterniond q = (prev != null ? prev : physo.getShipData().getShipTransform())
                .rotationQuaternion(TransformType.SUBSPACE_TO_GLOBAL);
        return new double[]{q.w, q.x, q.y, q.z};
    }

    /**
     * Where the loaded ship managing the block at {@code pos} held that block's CENTRE at the previous
     * game tick, as world {@code [x,y,z]}; {@code null} when no loaded ship manages it or it has no
     * previous tick yet.
     *
     * <p>That is the pose the entities aboard were placed by during the tick just run: the ship moves
     * at the END of a world tick, after the entities tick, so until the next tick runs a rider stands
     * where this answers rather than where the current pose has his block.</p>
     */
    static double[] blockCentreAtPrevTick(World world, BlockPos pos) {
        Optional<PhysicsObject> managing = ValkyrienUtils.getPhysoManagingBlock(world, pos);
        if (!managing.isPresent()) {
            return null;
        }
        ShipTransform prev = managing.get().getShipData().getPrevTickShipTransform();
        if (prev == null) {
            return null;
        }
        Vec3d centre = prev.transform(new Vec3d(pos.getX() + 0.5, pos.getY() + 0.5, pos.getZ() + 0.5),
                TransformType.SUBSPACE_TO_GLOBAL);
        return new double[]{centre.x, centre.y, centre.z};
    }

    /**
     * The world-frame POSITION {@code [x,y,z]} of the ship managing the block at {@code pos}
     * (its transform position — where the ship's pose actually is right now), or {@code null}
     * if no ship manages it. Managed-block-keyed like {@link #getShipAttitude}, so on a shared
     * server each flight computer reads its OWN ship's position — a nearest-ship read could
     * answer for a neighbour's craft. The entry ceiling check compares this against the launch
     * dimension's orbit height each tick.
     */
    /**
     * Whether the substrate steps the physics of the ship managing the block {@code pos}: its initial-ticks
     * delay is over and its resolver has the surrounding chunks — the two conditions the physics loop
     * selects ships on, and the pair {@code ShipLifecycleEvent.ShipUsable} is announced for. False for a
     * block no ship manages.
     */
    static boolean shipPhysicsSteps(World world, BlockPos pos) {
        Optional<PhysicsObject> managing = ValkyrienUtils.getPhysoManagingBlock(world, pos);
        return managing.isPresent() && managing.get().isPhysicsReady()
                && managing.get().getCachedSurroundingChunks() != null;
    }

    static double[] shipWorldPosition(World world, BlockPos pos) {
        Optional<PhysicsObject> managing = ValkyrienUtils.getPhysoManagingBlock(world, pos);
        if (!managing.isPresent()) {
            return null;
        }
        Vec3d p = managing.get().getShipData().getShipTransform().getShipPositionVec3d();
        return new double[]{p.x, p.y, p.z};
    }

    /**
     * The physics mod's hard ceiling for a ship's world-frame altitude in {@code world}: VS clamps
     * every ship's pose there to this Y each physics step, so no ship can climb above it under any
     * thrust, whatever Stellurgy believes about orbit heights.
     */
    static double shipYPositionMaximum(World world) {
        return org.valkyrienskies.mod.common.physics.ShipAltitudeBand.of(world).upper();
    }

    /**
     * Widen {@code world}'s ship altitude band so it covers AT LEAST {@code [floor, ceiling]}. The
     * space cells realize ship poses megablocks from the stock values, and a ship's own thrust can
     * never carry it past either clamp - so the band must cover the whole pose range BEFORE the first
     * ship arrives, deterministically, not be ratcheted up teleport-by-teleport. Never narrows a band
     * the operator configured wider, and never touches the configuration: the widening belongs to the
     * world and ends with it.
     */
    static void coverShipAltitudeBand(World world, double floor, double ceiling) {
        org.valkyrienskies.mod.common.physics.ShipAltitudeBand.of(world).cover(floor, ceiling);
    }

    /**
     * Seconds of simulated physics time the substrate runs per game tick — the rate a quantity the
     * physics loop integrates accumulates per STEP, never per tick: how many steps fall in a tick
     * depends on how loaded each thread is.
     */
    static double simulatedSecondsPerTick() {
        return org.valkyrienskies.mod.common.config.VSConfig.getTimeSimulatedPerTick();
    }

    /**
     * How far a player may be from a ship before the substrate unloads its physics, in blocks — the
     * radius every "is this ship still simulated" question is implicitly bounded by.
     */
    static double shipUnloadDistance() {
        return org.valkyrienskies.mod.common.config.VSConfig.SHIP_LOADING_SETTINGS.unloadDistance;
    }

    /**
     * The WORLD position of the seat block at ship-subspace {@code seatPos}, as
     * {@code [x, y, z]}, or {@code null} if no ship manages it. The seat block lives in the
     * ship's subspace (a fixed shipyard region) but is rendered — and must be occupied by its
     * seated pilot — at the ship's live world location; this maps its subspace centre through the
     * ship transform ({@code SUBSPACE_TO_GLOBAL}) so a rider can be glued to the moving ship.
     * The {@code +0.2} vertical offset mirrors the mount point {@code BlockPilotSeat} spawns at.
     * Only primitive/MC types cross back to Stellurgy core.
     */
    static double[] seatWorldPosition(World world, BlockPos seatPos) {
        Optional<PhysicsObject> managing = ValkyrienUtils.getPhysoManagingBlock(world, seatPos);
        return managing.isPresent()
                ? seatWorldFrom(managing.get().getShipData().getShipTransform(), seatPos)
                : null;
    }

    /**
     * The WORLD position of the seat block at ship-subspace {@code seatPos} on a ship the REGISTRY knows —
     * loaded or not — or {@code null} if no registered ship owns that block. It gives the same answer as
     * {@link #seatWorldPosition} whenever that one answers at all; only the lookup differs, because a
     * ship's pose lives on its {@code ShipData} and outlives every load and unload.
     *
     * <p>It exists because a ship's LOADED state is not a fact about the ship: VS re-decides it every tick
     * from player proximity. A crew re-seat on arrival is exactly the case with nobody near yet — the crew
     * are carried across BY the re-seat — so keying the seat's position on a loaded physics object made
     * the re-seat depend on Stellurgy force-loading the ship against VS's own unload of it. It does not need to.
     *
     * <p>NOT a drop-in replacement: a caller that reads {@code null} as "this rider is no longer on a LIVE
     * ship" (the dismount hold) is asking the physo-keyed question and must keep asking it. What both
     * share — and what the "a seat still lying at the paste site must not pass" discrimination actually
     * rests on — is that neither lookup resolves anything outside the shipyard region.
     */
    static double[] registeredSeatWorldPosition(World world, BlockPos seatPos) {
        Optional<ShipData> ship = ValkyrienUtils.getShipManagingBlock(world, seatPos);
        return ship.isPresent() ? seatWorldFrom(ship.get().getShipTransform(), seatPos) : null;
    }

    /**
     * The WORLD position of an arbitrary SUBSPACE point {@code (sx,sy,sz)} on the ship that manages
     * {@code managedBlock}, taken off the REGISTRY — loaded or not — or {@code null} when no
     * registered ship owns that block.
     *
     * <p>{@link #registeredSeatWorldPosition}'s continuous twin, and it exists for the same reason:
     * a crew re-seat on arrival is carrying the only bodies that would make the ship load, so it
     * cannot be gated on the ship being loaded. A seat lands on a block and gets the mount-point
     * fudge; a crew member on his feet stands at a continuous deck point and gets none — the point
     * handed in here is already exactly where he belongs.</p>
     */
    static double[] registeredSubspacePointToWorld(World world, BlockPos managedBlock,
                                                   double sx, double sy, double sz) {
        Optional<ShipData> ship = ValkyrienUtils.getShipManagingBlock(world, managedBlock);
        if (!ship.isPresent()) {
            return null;
        }
        Vec3d w = ship.get().getShipTransform()
                .transform(new Vec3d(sx, sy, sz), TransformType.SUBSPACE_TO_GLOBAL);
        return new double[]{w.x, w.y, w.z};
    }

    /**
     * Adds or releases a load hold on the ship identified by {@code shipUuid} in {@code world}.
     * Server side, game thread only; silently does nothing on a client world or an unknown ship id
     * (releasing a hold whose ship is already gone is a no-op on the manager side too).
     */
    static void setShipLoadHeld(World world, String shipUuid, boolean held) {
        if (world == null || world.isRemote || shipUuid == null || shipUuid.isEmpty()) {
            return;
        }
        WorldServerShipManager manager = ValkyrienUtils.getServerShipManager(world);
        if (manager == null) {
            return;
        }
        final UUID uuid;
        try {
            uuid = UUID.fromString(shipUuid);
        } catch (IllegalArgumentException notAUuid) {
            return;
        }
        manager.setShipLoadHeld(uuid, held);
    }

    /** The one place a seat's subspace block is mapped through a ship transform. The {@code +0.2}
     *  vertical offset mirrors the mount point {@code BlockPilotSeat} spawns at. */
    private static double[] seatWorldFrom(ShipTransform transform, BlockPos seatPos) {
        Vec3d subspaceSeat = new Vec3d(seatPos.getX() + 0.5, seatPos.getY() + 0.2, seatPos.getZ() + 0.5);
        Vec3d worldSeat = transform.transform(subspaceSeat, TransformType.SUBSPACE_TO_GLOBAL);
        return new double[]{worldSeat.x, worldSeat.y, worldSeat.z};
    }

    /**
     * The world-frame linear velocity {@code [x,y,z]} (blocks/second) of the ship managing the
     * block at {@code pos}, or {@code null} if no ship manages it. Lets the flight computer capture
     * the ship's live velocity as a body-frame setpoint when the pilot re-enables Flight Assist, so
     * the cruise control engages at the current speed instead of jerking to a stop.
     */
    static double[] shipLinearVelocity(World world, BlockPos pos) {
        Optional<PhysicsObject> managing = ValkyrienUtils.getPhysoManagingBlock(world, pos);
        if (!managing.isPresent()) {
            return null;
        }
        Vector3dc v = managing.get().getPhysicsData().getLinearVelocity();
        return new double[]{v.x(), v.y(), v.z()};
    }

    /** Whether VS's per-world ship manager is attached to {@code world} (i.e. VS ships can live
     *  there). Defensive: any failure to consult VS is treated as "no support". */
    static boolean hasShipSupport(World world) {
        try {
            return ValkyrienUtils.getServerShipManager(world) != null;
        } catch (Throwable t) {
            return false;
        }
    }

    /** Enable physics on the ship managing the block at {@code pos}, if any (a safe no-op
     *  otherwise). Lets the Advanced Flight Computer tile activate its own ship's physics.
     *  THE PARKING HANDBRAKE: a craft someone deliberately parked (a transit, a relocation
     *  teleport, an explicit park) is refused here — the computer's enable is what lets a
     *  never-flown hull obey gravity, and without this check that same law un-parks a parked
     *  craft one tick after every park, which is the seam that ejected transit pairs and lifted
     *  parked decks. Un-parking is an explicit act ({@code unparkShip*}), never a side effect. */
    static void ensureShipPhysicsEnabled(World world, BlockPos pos) {
        Optional<PhysicsObject> managing = ValkyrienUtils.getPhysoManagingBlock(world, pos);
        if (managing.isPresent()) {
            ShipData shipData = managing.get().getShipData();
            if (!shipData.isParked()) {
                shipData.setPhysicsEnabled(true);
            }
        }
    }

    /** Number of Valkyrien Skies ships currently loaded in {@code world}. */
    /**
     * The three gates Valkyrien Skies applies before it ticks a ship's physics at all, plus the size
     * of that ship's force-controller set, as
     * {@code [physicsReady, physicsEnabled, hasChunkCache, controllerCount]} (booleans as 0/1), or
     * {@code null} when the id names no ship loaded here.
     *
     * <p>Diagnostic. A ship that ignores every command has several readings that need opposite
     * fixes — its physics never ticks, it ticks but carries no controller, or it ticks with a
     * controller whose force is overwritten — and the gate values tell them apart directly instead of
     * by inference. The gates are read from {@code VSWorldPhysicsLoop}'s own selection test, so this
     * reports what that loop decides, not a restatement of it.</p>
     */
    static int[] shipPhysicsGatesById(World world, String shipId) {
        PhysicsObject physo = shipById(world, shipId);
        if (physo == null) {
            return null;
        }
        return new int[]{
                physo.isPhysicsReady() ? 1 : 0,
                physo.isPhysicsEnabled() ? 1 : 0,
                physo.getCachedSurroundingChunks() != null ? 1 : 0,
                physo.getPhysicsControllersInShip().size()};
    }

    /**
     * Is {@code uuid} held in {@code world} by a ship that still has BLOCKS — i.e. a real craft
     * rather than the blockless remnant of one that has left?
     *
     * <p>Read-only, and that is the point: {@link #adoptOwnRemnant} asks the same question but
     * disposes of a remnant as it goes, which a caller deciding what to do BEFORE an assembly cannot
     * afford. A {@code true} here means the identity is genuinely taken by something alive.</p>
     */
    static boolean identityHeldByLiveShip(World world, UUID uuid) {
        if (world == null || uuid == null) {
            return false;
        }
        ShipData existing = shipByUuid(world, uuid);
        PhysicsObject loaded = ValkyrienUtils.getServerShipManager(world).getPhysObjectFromUUID(uuid);
        if (existing == null && loaded == null) {
            return false;
        }
        int blocks = existing == null || existing.getBlockPositions() == null
                ? -1 : existing.getBlockPositions().size();
        return blocks != 0;
    }

    /**
     * Every LOADED ship in {@code world} as identity → world bounding box, in one pass.
     *
     * <p>One pass and one map because the caller's question is about PAIRS: asking per ship would
     * walk the manager once per craft and could read two boxes a tick apart, which for a question
     * about whether two hulls overlap is the difference between a meeting and a near miss.</p>
     */
    static java.util.Map<String, AxisAlignedBB> loadedShipBoxes(World world) {
        java.util.Map<String, AxisAlignedBB> out = new java.util.LinkedHashMap<>();
        for (PhysicsObject physo : ValkyrienUtils.getServerShipManager(world).getAllLoadedThreadSafe()) {
            AxisAlignedBB box = physo.getShipBoundingBox();
            if (box != null) {
                out.put(physo.getShipData().getUuid().toString(), box);
            }
        }
        return out;
    }

    /**
     * Every ship in {@code world}'s REGISTRY, described one per entry: its substrate id, Stellurgy's durable
     * name, how many blocks it owns, whether anything has it loaded, and whether it has been declared
     * finished.
     *
     * <p><b>The registry is the half nothing could see.</b> Every existing reading is about LOADED
     * ships — {@code ship-count}, {@code ships-loaded}, {@code shipIdsAt} — so a craft that owns no
     * blocks and nothing has loaded was invisible to every instrument in the tree while still
     * answering position lookups and holding a lane. "Blockless remnants do not accumulate" was
     * therefore not a measured claim on either side; it could not be measured at all.</p>
     *
     * <p>Each entry is a flat map of primitives, so nothing of the substrate's crosses the gate. The
     * fields that matter for a remnant are {@code blocks} (0 is one) and {@code loaded} (false means
     * no destroy pass was ever going to ask about it).</p>
     */
    static java.util.List<java.util.Map<String, Object>> registeredShips(World world) {
        java.util.List<java.util.Map<String, Object>> out = new java.util.ArrayList<>();
        for (ShipData data : ValkyrienUtils.getQueryableData(world).getShips()) {
            java.util.Map<String, Object> one = new LinkedHashMap<>();
            one.put("id", data.getUuid().toString());
            one.put("blocks", data.getBlockPositions() == null ? -1 : data.getBlockPositions().size());
            one.put("loaded", ValkyrienUtils.getServerShipManager(world)
                    .getPhysObjectFromUUID(data.getUuid()) != null);
            one.put("dead", data.isDead());
            out.add(one);
        }
        return out;
    }

    /**
     * TEST-ONLY FAULT INJECTION: put a registered, blockless, unloaded ship record into {@code world}
     * and answer with its uuid and whether the registry holds THAT record, read immediately after, on
     * this same call.
     *
     * <p>This plants exactly the garbage the manager's registry sweep exists to collect: a record in
     * the registry, owning no blocks, with no physics object and no queue holding it. Production
     * makes one whenever a hull is cut out of a world and nothing loaded is left for the destroy
     * pass to walk. It is planted rather than provoked because provoking it means winning a race —
     * cutting a ship and unloading it inside the same tick — and a garbage collector's test should
     * be able to state its arrangement rather than hope for it.</p>
     *
     * <p><b>The registration is read here, not by a later probe call.</b> Two probe commands are
     * separated by a complete world pass, so the sweep can have run in between: a test that planted
     * garbage and then asked a second command whether the record is registered would read the state
     * AFTER collection and could not tell a working sweep from a plant that never happened. The
     * answer returned here is the one that proves the arrangement.</p>
     */
    static String[] strandBlocklessRecord(World world, BlockPos anchor) {
        ShipData stranded = ValkyrienUtils.createNewShip(world, anchor);
        ValkyrienUtils.getQueryableData(world).addShip(stranded);
        return new String[] {stranded.getUuid().toString(),
                Boolean.toString(shipByUuid(world, stranded.getUuid()) != null)};
    }

    /**
     * Force every known ship in {@code world} loaded and physics-enabled. VS only loads a
     * ship when a player is near its wrapper; a ship freshly assembled with no player
     * nearby (e.g. an automated server) stays in the registry but unloaded — it never
     * ticks, drives, or appears in the loaded set. This queues a load and enables physics
     * for each. Returns how many ships it requested. (In real play a nearby client loads
     * the ship itself; this is the headless/no-observer equivalent.)
     */
    /**
     * Queue an immediate load for every registered ship in {@code world} that is not loaded yet, and
     * answer {@code [requested, alreadyLoaded]}.
     *
     * <p>BOTH numbers, because {@code requested == 0} has two meanings a caller must be able to tell
     * apart: nothing needed loading, or there was nothing there at all. The single count this
     * returned until 2026-09-16 could not, and a test read it as "the ship is loadable" — which it
     * stopped being the day the server began holding ships loaded and the honest answer became
     * zero.</p>
     */
    /**
     * Enable physics on the registered ship {@code uuid} and queue its load unless it is loaded:
     * {@code -1} when {@code world} registers no such ship, {@code 0} when it was already loaded,
     * {@code 1} when a load was requested. Not {@code isShipInUse}, for the reason
     * {@link #loadAllShipsCounted} gives.
     */
    static int loadShip(World world, UUID uuid) {
        ShipData ship = shipByUuid(world, uuid);
        if (ship == null) {
            return -1;
        }
        // The handbrake holds through a load: a parked ship loads FROZEN (chunks, physics object
        // and all), and only an explicit unpark switches its physics back on. Loading is not a
        // promise to simulate.
        if (!ship.isParked()) {
            ship.setPhysicsEnabled(true);
        }
        WorldServerShipManager manager = ValkyrienUtils.getServerShipManager(world);
        if (manager.getPhysObjectFromUUID(uuid) != null) {
            return 0;
        }
        manager.queueShipLoad(uuid);
        return 1;
    }

    static int[] loadAllShipsCounted(World world) {
        WorldServerShipManager manager = ValkyrienUtils.getServerShipManager(world);
        int requested = 0;
        int alreadyLoaded = 0;
        for (ShipData ship : ValkyrienUtils.getQueryableData(world).getShips()) {
            // The handbrake holds through a load-all too — see loadShip. A transit ship parked in
            // hyperspace or a station parked at its berth loads frozen; nothing here may wake it.
            if (!ship.isParked()) {
                ship.setPhysicsEnabled(true);
            }
            // Only what is not LOADED. Queueing a load for a ship that already has a PhysicsObject
            // is a request for work that is done — the manager no longer dies of it, but asking is
            // still wrong, and the count returned below would otherwise report the size of the
            // registry rather than the number of loads this call actually asked for.
            //
            // NOT `isShipInUse`, which also answers true for a ship whose chunks are streaming in
            // the background. That ship is not loaded yet, and an IMMEDIATE request for it is the
            // one thing a caller who wants it loaded NOW can do — it is also the exact arrangement
            // `VSDoubleQueuedShipLoadDoesNotKillTheServerE2ETest` is built on, so filtering it here
            // would quietly disarm the test that guards the crash this verb used to aim at.
            if (manager.getPhysObjectFromUUID(ship.getUuid()) != null) {
                alreadyLoaded++;
                continue;
            }
            manager.queueShipLoad(ship.getUuid());
            requested++;
        }
        return new int[]{requested, alreadyLoaded};
    }

    /**
     * The subspace SHIPYARD bounding box (world coordinates, in VS's far-off shipyard region) of the
     * ship NEAREST to {@code (x,y,z)}, or {@code null} if the world holds none. VS stores a ship's
     * blocks in a fixed shipyard keyed by its chunk claim, NOT at the ship's rendered position; to
     * snapshot a ship's actual blocks you must cut THIS region, not the visible AABB. Spans the
     * claim's chunks over the full Y column. Only MC types cross back to Stellurgy core.
     *
     * <p><b>Nearest, not containing, and with NO distance bound</b> — {@link #nearestQueryableShip}
     * walks every registered ship and keeps the smallest distance, so this answers for a craft
     * 51 200 blocks away as readily as for one under the caller's feet, and it answers out of the
     * REGISTRY, which includes ships that are not loaded and the blockless remnants a crossing
     * deliberately leaves behind. This javadoc claimed "the loaded ship whose world BB contains
     * (x,y,z)" until 2026-09-06; the body has never done either of those things, and every caller
     * that trusted the word "contains" was reading a guarantee that was not there.</p>
     *
     * <p>Prefer {@link #shipyardBoundsOf} wherever the caller knows which ship it means. Where a
     * BLOCK is the question, VS answers it exactly — {@code ValkyrienUtils.getShipManagingBlock}
     * tests {@code ChunkClaim.containsBlock} — and that is a different question from this one.</p>
     */
    static AxisAlignedBB shipyardBoundsAt(World world, double x, double y, double z) {
        return claimBounds(nearestQueryableShip(world, x, y, z));
    }

    /** The XZ box of a ship's chunk claim across the full {@code y 0..256} column, or {@code null}. */
    private static AxisAlignedBB claimBounds(ShipData ship) {
        if (ship == null) {
            return null;
        }
        int minCx = Integer.MAX_VALUE, minCz = Integer.MAX_VALUE;
        int maxCx = Integer.MIN_VALUE, maxCz = Integer.MIN_VALUE;
        for (ChunkPos cp : ship.getChunkClaim()) {
            if (cp.x < minCx) minCx = cp.x;
            if (cp.z < minCz) minCz = cp.z;
            if (cp.x > maxCx) maxCx = cp.x;
            if (cp.z > maxCz) maxCz = cp.z;
        }
        if (minCx == Integer.MAX_VALUE) {
            return null;
        }
        return new AxisAlignedBB(minCx * 16, 0, minCz * 16,
                (maxCx + 1) * 16, 256, (maxCz + 1) * 16);
    }

    /**
     * Identity of the queryable ship nearest to {@code (x,y,z)}, or {@code null} if this world holds
     * none. Taken BEFORE a per-ship crossing cuts the ship away, because after the cut the ship is
     * still registered but has no blocks, and a position lookup is no longer a safe way to name it.
     */
    static UUID queryableShipUuidAt(World world, double x, double y, double z) {
        ShipData ship = nearestQueryableShip(world, x, y, z);
        return ship == null ? null : ship.getUuid();
    }

    /**
     * Release {@code uuid}'s registry entry, but ONLY when nothing is loaded that would collect it.
     *
     * <p>Valkyrien Skies collects a ship whose blocks have all gone to air by itself: the destroy pass
     * at the top of its world tick finds the empty block set, deconstructs the ship and deregisters it.
     * That pass walks the LOADED ship objects, though — so it never runs for a ship whose blocks were cut
     * while nothing held it loaded, and that ship's entry would sit in the registry with no blocks and no
     * object behind it, answering every later position lookup in the world and being written to disk with
     * it.</p>
     *
     * <p>So this is the fallback for exactly that case and no other. When a physics object IS loaded, it
     * does nothing and lets VS's own pass do the work — deregistering there would take the ship out from
     * under the accounting that empties its block set, which is the whole reason a crossing must not
     * deregister up front. Returns whether it released anything.</p>
     */
    /**
     * Every ship the REGISTRY knows in {@code world}, as uuid -> its transform position. Loaded or
     * not: the boot-time hyperspace reconciliation runs with nobody near any of these ships, which
     * is exactly the state the loaded set is empty in.
     */
    /**
     * The WORLD-frame bounding box of the registered ship {@code shipUuid}, or {@code null} when
     * this world's registry does not know it.
     *
     * <p>Asked of {@code ShipData}, which is the registry's own record and outlives every load and
     * unload — so this answers for a craft nobody is standing near, which is exactly the craft a
     * crossing is about. It is the hull's ACTUAL extent, not a radius around its pose: a seat block
     * forty metres down a long hull is inside this box and outside any plausible radius.</p>
     */
    static net.minecraft.util.math.AxisAlignedBB shipWorldBoundsOf(World world, UUID shipUuid) {
        for (ShipData ship : ValkyrienUtils.getQueryableData(world).getShips()) {
            if (shipUuid.equals(ship.getUuid())) {
                return ship.getShipBB();
            }
        }
        return null;
    }

    static java.util.Map<UUID, double[]> registeredShipPoses(World world) {
        java.util.Map<UUID, double[]> out = new java.util.LinkedHashMap<>();
        for (ShipData ship : ValkyrienUtils.getQueryableData(world).getShips()) {
            Vec3d p = ship.getShipTransform().getShipPositionVec3d();
            out.put(ship.getUuid(), new double[]{p.x, p.y, p.z});
        }
        return out;
    }

    /**
     * Whether {@code pos} lies in the region Valkyrien Skies reserves for ship blocks.
     *
     * <p>Pure arithmetic on the chunk allocator's own constants, so it answers correctly whether or
     * not VS is running — which is the case that matters. A world that once had ships still has
     * their blocks out there, and their tiles still tick; code that asks "am I on a ship" and gets
     * "no" because VS is absent must not conclude "then I am in the ordinary world".</p>
     */
    static boolean isBlockInShipyard(BlockPos pos) {
        return pos != null && org.valkyrienskies.mod.common.ships.chunk_claims.ShipChunkAllocator
                .isBlockInShipyard(pos);
    }

    /**
     * The uuid of the registered ship whose SHIPYARD claim owns the blocks at world point
     * {@code (x,y,z)}... which is not a question the claim can answer, so this asks the one that is
     * both answerable and right for a PARKED ship: which registered ship's transform sits within
     * {@code radius} of the point. A parked ship does not move, and hyperspace lanes are 2048 blocks
     * apart, so a radius well under half that spacing cannot admit a neighbour.
     */
    static UUID shipUuidNear(World world, double x, double y, double z, double radius) {
        double bestSq = radius * radius;
        UUID best = null;
        for (ShipData ship : ValkyrienUtils.getQueryableData(world).getShips()) {
            Vec3d p = ship.getShipTransform().getShipPositionVec3d();
            double dx = p.x - x, dy = p.y - y, dz = p.z - z;
            double distSq = dx * dx + dy * dy + dz * dz;
            if (distSq < bestSq) {
                bestSq = distSq;
                best = ship.getUuid();
            }
        }
        return best;
    }

    /**
     * Declare the craft {@code uuid} FINISHED: it is collected on the next tick of {@code world},
     * loaded or not.
     *
     * <p>This used to deregister by hand, guarded on the physics mod not holding the ship — and the
     * guard was there because removing a record the substrate is still working with throws out of the
     * world tick and takes a dedicated server with it. The guard was correct and the shape was not:
     * it made Stellurgy responsible for knowing the substrate's own ordering, and it did nothing at all in
     * the case it was guarding, so a craft the substrate was mid-way through kept its registry entry
     * for the life of the world.</p>
     *
     * <p>Marking states the intent and leaves the disposal where the ordering is understood. Nothing
     * here has to ask whether the ship is loaded, in use, or streaming: those are exactly the
     * distinctions the collector already makes, and it now makes them for unloaded ships too.</p>
     */
    /**
     * Tell {@code world}'s ship manager that a crossing is about to cut {@code uuid} out of it into
     * {@code destinationDim}, so the removal that follows is announced as a departure. A null id
     * names no craft, and nothing is declared for it.
     */
    static void declareDeparture(World world, UUID uuid, int destinationDim) {
        if (uuid != null) {
            ValkyrienUtils.getServerShipManager(world).declareDeparture(uuid, destinationDim);
        }
    }

    /** The declared departure did not happen; see {@link #declareDeparture}. */
    static void abandonDeparture(World world, UUID uuid) {
        if (uuid != null) {
            ValkyrienUtils.getServerShipManager(world).abandonDeparture(uuid);
        }
    }

    static boolean discardShip(World world, UUID uuid) {
        if (uuid == null) {
            return false;
        }
        ShipData data = shipByUuid(world, uuid);
        if (data == null) {
            return false;
        }
        // The mounts whose seats stood on this ship go with it — here, at the discard, because
        // their own retire runs only on a tick and a frozen dummy (its chunk unloaded before it
        // ever ticked) never gets one: it would reload under the next ship handed the same claim
        // and re-glue to a seat it never belonged to, carrying its rider onto a ship he never
        // boarded. Riders are set down where they sat; the ship's transform still resolves here,
        // before the mark.
        for (Entity entity : world.loadedEntityList) {
            if (entity instanceof EntityDummy) {
                ((EntityDummy) entity).retireWithItsShip(uuid);
            }
        }
        data.markDead();
        return true;
    }

    /**
     * DIAGNOSTIC: every queryable ship in {@code world} as {@code "x,y,z"} transform positions joined by
     * {@code ";"}. Deliberately asks about NO point — a lookup keyed on a position cannot tell "the ship
     * is not where I asked" from "the lookup cannot see it", and breaking that ambiguity is the whole
     * job. It earned its place immediately: it showed a ship sitting EXACTLY on the pose that a
     * containment-matched lookup had just failed to resolve, which is how that lookup was found wrong.
     * Empty string when VS holds no ships here.
     */
    /**
     * The transform position of the REGISTERED ship {@code uuid} in {@code world} — loaded or not, read
     * off its registry record — or {@code null} when this world registers no such ship.
     */
    static double[] registeredShipPosition(World world, UUID uuid) {
        ShipData ship = world == null ? null : shipByUuid(world, uuid);
        if (ship == null) {
            return null;
        }
        Vec3d p = ship.getShipTransform().getShipPositionVec3d();
        return new double[] {p.x, p.y, p.z};
    }

    /**
     * How far the REGISTERED ship {@code uuid}'s hull reaches from its transform position, read off its
     * registry record (loaded or not): {@code {radius, depthBelow}} — the radius of the smallest sphere
     * about the position that holds the hull's whole block box, and how far the box's lowest corner lies
     * below the position in the world at the ship's present attitude. {@code null} when this world
     * registers no such ship or its record holds no blocks.
     */
    static double[] hullAboutPosition(World world, UUID uuid) {
        ShipData ship = world == null ? null : shipByUuid(world, uuid);
        if (ship == null || ship.getBlockPositions() == null) {
            return null;
        }
        AxisAlignedBB blocks = ship.getBlockPositions().makeAABB();
        if (blocks == null) {
            return null;
        }
        // A block at b fills [b, b+1]: the box's far faces are one past its largest block.
        blocks = blocks.expand(1, 1, 1);
        ShipTransform transform = ship.getShipTransform();
        Vec3d pose = transform.getShipPositionVec3d();
        Vec3d centre = transform.transform(pose, TransformType.GLOBAL_TO_SUBSPACE);
        double radiusSq = 0.0D;
        double lowest = Double.POSITIVE_INFINITY;
        for (int corner = 0; corner < 8; corner++) {
            Vec3d c = new Vec3d((corner & 1) == 0 ? blocks.minX : blocks.maxX,
                    (corner & 2) == 0 ? blocks.minY : blocks.maxY,
                    (corner & 4) == 0 ? blocks.minZ : blocks.maxZ);
            radiusSq = Math.max(radiusSq, c.squareDistanceTo(centre));
            lowest = Math.min(lowest, transform.transform(c, TransformType.SUBSPACE_TO_GLOBAL).y);
        }
        return new double[] {Math.sqrt(radiusSq), pose.y - lowest};
    }


    /**
     * The ship in {@code world}'s QUERYABLE registry (loaded OR not) whose transform position is nearest
     * to {@code (x,y,z)}, or {@code null} if the registry is empty. The crossing works off the queryable
     * registry, not the loaded-physo set, so it does not race VS's headless auto-unload: a ship's chunk
     * claim, UUID and transform live in {@link ShipData} whether or not a physics object is loaded.
     */
    // NOTE: this lookup is UNBOUNDED and that is a live defect - it returns the globally nearest ship
    // for any point in the world, so four callers documented as "the ship at this point" answer for any
    // ship anywhere. Two fixes were tried and both measured wrong, so it stands as it is:
    //  - containment against getShipBB(): that box is seeded as a DEGENERATE POINT by
    //    ValkyrienUtils.createNewShip (new AxisAlignedBB(pos,pos)) and nothing grows it to the hull, so
    //    a ship sitting exactly on the queried pose matched nothing;
    //  - a distance bound (512 blocks): it broke the departure, because callers reach here with SUBSPACE
    //    positions (a flight computer's block) while a ship's transform position is WORLD-frame, and the
    //    two are megablocks apart. The unbounded scan was masking that frame mismatch entirely.
    // So the real prerequisite is frame discipline at the CALLERS, not a cleverer match here.
    private static ShipData nearestQueryableShip(World world, double x, double y, double z) {
        ShipData best = null;
        double bestSq = Double.MAX_VALUE;
        for (ShipData ship : ValkyrienUtils.getQueryableData(world).getShips()) {
            Vec3d p = ship.getShipTransform().getShipPositionVec3d();
            double distSq = p.squareDistanceTo(x, y, z);
            if (distSq < bestSq) {
                bestSq = distSq;
                best = ship;
            }
        }
        return best;
    }

    /**
     * PARK the ship nearest to {@code (x,y,z)} in the queryable registry: disable its physics so it
     * holds position while {@code ShipTransit} advances its coordinate logically (a physically-flying
     * parked ship in a shared hyperspace world would drift lanes into each other). Works off the
     * queryable registry (loaded or not). Returns false if no ship is there. Unpark = the inverse.
     */
    static boolean parkShipAt(World world, double x, double y, double z) {
        ShipData ship = nearestQueryableShip(world, x, y, z);
        if (ship == null) {
            return false;
        }
        ship.setPhysicsEnabled(false);
        ship.setParked(true);
        return true;
    }

    /** UNPARK: re-enable physics on the ship nearest to {@code (x,y,z)}. See {@link #parkShipAt}. */
    static boolean unparkShipAt(World world, double x, double y, double z) {
        ShipData ship = nearestQueryableShip(world, x, y, z);
        if (ship == null) {
            return false;
        }
        ship.setParked(false);
        ship.setPhysicsEnabled(true);
        return true;
    }

    /** PARK the ship NAMED by {@code uuid}. The identity-keyed twin of {@link #parkShipAt}. */
    static boolean parkShip(World world, UUID uuid) {
        ShipData ship = shipByUuid(world, uuid);
        if (ship == null) {
            // Queued and not built yet — a crossing parks its ship in the tick it queues it.
            ship = ValkyrienUtils.getServerShipManager(world).queuedSpawn(uuid);
        }
        if (ship == null) {
            return false;
        }
        ship.setPhysicsEnabled(false);
        ship.setParked(true);
        return true;
    }

    /** UNPARK the ship NAMED by {@code uuid}. The identity-keyed twin of {@link #unparkShipAt}. */
    static boolean unparkShip(World world, UUID uuid) {
        ShipData ship = shipByUuid(world, uuid);
        if (ship == null) {
            return false;
        }
        ship.setParked(false);
        ship.setPhysicsEnabled(true);
        return true;
    }

    /**
     * RIGID-TELEPORT the ship NAMED by {@code uuid}: rewrite its transform position to
     * {@code (dstX,dstY,dstZ)}, rotation and subspace centre kept, via {@link #teleportShip}.
     */
    static boolean teleportShipToByUuid(World world, UUID uuid,
                                        double dstX, double dstY, double dstZ) {
        return teleportShip(world, shipByUuid(world, uuid), dstX, dstY, dstZ);
    }

    private static boolean teleportShip(World world, ShipData ship,
                                        double dstX, double dstY, double dstZ) {
        if (ship == null) {
            return false;
        }
        // Safety net only: every server world gets the space cells' whole pose band covered as it
        // loads, so for production destinations this never fires. It remains for destinations
        // outside that band (probe teleports to arbitrary Y) - without it the next physics step
        // would clamp the ship straight back out of the teleport.
        org.valkyrienskies.mod.common.physics.ShipAltitudeBand band =
                org.valkyrienskies.mod.common.physics.ShipAltitudeBand.of(world);
        if (dstY + 100d > band.upper() || dstY - 100d < band.lower()) {
            band.cover(dstY - 1_000d, dstY + 1_000d);
        }
        ShipTransform old = ship.getShipTransform();
        // Rotation-preserving variant of VS's own teleport recipe (its /vs teleport command resets the
        // rotation to identity via the 2-arg ShipTransform ctor; a production relocation must not).
        ShipTransform moved = new ShipTransform(dstX, dstY, dstZ,
                old.rotationQuaternion(TransformType.SUBSPACE_TO_GLOBAL), old.getCenterCoord());
        double dx = dstX - old.getPosX();
        double dy = dstY - old.getPosY();
        double dz = dstZ - old.getPosZ();
        try {
            PhysicsObject physo = ValkyrienUtils.getServerShipManager(world)
                    .getPhysObjectFromUUID(ship.getUuid());
            if (physo != null) {
                // The loaded physics pipeline re-integrates the pose from its OWN state each tick and
                // overwrites plain transform writes. These are the three flags VS's teleport uses to
                // make both sides ADOPT the game-side transform written below.
                physo.getPhysicsCalculations().setForceToUseGameTransform(true);
                physo.setForceToUseShipDataTransform(true);
                physo.setTicksSinceShipTeleport(0);
            }
        } catch (Exception ignored) {
            // unloaded physo: the ShipData transform is the durable truth already
        }
        // Mirror VS's teleport: the ship comes out PARKED (physics disabled, handbrake set) — the
        // caller re-enables once the adoption has propagated (a tick later, via an explicit
        // unpark), or keeps it parked (transit semantics). The handbrake is what makes the parking
        // survive the flight computer's every-tick enable; before it, the parking lasted at most
        // one AFC update and the un-parked hull coasted (the transit ejection and the parked-deck
        // rise were both this seam).
        ship.setPhysicsEnabled(false);
        ship.setParked(true);
        ship.setPrevTickShipTransform(moved);
        ship.setShipTransform(moved);
        AxisAlignedBB bb = ship.getShipBB();
        if (bb != null) {
            ship.setShipBB(bb.offset(dx, dy, dz));
        }
        return true;
    }

    /**
     * State of the loaded ship with this uuid, as
     * {@code [posX,posY,posZ, qw,qx,qy,qz, velX,velY,velZ]}, or
     * {@code null} when the id names no ship that is loaded here (unloaded, deleted, another world,
     * or not a uuid at all). Position-independent: the ship may be anywhere.
     */
    static double[] shipStateById(World world, String shipId) {
        PhysicsObject physo = shipById(world, shipId);
        return physo == null ? null : stateOf(physo);
    }

    /**
     * The world-frame angular velocity {@code [x,y,z]} (rad/s) of the loaded ship with this uuid,
     * or {@code null} when the id names no loaded ship here.
     */
    static double[] shipAngularVelocityById(World world, String shipId) {
        PhysicsObject physo = shipById(world, shipId);
        if (physo == null) {
            return null;
        }
        Vector3dc w = physo.getPhysicsData().getAngularVelocity();
        return new double[]{w.x(), w.y(), w.z()};
    }

    private static double[] stateOf(PhysicsObject physo) {
        ShipTransform transform = physo.getShipData().getShipTransform();
        Vec3d pos = transform.getShipPositionVec3d();
        Quaterniond q = transform.rotationQuaternion(TransformType.SUBSPACE_TO_GLOBAL);
        Vector3dc vel = physo.getPhysicsData().getLinearVelocity();
        return new double[]{pos.x, pos.y, pos.z, q.w, q.x, q.y, q.z, vel.x(), vel.y(), vel.z()};
    }

    /** The loaded ship this uuid names, or null — including when the string is not a uuid. */
    private static PhysicsObject shipById(World world, String shipId) {
        if (shipId == null || shipId.isEmpty()) {
            return null;
        }
        UUID uuid;
        try {
            uuid = UUID.fromString(shipId);
        } catch (IllegalArgumentException notAUuid) {
            return null;
        }
        return ValkyrienUtils.getServerShipManager(world).getPhysObjectFromUUID(uuid);
    }

    /**
     * Set the linear-velocity setpoint (blocks/second, world frame) of the loaded ship named by
     * {@code shipId}; returns false when that id names no ship loaded here. Used by the test probe
     * to prove VS physics moves a bare Stellurgy-assembled ship (flight-control model A).
     *
     * <p>Keyed by identity rather than by proximity: a nearest-ship twin of this call answers for
     * whatever craft happens to be closest, so on a world holding more than one it pushes a
     * stranger's ship and reports success.</p>
     */
    static boolean pushShipById(World world, String shipId, double vx, double vy, double vz) {
        PhysicsObject physo = shipById(world, shipId);
        if (physo == null) {
            return false;
        }
        // A bare assembled ship is loaded but has physics disabled by default, so enable it (a flag,
        // not a load — it does not trip the spawn/proximity double-load) before writing anything.
        // This is the RAW switch: it does not release the parking handbrake (a deliberately parked
        // craft needs unpark-by-id first), for the same reason /vs physics does not.
        //
        // WHAT THIS DOES NOT DO, measured 2026-08-22: it does not drive the ship. The substrate
        // recomputes velocity from forces on every physics step and overwrites this write, so 25
        // setpoints of 10 b/s a tick apart moved a craft by −0.6 blocks. Enabling physics is what
        // makes the write land, not what makes it take effect. Anything that wants a craft to MOVE
        // goes through its flight computer (commandProbeVelocity), which realizes the command as
        // force once per physics tick. Kept because a setpoint that is ignored is still worth being
        // able to write: it is the control leg that tells a working drive from a broken one.
        physo.getShipData().setPhysicsEnabled(true);
        physo.getPhysicsData().setLinearVelocity(new Vector3d(vx, vy, vz));
        return true;
    }

    /**
     * TEST-ONLY: set the world-frame angular velocity (rad/s) of the ship named by {@code shipId}
     * directly, bypassing the flight controller. Lets a test spin a ship to a truly inverted
     * attitude via free VS physics (a fresh, never-piloted ship has no controller torque, so it
     * coasts) rather than via the attitude-hold, which stalls short of a full flip. The physics
     * enable beside the write is the RAW switch: it does not release the parking handbrake (a
     * deliberately parked craft needs unpark-by-id first). Returns false when that id names no
     * ship loaded here.
     */
    static boolean spinShipById(World world, String shipId, double wx, double wy, double wz) {
        PhysicsObject physo = shipById(world, shipId);
        if (physo == null) {
            return false;
        }
        physo.getShipData().setPhysicsEnabled(true);
        physo.getPhysicsData().setAngularVelocity(new Vector3d(wx, wy, wz));
        return true;
    }

    /**
     * Enable physics on the ship named by {@code shipId}; false when that id names no ship loaded
     * here. A flag, not a load — it does not trip the spawn/proximity double-load. The RAW switch:
     * it does not release the parking handbrake (a deliberately parked craft needs unpark-by-id
     * first), for the same reason /vs physics does not.
     *
     * <p>What the force probes need before they command anything: a bare assembled ship is loaded
     * with physics OFF, so its flight computer's controller is never stepped and a command to it
     * would be inert.</p>
     */
    static boolean enableShipPhysicsById(World world, String shipId) {
        PhysicsObject physo = shipById(world, shipId);
        if (physo == null) {
            return false;
        }
        physo.getShipData().setPhysicsEnabled(true);
        return true;
    }

    /**
     * Read-only diagnostic: what Valkyrien Skies already believes about {@code entity}'s relationship
     * to a ship. VS tracks this itself (it even ships a {@code PlayerMovementData} record with the
     * player's SHIP-LOCAL position over the movement packet), so before Stellurgy builds its own "is this
     * entity aboard, and where is it on the deck" machinery, this reports what VS supplies for free:
     *
     * <ul>
     *   <li>{@code lastTouchedShip} / {@code ticksSinceTouchedShip} / {@code ticksPartOfGround} -
     *       VS's own entity-to-ship association and "is standing on it" counter;</li>
     *   <li>{@code addedVel*} / {@code addedYawVelocity} - the motion VS imparts to the entity;</li>
     *   <li>{@code mounted} - whether VS considers the entity fixed to a ship (its own seat concept,
     *       which Stellurgy's pilot dummy is NOT);</li>
     *   <li>{@code local*} - the entity's position mapped into the ship's subspace by the ship
     *       transform. This is the coordinate a deck-aligned collision frame would treat as
     *       authoritative, so it is the number to watch while the ship rolls.</li>
     * </ul>
     *
     * Returns a plain JDK map (no VS types cross back to Stellurgy core), or {@code null} if VS cannot be
     * consulted. Defensive: any VS-side failure degrades to {@code null} rather than throwing.
     */
    /**
     * Clear the physics mod's own entity-to-ship association (and the drag velocity riding on it)
     * for a body Stellurgy resolves ship-locally. Returns true when something was actually cleared.
     *
     * <p>The physics mod's {@code EntityDraggable} ticks every loaded entity once per world tick and,
     * while {@code lastTouchedShip} is fresh, moves the body from ITS OWN ship anchor - a second
     * mover fighting Stellurgy's ship-frame resolution (live symptom: the client commit was undone every
     * tick by exactly the drag's move, a constant pull toward a stale point). The association is fed
     * by the mod's collision injector during UNRESOLVED moves (a creative flight into the hull, the
     * boarding fall) and, because Stellurgy cancels that injector for resolved bodies, it can never refresh
     * honestly - it goes stale and keeps dragging. Clearing it every resolved tick makes the physics
     * mod see the body as ship-free; after Stellurgy releases the body, the mod's own collision re-arms it
     * naturally on first contact.</p>
     */
    static void declareMovementClaim(Entity entity, String shipId, double x, double y, double z) {
        if (entity instanceof IDraggable && shipId != null) {
            ((IDraggable) entity).setMovementClaimInShip(java.util.UUID.fromString(shipId), x, y, z);
        }
    }

    static boolean clearEntityShipAssociation(Entity entity) {
        try {
            if (!(entity instanceof IDraggable)) {
                return false;
            }
            IDraggable draggable = (IDraggable) entity;
            EntityShipMovementData data = draggable.getEntityShipMovementData();
            if (data == null) {
                return false;
            }
            Vector3dc added = data.getAddedLinearVelocity();
            boolean dirty = data.getLastTouchedShip() != null
                    || (added != null && (added.x() != 0.0 || added.y() != 0.0 || added.z() != 0.0))
                    || data.getAddedYawVelocity() != 0.0;
            if (!dirty) {
                return false;
            }
            // A large-but-not-MAX tick count: the mod increments it per tick, so MAX_VALUE would
            // overflow negative and re-arm the drag.
            draggable.setEntityShipMovementData(data
                    .withLastTouchedShip(null)
                    .withTicksSinceTouchedShip(1000000)
                    .withAddedLinearVelocity(new Vector3d())
                    .withAddedYawVelocity(0.0));
            return true;
        } catch (Throwable t) {
            return false;
        }
    }

    static Map<String, Object> entityShipMovementData(Entity entity) {
        try {
            Map<String, Object> out = new LinkedHashMap<>();
            EntityShipMovementData data = ValkyrienUtils.getEntityShipMovementDataFor(entity);
            ShipData lastTouched = data == null ? null : data.getLastTouchedShip();
            out.put("lastTouchedShip", lastTouched == null ? null : lastTouched.getUuid().toString());
            out.put("ticksSinceTouchedShip", data == null ? -1 : data.getTicksSinceTouchedShip());
            out.put("ticksPartOfGround", data == null ? -1 : data.getTicksPartOfGround());
            Vector3dc added = data == null ? null : data.getAddedLinearVelocity();
            out.put("addedVelX", added == null ? 0.0 : added.x());
            out.put("addedVelY", added == null ? 0.0 : added.y());
            out.put("addedVelZ", added == null ? 0.0 : added.z());
            out.put("addedYawVelocity", data == null ? 0.0 : data.getAddedYawVelocity());

            EntityShipMountData mount = ValkyrienUtils.getMountedShipAndPos(entity);
            out.put("mounted", mount != null && mount.isMounted());

            // The entity's position in the ship's subspace. Located by CONTAINMENT, not by the
            // physics mod's own association: when Stellurgy resolves an entity's movement itself, that
            // association is never set, and we still need to report where the entity is on the deck.
            PhysicsObject physo = physoAt(entity.world, entity.posX, entity.posY, entity.posZ);
            if (physo == null && lastTouched != null) {
                physo = loadedPhysoByUuid(entity.world, lastTouched);
            }
            out.put("shipLoaded", physo != null);
            // WHICH ship, not merely that there is one. `shipLoaded` alone is a claim no reader can
            // pin to a subject: a caller asserting "he is aboard his ship" gets the same true from a
            // body aboard somebody else's, and `lastTouchedShip` is null on the path Stellurgy resolves
            // itself, so it cannot stand in. Measured 2026-09-06: 21 test call sites rested on
            // `shipLoaded` and not one of them could name the craft it had just asserted about.
            out.put("shipId", physo == null ? null : physo.getShipData().getUuid().toString());
            if (physo != null) {
                Vec3d local = physo.getShipData().getShipTransform().transform(
                        new Vec3d(entity.posX, entity.posY, entity.posZ), TransformType.GLOBAL_TO_SUBSPACE);
                out.put("localX", local.x);
                out.put("localY", local.y);
                out.put("localZ", local.z);
            }
            return out;
        } catch (Throwable t) {
            return null;
        }
    }

    /**
     * Read-only transform-consistency diagnostic for the ship {@code entity} is aboard. The MOVEMENT
     * frame ({@link #rotateToShipFrame}/{@link #toShipFrame}) uses VS's {@code ShipTransform.rotate}
     * /{@code transform}; the CAMERA and gravity use the attitude quaternion
     * ({@code rotationQuaternion}, via {@link #shipAttitudeAt}). Stellurgy ASSUMES those two describe the same
     * rotation. This measures whether they actually agree - the world image of the ship's local up (+Y)
     * and nose (+Z) computed BOTH ways, plus the world<->subspace position round-trip error. A large
     * disagreement at a non-trivial attitude means movement and camera use inconsistent frames, which
     * would drag a body through a deck the camera does not level. Returns primitives only; null off-ship.
     */
    static Map<String, Object> transformConsistency(Entity entity) {
        try {
            ShipTransform t = transformFor(entity);
            if (t == null) {
                return null;
            }
            Map<String, Object> out = new LinkedHashMap<>();
            Quaterniond q = t.rotationQuaternion(TransformType.SUBSPACE_TO_GLOBAL);
            out.put("qw", q.w); out.put("qx", q.x); out.put("qy", q.y); out.put("qz", q.z);
            FreeFlightPhysics.Quat arq = new FreeFlightPhysics.Quat(q.w, q.x, q.y, q.z);

            double[] upQuat = arq.rotate(0.0, 1.0, 0.0);
            Vec3d upRot = t.rotate(new Vec3d(0.0, 1.0, 0.0), TransformType.SUBSPACE_TO_GLOBAL);
            out.put("upQuatX", upQuat[0]); out.put("upQuatY", upQuat[1]); out.put("upQuatZ", upQuat[2]);
            out.put("upRotX", upRot.x); out.put("upRotY", upRot.y); out.put("upRotZ", upRot.z);
            out.put("upDisagreement", dist3(upQuat[0], upQuat[1], upQuat[2], upRot.x, upRot.y, upRot.z));

            double[] fwdQuat = arq.rotate(0.0, 0.0, 1.0);
            Vec3d fwdRot = t.rotate(new Vec3d(0.0, 0.0, 1.0), TransformType.SUBSPACE_TO_GLOBAL);
            out.put("fwdDisagreement", dist3(fwdQuat[0], fwdQuat[1], fwdQuat[2], fwdRot.x, fwdRot.y, fwdRot.z));

            Vec3d p = new Vec3d(entity.posX, entity.posY, entity.posZ);
            Vec3d sub = t.transform(p, TransformType.GLOBAL_TO_SUBSPACE);
            Vec3d back = t.transform(sub, TransformType.SUBSPACE_TO_GLOBAL);
            out.put("posRoundTripErr", back.distanceTo(p));

            // Rotation round-trip on a world vector via the two VS rotate directions.
            Vec3d wv = new Vec3d(1.0, 0.0, 0.0);
            Vec3d toSub = t.rotate(wv, TransformType.GLOBAL_TO_SUBSPACE);
            Vec3d backW = t.rotate(toSub, TransformType.SUBSPACE_TO_GLOBAL);
            out.put("rotRoundTripErr", backW.distanceTo(wv));
            return out;
        } catch (Throwable tt) {
            return null;
        }
    }

    private static double dist3(double ax, double ay, double az, double bx, double by, double bz) {
        double dx = ax - bx, dy = ay - by, dz = az - bz;
        return Math.sqrt(dx * dx + dy * dy + dz * dz);
    }

    // ---- Ship-frame transforms ------------------------------------------------------------
    // A crew member on a rotated deck cannot be collided correctly in the world frame: his box is
    // upright and the deck is not. But the ship's blocks also exist, unrotated and axis-aligned, in
    // its subspace. These four calls move a point or a direction between the two frames so movement
    // can be resolved where the deck is flat. All take the entity only to locate its ship; each
    // returns null when the entity is aboard no loaded ship, so callers fall back to vanilla.

    /** The loaded ship whose world bounding box contains {@code (x,y,z)}, or null. */
    private static PhysicsObject physoAt(World world, double x, double y, double z) {
        Vec3d point = new Vec3d(x, y, z);
        for (PhysicsObject physo : ValkyrienUtils.getPhysosLoadedInWorld(world)) {
            AxisAlignedBB bb = physo.getShipBB();
            if (bb != null && bb.grow(ABOARD_MARGIN).contains(point)) {
                return physo;
            }
        }
        return null;
    }

    /** The ship this entity is aboard, located by its own world position. */
    private static ShipTransform transformFor(Entity entity) {
        PhysicsObject physo = physoAt(entity.world, entity.posX, entity.posY, entity.posZ);
        return physo == null ? null : physo.getShipData().getShipTransform();
    }

    /** World point -> ship-frame point. */
    static double[] toShipFrame(Entity entity, double x, double y, double z) {
        try {
            ShipTransform t = transformFor(entity);
            if (t == null) return null;
            Vec3d v = t.transform(new Vec3d(x, y, z), TransformType.GLOBAL_TO_SUBSPACE);
            return new double[]{v.x, v.y, v.z};
        } catch (Throwable ignored) {
            return null;
        }
    }

    /** Ship-frame point -> world point. */
    static double[] toWorldFrame(Entity entity, double x, double y, double z) {
        try {
            ShipTransform t = transformFor(entity);
            if (t == null) return null;
            Vec3d v = t.transform(new Vec3d(x, y, z), TransformType.SUBSPACE_TO_GLOBAL);
            return new double[]{v.x, v.y, v.z};
        } catch (Throwable ignored) {
            return null;
        }
    }

    /** World direction -> ship-frame direction (rotation only). */
    static double[] rotateToShipFrame(Entity entity, double x, double y, double z) {
        try {
            ShipTransform t = transformFor(entity);
            if (t == null) return null;
            Vec3d v = t.rotate(new Vec3d(x, y, z), TransformType.GLOBAL_TO_SUBSPACE);
            return new double[]{v.x, v.y, v.z};
        } catch (Throwable ignored) {
            return null;
        }
    }

    /** Ship-frame direction -> world direction (rotation only). */
    static double[] rotateToWorldFrame(Entity entity, double x, double y, double z) {
        try {
            ShipTransform t = transformFor(entity);
            if (t == null) return null;
            Vec3d v = t.rotate(new Vec3d(x, y, z), TransformType.SUBSPACE_TO_GLOBAL);
            return new double[]{v.x, v.y, v.z};
        } catch (Throwable ignored) {
            return null;
        }
    }

    // ---- Anchored (by-ship-id) frame access -------------------------------------------------
    // A capture EPISODE must keep talking to the ship it was captured on. Resolving the ship by
    // world-AABB containment every call re-picks it, and with several loaded ships whose grown
    // boxes overlap, first-match can flip mid-episode — measured twice. These variants take the
    // ship's UUID string (its ShipData identity) and answer for THAT ship or not at all.

    /** The loaded ship whose {@code ShipData} UUID string equals {@code shipId}, or null. */
    private static PhysicsObject physoById(World world, String shipId) {
        if (shipId == null) {
            return null;
        }
        try {
            for (PhysicsObject physo : ValkyrienUtils.getPhysosLoadedInWorld(world)) {
                if (shipId.equals(physo.getShipData().getUuid().toString())) {
                    return physo;
                }
            }
        } catch (Throwable ignored) {
        }
        return null;
    }

    /**
     * The uuid of the ship whose REGISTRY RECORD claims the subspace chunk {@code pos} is in, whether
     * or not that ship is currently simulated; {@code null} when no record claims it. Subspace claims
     * of distinct ships never overlap ({@code ShipChunkAllocator} spaces them), so the answer is
     * unambiguous.
     *
     * <p>Asked of the record and never of a physics object: a ship has a physics object only while a
     * player stands within the substrate's load distance of it, so the physics object answers "is
     * anybody near this ship" — a question about its motion — and not which ship a block belongs to.
     * The facade's {@code shipIdOfBlock} is the one entry point to this.</p>
     *
     * <p>Nothing is caught. The substrate throws here only on its own broken invariants — a world with
     * no ship registry ({@code ValkyrienUtils.getWorldDataCapability}) or two records claiming one chunk
     * ({@code QueryableShipData.getShipFromChunk}) — and answering {@code null} for either would read as
     * "no ship owns this block", which the weapons code acts on as a block of the world.</p>
     */
    static String shipIdOfBlock(World world, BlockPos pos) {
        Optional<ShipData> managing = ValkyrienUtils.getShipManagingBlock(world, pos);
        return managing.isPresent() ? managing.get().getUuid().toString() : null;
    }

    /**
     * Whether the registry holds a record for the ship {@code shipUuid} that nobody has declared
     * finished. A ship keeps its record while unloaded, so {@code false} means the ship is gone, not
     * merely far away. {@code null} when the registry could not be asked — which says nothing about
     * the ship.
     */
    static Boolean shipRecordLive(World world, UUID shipUuid) {
        try {
            Optional<ShipData> data = org.valkyrienskies.mod.common.ships.QueryableShipData.get(world)
                    .getShip(shipUuid);
            return data.isPresent() && !data.get().isDead();
        } catch (Throwable t) {
            return null;
        }
    }

    /**
     * UUID string of the ship whose SUBSPACE claim manages the block at {@code pos}, or {@code null}.
     * Subspace claims of distinct ships never overlap ({@code ShipChunkAllocator} spaces them), so —
     * unlike world-AABB containment — this resolution is unambiguous. The seed/anchor resolver for a
     * capture that starts from a ship block (the pilot seat). The REGISTRY sibling is
     * {@link #shipIdOfBlock}: identity lives on the record and does not need the physics object this
     * asks for, so a ship nobody stands near answers there and not here.
     */
    static String shipIdManagingBlock(World world, BlockPos pos) {
        try {
            Optional<PhysicsObject> managing = ValkyrienUtils.getPhysoManagingBlock(world, pos);
            return managing.isPresent()
                    ? managing.get().getShipData().getUuid().toString() : null;
        } catch (Throwable t) {
            return null;
        }
    }

    /**
     * UUID strings of EVERY loaded ship whose grown world AABB contains {@code (x,y,z)} — the
     * first-contact CANDIDATE list. The caller disambiguates by testing deck support in each
     * candidate's own frame; returning all matches (not first-match) is what makes that possible.
     */
    static java.util.List<String> shipIdsAt(World world, double x, double y, double z) {
        java.util.List<String> ids = new java.util.ArrayList<>(2);
        try {
            Vec3d point = new Vec3d(x, y, z);
            for (PhysicsObject physo : ValkyrienUtils.getPhysosLoadedInWorld(world)) {
                AxisAlignedBB bb = physo.getShipBB();
                if (bb != null && bb.grow(ABOARD_MARGIN).contains(point)) {
                    ids.add(physo.getShipData().getUuid().toString());
                }
            }
        } catch (Throwable ignored) {
        }
        return ids;
    }

    /**
     * Every loaded ship in {@code world} as uuid string → its grown world AABB. The SEGMENT-shaped
     * sibling of {@link #shipIdsAt}: a body that moves a long way in one tick has no single point to
     * ask about, and asking about its endpoints would miss every ship it passed through in between.
     * Boxes overlap and overstate, exactly as they do for the point query, so a caller still has to
     * confirm in each candidate's own frame.
     */
    static java.util.Map<String, AxisAlignedBB> loadedShipWorldBounds(World world) {
        return loadedShipWorldBoundsIfAvailable(world)
                .orElse(java.util.Collections.<String, AxisAlignedBB>emptyMap());
    }

    static java.util.Optional<java.util.Map<String, AxisAlignedBB>> loadedShipWorldBoundsIfAvailable(World world) {
        java.util.Map<String, AxisAlignedBB> out = new java.util.LinkedHashMap<>();
        try {
            for (PhysicsObject physo : ValkyrienUtils.getPhysosLoadedInWorld(world)) {
                AxisAlignedBB bb = physo.getShipBB();
                if (bb != null) {
                    out.put(physo.getShipData().getUuid().toString(), bb.grow(ABOARD_MARGIN));
                }
            }
        } catch (Throwable failure) {
            reportSuppressed(world, "loadedShipWorldBounds", failure);
            return java.util.Optional.empty();
        }
        return java.util.Optional.of(out);
    }

    /** One immutable game-pose snapshot, with the ship's local centre and world centre kept explicit. */
    static Optional<dev.stannismod.stellurgy.gravity.BodyFrame> shipBodyFrameFor(World world, String shipId) {
        try {
            PhysicsObject craft = physoById(world, shipId);
            if (craft == null) return Optional.empty();
            ShipTransform pose = craft.getShipData().getShipTransform();
            Vector3dc center = pose.getCenterCoord();
            Vec3d localAnchor = new Vec3d(center.x(), center.y(), center.z());
            Vec3d worldAnchor = pose.transform(localAnchor, TransformType.SUBSPACE_TO_GLOBAL);
            Quaterniond rotation = pose.rotationQuaternion(TransformType.SUBSPACE_TO_GLOBAL);
            return Optional.of(new dev.stannismod.stellurgy.gravity.BodyFrame(
                    localAnchor, worldAnchor,
                    new FreeFlightPhysics.Quat(rotation.w, rotation.x, rotation.y, rotation.z)));
        } catch (RuntimeException failure) {
            reportSuppressed(world, "shipBodyFrame", failure);
            return Optional.empty();
        }
    }

    /** World point -> ship-frame point, for the ship {@code shipId}. Null when it is not loaded. */
    static double[] toShipFrameFor(World world, String shipId, double x, double y, double z) {
        try {
            PhysicsObject physo = physoById(world, shipId);
            if (physo == null) return null;
            Vec3d v = physo.getShipData().getShipTransform()
                    .transform(new Vec3d(x, y, z), TransformType.GLOBAL_TO_SUBSPACE);
            return new double[]{v.x, v.y, v.z};
        } catch (Throwable ignored) {
            return null;
        }
    }

    /** The body-&gt;world attitude of the ship {@code shipId} as {@code {w,x,y,z}}, or {@code null}
     *  when it is not loaded on this side. The by-ID sibling of {@link #shipAttitudeAt}: a consumer
     *  that already knows WHICH ship it means must not re-derive one by containment: an aboard body
     *  is anchored to ONE ship for the whole episode, and that anchor is the ship's identity, never
     *  whatever box the body currently sits inside. */
    static double[] shipAttitudeForId(World world, String shipId) {
        try {
            PhysicsObject physo = physoById(world, shipId);
            if (physo == null) {
                return null;
            }
            Quaterniond q = physo.getShipData().getShipTransform()
                    .rotationQuaternion(TransformType.SUBSPACE_TO_GLOBAL);
            return new double[]{q.w, q.x, q.y, q.z};
        } catch (Throwable ignored) {
            return null;
        }
    }

    /** Ship-frame point -> world point, for the ship {@code shipId}. Null when it is not loaded. */
    static double[] toWorldFrameFor(World world, String shipId, double x, double y, double z) {
        try {
            PhysicsObject physo = physoById(world, shipId);
            if (physo == null) return null;
            Vec3d v = physo.getShipData().getShipTransform()
                    .transform(new Vec3d(x, y, z), TransformType.SUBSPACE_TO_GLOBAL);
            return new double[]{v.x, v.y, v.z};
        } catch (Throwable ignored) {
            return null;
        }
    }

    /** Ship-frame point -> world point through the pose the ship is DRAWN at, for the ship
     *  {@code shipId}. The renderer does not draw the game-tick transform: the client interpolates
     *  its own render transform between the transform updates it receives, so on a moving ship the
     *  drawn pose and the tick pose genuinely differ. Meaningful on the CLIENT only (a dedicated
     *  server never advances a render transform); null when the ship is not loaded or its render
     *  transform does not exist yet. */
    static double[] renderToWorldFrameFor(World world, String shipId, double x, double y, double z) {
        try {
            PhysicsObject physo = physoById(world, shipId);
            if (physo == null) return null;
            ShipTransform drawn = physo.getShipTransformationManager().getRenderTransform();
            if (drawn == null) return null;
            Vec3d v = drawn.transform(new Vec3d(x, y, z), TransformType.SUBSPACE_TO_GLOBAL);
            return new double[]{v.x, v.y, v.z};
        } catch (Throwable ignored) {
            return null;
        }
    }

    /** World direction -> ship-frame direction (rotation only), for the ship {@code shipId}. */
    static double[] rotateToShipFrameFor(World world, String shipId, double x, double y, double z) {
        try {
            PhysicsObject physo = physoById(world, shipId);
            if (physo == null) return null;
            Vec3d v = physo.getShipData().getShipTransform()
                    .rotate(new Vec3d(x, y, z), TransformType.GLOBAL_TO_SUBSPACE);
            return new double[]{v.x, v.y, v.z};
        } catch (Throwable ignored) {
            return null;
        }
    }

    /** Ship-frame direction -> world direction (rotation only), for the ship {@code shipId}. */
    static double[] rotateToWorldFrameFor(World world, String shipId, double x, double y, double z) {
        try {
            PhysicsObject physo = physoById(world, shipId);
            if (physo == null) return null;
            Vec3d v = physo.getShipData().getShipTransform()
                    .rotate(new Vec3d(x, y, z), TransformType.SUBSPACE_TO_GLOBAL);
            return new double[]{v.x, v.y, v.z};
        } catch (Throwable ignored) {
            return null;
        }
    }

    /** One game tick in the substrate's time unit — what turns its per-second velocities into ours. */
    private static final double SECONDS_PER_TICK = 0.05;

    /** The velocity of the ship {@code shipId} at a world point — its linear velocity plus the
     *  tangential velocity of its rotation there, {@code v + omega x r} — or null when that ship is
     *  not loaded on this side. Named by the ship rather than found by containment: the guard of an
     *  anchored capture must widen by ITS ship's carry.
     *
     *  <p><b>One expression, both sides, and that is the point.</b> A craft's motion crosses the
     *  wire with its pose ({@code ShipTransformUpdateMessage}, every tick), so the client evaluates
     *  the same {@code v + omega x r} against the same declared numbers the server does — nobody
     *  reconstructs anything.
     *
     *  <p>It was not always so, and the history is worth one paragraph because the shape recurs.
     *  The client's {@code getPhysicsData()} used to read ZERO — the ship index packet carries
     *  transform, inertia and the physics flag but never the velocities — while the ship's
     *  transform visibly stepped between ticks. Everything built on the value was blind client-side
     *  and the capture thrashed on any fast-moving ship (drop + re-capture every tick once the step
     *  crossed the bare 0.2 epsilon). The client then DERIVED a rate by differencing
     *  observations, which is a guess wearing a measurement's clothes: it was divided by a count of
     *  calls rather than by time, and a 0.279 rad/s roll came back as 55.5 rad/s and threw a body a
     *  kilometre into the sky (#390). A body is not moved by a number only its own client invented;
     *  the craft says how it is moving, and both sides read the same answer.
     *
     *  <p><b>Blocks per TICK</b>, world frame. The substrate's velocities are per second — it steps
     *  {@code pos += v * dt} with {@code dt} in seconds ({@code PhysicsCalculations}, and its
     *  interpolator's {@code SECONDS_PER_TICK}) — and are converted here, once, because every reader
     *  in this mod works in ticks. Until 2026-10-05 this answered per second and each reader was left
     *  to convert: the deck code did, the weapons and the shield did not, and a moving hull's motion
     *  counted twenty times over in every round it fired. */
    static double[] shipVelocityAtPointFor(World world, String shipId, double x, double y, double z) {
        return velocityAtPointFor(world, shipId, x, y, z, true, "shipVelocityAtPointFor");
    }

    /** The velocity the craft DECLARED at a world point, in blocks per tick, world frame — on the client
     *  without the rate its shown pose adds while it retires a prediction error. What a body's motion
     *  RELATIVE to the craft is measured against: the shown rate of a still craft retiring a
     *  misprediction is no motion of the craft's, and a body measured against it is handed the client's
     *  error as a velocity of its own (C23 DECKSYNC-6). On the server it is the same number as
     *  {@link #shipVelocityAtPointFor}. */
    static double[] declaredShipVelocityAtPointFor(World world, String shipId, double x, double y, double z) {
        return velocityAtPointFor(world, shipId, x, y, z, false, "declaredShipVelocityAtPointFor");
    }

    private static double[] velocityAtPointFor(World world, String shipId, double x, double y, double z,
                                               boolean shown, String asked) {
        try {
            PhysicsObject physo = physoById(world, shipId);
            if (physo == null) {
                return null;
            }
            // SHOWN: the motion of the pose THIS side is standing on. On the server that is the physics
            // state the craft declares; on the client it is the pose the interpolator shows, which
            // follows the declared motion and additionally retires whatever a mispredicted tick left
            // behind. A CARRY must be this one: carrying by the declared numbers on the client was
            // measured to slide a body across its own deck — carried at 0.07 blocks/tick while the
            // pose under it stepped 0.5, and the capture guard read the difference as a teleport.
            // DECLARED: the craft's own motion, which is what a body's velocity relative to it is
            // measured against (see declaredShipVelocityAtPointFor).
            Vector3dc vLin;
            Vector3dc w;
            if (world.isRemote && physo.getTransformInterpolator() != null) {
                org.joml.Vector3d linear = new org.joml.Vector3d();
                org.joml.Vector3d angular = new org.joml.Vector3d();
                if (shown) {
                    physo.getTransformInterpolator().getShownVelocity(linear, angular);
                } else {
                    physo.getTransformInterpolator().getDeclaredVelocity(linear, angular);
                }
                vLin = linear;
                w = angular;
            } else {
                vLin = physo.getPhysicsData().getLinearVelocity();
                w = physo.getPhysicsData().getAngularVelocity();
            }
            Vec3d c = physo.getShipData().getShipTransform().getShipPositionVec3d();
            double rx = x - c.x, ry = y - c.y, rz = z - c.z;
            return new double[]{
                    (vLin.x() + (w.y() * rz - w.z() * ry)) * SECONDS_PER_TICK,
                    (vLin.y() + (w.z() * rx - w.x() * rz)) * SECONDS_PER_TICK,
                    (vLin.z() + (w.x() * ry - w.y() * rx)) * SECONDS_PER_TICK
            };
        } catch (Throwable t) {
            // ANSWERING NOTHING IS A DEGRADATION AND IT SAYS SO — once per cause, because this runs
            // every tick for every carried body and a per-tick log would be its own outage.
            //
            // The silence this replaces cost a day: a client-side pose source that threw on the
            // ticks a pose had not arrived made this return null, a body lost its carry entirely on
            // one tick in six, and the capture guard — whose allowance is three times that carry —
            // fell to its bare epsilon while the deck stepped half a block. What that looked like
            // from outside was "the smoothing policy churns the capture", and three different
            // policies were written and measured against a fault that was never in any of them.
            reportSuppressed(world, asked, t);
            return null;
        }
    }

    /** Causes a world has already reported through {@link #reportSuppressed}, so a per-tick failure
     *  says its piece once per world instead of drowning the log it is trying to be visible in.
     *  Held by that world ({@link dev.stannismod.stellurgy.world.WorldRuntime}). */
    private static final class SuppressedReports {
        final java.util.Set<String> causes =
                java.util.Collections.synchronizedSet(new java.util.HashSet<String>());
    }

    /**
     * Say, once, that this port answered with nothing because something threw.
     *
     * <p>Keyed on the operation plus the throwable's own class and site, so two different faults are
     * two lines and one fault repeated is one. Deliberately not a rethrow: a body losing its carry
     * for a tick is survivable and crashing the client over it is not, which is exactly why the
     * catch is there — but a caller that cannot tell "the ship is not moving" from "nobody could
     * work out whether it is" has been handed a wrong answer rather than none.</p>
     */
    private static void reportSuppressed(World world, String operation, Throwable t) {
        StackTraceElement[] trace = t.getStackTrace();
        String site = trace.length > 0 ? trace[0].toString() : "no frames";
        String key = operation + "|" + t.getClass().getName() + "|" + site;
        if (!dev.stannismod.stellurgy.world.WorldRuntime.of(world, SuppressedReports.class,
                SuppressedReports::new).causes.add(key)) {
            return;
        }
        dev.stannismod.stellurgy.Stellurgy.logger.warn(
                "[VS-PORT] " + operation + " is unavailable because " + t.getClass().getSimpleName()
                        + " was thrown at " + site + " — no result was obtained; this does not establish"
                        + " a zero or empty result. Reported once per cause per world.", t);
    }

    /**
     * The ship's STAY region, in SUBSPACE coordinates, grown by {@code margin}: the region an
     * anchored aboard body may occupy without being released. Derived from the subspace image of the
     * ship's world AABB corners — the world box bounds the hull in world space, so its subspace image
     * bounds the hull in subspace (over-including by at most the hull diagonal, acceptable for a
     * release-hysteresis bound whose only contract is "boundary at least {@code margin} away from
     * every hull block"). Deliberately NOT built from the chunk claim: the claim is a server-side
     * allocation detail and this region must resolve identically on the CLIENT, which owns a
     * player's movement. Measured in subspace so a jump/fall above the deck NEVER exits it sideways
     * through a grown WORLD box the way the old {@code leftShipBox} gate did. Null when unloaded.
     */
    static AxisAlignedBB subspaceStayRegion(World world, String shipId, double margin) {
        try {
            PhysicsObject physo = physoById(world, shipId);
            if (physo == null) {
                return null;
            }
            AxisAlignedBB worldBB = physo.getShipBB();
            if (worldBB == null) {
                return null;
            }
            ShipTransform t = physo.getShipData().getShipTransform();
            double minX = Double.MAX_VALUE, minY = Double.MAX_VALUE, minZ = Double.MAX_VALUE;
            double maxX = -Double.MAX_VALUE, maxY = -Double.MAX_VALUE, maxZ = -Double.MAX_VALUE;
            for (int i = 0; i < 8; i++) {
                Vec3d corner = new Vec3d(
                        (i & 1) == 0 ? worldBB.minX : worldBB.maxX,
                        (i & 2) == 0 ? worldBB.minY : worldBB.maxY,
                        (i & 4) == 0 ? worldBB.minZ : worldBB.maxZ);
                Vec3d s = t.transform(corner, TransformType.GLOBAL_TO_SUBSPACE);
                if (s.x < minX) minX = s.x;
                if (s.y < minY) minY = s.y;
                if (s.z < minZ) minZ = s.z;
                if (s.x > maxX) maxX = s.x;
                if (s.y > maxY) maxY = s.y;
                if (s.z > maxZ) maxZ = s.z;
            }
            return new AxisAlignedBB(
                    minX - margin, minY - margin, minZ - margin,
                    maxX + margin, maxY + margin, maxZ + margin);
        } catch (Throwable t) {
            return null;
        }
    }

    /** {@code ShipData.blockPositions.size()} for the loaded ship, or -1. */
    static int shipBlockCount(World world, String shipId) {
        try {
            PhysicsObject physo = physoById(world, shipId);
            return physo == null ? -1 : physo.getShipData().getBlockPositions().size();
        } catch (Throwable t) {
            return -1;
        }
    }

    /** Distance to occupied unit cells in this craft's frame; client chunk absence stays unknown. */
    static Optional<Boolean> shipBlocksWithinDistance(World world, String shipId, Vec3d point, double radiusBlocks) {
        PhysicsObject ship = physoById(world, shipId);
        if (ship == null || point == null || !Double.isFinite(point.x) || !Double.isFinite(point.y)
                || !Double.isFinite(point.z)) {
            return Optional.empty();
        }
        if (!Double.isFinite(radiusBlocks) || radiusBlocks < 0.0) {
            throw new IllegalArgumentException("radiusBlocks must be finite and nonnegative");
        }
        if (point.x < Integer.MIN_VALUE - radiusBlocks || point.x > (double) Integer.MAX_VALUE + 1 + radiusBlocks
                || point.z < Integer.MIN_VALUE - radiusBlocks || point.z > (double) Integer.MAX_VALUE + 1 + radiusBlocks
                || point.y < -radiusBlocks || point.y > 256.0 + radiusBlocks) {
            return Optional.of(false);
        }
        double radiusSquared = radiusBlocks * radiusBlocks;
        boolean missing = false;
        long minX = (long) Math.max(Integer.MIN_VALUE, Math.floor(point.x - radiusBlocks) - 1);
        long maxX = (long) Math.min(Integer.MAX_VALUE, Math.floor(point.x + radiusBlocks));
        long minZ = (long) Math.max(Integer.MIN_VALUE, Math.floor(point.z - radiusBlocks) - 1);
        long maxZ = (long) Math.min(Integer.MAX_VALUE, Math.floor(point.z + radiusBlocks));
        int minY = (int) Math.max(0, Math.floor(point.y - radiusBlocks) - 1);
        int maxY = (int) Math.min(255, Math.floor(point.y + radiusBlocks));
        for (long x = minX; x <= maxX; x++) {
            if (x < Integer.MIN_VALUE || x > Integer.MAX_VALUE) continue;
            double dx = Math.max(Math.max(x - point.x, point.x - (x + 1)), 0.0);
            for (long z = minZ; z <= maxZ; z++) {
                if (z < Integer.MIN_VALUE || z > Integer.MAX_VALUE) continue;
                double dz = Math.max(Math.max(z - point.z, point.z - (z + 1)), 0.0);
                if (dx * dx + dz * dz > radiusSquared
                        || !ship.getChunkClaim().getClaimedChunks().contains(ChunkPos.asLong((int) x >> 4, (int) z >> 4))) continue;
                net.minecraft.world.chunk.Chunk chunk = world.getChunkProvider().getLoadedChunk((int) x >> 4, (int) z >> 4);
                if (chunk == null) {
                    missing = true;
                    continue;
                }
                for (int y = minY; y <= maxY; y++) {
                    double dy = Math.max(Math.max(y - point.y, point.y - (y + 1)), 0.0);
                    if (dx * dx + dy * dy + dz * dz > radiusSquared) continue;
                    BlockPos cell = new BlockPos((int) x, y, (int) z);
                    net.minecraft.block.state.IBlockState state = chunk.getBlockState(cell);
                    if (!state.getBlock().isAir(state, world, cell)) return Optional.of(true);
                }
            }
        }
        return missing ? Optional.empty() : Optional.of(false);
    }

    static Optional<List<TileEntity>> shipTileEntitiesIfChunksLoaded(World world, String shipId) {
        PhysicsObject ship = physoById(world, shipId);
        if (ship == null) return Optional.empty();
        List<TileEntity> tiles = new ArrayList<>();
        for (ChunkPos chunk : ship.getChunkClaim()) {
            net.minecraft.world.chunk.Chunk loaded = world.getChunkProvider().getLoadedChunk(chunk.x, chunk.z);
            if (loaded == null) return Optional.empty();
            tiles.addAll(loaded.getTileEntityMap().values());
        }
        return Optional.of(tiles);
    }

    /** The loaded ship in {@code world} whose data matches {@code target}, or null. */
    private static PhysicsObject loadedPhysoByUuid(World world, ShipData target) {
        for (PhysicsObject physo : ValkyrienUtils.getPhysosLoadedInWorld(world)) {
            if (physo.getShipData().getUuid().equals(target.getUuid())) {
                return physo;
            }
        }
        return null;
    }

    /** How far (blocks) to grow a ship's world AABB when testing whether an entity is "aboard",
     *  so an entity resting on the top deck (feet at the box's max face) still counts. */
    private static final double ABOARD_MARGIN = 1.0;

    /**
     * The body&rarr;world attitude {@code [w,x,y,z]} of the loaded ship whose world bounding box
     * contains {@code (x,y,z)}, or {@code null} if the point is aboard no loaded ship. Located by
     * CONTAINMENT, not by a block lookup, so it answers for a
     * crew member standing anywhere on the deck as well as for a seated pilot.
     *
     * <p>Works on both sides: the ship transform is replicated, and {@code getPhysosLoadedInWorld}
     * resolves through the side-agnostic {@code IPhysObjectWorld}. The render camera and the client's
     * movement prediction both need it, so a client-side answer is not optional.</p>
     */
    static double[] shipAttitudeAt(World world, double x, double y, double z) {
        try {
            PhysicsObject physo = physoAt(world, x, y, z);
            if (physo == null) {
                return null;
            }
            Quaterniond q = physo.getShipData().getShipTransform()
                    .rotationQuaternion(TransformType.SUBSPACE_TO_GLOBAL);
            return new double[]{q.w, q.x, q.y, q.z};
        } catch (Throwable t) {
            return null;
        }
    }

    /**
     * Is this record a REMNANT — a ship that owns no blocks — rather than a craft?
     *
     * <p>A hull cut out of a world leaves its record behind owning nothing. The manager's registry
     * sweep collects such a record, but only on its next tick, so between the cut and that tick a
     * remnant is still in the loaded set and still has a position. It is not a ship, and nothing that
     * asks "which ship is here" wants it.</p>
     *
     * <p><b>A null block set is NOT empty, and the difference decides the answer.</b> Null means the
     * record does not say. Here that leaves the craft a CANDIDATE — the opposite of what the same
     * unknown means to the collector, and for the same reason: pick the less self-assured action. A
     * loaded {@code PhysicsObject} exists because the manager built one, which is better evidence of
     * a real craft than an unfilled field is of a fake one, so an unreadable set must not hide a ship
     * that is really there.</p>
     */
    private static boolean isBlocklessRemnant(ShipData data) {
        return data.getBlockPositions() != null && data.getBlockPositions().isEmpty();
    }

    /** Game-thread enumeration without exporting the backend's mutable ship record. */
    public static boolean visitShipBlocks(World world, java.util.UUID ship,
                                         java.util.function.Consumer<BlockPos> visitor) {
        ShipData data = shipDataByUuid(world, ship);
        if (data == null || data.getBlockPositions() == null) return false;
        data.getBlockPositions().forEach((x, y, z) -> visitor.accept(new BlockPos(x, y, z)));
        return true;
    }

}
