package dev.stannismod.stellurgy.integration.vs;

import net.minecraft.entity.Entity;
import net.minecraft.entity.EntityLiving;
import net.minecraft.entity.EntityLivingBase;
import net.minecraft.entity.MoverType;
import net.minecraft.entity.item.EntityFallingBlock;
import net.minecraft.entity.item.EntityItem;
import net.minecraft.entity.item.EntityTNTPrimed;
import net.minecraft.entity.item.EntityXPOrb;
import net.minecraft.entity.player.EntityPlayer;
import net.minecraft.entity.player.EntityPlayerMP;
import net.minecraft.util.math.AxisAlignedBB;
import net.minecraft.util.math.Vec3d;
import net.minecraft.world.World;

/**
 * Updates an entity a deck holds with its own, unmodified code, run in the deck's frame.
 *
 * <p>An entity moves itself in two halves: kinematics on world axes - gravity along {@code -Y}, drag
 * per axis, its input basis - then one {@code move} that collides it. On a tilted deck all of it is
 * wrong, and the kinematics differ per class. But the craft's blocks also stand, axis-aligned, in its
 * subspace. So for the length of its update the entity is placed THERE: its position and motion are
 * expressed in the deck's frame, the update runs as written - gravity is deck-down, drag lands on the
 * deck's axes, {@code move} collides against the deck's real blocks - and the result is mapped back
 * to the world, where everything else sees the entity.</p>
 *
 * <p>Velocity is held in the deck's frame, like the deck point. What the world adds to the entity's
 * world motion between two updates - an impulse, a knockback - is exactly the difference from the
 * world motion this class wrote, and that difference is taken into the deck's frame and added. So an
 * impulse survives whole, and neither the craft's own acceleration nor its turning leaks into the
 * velocity the entity has relative to its deck.</p>
 *
 * <p>Admits items and living bodies; a player only on the server, where his living update is run
 * in the deck's frame from his network handler ({@link #updatePlayer}) and never moves him.</p>
 */
public final class DeckFrameTick {

    private DeckFrameTick() {}

    /** How far below the feet, in the deck's frame, a floor must be for the deck to take the entity. */
    private static final double SUPPORT_PROBE = 0.30;

    /** A floor's top may sit this far above the mapped feet and still be stood on rather than inside. */
    private static final double STANDING_TOLERANCE = 0.05;

    /** Margin around the craft's own block region, in subspace, inside which a held entity stays held. */
    private static final double STAY_REGION_MARGIN = 4.0;

    /**
     * A deck's hold on one entity: which craft, the deck point and deck-frame velocity its last update
     * left it with, and the world motion this class last wrote into it.
     */
    public static final class Episode {
        final String shipId;
        /** Whether {@code local*} has been written by an update yet. */
        boolean held;
        java.lang.ref.WeakReference<Entity> mountControlDriver;
        long mountControlIntent;
        double localX, localY, localZ;
        /**
         * Where its last update put the entity in the WORLD, through the pose of that moment; set once
         * {@code mappedOut}. Through the craft's pose now it says where the entity has gone relative to the
         * world's blocks since (C30 ENT-10).
         */
        double outX, outY, outZ;
        /**
         * The deck's three axes in the WORLD at that same moment: the way the entity's box stood there. Through
         * the craft's pose now they say how far a turn has rotated the world's blocks against its box since.
         */
        double[][] outAxes;
        boolean mappedOut;
        /** The entity's velocity relative to its deck, on the deck's axes, as its last update left it. */
        double localMotionX, localMotionY, localMotionZ;
        /** True while this class, or the entity's own update in the deck frame, writes its position. */
        boolean writing;
        /** Somebody else wrote the entity's position since this class last did: adopt it. */
        boolean worldWritten;
        /**
         * The world motion this class last wrote into the entity: its deck-frame velocity on world
         * axes plus the deck's own carry at its point. Whatever the entity's world motion differs from
         * this by, the world added.
         */
        double writtenX, writtenY, writtenZ;
        /**
         * When this hold began, on the body's own hold stamp ({@link DeckHeld#stellurgy$holdStamp}) -
         * so a deck point the server sends can tell a hold that predates it from one taken during its
         * window.
         */
        long installEpoch;
        /** Opened by a server-sent deck point: a re-sent copy of that point must not put the body back
         *  on it. */
        boolean seedAnchored;
        long seedIntentSequence;
        /**
         * Put in the deck's frame by a query made in it ({@link #answerInDeckFrame}), from the deck point
         * {@code swapFrom*}, out of the world position {@code swapWorld*}; it goes back at
         * {@link #returnToWorld}.
         */
        boolean swapped;
        double swapFromX, swapFromY, swapFromZ;
        double swapWorldX, swapWorldY, swapWorldZ;

        Episode(String shipId) {
            this.shipId = shipId;
        }

        /** The craft whose deck holds the entity. */
        public String shipId() {
            return shipId;
        }
    }

    /**
     * Put every entity a deck holds in {@code world} back on its deck point, through the pose its
     * craft holds NOW.
     *
     * <p>An entity's update maps its deck point to the world through the pose of the moment, and the
     * substrate advances the poses after the entities have moved. Without this the next update would
     * re-derive the deck point from a world position laid down against the previous pose, and every
     * step the craft takes would become a step of the entity along the deck.</p>
     *
     * <p>A rider is left to its vehicle: a held mount's riders are placed on it again where it now
     * stands, by vanilla's own rider glue, so they are not a tick behind it.</p>
     */
    public static void followShipPoses(World world) {
        returnToWorld(world);
        for (Entity entity : world.loadedEntityList) {
            // A player is where his client says he is; re-seating him anywhere but on that client would
            // be a second writer.
            if (!(entity instanceof DeckHeld) || entity.isDead || entity.isRiding()
                    || (entity instanceof EntityPlayer && !isLocalPlayer(entity))) {
                continue;
            }
            Episode episode = ((DeckHeld) entity).stellurgy$deckEpisode();
            if (episode == null) {
                continue;
            }
            double[] pos = VSIntegration.toWorldFrameFor(world, episode.shipId,
                    episode.localX, episode.localY, episode.localZ);
            if (pos != null && !episode.worldWritten) {
                episode.writing = true;
                try {
                    entity.setPosition(pos[0], pos[1], pos[2]);
                } finally {
                    episode.writing = false;
                }
                placeRiders(entity);
            }
        }
    }

    private static void placeRiders(Entity mount) {
        for (Entity rider : mount.getPassengers()) {
            mount.updatePassenger(rider);
            placeRiders(rider);
        }
    }

    /**
     * Whether a deck holds {@code entity} now. While it does, the deck's frame is the only place its
     * movement is resolved, so every other mechanism that would move it must stand down.
     */
    public static boolean holds(Entity entity) {
        return episodeOf(entity) != null;
    }

    /** The craft whose deck holds {@code entity}, or {@code null} when none does. */
    public static String heldShipId(Entity entity) {
        Episode episode = episodeOf(entity);
        return episode == null ? null : episode.shipId;
    }

    /**
     * Where on its deck {@code entity} is held, in the craft's subspace, or {@code null} when no deck
     * holds it or its first update in the deck's frame has not run yet.
     */
    public static double[] heldDeckPoint(Entity entity) {
        Episode episode = episodeOf(entity);
        return episode == null || !episode.held
                ? null : new double[]{episode.localX, episode.localY, episode.localZ};
    }

    /** The current S point in blocks, including an external placement since the last completed update. */
    public static double[] currentDeckPoint(Entity entity) {
        Episode episode = episodeOf(entity);
        if (episode == null) {
            return null;
        }
        if (episode.writing) {
            return new double[]{entity.posX, entity.posY, entity.posZ};
        }
        if (episode.worldWritten) {
            return VSIntegration.toShipFrameFor(entity.world, episode.shipId, entity.posX, entity.posY, entity.posZ);
        }
        return heldDeckPoint(entity);
    }

    /** Repeated passenger packets describe one control handoff on this episode, not new restores. */
    public static long mountControlIntent(Entity vehicle, java.util.UUID controller) {
        Episode episode = episodeOf(vehicle);
        if (episode == null || !episode.held) {
            throw new IllegalStateException("mount handoff needs a resolved deck episode");
        }
        Entity driver = vehicle.getControllingPassenger();
        if (driver == null || !controller.equals(driver.getUniqueID())) {
            throw new IllegalStateException("mount handoff needs its actual current controller");
        }
        if (episode.mountControlDriver == null || episode.mountControlDriver.get() != driver) {
            episode.mountControlDriver = new java.lang.ref.WeakReference<Entity>(driver);
            episode.mountControlIntent = ((DeckHeld) vehicle).stellurgy$nextPlacementRequestSequence();
        }
        return episode.mountControlIntent;
    }

    /** Tick snapshots cannot observe a driver lost and regained between two body updates. */
    public static void endMountControlIfPassengerChanged(Entity vehicle) {
        if (vehicle.world == null || vehicle.world.isRemote) return;
        ServerVehiclePlacements.passengersChanged(vehicle);
        Episode episode = episodeOf(vehicle);
        if (episode == null || episode.mountControlDriver == null) return;
        EntityPlayerMP driver = dev.stannismod.stellurgy.network.DeckMountHandoff.serverSteeringPlayer(vehicle);
        if (driver == null || episode.mountControlDriver.get() != driver) clearMountControl(episode);
    }

    private static void clearMountControl(Episode episode) {
        episode.mountControlDriver = null;
        episode.mountControlIntent = 0;
    }

    /**
     * Whether {@code entity} is being updated in its deck's frame right now - so its position is a
     * point in the craft's shipyard, not in the world. What its update's handlers read there is the
     * craft's ENCLOSURE (its roof, its sealed rooms); a fact about the WORLD (weather, biome, the
     * world's own blocks over it) is asked at {@link #worldPositionOf} instead.
     */
    public static boolean inDeckFrame(Entity entity) {
        Episode episode = episodeOf(entity);
        return episode != null && episode.writing;
    }

    /**
     * Whether a craft covers {@code body} standing at {@code (x, y, z)} of its subspace: craft blocks
     * somewhere over it, so no sky reaches it there. The craft's half of every "does the world reach
     * this body" question about a body on a deck - rain, the world's water - whose other half, the
     * world's own fact, is asked at the body's world point.
     *
     * <p>Asked at the middle of the body's height, never at its feet: feet on a deck lie on the deck
     * block's top face, and a mapping into subspace that lands them one ulp under it (127.99999999999999
     * for 128, measured 2026-10-19) names the DECK BLOCK as their cell - which is in the sky's height map,
     * so an open deck read as covered. Read that way at admission and the other way at the next keep, a
     * body in the world's water was taken and let go again every tick.</p>
     */
    public static boolean craftCovers(World world, Entity body, double x, double y, double z) {
        return !((DeckFrameWorld) world).stellurgy$rawCanSeeSky(
                new net.minecraft.util.math.BlockPos(x, y + body.height / 2.0, z));
    }

    /**
     * Where {@code entity} is in its world: its own position, or, while {@link #inDeckFrame}, its
     * deck point mapped through the craft's pose. {@code null} only for a body in the deck frame of
     * a craft that no longer maps - a position that names nowhere, never a stand-in.
     */
    public static net.minecraft.util.math.BlockPos worldPositionOf(Entity entity) {
        if (!inDeckFrame(entity)) {
            return entity.getPosition();
        }
        Vec3d point = worldPointBlocksOf(entity);
        return point == null ? null : new net.minecraft.util.math.BlockPos(point);
    }

    /** The body's world point in blocks, without the rounding a block/environment lookup needs. */
    public static Vec3d worldPointBlocksOf(Entity entity) {
        if (!inDeckFrame(entity)) {
            return entity.getPositionVector();
        }
        Episode episode = episodeOf(entity);
        double[] w = VSIntegration.toWorldFrameFor(entity.world, episode.shipId,
                entity.posX, entity.posY, entity.posZ);
        return w == null ? null : new Vec3d(w[0], w[1], w[2]);
    }

    /**
     * Where a WORLD fact asked at {@code pos} is answered (C30 ENT-9): during a held update or a spawn check,
     * a point of its craft's subspace names the world point the craft carries it over - the weather, the
     * biome and the sky's light are the world's there. {@code null} when the question is not one such an
     * context asks of its own craft's subspace, and the world answers it where it was asked: outside any
     * craft environment context, at a point of the world, or at a point of another craft.
     *
     * <p>Whether the CRAFT encloses the point - its roof, its walls - is not asked here: that is read at
     * {@code pos} itself, by whoever combines the two.</p>
     */
    public static net.minecraft.util.math.BlockPos worldFactPoint(World world,
                                                                    net.minecraft.util.math.BlockPos pos) {
        String shipId = swapsOf(world).environmentCrafts.get().peek();
        if (shipId == null || !VSIntegration.isBlockInShipyard(pos)
                || !shipId.equals(VSIntegration.shipIdManagingBlock(world, pos))) {
            return null;
        }
        double[] w = VSIntegration.toWorldFrameFor(world, shipId, pos.getX() + 0.5, pos.getY() + 0.5,
                pos.getZ() + 0.5);
        if (w == null) {
            // The update runs only after its craft mapped the body in this tick (runInDeckFrame,
            // updatePlayer), and nothing between unloads it: a craft that stops mapping here is a broken
            // substrate, and an answer read at the subspace point would be a world fact of nowhere.
            throw new IllegalStateException("craft " + shipId + " stopped mapping during an environment query");
        }
        return new net.minecraft.util.math.BlockPos(w[0], w[1], w[2]);
    }

    static Episode episodeOf(Entity entity) {
        return entity instanceof DeckHeld ? ((DeckHeld) entity).stellurgy$deckEpisode() : null;
    }

    /** The raw sky light available to an environment consumer, including the craft's enclosure (ENT-9). */
    public static int environmentSkyLight(World world, net.minecraft.util.math.BlockPos pos) {
        int craftSky = world.getLightFor(net.minecraft.world.EnumSkyBlock.SKY, pos);
        net.minecraft.util.math.BlockPos at = worldFactPoint(world, pos);
        return at == null ? craftSky
                : Math.min(craftSky, world.getLightFor(net.minecraft.world.EnumSkyBlock.SKY, at));
    }

    /** Checks a candidate before it exists in the world, with its craft's world facts and enclosure. */
    public static boolean canSpawnWithCraftEnvironment(EntityLiving candidate) {
        World world = candidate.world;
        net.minecraft.util.math.BlockPos pos = candidate.getPosition();
        String shipId = VSIntegration.isBlockInShipyard(pos) ? VSIntegration.shipIdManagingBlock(world, pos) : null;
        if (shipId == null) {
            return candidate.getCanSpawnHere();
        }
        java.util.ArrayDeque<String> contexts = swapsOf(world).environmentCrafts.get();
        contexts.push(shipId);
        try {
            return candidate.getCanSpawnHere();
        } finally {
            contexts.pop();
        }
    }

    /**
     * Declare that the deck of {@code shipId} holds {@code entity} at subspace point
     * {@code (subX, subY, subZ)}, at rest relative to that deck - the placement a crossing makes when
     * it puts a carried body back down. Refused for a body the deck would not take.
     *
     * @return whether the deck now holds it
     */
    public static boolean holdAt(Entity entity, String shipId, double subX, double subY, double subZ) {
        if (!(entity instanceof DeckHeld) || shipId == null || entity instanceof EntityPlayer
                || !admissible(entity)
                || !DeckBoarding.craftFieldReaches(entity, shipId, new double[]{subX, subY, subZ})) {
            return false;
        }
        forgetPath(entity);
        Episode episode = open(entity, shipId);
        episode.localX = subX;
        episode.localY = subY;
        episode.localZ = subZ;
        episode.held = true;
        // At rest relative to the deck: no velocity of its own, and the world motion the caller left
        // it (zero) counts as what the deck wrote, so none of it is taken for an impulse.
        episode.writtenX = entity.motionX;
        episode.writtenY = entity.motionY;
        episode.writtenZ = entity.motionZ;
        trace(entity, "hold ship=" + shipId);
        return true;
    }

    /**
     * Run a server player's living update in his deck's frame, if a deck holds him or takes him now.
     *
     * <p>A player's position is not the server's to move: his client resolves every step and sends
     * the result, and the network handler puts him back where that result left him as soon as his
     * update is over. So the deck point is taken from where the client says he is, every time, and
     * what his update does to his position is thrown away here as it would be anyway. What the
     * update in the deck's frame buys is everything ELSE it does: the handlers that read where he is
     * read his place on the craft.</p>
     *
     * <p>His velocity crosses by rotation alone, with no carry: on the server it is the network
     * handler's record of how far his client moved him, and its length is what the speed check
     * reads.</p>
     *
     * @return {@code true} when the update was run here and the caller must not run it again
     */
    public static boolean updatePlayer(EntityPlayerMP player) {
        World world = player.world;
        if (world == null || world.isRemote) {
            return false;
        }
        returnToWorld(world);
        DeckHeld slot = (DeckHeld) player;
        Episode episode = slot.stellurgy$deckEpisode();
        if (slot.stellurgy$hasClientDeckOwner() && episode != null
                && !episode.shipId.equals(slot.stellurgy$clientDeckOwnerShipId())) {
            release(player, "clientOwnerChanged");
            episode = null;
        }
        if (episode != null && !admissible(player)) {
            release(player, "excludedState");
            return false;
        }
        // Before any client owner arrives, a declared arrival outranks a spatial guess. Once the
        // client has declared an owner, the promise works toward capture without owning the body.
        String declared = dev.stannismod.stellurgy.Stellurgy.serverState().deckHolds.heldShipId(player);
        if (episode != null && !slot.stellurgy$hasClientDeckOwner()
                && declared != null && !declared.equals(episode.shipId)) {
            release(player, "declaredElsewhere");
            episode = null;
        }
        if (episode == null) {
            String shipId = admissionFor(player);
            if (shipId == null) {
                return false;
            }
            trace(player, "admit ship=" + shipId);
            episode = open(player, shipId);
        }
        String shipId = episode.shipId;
        // Where on the deck his client last said he is (claimArrived), unless somebody else has written
        // his position since. Never re-derived from his world position as a matter of course: that was
        // laid down against the pose his packet was handled under, and the world tick has moved the
        // craft since. Measured 2026-10-05 at the onset of a roll: claims declared exactly on the floor
        // arrived here 0.08 to 0.15 above it, and his replayed update ended in the air.
        boolean mappedIn = !episode.held || departsFromLastWrite(player, episode);
        double[] local = mappedIn
                ? VSIntegration.toShipFrameFor(world, shipId, player.posX, player.posY, player.posZ)
                : new double[]{episode.localX, episode.localY, episode.localZ};
        episode.worldWritten = false;
        if (mappedIn && local != null) {
            clearOfMappingNoise(player, local);
        }
        AxisAlignedBB stay = VSIntegration.subspaceStayRegion(world, shipId, STAY_REGION_MARGIN);
        if (local == null || stay == null || !stay.contains(new Vec3d(local[0], local[1], local[2]))) {
            release(player, local == null || stay == null ? "shipUnloaded" : "leftShipRegion");
            return false;
        }
        if (!DeckBoarding.craftFieldReaches(player, shipId, local)) {
            release(player, "noField");
            return false;
        }
        if (!isFlying(player) && !DeckBoarding.deckMayKeep(player, shipId, local)) {
            release(player, "noDeckBelow");
            return false;
        }
        if (DeckBoarding.worldMediumReaches(player, shipId, local)) {
            release(player, "worldMedium");
            return false;
        }
        double[] motion = VSIntegration.rotateToShipFrameFor(world, shipId,
                player.motionX, player.motionY, player.motionZ);
        if (motion == null) {
            release(player, "shipUnloaded");
            return false;
        }
        double worldX = player.posX, worldY = player.posY, worldZ = player.posZ;
        double prevX = player.prevPosX, prevY = player.prevPosY, prevZ = player.prevPosZ;
        episode.localX = local[0];
        episode.localY = local[1];
        episode.localZ = local[2];
        episode.held = true;
        episode.worldWritten = false;
        episode.writing = true;
        try {
            player.setPosition(local[0], local[1], local[2]);
            player.motionX = motion[0];
            player.motionY = motion[1];
            player.motionZ = motion[2];
            java.util.ArrayDeque<String> aboard = swapsOf(world).environmentCrafts.get();
            aboard.push(shipId);
            try {
                player.onUpdateEntity();
            } finally {
                aboard.pop();
                double[] out = VSIntegration.rotateToWorldFrameFor(world, shipId,
                        player.motionX, player.motionY, player.motionZ);
                // The server half of the hold: his update's deck point, written out through the
                // pose as it stands NOW and remembered as the deck's own write. Without it his
                // world position is only ever what his packets put there, and inside a teleport
                // pin that is one frozen value for the whole window - the re-derive reads it
                // through the falling pose and the deck point drifts out of the region (measured:
                // +37.3 local over a 30-tick fall, released leftShipRegion).
                double postX = player.posX, postY = player.posY, postZ = player.posZ;
                double[] written = VSIntegration.toWorldFrameFor(world, shipId, postX, postY, postZ);
                if (written != null) {
                    episode.localX = postX;
                    episode.localY = postY;
                    episode.localZ = postZ;
                    episode.outX = written[0];
                    episode.outY = written[1];
                    episode.outZ = written[2];
                    episode.mappedOut = true;
                    player.setPosition(written[0], written[1], written[2]);
                } else {
                    player.setPosition(worldX, worldY, worldZ);
                }
                if (out != null) {
                    player.motionX = out[0];
                    player.motionY = out[1];
                    player.motionZ = out[2];
                }
                restorePrevious(player, prevX, prevY, prevZ);
            }
        } finally {
            episode.writing = false;
        }
        // A server player is updated by his network handler, outside the world's entity loop and its
        // returns: whatever his update's queries put in the deck's frame goes back here.
        returnToWorld(world);
        VSIntegration.suppressShipDrag(player);
        return true;
    }

    /**
     * The network handler's write of a server player back onto where his packet was accepted, right
     * after his update - vanilla captured that position BEFORE the update ran. For a held player the
     * deck's own write is where he is: the captured packet position would erase it every tick, and
     * inside a teleport pin the erase is one frozen value re-frozen per tick, which is the drift the
     * departure gate exists to stop. The write is the deck's own bookkeeping either way, not a
     * placement - counted as one, it threw away his declared deck point every tick and his next
     * update re-derived it from the world after the craft had moved. (A write cannot be told by its
     * VALUE: vanilla's teleports assign the position fields first and then write those same values.)
     */
    public static void restoreAfterUpdate(EntityPlayerMP player, double x, double y, double z,
                                          float yaw, float pitch) {
        Episode episode = episodeOf(player);
        if (episode != null && episode.held && episode.mappedOut) {
            x = episode.outX;
            y = episode.outY;
            z = episode.outZ;
        }
        boolean own = episode != null && !episode.writing;
        if (own) {
            episode.writing = true;
        }
        try {
            player.setPositionAndRotation(x, y, z, yaw, pitch);
        } finally {
            if (own) {
                episode.writing = false;
            }
        }
    }

    /**
     * Reconcile ownership only after vanilla and the deck movement bound accepted the packet.
     * Remembering WORLD also prevents the next server update from reacquiring by proximity alone.
     */
    public static void acceptClientOwner(EntityPlayerMP player, String shipId) {
        ((DeckHeld) player).stellurgy$setClientDeckOwnerShipId(shipId);
        Episode existing = episodeOf(player);
        if (existing != null && (!existing.shipId.equals(shipId) || !admissible(player))) {
            release(player, "clientOwnerChanged");
            existing = null;
        }
        if (shipId == null) {
            return;
        }
        if (existing == null) {
            String admitted = admissionFor(player);
            if (!shipId.equals(admitted)) {
                return;
            }
            open(player, shipId);
        }
        claimArrived(player);
        VSIntegration.suppressShipDrag(player);
    }

    /** Take the accepted world position onto the current deck before the next hull pose advances. */
    public static void claimArrived(EntityPlayerMP player) {
        Episode episode = episodeOf(player);
        if (episode == null) {
            return;
        }
        double[] local = VSIntegration.toShipFrameFor(player.world, episode.shipId,
                player.posX, player.posY, player.posZ);
        if (local == null) {
            return;
        }
        clearOfMappingNoise(player, local);
        episode.localX = local[0];
        episode.localY = local[1];
        episode.localZ = local[2];
        episode.held = true;
        episode.worldWritten = false;
    }

    /** Vehicle declarations become ownership only on vanilla's accepted movement path. */
    public static void acceptVehicleOwner(Entity vehicle, EntityPlayerMP controller, String shipId, Vec3d point) {
        DeckHeld ownership = (DeckHeld) vehicle;
        ownership.stellurgy$setClientDeckOwnerShipId(shipId);
        ownership.stellurgy$setVehicleMovementController(controller);
        Episode episode = episodeOf(vehicle);
        if (episode != null && (!episode.shipId.equals(shipId) || !admissible(vehicle))) {
            release(vehicle, "clientVehicleOwnerChanged");
            episode = null;
        }
        if (shipId == null) {
            return;
        }
        double[] local = {point.x, point.y, point.z};
        if (!DeckBoarding.craftFieldReaches(vehicle, shipId, local)
                || !isFlying(vehicle) && !DeckBoarding.deckMayKeep(vehicle, shipId, local)
                || DeckBoarding.worldMediumReaches(vehicle, shipId, local)) {
            if (episode != null) release(vehicle, "clientVehicleOutsideDeck");
            return;
        }
        if (episode == null) {
            if (!shipId.equals(admissionFor(vehicle))) return;
            episode = open(vehicle, shipId);
        }
        double[][] axes = {VSIntegration.rotateToWorldFrameFor(vehicle.world, shipId, 1, 0, 0),
                VSIntegration.rotateToWorldFrameFor(vehicle.world, shipId, 0, 1, 0),
                VSIntegration.rotateToWorldFrameFor(vehicle.world, shipId, 0, 0, 1)};
        if (axes[0] == null || axes[1] == null || axes[2] == null) {
            release(vehicle, "shipUnloaded");
            return;
        }
        episode.localX = point.x;
        episode.localY = point.y;
        episode.localZ = point.z;
        episode.held = true;
        episode.worldWritten = false;
        episode.outX = vehicle.posX;
        episode.outY = vehicle.posY;
        episode.outZ = vehicle.posZ;
        episode.outAxes = axes;
        episode.mappedOut = true;
        VSIntegration.suppressShipDrag(vehicle);
    }

    /**
     * Replay a displacement of a body the deck holds, made from OUTSIDE its own update and from outside
     * the deck's frame, against the deck's blocks in the deck's frame instead of the world's.
     *
     * <p>Two kinds arrive here. The server replays a player's step his client already took on the deck;
     * against the world's blocks and the craft's hull polygons that step collides with things that are
     * not where the deck is. And a pusher standing in the WORLD - a piston, a shulker - pushes a held body
     * by a world displacement, which is mapped into the deck's frame here and collided there, so the deck
     * stops it (C30 ENT-6). A pusher aboard pushes a body it found through a query in the deck's frame,
     * where the body already stands ({@link #answerInDeckFrame}), so its push never reaches this.</p>
     *
     * @return {@code true} when the move was made here and the caller must not make it again
     */
    public static boolean moveHeld(Entity entity, MoverType type, double dx, double dy, double dz) {
        Episode episode = episodeOf(entity);
        if (episode == null || episode.writing) {
            return false;
        }
        World world = entity.world;
        String shipId = episode.shipId;
        double[] from = VSIntegration.toShipFrameFor(world, shipId, entity.posX, entity.posY, entity.posZ);
        double[] to = VSIntegration.toShipFrameFor(world, shipId,
                entity.posX + dx, entity.posY + dy, entity.posZ + dz);
        // The velocity crosses too, by rotation alone: a move zeroes the velocity along every axis it
        // clipped on, and here those are the deck's axes - the deck's floor must zero the velocity into
        // the deck, not the world's vertical.
        double[] motion = VSIntegration.rotateToShipFrameFor(world, shipId,
                entity.motionX, entity.motionY, entity.motionZ);
        if (from == null || to == null || motion == null) {
            return false;
        }
        // Both ends arrive from the world through the same transform, so both carry its noise: a
        // standing player's zero step otherwise clips the floor by a few ulps and is taken for a landing.
        clearOfMappingNoise(entity, from);
        clearOfMappingNoise(entity, to);
        double worldX = entity.posX, worldY = entity.posY, worldZ = entity.posZ;
        double motionX = entity.motionX, motionY = entity.motionY, motionZ = entity.motionZ;
        // A piston's push is ONE world axis, and vanilla's move takes a PISTON move along one axis only - the
        // first of x, y, z that is not zero - against a per-axis budget. In the deck's frame the same push has
        // two real components and a third of mapping noise, and vanilla moved the noise and dropped the rest:
        // measured 2026-10-27, a world piston's 0.97 push on a 30-degree deck moved a held stand 0.0. It is
        // replayed as a push with no budget, which vanilla moves on every axis; the budget (0.51 an axis a
        // tick across pistons) is lost for a held body.
        MoverType replay = type == MoverType.PISTON ? MoverType.SHULKER : type;
        if (type != MoverType.PLAYER) {
            return pushHeld(entity, episode, replay, from, to);
        }
        episode.writing = true;
        try {
            entity.setPosition(from[0], from[1], from[2]);
            entity.motionX = motion[0];
            entity.motionY = motion[1];
            entity.motionZ = motion[2];
            entity.move(replay, to[0] - from[0], to[1] - from[1], to[2] - from[2]);
            DeckWorldCollision.cutAtWorldContact(entity, shipId, from[0], from[1], from[2]);
            double[] out =VSIntegration.toWorldFrameFor(world, shipId, entity.posX, entity.posY, entity.posZ);
            double[] outMotion = VSIntegration.rotateToWorldFrameFor(world, shipId,
                    entity.motionX, entity.motionY, entity.motionZ);
            if (out == null || outMotion == null) {
                // The craft went away during the move: put the body back where the world had it and
                // let the world make the step, rather than leave it standing in the shipyard.
                entity.setPosition(worldX, worldY, worldZ);
                entity.motionX = motionX;
                entity.motionY = motionY;
                entity.motionZ = motionZ;
                trace(entity, "moveHeld shipGoneDuringMove");
                return false;
            }
            entity.setPosition(out[0], out[1], out[2]);
            entity.motionX = outMotion[0];
            entity.motionY = outMotion[1];
            entity.motionZ = outMotion[2];
        } finally {
            episode.writing = false;
        }
        return true;
    }

    /**
     * A push from a pusher in the world, replayed from {@code from} to {@code to} in the deck's frame, and its
     * result taken as the body's place on the deck. A player's replayed step is not: his client's next claim
     * is where he is. A pushed body's is, or its next update and the end-of-tick re-image put it back on the
     * deck point it was held at before the push - measured 2026-10-27, a world piston's two pushes each
     * started from where the stand lay before the first, and the stroke left it there. Its velocity crosses
     * as its own update's does (ENT-5): held on the deck plus what the world added.
     */
    private static boolean pushHeld(Entity entity, Episode episode, MoverType replay, double[] from, double[] to) {
        World world = entity.world;
        double[] added = VSIntegration.rotateToShipFrameFor(world, episode.shipId,
                entity.motionX - episode.writtenX, entity.motionY - episode.writtenY, entity.motionZ - episode.writtenZ);
        if (added == null) {
            return false;
        }
        double worldX = entity.posX, worldY = entity.posY, worldZ = entity.posZ;
        episode.worldWritten = false;
        episode.writing = true;
        try {
            entity.setPosition(from[0], from[1], from[2]);
            entity.motionX = episode.localMotionX + added[0];
            entity.motionY = episode.localMotionY + added[1];
            entity.motionZ = episode.localMotionZ + added[2];
            entity.move(replay, to[0] - from[0], to[1] - from[1], to[2] - from[2]);
            DeckWorldCollision.cutAtWorldContact(entity, episode.shipId, from[0], from[1], from[2]);
            mapOut(entity, episode, worldX, worldY, worldZ, from);
        } finally {
            episode.writing = false;
        }
        return true;
    }

    /**
     * The bodies a query made in a craft's frame has put in that frame, in one world, until
     * {@link #returnToWorld}. A part of its world ({@link DeckFrameWorld}), dropped with it.
     */
    public static final class Swaps {
        final java.util.List<Entity> bodies = new java.util.ArrayList<>();
        /**
         * The box each query in progress was asked over, innermost first: the substrate's body of the
         * query replaces it with its world translation before returning. Emptied between updates, where
         * no query is in progress, so a query that threw cannot leave the next one reading its box.
         */
        final java.util.ArrayDeque<AxisAlignedBB> asked = new java.util.ArrayDeque<>();
        /** True while this class swaps or returns bodies: the queries it makes doing so are its own. */
        boolean busy;
        /**
         * Craft environment contexts, innermost first: a held body's update, or a spawn candidate's
         * complete check before it can be held. Nested checks must restore the caller's context.
         */
        final ThreadLocal<java.util.ArrayDeque<String>> environmentCrafts =
                ThreadLocal.withInitial(java.util.ArrayDeque::new);
    }

    private static Swaps swapsOf(World world) {
        return ((DeckFrameWorld) world).stellurgy$deckSwaps();
    }

    /**
     * Whether a query over {@code box} is a question about a craft's subspace: its middle there, the
     * rule by which the substrate itself decides to answer it with the world's bodies.
     */
    private static boolean inSubspace(AxisAlignedBB box) {
        return VSIntegration.isBlockInShipyard(middleOf(box));
    }

    private static net.minecraft.util.math.BlockPos middleOf(AxisAlignedBB box) {
        return new net.minecraft.util.math.BlockPos((box.minX + box.maxX) / 2.0, (box.minY + box.maxY) / 2.0,
                (box.minZ + box.maxZ) / 2.0);
    }

    /**
     * An entity query over {@code box} is about to run in {@code world}; its answer comes to
     * {@link #answerInDeckFrame}. A query in the WORLD finds a body where the world has it, so every body
     * a query in a craft's frame has put in that frame goes back first.
     */
    public static void queryAsked(World world, AxisAlignedBB box) {
        swapsOf(world).asked.push(box);
        if (!inSubspace(box)) {
            returnToWorld(world);
        }
    }

    /**
     * No query is in progress in {@code world} and world-side code may read any body next: every body a
     * query put in a craft's frame goes back.
     */
    public static void betweenUpdates(World world) {
        swapsOf(world).asked.clear();
        returnToWorld(world);
    }

    /**
     * The entity query last {@link #queryAsked} has answered {@code found}: a body a craft holds is
     * answered in that craft's frame when the query is (C30 ENT-6).
     *
     * <p>For a box in craft S's subspace the substrate adds the world's bodies around it at their WORLD
     * positions, so a caller that measures one against its own subspace geometry - a piston's stroke, a
     * shulker box's lid, a body's collision with its neighbour - holds two frames in one subtraction. A
     * body S holds is put at its deck point instead, for as long as the caller computes, and answered only
     * where its box THERE meets the query's. A push the caller then makes runs in the deck's frame,
     * against the deck's blocks (ENT-2). A body another craft holds keeps the substrate's answer.</p>
     *
     * <p>Candidates are what the substrate found plus what an earlier query already put in S's frame:
     * a body standing in the subspace is in no chunk's list the query reads there.</p>
     */
    public static <T extends Entity> void answerInDeckFrame(World world, java.util.List<T> found,
                                                            Entity excluded, Class<? extends T> type,
                                                            com.google.common.base.Predicate<? super T> filter) {
        Swaps swaps = swapsOf(world);
        AxisAlignedBB box = swaps.asked.poll();
        if (box == null || swaps.busy || found == null || !inSubspace(box)) {
            return;
        }
        String shipId = VSIntegration.shipIdManagingBlock(world, middleOf(box));
        if (shipId == null) {
            return;
        }
        swaps.busy = true;
        try {
            java.util.List<Entity> candidates = new java.util.ArrayList<>();
            for (java.util.Iterator<T> it = found.iterator(); it.hasNext(); ) {
                T body = it.next();
                Episode episode = episodeOf(body);
                if (episode != null && shipId.equals(episode.shipId) && !episode.writing) {
                    it.remove();
                    candidates.add(body);
                }
            }
            for (Entity body : swaps.bodies) {
                Episode episode = episodeOf(body);
                if (episode != null && episode.swapped && shipId.equals(episode.shipId)) {
                    candidates.add(body);
                }
            }
            for (Entity body : candidates) {
                if (body == excluded || !type.isInstance(body)) {
                    continue;
                }
                Episode episode = episodeOf(body);
                if (!episode.swapped && !putInDeckFrame(body, episode, swaps)) {
                    continue;
                }
                T answered = type.cast(body);
                if (body.getEntityBoundingBox().intersects(box) && (filter == null || filter.apply(answered))) {
                    found.add(answered);
                }
            }
        } finally {
            swaps.busy = false;
        }
    }

    /**
     * Put a held body at its deck point, with its velocity on the deck's axes, as its own update would
     * be - the deck point it was held at, unless somebody wrote its world position since (ENT-4), and its
     * held velocity plus what the world has added (ENT-5).
     */
    private static boolean putInDeckFrame(Entity body, Episode episode, Swaps swaps) {
        World world = body.world;
        String shipId = episode.shipId;
        boolean mappedIn = !episode.held || episode.worldWritten;
        double[] local = mappedIn
                ? VSIntegration.toShipFrameFor(world, shipId, body.posX, body.posY, body.posZ)
                : new double[]{episode.localX, episode.localY, episode.localZ};
        double[] added = VSIntegration.rotateToShipFrameFor(world, shipId,
                body.motionX - episode.writtenX, body.motionY - episode.writtenY, body.motionZ - episode.writtenZ);
        if (local == null || added == null) {
            return false;
        }
        if (mappedIn) {
            clearOfMappingNoise(body, local);
        }
        episode.worldWritten = false;
        episode.swapFromX = local[0];
        episode.swapFromY = local[1];
        episode.swapFromZ = local[2];
        episode.swapWorldX = body.posX;
        episode.swapWorldY = body.posY;
        episode.swapWorldZ = body.posZ;
        episode.writing = true;
        episode.swapped = true;
        body.setPosition(local[0], local[1], local[2]);
        body.motionX = episode.localMotionX + added[0];
        body.motionY = episode.localMotionY + added[1];
        body.motionZ = episode.localMotionZ + added[2];
        swaps.bodies.add(body);
        return true;
    }

    /**
     * Put back into the world every body a query put in a craft's frame in {@code world}: whatever the
     * caller did to it there is cut at the world's blocks (ENT-10) and mapped out through the craft's pose.
     *
     * <p>Called at every point after which world-side code may read a body: after each entity's update and
     * each ticking tile's, before the world's entity loop, before any query in the world, before a held
     * body's own update, and at the end of the world's tick before {@link #followShipPoses} - which the
     * server runs before its entity tracker, so no packet carries a deck point.</p>
     */
    public static void returnToWorld(World world) {
        Swaps swaps = swapsOf(world);
        if (swaps.busy || swaps.bodies.isEmpty()) {
            return;
        }
        swaps.busy = true;
        try {
            for (Entity body : swaps.bodies) {
                Episode episode = episodeOf(body);
                if (episode == null || !episode.swapped) {
                    continue;
                }
                try {
                    DeckWorldCollision.cutAtWorldContact(body, episode.shipId,
                            episode.swapFromX, episode.swapFromY, episode.swapFromZ);
                    mapOut(body, episode, episode.swapWorldX, episode.swapWorldY, episode.swapWorldZ,
                            new double[]{episode.swapFromX, episode.swapFromY, episode.swapFromZ});
                } finally {
                    episode.swapped = false;
                    episode.writing = false;
                }
            }
        } finally {
            swaps.bodies.clear();
            swaps.busy = false;
        }
    }

    /**
     * Update {@code entity} in its deck's frame if a deck holds it or takes it now.
     *
     * @return {@code true} when the entity was updated here and the caller must not update it again
     */
    public static boolean update(Entity entity) {
        // A player's world-tick update is never the one moved into the deck's frame: on the server his
        // living update runs from his network handler (updatePlayer), and on his own client the world
        // tick's update also SENDS his position, after his living update - so there only the living
        // update is moved (updateLocalPlayerLiving), and the send sees him back in the world.
        if (entity instanceof EntityPlayer) {
            return false;
        }
        if (entity.world.isRemote) {
            if (DeckVehicleCorrections.holdMovement(entity)) return true;
            if (DeckBoarding.holdStillForRestore(entity)) {
                return true;
            }
        }
        return runInDeckFrame(entity, entity::onUpdate);
    }

    /**
     * Run the living update of the player THIS client plays in his deck's frame, if a deck holds him
     * or takes him now. Called for the {@code onLivingUpdate} inside his entity update, so everything
     * after it - the step his limbs swing by, the position his client sends - reads him in the world.
     * While no deck holds him and a restore seed waits for its craft, his living update is not run at
     * all: the seed keeps him where it found him ({@link DeckBoarding#holdStillForRestore}).
     *
     * @return {@code true} when his living update was run here, or withheld, and the caller must not
     *         run it again
     */
    public static boolean updateLocalPlayerLiving(EntityLivingBase body) {
        if (!isLocalPlayer(body)) {
            return false;
        }
        if (episodeOf(body) == null && DeckBoarding.holdStillForRestore(body)) {
            return true;
        }
        return runInDeckFrame(body, () -> livingUpdateOnDeckHeading(body));
    }

    /**
     * His living update, steered by the heading he holds ON THE DECK. Vanilla walks a body along its
     * {@code rotationYaw}, and his is a WORLD yaw - the projection of where he looks on the deck, skewed
     * on a rolled craft and degenerate on a vertical one. Measured 2026-10-04 on a ~90-degree deck: the
     * mouse held a 90-degree deck heading and he walked 5.9 degrees. The world yaw is put back after,
     * so nothing outside the update sees the deck one.
     */
    private static void livingUpdateOnDeckHeading(EntityLivingBase body) {
        Episode episode = episodeOf(body);
        float worldYaw = body.rotationYaw;
        if (episode != null) {
            body.rotationYaw = DeckBoarding.deckYawDeg(body, episode.shipId);
        }
        try {
            body.onLivingUpdate();
        } finally {
            body.rotationYaw = worldYaw;
        }
    }

    /**
     * A player in creative flight. Flying aboard is a MODE of the hold, not a reason to let go: his
     * own flight, run in the deck's frame, is the deck-axis flight the crew contract asks for — up is
     * the deck normal there, and vanilla adds no gravity while he flies. What it changes is when the
     * deck lets him go: by leaving the craft's region or its field (the field law releases a flyer
     * too), never for want of a deck under his feet.
     */
    private static boolean isFlying(Entity entity) {
        return entity instanceof EntityPlayer && ((EntityPlayer) entity).capabilities.isFlying;
    }

    private static boolean isLocalPlayer(Entity entity) {
        return entity.world != null && entity.world.isRemote && entity instanceof EntityPlayer
                && ((EntityPlayer) entity).isUser();
    }

    private static boolean runInDeckFrame(Entity entity, Runnable ownUpdate) {
        World world = entity.world;
        if (world == null || !(entity instanceof DeckHeld)) {
            return false;
        }
        // A body some query put in the deck's frame earlier this tick goes back before its own update
        // reads where it is.
        returnToWorld(world);
        DeckHeld slot = (DeckHeld) entity;
        Episode episode = slot.stellurgy$deckEpisode();
        Entity controller = dev.stannismod.stellurgy.network.DeckMountHandoff.serverSteeringPlayer(entity);
        if (!world.isRemote && controller == null) {
            slot.stellurgy$setVehicleMovementController(null);
        }
        boolean vehicleDeclaration = controller != null && slot.stellurgy$vehicleMovementController() == controller
                && slot.stellurgy$hasClientDeckOwner();
        if (vehicleDeclaration && slot.stellurgy$clientDeckOwnerShipId() == null) {
            if (episode != null) release(entity, "clientVehicleWorld");
            return false;
        }
        if (episode != null && !admissible(entity)) {
            release(entity, "excludedState");
            return false;
        }
        if (episode == null) {
            String shipId = admissionFor(entity);
            if (shipId == null || vehicleDeclaration && !shipId.equals(slot.stellurgy$clientDeckOwnerShipId())) {
                return false;
            }
            trace(entity, "admit ship=" + shipId);
            forgetPath(entity);
            episode = open(entity, shipId);
            // A body arriving from the world moves with its real world velocity, of which the
            // craft's own motion at that point is the part the deck already accounts for: it enters
            // with no velocity of its own on the deck, and everything beyond that counts as what the
            // world gave it. The craft's DECLARED motion, not the rate a client's shown pose moves at:
            // while the client retires a misprediction the shown pose of a still craft moves, and a
            // body measured against that is handed the client's own error as its velocity on the deck
            // (C23 DECKSYNC-6). Measured 2026-10-15: a player teleported over a still craft was taken
            // during a retirement of 0.37 / -0.32 / 0.13 blocks a tick, rose 0.46 and slid 2.4 blocks
            // in the deck's own frame, and left its edge.
            double[] v = VSIntegration.declaredShipVelocityAtPointFor(world, shipId,
                    entity.posX, entity.posY, entity.posZ);
            if (v != null) {
                episode.writtenX = v[0];
                episode.writtenY = v[1];
                episode.writtenZ = v[2];
            }
        }
        String shipId = episode.shipId;

        // WHERE ON THE DECK the entity is. The deck point this class last left it at, unless somebody
        // else has written its position since, in which case that write is where it is (and is
        // expressed in the world, so it is mapped in).
        //
        // Never re-derived from the world position as a matter of course. Measured 2026-09-29: an
        // item resting on a hovering craft slewing to 150 deg of roll moved 0.53 blocks along the deck
        // in 200 ticks when its deck point was re-derived here every tick, and 7e-9 when the held
        // point was used - the craft's pose moves between the end-of-tick re-image and this read,
        // and a re-derivation turns every such step into the entity moving.
        boolean mappedIn = !episode.held || departsFromLastWrite(entity, episode);
        boolean resultWrite = episode.held && episode.worldWritten;
        double[] local = mappedIn
                ? VSIntegration.toShipFrameFor(world, shipId, entity.posX, entity.posY, entity.posZ)
                : new double[]{episode.localX, episode.localY, episode.localZ};
        episode.worldWritten = false;
        if (mappedIn && local != null) {
            clearOfMappingNoise(entity, local);
        }
        // A write that set the velocity as well as the position - a teleport zeroes it - is adopted for the
        // velocity too, measured as a body arriving from the world is: against the craft's DECLARED motion
        // (C23 DECKSYNC-6). Differenced against what the deck last wrote, it was measured against the rate
        // this side's shown pose moved at, and a client retiring a misprediction handed the body its own
        // error - measured 2026-10-29: a player teleported onto a grounded craft while his client retired
        // 0.74 / -0.80 / 0.26 blocks a tick rose 0.8 a tick off the deck and was released above it. A write
        // that left the velocity as the deck wrote it moved the body and nothing else.
        if (resultWrite && (entity.motionX != episode.writtenX || entity.motionY != episode.writtenY
                || entity.motionZ != episode.writtenZ)) {
            double[] v = VSIntegration.declaredShipVelocityAtPointFor(world, shipId,
                    entity.posX, entity.posY, entity.posZ);
            if (v == null) {
                release(entity, "shipUnloaded");
                return false;
            }
            episode.localMotionX = 0.0;
            episode.localMotionY = 0.0;
            episode.localMotionZ = 0.0;
            episode.writtenX = v[0];
            episode.writtenY = v[1];
            episode.writtenZ = v[2];
        }
        AxisAlignedBB stay = VSIntegration.subspaceStayRegion(world, shipId, STAY_REGION_MARGIN);
        if (local == null || stay == null || !stay.contains(new Vec3d(local[0], local[1], local[2]))) {
            release(entity, local == null || stay == null ? "shipUnloaded" : "leftShipRegion");
            return false;
        }
        if (!DeckBoarding.craftFieldReaches(entity, shipId, local)) {
            release(entity, "noField");
            return false;
        }
        // Off the deck's edge, or out on the outer hull: the world's, not the deck's.
        if (!isFlying(entity) && !DeckBoarding.deckMayKeep(entity, shipId, local)) {
            release(entity, "noDeckBelow");
            return false;
        }
        if (DeckBoarding.worldMediumReaches(entity, shipId, local)) {
            release(entity, "worldMedium");
            return false;
        }
        // WHAT THE ENTITY IS DOING ON THE DECK: the velocity its last update left it, plus whatever the
        // world has added since, taken into the deck's frame. Never the whole world motion rotated in.
        // Measured 2026-09-29: an armor stand resting on a craft slewing to 150 deg of roll moved 0.41
        // blocks along the deck when its velocity crossed through the world every tick - a body at rest
        // keeps gravity's last step as a velocity into the deck, and handing it out through one pose
        // and back in through the next turns every step of the craft's rotation into a push along it.
        double[] added = VSIntegration.rotateToShipFrameFor(world, shipId,
                entity.motionX - episode.writtenX,
                entity.motionY - episode.writtenY,
                entity.motionZ - episode.writtenZ);
        if (added == null) {
            release(entity, "shipUnloaded");
            return false;
        }
        double[] motion = {episode.localMotionX + added[0], episode.localMotionY + added[1],
                episode.localMotionZ + added[2]};

        // The craft has moved since the last update, carrying the world's blocks across the deck's frame
        // while the deck kept the entity still in it. A deck point that arrived from the world has no such
        // path: whatever it overlaps, the tick did not do.
        if (!mappedIn && episode.mappedOut) {
            double[] from = VSIntegration.toShipFrameFor(world, shipId, episode.outX, episode.outY, episode.outZ);
            // The deck's axes of that moment, through the pose now: the way its box stood in the world.
            double[][] stood = new double[3][];
            boolean maps = from != null;
            for (int k = 0; k < 3; k++) {
                stood[k] = VSIntegration.rotateToShipFrameFor(world, shipId,
                        episode.outAxes[k][0], episode.outAxes[k][1], episode.outAxes[k][2]);
                maps &= stood[k] != null;
            }
            if (!maps) {
                release(entity, "shipUnloaded");
                return false;
            }
            local = DeckWorldCollision.afterCarry(entity, shipId, from, stood, local, motion);
            if (local == null) {
                release(entity, "crushed");
                return false;
            }
        }

        // Where the world put the entity before this update; the entity's own update overwrites its
        // previous-position fields with deck coordinates, which nothing outside may ever see.
        double lastX = entity.lastTickPosX, lastY = entity.lastTickPosY, lastZ = entity.lastTickPosZ;

        episode.writing = true;
        try {
            entity.setPosition(local[0], local[1], local[2]);
            entity.motionX = motion[0];
            entity.motionY = motion[1];
            entity.motionZ = motion[2];
            java.util.ArrayDeque<String> aboard = swapsOf(world).environmentCrafts.get();
            aboard.push(shipId);
            try {
                try {
                    ownUpdate.run();
                } finally {
                    aboard.pop();
                }
                DeckWorldCollision.cutAtWorldContact(entity, shipId, local[0], local[1], local[2]);
            } finally {
                mapOut(entity, episode, lastX, lastY, lastZ, null);
            }
        } finally {
            episode.writing = false;
        }
        return true;
    }

    /**
     * A position write reached a held entity. Called from {@code Entity.setPosition}, which every
     * result write in vanilla goes through - a teleport, a command, another mod placing the entity.
     * The writes this class makes itself, and the ones the entity's own update makes while it is in
     * the deck's frame, are not results but the deck's own bookkeeping and are ignored.
     */
    public static void noteWrite(Entity entity) {
        Episode episode = ((DeckHeld) entity).stellurgy$deckEpisode();
        if (entity.world != null && entity.world.isRemote
                && ((DeckHeld) entity).stellurgy$latestClientPlacementIntent() > 0 && (episode == null || !episode.writing)) {
            DeckVehicleCorrections.positionWritten(entity);
        }
        if (episode != null && !episode.writing) {
            episode.worldWritten = true;
            if (dev.stannismod.stellurgy.command.test.TestProbeCommandRegistration.isTestMode()) {
                StackTraceElement[] at = Thread.currentThread().getStackTrace();
                StringBuilder by = new StringBuilder();
                for (int i = 3; i < Math.min(at.length, 9); i++) {
                    by.append(' ').append(at[i].getClassName().replaceAll(".*\\.", ""))
                            .append('.').append(at[i].getMethodName()).append(':').append(at[i].getLineNumber());
                }
                trace(entity, "worldWrite by" + by);
            }
        }
    }

    /**
     * Put an entity updated in the deck's frame back into the world, whatever its update did.
     *
     * <p>{@code pushedFrom} non-null: what moved it in the deck's frame was a push from outside its update -
     * a query that put it there ({@link #returnToWorld}) or a pusher in the world ({@link #pushHeld}) - from
     * that deck point. Then where its last UPDATE left it in the world is moved by the push alone, on the
     * craft's axes as they stand: the next update measures the craft's carry of the world's blocks from
     * there (ENT-10), and a push already collided is not carry. Measured 2026-10-27: reset to where the
     * push left it, a body pushed before its own update would lose the tick's carry; left where it was, the
     * world piston's head the push left the stand against read as a block carried in, and the next update
     * pushed the stand 1.1 back the way it came. Its previous position was never overwritten, so it is left
     * alone; and no held tick is noted.</p>
     */
    private static void mapOut(Entity entity, Episode episode, double lastX, double lastY, double lastZ,
                               double[] pushedFrom) {
        boolean ownUpdate = pushedFrom == null;
        World world = entity.world;
        String shipId = episode.shipId;
        double[] pos = VSIntegration.toWorldFrameFor(world, shipId, entity.posX, entity.posY, entity.posZ);
        double[] motion = VSIntegration.rotateToWorldFrameFor(world, shipId,
                entity.motionX, entity.motionY, entity.motionZ);
        double[][] axes = {VSIntegration.rotateToWorldFrameFor(world, shipId, 1, 0, 0),
                VSIntegration.rotateToWorldFrameFor(world, shipId, 0, 1, 0),
                VSIntegration.rotateToWorldFrameFor(world, shipId, 0, 0, 1)};
        if (pos == null || motion == null || axes[0] == null || axes[1] == null || axes[2] == null) {
            // The craft went away during the update. The entity cannot stay in deck coordinates,
            // and the only world position still known for it is where the world last had it.
            release(entity, "shipGoneDuringUpdate");
            entity.setPosition(lastX, lastY, lastZ);
            entity.motionX = 0.0;
            entity.motionY = 0.0;
            entity.motionZ = 0.0;
            if (ownUpdate) {
                restorePrevious(entity, lastX, lastY, lastZ);
            }
            return;
        }
        episode.localX = entity.posX;
        episode.localY = entity.posY;
        episode.localZ = entity.posZ;
        episode.localMotionX = entity.motionX;
        episode.localMotionY = entity.motionY;
        episode.localMotionZ = entity.motionZ;
        episode.held = true;
        if (ownUpdate) {
            episode.outX = pos[0];
            episode.outY = pos[1];
            episode.outZ = pos[2];
            episode.outAxes = axes;
            episode.mappedOut = true;
        } else if (episode.mappedOut) {
            double[] push = VSIntegration.rotateToWorldFrameFor(world, shipId, entity.posX - pushedFrom[0],
                    entity.posY - pushedFrom[1], entity.posZ - pushedFrom[2]);
            if (push != null) {
                episode.outX += push[0];
                episode.outY += push[1];
                episode.outZ += push[2];
            }
        }
        double[] v = VSIntegration.shipVelocityAtPointFor(world, shipId, pos[0], pos[1], pos[2]);
        episode.writtenX = motion[0] + (v == null ? 0.0 : v[0]);
        episode.writtenY = motion[1] + (v == null ? 0.0 : v[1]);
        episode.writtenZ = motion[2] + (v == null ? 0.0 : v[2]);
        entity.setPosition(pos[0], pos[1], pos[2]);
        entity.motionX = episode.writtenX;
        entity.motionY = episode.writtenY;
        entity.motionZ = episode.writtenZ;
        if (ownUpdate) {
            restorePrevious(entity, lastX, lastY, lastZ);
        }
        if (isLocalPlayer(entity)) {
            // The position his client sends next is this deck point; sent as one, the server maps it
            // through its own pose. Sent as the world position just computed through THIS side's pose,
            // it arrived mapped elsewhere on the deck - measured 2026-10-05 on a rolling deck, 0.1 to
            // 0.2 above the floor, and a standing player's claims alternating 0.004 apart.
            VSIntegration.declareMovementClaim(entity, shipId, episode.localX, episode.localY, episode.localZ);
        }
        // The substrate would otherwise go on dragging a body it still thinks is standing on its
        // hull, on top of the carry the deck has just given it.
        VSIntegration.suppressShipDrag(entity);
        if (ownUpdate) {
            noteHeldTick(entity, shipId, episode.localX, episode.localY, episode.localZ,
                    v == null ? 0.0 : v[0], v == null ? 0.0 : v[1],
                    v == null ? 0.0 : v[2], entity.onGround);
            if (!world.isRemote) {
                EntityPlayerMP controller = dev.stannismod.stellurgy.network.DeckMountHandoff.serverSteeringPlayer(entity);
                if (controller != null) {
                    if (episode.mountControlDriver == null || episode.mountControlDriver.get() != controller) {
                        controller.connection.sendPacket(
                                new net.minecraft.network.play.server.SPacketSetPassengers(entity));
                    }
                } else {
                    clearMountControl(episode);
                }
            }
        }
    }

    /**
     * Seam: a deck has just updated {@code entity} in its frame and put it back in the world - at deck
     * point {@code local*}, carried by the deck's own velocity at that point ({@code carry*}, blocks
     * per tick), and standing on something after the update or not ({@code grounded}). Empty in
     * production.
     */
    private static void noteHeldTick(Entity entity, String shipId, double localX, double localY,
                                     double localZ, double carryX, double carryY, double carryZ,
                                     boolean grounded) {
    }

    /**
     * How many ulps of the largest deck coordinate a point may be moved by a trip through the
     * craft's transform.
     *
     * <p>Measured 2026-09-29, a round trip deck -> world -> deck over 3645 points of a craft's block
     * region at 0 deg, 30 deg, 60 deg, 150 deg, 180 deg of roll and while spinning: at most 1.49e-8, which is exactly
     * 4 ulps of the largest coordinate met (1.92e7, where an ulp is 3.7e-9) - the shipyard lies far
     * from the origin, so its coordinates carry that coarse a grain. The bound is twice the worst
     * reading. It is a property of double arithmetic on these coordinates, not a tunable.</p>
     */
    private static final int MAPPING_NOISE_ULPS = 8;

    /**
     * The worst embed a surface writer has been measured to leave, in blocks. Measured 2026-12-19
     * at the mount handoff's capture point: seven seatings of the rider family's protocol left a
     * held pig's foot 3.66e-5..4.03e-5 BELOW its floor top (the same point's green-era capture sat
     * ABOVE it by 4.6e-12 - the writer can be exact, and nothing between the two scales has been
     * observed). The tolerance sits at 2.5x the measured worst, inside the empty decade between it
     * and the motion scale (~0.08 blocks a tick): an embed this shallow is seating precision, not a
     * position claim, while vanilla's collision rest cannot fire from below the top at ANY depth -
     * which is the ratchet this tolerance exists to close. Re-measure if a seating exceeds it.
     */
    private static final double SEATING_EMBED_TOLERANCE = 1e-4;

    /**
     * Lift an entity out of any block its deck point overlaps by no more than the inconsistency
     * the mapping itself can have imparted - and nothing deeper.
     *
     * <p>A position that arrives from the world (a teleport, or the world position the entity had
     * when the deck took it) is mapped into the deck's frame carrying whatever happened between the
     * write that produced it and this read. Every writer on the deck's surface - vanilla's
     * collision rest, the substrate's drag, this class's own mapOut - writes at tick granularity
     * ON the surface as of one pose; this read goes through the pose as it stands now, and what
     * the arrival carries is the deck's motion between the two poses: a rolling deck drifts its
     * points ~1e-4 blocks a tick, and a held pig's foot was measured arriving 3.83e-5 BELOW its
     * floor top, which a plain numeric-error bound calls a real embed - and vanilla cannot recover
     * from below the top, so the pig sank through the deck and the episode released it. The lift
     * bound is the craft's DECLARED motion at that point over one tick, plus the transform's own
     * numeric error, plus the worst precision a surface writer has been measured to leave
     * ({@link #SEATING_EMBED_TOLERANCE} - the pig's 3.83e-5 is that term's own measured instance,
     * and it needs it: at the arrival tick the declared motion's component on the embed axis can
     * be under the embed while the pose pair that produced it was not); any overlap deeper than
     * all three is a real one - the writer put the entity inside a block - and is left to vanilla,
     * as it would be on the ground.</p>
     */
    private static void clearOfMappingNoise(Entity entity, double[] local) {
        double dust = MAPPING_NOISE_ULPS * Math.ulp(
                Math.max(Math.abs(local[0]), Math.max(Math.abs(local[1]), Math.abs(local[2]))));
        double[] carried = deckMotionSinceTheWriter(entity);
        double half = entity.width / 2.0;
        AxisAlignedBB box = new AxisAlignedBB(local[0] - half, local[1], local[2] - half,
                local[0] + half, local[1] + entity.height, local[2] + half);
        for (AxisAlignedBB block : entity.world.getCollisionBoxes(entity, box)) {
            if (!block.intersects(box)) {
                continue;
            }
            // The shallowest way out, per axis and direction; only an overlap within the error moves.
            double[] out = {block.maxX - box.minX, -(box.maxX - block.minX),
                    block.maxY - box.minY, -(box.maxY - block.minY),
                    block.maxZ - box.minZ, -(box.maxZ - block.minZ)};
            int best = 0;
            for (int i = 1; i < out.length; i++) {
                if (Math.abs(out[i]) < Math.abs(out[best])) {
                    best = i;
                }
            }
            if (Math.abs(out[best]) > dust + SEATING_EMBED_TOLERANCE + Math.abs(carried[best / 2])) {
                continue;
            }
            local[best / 2] += out[best];
            box = box.offset(best / 2 == 0 ? out[best] : 0.0, best / 2 == 1 ? out[best] : 0.0,
                    best / 2 == 2 ? out[best] : 0.0);
        }
    }

    /**
     * How far the craft's own motion can have moved a point since the tick-granularity writer that
     * produced the position being mapped in: the craft's DECLARED velocity at that point, on the
     * subspace axes. Every writer on the deck's surface - vanilla's collision rest, the substrate's
     * drag, this class's own mapOut - writes at tick granularity through the pose as it stood; the
     * read goes through the pose as it stands now, and what the arrival carries is the deck's
     * motion between the two poses. Zero where the craft's declared motion cannot be asked: the
     * bound then collapses to the transform's numeric error alone, the pre-amendment behavior.
     */
    private static double[] deckMotionSinceTheWriter(Entity entity) {
        String shipId = heldShipId(entity);
        if (shipId == null) {
            return new double[]{0.0, 0.0, 0.0};
        }
        double[] v = VSIntegration.declaredShipVelocityAtPointFor(entity.world, shipId,
                entity.posX, entity.posY, entity.posZ);
        if (v == null) {
            return new double[]{0.0, 0.0, 0.0};
        }
        double[] onAxes = VSIntegration.rotateToShipFrameFor(entity.world, shipId, v[0], v[1], v[2]);
        return onAxes == null ? new double[]{0.0, 0.0, 0.0} : onAxes;
    }

    /** A teleport pin's self-write is double-exact; anything real moves the body at motion scale. */
    private static final double WORLD_WRITE_DEPARTURE = 1e-9;

    /**
     * A world write that did not move the body is not a position claim. VS's teleport pin
     * re-asserts the player's current position in every movement packet for 50 ticks after a
     * ship teleport - a self-write that must not force the episode to re-derive its deck point
     * from a world position the craft has moved on from. A write that MOVED the body (a teleport
     * onto the deck, a claim after the pin expires) departs from where the deck's own write left
     * it, and is adopted.
     */
    private static boolean departsFromLastWrite(Entity entity, Episode episode) {
        if (!episode.worldWritten) {
            return false;
        }
        if (!episode.held || !episode.mappedOut) {
            return true;
        }
        return Math.abs(entity.posX - episode.outX) > WORLD_WRITE_DEPARTURE
                || Math.abs(entity.posY - episode.outY) > WORLD_WRITE_DEPARTURE
                || Math.abs(entity.posZ - episode.outZ) > WORLD_WRITE_DEPARTURE;
    }

    /** One line per deck-episode edge, test mode only. */
    private static void trace(Entity entity, String what) {
        if (dev.stannismod.stellurgy.command.test.TestProbeCommandRegistration.isTestMode()) {
            dev.stannismod.stellurgy.Stellurgy.logger.info("[DECK-TICK] " + what
                    + " id=" + entity.getEntityId() + " remote=" + entity.world.isRemote
                    + " pos=(" + entity.posX + "," + entity.posY + "," + entity.posZ + ")");
        }
    }

    private static void restorePrevious(Entity entity, double x, double y, double z) {
        entity.prevPosX = x;
        entity.prevPosY = y;
        entity.prevPosZ = z;
    }

    /**
     * Whether a deck may hold {@code entity} at all, as it is now - asked before taking it and on
     * every update while holding it, so the two can never disagree.
     *
     * <p>A living body is the deck's in every state {@link DeckBoarding#isExcludedFromCapture} does
     * not exclude; one that is riding belongs to its vehicle, and one that is ridden stays the deck's,
     * its riders placed on it by vanilla's rider glue. A creative flyer is excluded
     * by that predicate unless a deck already holds him or may claim him
     * where he is (standing contact, an enclosed interior), and a held one keeps flying in the deck's
     * frame (see {@link #isFlying}).</p>
     *
     * <p>Any other body is the deck's in any state - decided by state, never by class - and its own update
     * does what it does in the deck's frame: a falling block that lands aboard places its block there, a
     * block of the craft; TNT explodes there, among the craft's blocks and out of the world's reach; a
     * projectile's raytrace runs among the craft's blocks and the bodies the deck holds. The craft's own
     * water and lava act on it in the deck's frame, and the world's are
     * {@link DeckBoarding#worldMediumReaches}'s question, asked per craft. Two exceptions: a body moved by
     * a mechanism of its own ({@link #movedByItsOwnMechanism}), and, on a client, a body the client does
     * not move by its own update ({@link #placedByTheClient}).</p>
     */
    private static boolean admissible(Entity entity) {
        if (entity.isDead || movedByItsOwnMechanism(entity)) {
            return false;
        }
        if (entity.world.isRemote && !isLocalPlayer(entity) && !placedByTheClient(entity)) {
            return false;
        }
        return !(entity instanceof EntityLivingBase) || !DeckBoarding.isExcludedFromCapture((EntityLivingBase) entity);
    }

    /**
     * A body whose motion belongs to a mechanism of the mod's or the substrate's own, which a deck holding
     * it would fight: a rocket, a hovercraft and an elevator capsule fly by their own physics, and a seat's
     * mount, a laser node, an abducted item and the planet selector's bodies are placed by the block or
     * machine that owns them.
     */
    private static boolean movedByItsOwnMechanism(Entity entity) {
        return entity instanceof dev.stannismod.stellurgy.api.EntityRocketBase
                || entity instanceof dev.stannismod.stellurgy.entity.EntityHoverCraft
                || entity instanceof dev.stannismod.stellurgy.entity.EntityElevatorCapsule
                || entity instanceof dev.stannismod.stellurgy.entity.EntityDummy
                || entity instanceof dev.stannismod.stellurgy.entity.EntityLaserNode
                || entity instanceof dev.stannismod.stellurgy.entity.EntityItemAbducted
                || entity instanceof dev.stannismod.stellurgy.entity.EntityUIPlanet
                || entity instanceof org.valkyrienskies.mod.common.entity.EntityMountable;
    }

    /**
     * Whether a client moves {@code entity} by its own update, setting it straight to each world position
     * the server sends. A local controlling rider also gives its vehicle real client physics
     * ({@code EntityLivingBase#travel}, {@code EntityBoat#onUpdate}). Other client copies interpolate
     * toward server positions, so their update run in the deck's frame would walk
     * them toward a world point read as a deck point - measured 2026-09-29, a cow carried on a rolled deck
     * was never drawn by the client once its update ran here. Those the server alone holds.
     */
    private static boolean placedByTheClient(Entity entity) {
        return entity.canPassengerSteer()
                || entity instanceof EntityItem || entity instanceof EntityXPOrb || entity instanceof EntityFallingBlock
                || entity instanceof EntityTNTPrimed;
    }

    /**
     * Seam: a deck has just taken {@code entity}, on craft {@code shipId}; {@code from} is the craft
     * that held it the moment before, by either mechanism, or {@code null}. Empty in production -
     * the test build records the edge here - and kept as a call because this is the one place that
     * knows both the new holder and the old one at the instant they change.
     */
    private static void noteEntered(Entity entity, String shipId, String from) {
    }

    /** Seam: the deck frame is about to let {@code entity} go, for {@code reason}. Empty in production. */
    private static void noteReleased(Entity entity, String reason) {
    }

    /** Open an episode on {@code shipId} for {@code entity}, announcing the edge and stamping it. */
    private static Episode open(Entity entity, String shipId) {
        dev.stannismod.stellurgy.gravity.WorldBodyFrameTick.release(entity);
        noteEntered(entity, shipId, heldShipId(entity));
        Episode episode = new Episode(shipId);
        DeckHeld body = (DeckHeld) entity;
        episode.installEpoch = body.stellurgy$holdStamp() + 1;
        body.stellurgy$setHoldStamp(episode.installEpoch);
        body.stellurgy$setDeckEpisode(episode);
        DeckHostSync.changed(entity, shipId);
        return episode;
    }

    /**
     * A deck point the server sent for the player this client plays - his dismount spot, or where a
     * relog put him back: the deck holds him there, at rest relative to it. Refused for any other
     * body and for one the deck would not take, which the world then moves.
     *
     * @param world the deck point mapped into the world through the pose the caller read it at
     * @return whether the deck now holds him
     */
    static boolean holdSeeded(Entity entity, long intentSequence, String shipId, double subX, double subY, double subZ,
                              double[] world) {
        if (!(isLocalPlayer(entity) || entity.world.isRemote && entity.canPassengerSteer()) || !admissible(entity)
                || !DeckBoarding.craftFieldReaches(entity, shipId, new double[]{subX, subY, subZ})) {
            return false;
        }
        Episode episode = open(entity, shipId);
        episode.seedAnchored = true;
        episode.seedIntentSequence = intentSequence;
        episode.localX = subX;
        episode.localY = subY;
        episode.localZ = subZ;
        episode.held = true;
        episode.writing = true;
        try {
            entity.setPositionAndUpdate(world[0], world[1], world[2]);
            entity.motionX = 0.0;
            entity.motionY = 0.0;
            entity.motionZ = 0.0;
            entity.fallDistance = 0.0f;
        } finally {
            episode.writing = false;
        }
        trace(entity, "hold seeded ship=" + shipId);
        return true;
    }

    /** Stop holding {@code entity}; from its next update the world moves it again. */
    private static void release(Entity entity, String reason) {
        Episode episode = ((DeckHeld) entity).stellurgy$deckEpisode();
        noteReleased(entity, reason);
        ((DeckHeld) entity).stellurgy$setDeckEpisode(null);
        if (episode != null) DeckHostSync.changed(entity, null);
        forgetPath(entity);
        if (episode != null && entity instanceof EntityPlayerMP) {
            keepCarry(entity, episode.shipId);
        }
        trace(entity, "release " + reason);
    }

    /**
     * A server player leaves the deck with the craft's motion at his point, as his client does: there
     * his held velocity always carried it, while his update on the server hands his velocity back by
     * rotation alone. Without it the two sides part at the edge of the deck - his client moves on with
     * the craft's momentum and the server's speed check, which judges him again once nothing holds
     * him, measures that against a velocity that never had it.
     */
    private static void keepCarry(Entity entity, String shipId) {
        double[] v = VSIntegration.shipVelocityAtPointFor(entity.world, shipId,
                entity.posX, entity.posY, entity.posZ);
        if (v != null) {
            entity.motionX += v[0];
            entity.motionY += v[1];
            entity.motionZ += v[2];
        }
    }

    /**
     * Drop a mob's planned path when it crosses between the world and a deck: the path is a list of
     * block positions in the frame it was planned in, and in the other frame it names somewhere
     * else entirely.
     */
    private static void forgetPath(Entity entity) {
        if (entity instanceof EntityLiving) {
            ((EntityLiving) entity).getNavigator().clearPath();
        }
    }

    /**
     * The craft whose deck the entity is lying on now, measured in that craft's own frame, or
     * {@code null}. Never an entity on world terrain.
     */
    private static String admissionFor(Entity entity) {
        if (!admissible(entity)) {
            return null;
        }
        World world = entity.world;
        AxisAlignedBB box = entity.getEntityBoundingBox();
        java.util.List<String> candidates = new java.util.ArrayList<>(
                VSIntegration.shipIdsAt(world, entity.posX, entity.posY, entity.posZ));
        // A DECLARED craft is asked first: an arrival or a relog has
        // already said which craft this body belongs to, and where two hulls overlap a spatial pick
        // and that declaration differ - measured 2026-09-30, a crew member arriving from hyperspace
        // was taken by a hull that merely overlapped his, and the hold waiting for his own expired.
        // A hold has no client half: a client body declares nothing.
        String declared = world.isRemote ? null
                : dev.stannismod.stellurgy.Stellurgy.serverState().deckHolds.heldShipId(entity);
        String clientDeclared = null;
        if (entity instanceof EntityPlayerMP && ((DeckHeld) entity).stellurgy$hasClientDeckOwner()) {
            clientDeclared = ((DeckHeld) entity).stellurgy$clientDeckOwnerShipId();
            if (clientDeclared == null) {
                return null;
            }
            candidates.clear();
            candidates.add(clientDeclared);
            if (!clientDeclared.equals(declared)) {
                declared = null;
            }
        }
        if (declared != null) {
            candidates.remove(declared);
            candidates.add(0, declared);
        }
        // A body inside a world block is the world's (C30 ENT-10): taken onto a deck, it would stand in the
        // craft's subspace where the block is not, and nothing vanilla does to a body in a block would reach it.
        if (!world.getCollisionBoxes(null, box).isEmpty()) {
            if (!candidates.isEmpty()) {
                trace(entity, "decline insideWorldBlock ships=" + candidates);
            }
            return null;
        }
        if (!world.getCollisionBoxes(entity, new AxisAlignedBB(box.minX, box.minY - SUPPORT_PROBE,
                box.minZ, box.maxX, box.minY, box.maxZ)).isEmpty()) {
            if (!candidates.isEmpty()) {
                trace(entity, "decline worldTerrain ships=" + candidates);
            }
            return null;
        }
        for (String shipId : candidates) {
            double[] local = VSIntegration.toShipFrameFor(world, shipId,
                    entity.posX, entity.posY, entity.posZ);
            double[] motion = VSIntegration.rotateToShipFrameFor(world, shipId,
                    entity.motionX, entity.motionY, entity.motionZ);
            if (local == null || motion == null) {
                continue;
            }
            if (!DeckBoarding.craftFieldReaches(entity, shipId, local)) {
                trace(entity, "decline noField ship=" + shipId);
                continue;
            }
            if (DeckBoarding.worldMediumReaches(entity, shipId, local)) {
                trace(entity, "decline worldMedium ship=" + shipId);
                continue;
            }
            // A craft DECLARED for him is boarded by the declaration, not by where his feet happen
            // to be: it is judged by what keeps a held body (a deck below in the craft's frame, or
            // its enclosure), not by the standing probe. Measured 2026-10-04: a crossing pinned a
            // crew member 0.5 above his deck, this probe refused him every tick, and the hold that
            // pinned him re-teleported him every tick waiting for a deck that would never take him.
            if ((shipId.equals(declared) || shipId.equals(clientDeclared))
                    && DeckBoarding.deckMayKeep(entity, shipId, local)) {
                return shipId;
            }
            double reach = SUPPORT_PROBE + Math.max(0.0, -motion[1]);
            double half = entity.width / 2.0;
            AxisAlignedBB underFeet = new AxisAlignedBB(local[0] - half, local[1] - reach, local[2] - half,
                    local[0] + half, local[1], local[2] + half);
            for (AxisAlignedBB floor : world.getCollisionBoxes(entity, underFeet)) {
                if (floor.maxY <= local[1] + STANDING_TOLERANCE) {
                    return shipId;
                }
            }
            trace(entity, "decline noFloor ship=" + shipId + " local=(" + local[0] + "," + local[1]
                    + "," + local[2] + ") reach=" + reach);
        }
        // An ENCLOSED interior - a hull cavity with a deck below and a roof above in the craft's own
        // frame - is the deck's even with nothing under the feet yet: the deck's gravity seats the
        // body there (a hatch entry, an inverted cockpit, a flyer who stops flying inside).
        return entity instanceof EntityLivingBase
                ? DeckBoarding.interiorCandidate((EntityLivingBase) entity) : null;
    }
}
