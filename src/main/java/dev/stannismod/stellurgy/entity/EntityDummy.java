package dev.stannismod.stellurgy.entity;

import com.google.common.base.Optional;
import dev.stannismod.stellurgy.integration.vs.VSIntegration;
import dev.stannismod.stellurgy.tile.TileAdvancedFlightComputer;
import dev.stannismod.stellurgy.tile.TilePilotSeat;
import net.minecraft.entity.Entity;
import net.minecraft.entity.player.EntityPlayer;
import net.minecraft.nbt.NBTTagCompound;
import net.minecraft.network.datasync.DataParameter;
import net.minecraft.network.datasync.DataSerializers;
import net.minecraft.network.datasync.EntityDataManager;
import net.minecraft.util.math.BlockPos;
import net.minecraft.world.World;
import net.minecraftforge.fml.relauncher.Side;
import net.minecraftforge.fml.relauncher.SideOnly;

/**
 * Every static field of this type is effectively final, process lifetime: built once at class initialisation.
 */
public class EntityDummy extends Entity {

    /**
     * The seat block this dummy belongs to, synced to the client. A tier-2 ship pilot must find
     * its seat's TileEntity from the CLIENT, but on a Valkyrien Skies ship the dummy is RENDERED at
     * world coordinates while the seat block lives at a distant ship-subspace position — so
     * {@code new BlockPos(this)} (the dummy's world pos) does NOT locate the seat tile. The seat's
     * BlockPos, however, is identical on client and server (the ship structure is mirrored), so we
     * carry it here and resolve the seat with it. Absent for ordinary (non-pilot) seats, where the
     * dummy sits at the seat block and its own position suffices.
     */
    private static final DataParameter<Optional<BlockPos>> SEAT_POS =
            EntityDataManager.createKey(EntityDummy.class, DataSerializers.OPTIONAL_BLOCK_POS);

    /**
     * The piloted ship's body-frame velocity and Flight-Assist setpoint (blocks/tick), replicated so
     * the pilot's Free Flight HUD can draw the same three-axis panel a tier-1 rocket gets.
     *
     * <p>A ship's velocity lives on the physics thread and its setpoint on the flight computer, neither
     * of which the client can see. A rocket needs no such channel — it IS an entity, so vanilla motion
     * sync carries it. Hanging the six numbers off the seat's dummy reuses exactly that mechanism: the
     * dummy already ticks on both sides and is tracked by precisely the player riding it.</p>
     */
    private static final DataParameter<Float> VEL_FORWARD =
            EntityDataManager.createKey(EntityDummy.class, DataSerializers.FLOAT);
    private static final DataParameter<Float> VEL_RIGHT =
            EntityDataManager.createKey(EntityDummy.class, DataSerializers.FLOAT);
    private static final DataParameter<Float> VEL_UP =
            EntityDataManager.createKey(EntityDummy.class, DataSerializers.FLOAT);
    private static final DataParameter<Float> SETPOINT_FORWARD =
            EntityDataManager.createKey(EntityDummy.class, DataSerializers.FLOAT);
    private static final DataParameter<Float> SETPOINT_RIGHT =
            EntityDataManager.createKey(EntityDummy.class, DataSerializers.FLOAT);
    private static final DataParameter<Float> SETPOINT_UP =
            EntityDataManager.createKey(EntityDummy.class, DataSerializers.FLOAT);
    /** Drive readout for the seated pilot's HUD: {@code TileAdvancedFlightComputer.DriveReadout} ordinal. */
    private static final DataParameter<Byte> DRIVE_STATE =
            EntityDataManager.createKey(EntityDummy.class, DataSerializers.BYTE);
    /** Capacitor charge as a fraction of capacity (0..1). */
    private static final DataParameter<Float> DRIVE_CHARGE =
            EntityDataManager.createKey(EntityDummy.class, DataSerializers.FLOAT);
    /** Ticks left in the jump wind-up, 0 when not spooling. */
    private static final DataParameter<Integer> SPOOL_TICKS =
            EntityDataManager.createKey(EntityDummy.class, DataSerializers.VARINT);
    /** {@code ShipTransitManager.Phase} ordinal: the coarse phase of the jump this ship is making. */
    private static final DataParameter<Byte> TRANSIT_PHASE =
            EntityDataManager.createKey(EntityDummy.class, DataSerializers.BYTE);

    //Just a dummy so a player can sit on a chair
    public EntityDummy(World world) {
        super(world);
        this.noClip = true;
        this.height = 0f;

    }

    public EntityDummy(World world, double x, double y, double z) {
        this(world);
        setPosition(x, y, z);
    }

    /**
     * The ship whose seat this dummy was bound to, as the registry named it at binding, or
     * {@code null} for a seat that stood on no ship. Server only, and kept rather than re-asked: a
     * seat position is a shipyard coordinate, and once the ship is gone the next ship handed the same
     * claim answers for it — asking again would hand this dummy to a ship it never belonged to.
     */
    private java.util.UUID seatShip;

    /** Bind this dummy to the seat block it belongs to (see {@link #SEAT_POS}); server-side. */
    public void setSeatPos(BlockPos pos) {
        this.dataManager.set(SEAT_POS, Optional.fromNullable(pos));
        String ship = pos == null || world == null || world.isRemote
                ? null : VSIntegration.shipIdOfBlock(world, pos);
        this.seatShip = ship == null ? null : java.util.UUID.fromString(ship);
    }

    /**
     * Whether the ship this dummy's seat stood on is gone from the registry. A ship is collected
     * without its seat being broken, so nothing else retires its dummy; one that outlived its ship is
     * no seat's mount, whatever coordinate it is bound to.
     */
    public boolean outlivedItsShip() {
        return seatShip != null && !world.isRemote
                && Boolean.FALSE.equals(VSIntegration.shipRecordLive(world, seatShip));
    }

    /** Whether this is the mount of the seat at {@code seatPos}. */
    public boolean isMountOf(BlockPos seatPos) {
        return seatPos.equals(getSeatPos()) && !outlivedItsShip();
    }

    /** The bound seat block position (client or server), or {@code null} if unbound. */
    public BlockPos getSeatPos() {
        return this.dataManager.get(SEAT_POS).orNull();
    }

    @Override
    public boolean isInvisible() {
        return true;
    }

    @Override
    public boolean isInvisibleToPlayer(EntityPlayer player) {
        return true;
    }

    /**
     * Checks if the entity is in range to render by using the past in distance and comparing it to its average edge
     * length * 64 * renderDistanceWeight Args: distance
     */
    @SideOnly(Side.CLIENT)
    @Override
    public boolean isInRangeToRenderDist(double p_70112_1_) {
        return false;
    }


    @Override
    protected void entityInit() {
        this.dataManager.register(SEAT_POS, Optional.absent());
        this.dataManager.register(VEL_FORWARD, 0f);
        this.dataManager.register(VEL_RIGHT, 0f);
        this.dataManager.register(VEL_UP, 0f);
        this.dataManager.register(SETPOINT_FORWARD, 0f);
        this.dataManager.register(SETPOINT_RIGHT, 0f);
        this.dataManager.register(SETPOINT_UP, 0f);
        this.dataManager.register(DRIVE_STATE, (byte) 0);
        this.dataManager.register(DRIVE_CHARGE, 0f);
        this.dataManager.register(SPOOL_TICKS, 0);
        this.dataManager.register(TRANSIT_PHASE, (byte) 0);
    }

    /** The drive readout ordinal for the pilot's HUD, as last synced. */
    public int getDriveState() {
        return this.dataManager.get(DRIVE_STATE);
    }

    /** Capacitor charge as a fraction of capacity (0..1), as last synced. */
    public float getDriveCharge() {
        return this.dataManager.get(DRIVE_CHARGE);
    }

    /** Ticks left in the jump wind-up, 0 when not spooling, as last synced. */
    public int getSpoolTicks() {
        return this.dataManager.get(SPOOL_TICKS);
    }

    /** The jump-phase ordinal this ship is in, as last synced (0 = not in flight). */
    public int getTransitPhase() {
        return this.dataManager.get(TRANSIT_PHASE);
    }

    /** The piloted ship's body-frame velocity {forward, right, up} in blocks/tick, as last synced. */
    public double[] getShipBodyVelocity() {
        return new double[]{
                this.dataManager.get(VEL_FORWARD),
                this.dataManager.get(VEL_RIGHT),
                this.dataManager.get(VEL_UP)};
    }

    /** The ship's Flight-Assist setpoint {forward, right, up} in blocks/tick, as last synced. */
    public double[] getShipSetpoint() {
        return new double[]{
                this.dataManager.get(SETPOINT_FORWARD),
                this.dataManager.get(SETPOINT_RIGHT),
                this.dataManager.get(SETPOINT_UP)};
    }

    /** The pilot this dummy carried last server tick, so a dismount can be detected. */
    private Entity lastRider = null;
    /** The just-dismounted pilot whose client is being asked to stand him on the deck, or null. */
    private Entity dismountedPilot = null;
    /** Ticks left in the window during which the ex-pilot's client is asked. */
    private int dismountHoldTicks = 0;
    /** The ex-pilot's teleport count when the window opened, after the dismount's own teleport. */
    private int dismountTeleports = 0;
    private long dismountCaptureIntentSequence;
    /** How long (ticks) to keep asking a just-dismounted pilot's client to stand him on the deck. One
     *  request is not enough: the seat block has no collision and the deck sits a fraction below the
     *  seat, so the deck's support probe only barely overlaps it - a single tick where it just misses
     *  (thin margin, or the client has not yet applied the server teleport) drops the pilot off a
     *  hovering ship. Asking across a short window gives the capture many attempts, so it sticks. */
    private static final int DISMOUNT_HOLD_TICKS = 20;

    /**
     * When the pilot stands up, keep him ON the deck. Vanilla's dismount searches for a non-colliding
     * spot around this dummy, but the ship's deck lives in a subspace it cannot see (and the seat block
     * has no collision), so it can drop the pilot beside or below the hull - off a hovering ship he then
     * falls away entirely (the playtest: stood up, ended on the ground far below). This asks the
     * just-dismounted rider's client, every tick for a short window, to stand him on the seat's deck
     * point, where {@link dev.stannismod.stellurgy.integration.vs.DeckFrameTick} then holds him. Only
     * for a linked pilot seat on a loaded ship - a plain ground seat keeps vanilla's dismount untouched.
     *
     * <p>The window is made for the pilot where the dismount left him. A teleport after it opened -
     * a command, a crossing, anything that sends him a position-look - puts him somewhere the deck
     * point no longer describes, so the window closes at once; asking on would put him back on a
     * deck he has been taken away from.</p>
     */
    private void keepDismountedPilotOnDeck() {
        Entity current = getPassengers().isEmpty() ? null : getPassengers().get(0);
        if (current != null) {
            endWindow("void", "seatOccupied");
            lastRider = current;
            dismountHoldTicks = 0;
            return;
        }
        if (lastRider != null) {
            // The seat emptied this tick: open the window. The dismount's own teleport is already
            // counted - the server sends it inside dismountRidingEntity, before this tick ran.
            dismountedPilot = lastRider;
            lastRider = null;
            dismountHoldTicks = DISMOUNT_HOLD_TICKS;
            dismountTeleports = ((dev.stannismod.stellurgy.integration.vs.DeckHeld) dismountedPilot)
                    .stellurgy$teleports();
            dismountCaptureIntentSequence = ((dev.stannismod.stellurgy.integration.vs.DeckHeld) dismountedPilot)
                    .stellurgy$nextCaptureIntent();
        }
        if (dismountedPilot == null) {
            return;
        }
        Entity exit = dismountedPilot;
        if (exit.isDead || exit.world != world
                || exit instanceof net.minecraft.entity.EntityLivingBase
                && !((net.minecraft.entity.EntityLivingBase) exit).isEntityAlive()) {
            endWindow("void", "gone");
            return;
        }
        if (((dev.stannismod.stellurgy.integration.vs.DeckHeld) exit).stellurgy$teleports()
                != dismountTeleports) {
            logHold("teleported", exit);
            endWindow("void", "teleported");
            return;
        }
        if (exit.isRiding()) {
            endWindow("void", "mounted");
            return;
        }
        TilePilotSeat seat = TilePilotSeat.forRider(this, world);
        BlockPos seatPos = getSeatPos();
        if (seat == null || !seat.isLinked() || seatPos == null
                || VSIntegration.getSeatWorldPosition(world, seatPos) == null) {
            if (seat != null && seat.isLinked() && seatPos != null) {
                // A LINKED ship seat whose world transform vanished mid-window (ship chunk unloaded or
                // desynced): the pilot is abandoned before ever seeding. The interesting abandonment; a
                // plain unlinked chair is expected and stays silent.
                logHold("seatWorldPosLost", exit);
            }
            endWindow("refused", "noShipSeat");
            return;
        }
        // Deliberately NOT stopped by a deck holding him on THIS side (the server): the server's
        // deck takes him within a tick or two of the dismount - long before the CLIENT (the side
        // that owns a player's movement) has seeded anything. Stopping there starved the client of re-sends and the dismount
        // degenerated to vanilla's world-frame spot. The seed packet is idempotent on the client
        // (a taken seed no-ops, a pending one just refreshes), so re-sending the whole short
        // window is harmless and is what actually delivers the deck point.
        if (exit instanceof net.minecraft.entity.EntityLivingBase
                && dev.stannismod.stellurgy.integration.vs.DeckBoarding.isExcludedFromCapture(
                        (net.minecraft.entity.EntityLivingBase) exit)) {
            logHold("pilotExcluded", exit);
            endWindow("refused", "excluded");
            return;
        }
        if (dismountHoldTicks <= 0) {
            String shipId = VSIntegration.shipIdManagingBlock(world, seatPos);
            boolean taken = shipId != null && shipId.equals(
                    dev.stannismod.stellurgy.integration.vs.DeckFrameTick.heldShipId(exit));
            if (!taken) {
                logHold("holdExpired", exit);
            }
            endWindow(taken ? "taken" : "expired", "expired");
            return;
        }
        dismountHoldTicks--;
        // Not seeded yet. Crew movement is client-authoritative, so the server cannot place him on the
        // deck itself. Instead ASK his client, handing it the deck point in ship SUBSPACE (the seat
        // column's centre at the deck top); the client maps that through its OWN ship transform and
        // its deck holds him there. Re-sent each tick of the window; the client seeds once and no-ops
        // the rest.
        if (exit instanceof net.minecraft.entity.player.EntityPlayerMP) {
            // The anchor ship, resolved from the seat's SUBSPACE block - unambiguous (subspace claims
            // of distinct ships never overlap), unlike containment among overlapping world boxes.
            String shipId = VSIntegration.shipIdOfBlock(world, seatPos);
            if (shipId != null) {
                dev.stannismod.stellurgy.libvulpes.network.PacketHandler.sendToPlayer(
                        new dev.stannismod.stellurgy.network.PacketDeckCapture(
                                (net.minecraft.entity.player.EntityPlayerMP) exit, dismountCaptureIntentSequence,
                                shipId, seatPos.getX() + 0.5, seatPos.getY(), seatPos.getZ() + 0.5, false),
                        (net.minecraft.entity.player.EntityPlayerMP) exit);
            }
        }
    }

    /** Close the dismount window, saying how it ended. */
    private void endWindow(String outcome, String how) {
        Entity pilot = dismountedPilot;
        if (pilot == null) {
            return;
        }
        dismountedPilot = null;
        noteWindowEnded(pilot, dismountCaptureIntentSequence, outcome, how);
    }

    /** The request identity belongs to the outgoing pilot's window, never to a later occupant. */
    private static void noteWindowEnded(Entity pilot, long intentSequence, String outcome, String how) {
        dev.stannismod.stellurgy.Stellurgy.logger.debug(
                "[SPACE] dismount window ended for {}: intent={} outcome={} why={}",
                pilot.getUniqueID(), intentSequence, outcome, how);
    }

    /** [FF-TRACE/HOLD] server-side: the just-dismounted-pilot deck hold gave up before the client seeded
     *  the capture (the 20-tick window expired, or a linked seat's ship transform vanished mid-window),
     *  or was voided because the pilot was teleported away from it.
     *  Marks the moment the pilot is handed to vanilla's dismount and can free-fall off a hovering or
     *  inverted ship - the "never seeded" branch of the dismount deck-hold failure. Fired once per
     *  abandonment. Test-gated. */
    private void logHold(String reason, Entity pilot) {
        if (!dev.stannismod.stellurgy.command.test.TestProbeCommandRegistration.isTestMode()
                || pilot == null) {
            return;
        }
        dev.stannismod.stellurgy.Stellurgy.logger.info("[FF-TRACE/HOLD] " + reason
                + " dummy=" + getEntityId()
                + " pilot=" + pilot.getEntityId()
                + " ticksLeft=" + dismountHoldTicks
                + " deckHeld=" + dev.stannismod.stellurgy.integration.vs.DeckFrameTick.holds(pilot)
                + " pilotPos=(" + pilot.posX + "," + pilot.posY + "," + pilot.posZ + ")");
    }

    /** Server-side: publish the ship's flight telemetry to the rider. Only writes on a real change,
     *  so an idle ship costs no metadata packets. Also releases the controls when the pilot stands up:
     *  the computer holds the last input it was sent, so without this the ship would keep flying his
     *  final command after he left the seat. */
    private void syncFlightTelemetry() {
        TilePilotSeat seat = TilePilotSeat.forRider(this, world);
        if (seat == null || !seat.isLinked()) {
            return;
        }
        TileAdvancedFlightComputer afc = seat.getFlightComputer();
        if (afc == null) {
            return;
        }
        if (getPassengers().isEmpty() && afc.pilotInput != null) {
            // Playtest trace ([FF-TRACE/DUMMY], -Dstellurgy.tests=true): a riderless dummy is
            // clearing the pilot input. Expected ONCE right after a real dismount; if it keeps firing
            // while a pilot is seated and steering, a stale accumulated dummy is fighting his input.
            if (dev.stannismod.stellurgy.command.test.TestProbeCommandRegistration.isTestMode()) {
                dev.stannismod.stellurgy.Stellurgy.logger.info("[FF-TRACE/DUMMY] empty dummy "
                        + getEntityId() + " clearing pilotInput for seat " + seat.getPos());
            }
            afc.setPilotInput(null);
        }
        double[] velocity = afc.getHudBodyVelocity();
        double[] setpoint = afc.getHudSetpoint();
        setIfChanged(VEL_FORWARD, velocity[0]);
        setIfChanged(VEL_RIGHT, velocity[1]);
        setIfChanged(VEL_UP, velocity[2]);
        setIfChanged(SETPOINT_FORWARD, setpoint[0]);
        setIfChanged(SETPOINT_RIGHT, setpoint[1]);
        setIfChanged(SETPOINT_UP, setpoint[2]);
        // The drive readout rides the same channel for the same reason: the rider is already
        // tracking this entity, so a pilot's HUD costs no packet of its own.
        setIfChanged(DRIVE_CHARGE, afc.getHudDriveCharge());
        setIfChanged(DRIVE_STATE, (byte) afc.getHudDrive().ordinal());
        setIfChanged(TRANSIT_PHASE, (byte) afc.getHudTransitPhase().ordinal());
        int spool = afc.getHudSpoolTicks();
        if (this.dataManager.get(SPOOL_TICKS) != spool) {
            this.dataManager.set(SPOOL_TICKS, spool);
        }
    }

    private void setIfChanged(DataParameter<Float> key, double value) {
        float next = (float) value;
        if (Math.abs(this.dataManager.get(key) - next) > 1.0e-4f) {
            this.dataManager.set(key, next);
        }
    }

    private void setIfChanged(DataParameter<Byte> key, byte next) {
        if (this.dataManager.get(key) != next) {
            this.dataManager.set(key, next);
        }
    }

    /**
     * Whether the seat this dummy serves still stands — asked by a RIDERLESS dummy every server tick, so
     * a dummy whose seat went away by any path (a discarded ship deletes its chunks and breaks no block)
     * removes itself, as vanilla's hanging entities check their surface and a sleeping player his bed.
     *
     * <p>A ridden dummy never asks: across an assembly the pilot rides a stale mount bound to vacated
     * coordinates until the rebind moves him off it, and removing it under him would end that rebind.</p>
     *
     * <p>A bound seat in an unloaded chunk cannot be read, so it stands while the shipyard position
     * belongs to a REGISTERED ship — unloaded, and coming back; with no ship claiming it, nothing will
     * ever load a seat there again.</p>
     */
    private boolean seatStands() {
        BlockPos seat = getSeatPos();
        if (seat == null) {
            return world.getBlockState(new BlockPos(this)).getBlock() instanceof dev.stannismod.stellurgy.block.BlockSeat;
        }
        if (world.isBlockLoaded(seat)) {
            return world.getBlockState(seat).getBlock() instanceof dev.stannismod.stellurgy.block.BlockSeat;
        }
        return VSIntegration.isBlockInShipyard(seat)
                && VSIntegration.shipIdOfBlock(world, seat) != null;
    }

    @Override
    public boolean shouldRiderSit() {
        return true;
    }

    /**
     * Glue this dummy — and thus its seated rider — to its ship every tick, in POSITION and in
     * ATTITUDE.
     *
     * <p>A pilot-seat dummy is bound to its seat block ({@link #getSeatPos()}), which on a
     * Valkyrien Skies ship lives in a stationary shipyard subspace while the ship itself flies
     * around the world. A plain world entity is not part of the ship's rigid body, so without
     * this it would sit at its spawn point while the ship departs. We ask the integration for the
     * seat's live world position (the seat's subspace centre mapped through the ship transform)
     * and snap there. Runs on BOTH sides — each reads its own synced ship transform, so client and
     * server agree and the rider tracks the ship with no rubber-banding. A safe no-op for an
     * unbound (ordinary) seat or when the physics mod is absent, leaving vanilla behaviour intact.</p>
     *
     * <p><b>The rotation is glued for the same reason the position is.</b> A mount is asked two
     * questions — where is it, and which way is it facing — and anything that wants the SHIP's
     * heading from the thing the pilot is riding reads the second one. Nothing else writes it, so
     * left alone it is a constant that claims every ship in the game points the same way. Vanilla
     * has already copied this tick's rotation into {@code prev*} by the time we get here (see
     * {@code Entity.onEntityUpdate}), so the render interpolation sweeps rather than steps.</p>
     *
     * <p><b>It runs a second time per tick</b>, from {@link #followBoundSeats}, after the physics
     * substrate has advanced its poses at the end of the tick: the update glues to the pose the craft
     * had BEFORE that advance.</p>
     */
    public void followSeat() {
        BlockPos seat = getSeatPos();
        if (seat == null) {
            return;
        }
        dev.stannismod.stellurgy.api.FreeFlightPhysics.Quat attitude =
                VSIntegration.getShipAttitude(world, seat);
        if (attitude != null) {
            float[] euler = dev.stannismod.stellurgy.api.FreeFlightPhysics.eulerFromQuat(attitude);
            this.rotationYaw = euler[0];
            this.rotationPitch = euler[1];
        }
        double[] worldSeat = VSIntegration.getSeatWorldPosition(world, seat);
        if (worldSeat != null) {
            setPosition(worldSeat[0], worldSeat[1], worldSeat[2]);
        }
    }

    /**
     * Every seat bound to a craft in {@code world} onto the pose just advanced, and its riders onto the
     * seat — called on both sides once the physics substrate has moved its ships at the end of the
     * tick, after the deck's own re-seat. A seat is held by no deck, so that re-seat passes it by, and
     * a rider is left to his vehicle: without this a seated pilot stands a tick behind the craft
     * around him.
     */
    public static void followBoundSeats(World world) {
        for (Entity entity : world.loadedEntityList) {
            if (!(entity instanceof EntityDummy) || entity.isDead || ((EntityDummy) entity).getSeatPos() == null) {
                continue;
            }
            EntityDummy seat = (EntityDummy) entity;
            seat.followSeat();
            for (Entity rider : seat.getPassengers()) {
                seat.updatePassenger(rider);
            }
        }
    }

    /**
     * Retire this mount because the ship its seat stood on is being discarded — now, at the
     * discard, with its riders set down where they sat, rather than on the next tick: a dummy
     * whose chunk unloads before it ever ticks never reaches {@link #onUpdate}'s retire,
     * occupied or not, and one that reloads under the next ship handed the same claim re-glues
     * to a seat it never belonged to, carrying its rider onto a ship he never boarded. A dummy
     * bound to no ship or to another one is left alone.
     */
    public void retireWithItsShip(java.util.UUID ship) {
        if (world == null || world.isRemote || ship == null || !ship.equals(seatShip)) {
            return;
        }
        // The freshest glue before the ship goes: the rider is set down at the seat's world
        // position as the transform last held it, which is where he sat.
        followSeat();
        endWindow("void", "shipDiscarded");
        for (Entity rider : new java.util.ArrayList<>(getPassengers())) {
            rider.dismountRidingEntity();
        }
        setDead();
    }

    @Override
    public void setDead() {
        endWindow("void", "removed");
        super.setDead();
    }

    @Override
    public void onRemovedFromWorld() {
        endWindow("void", "removedFromWorld");
        super.onRemovedFromWorld();
    }

    @Override
    public void onUpdate() {
        super.onUpdate();
        // A mount whose ship is gone is retired with its rider set down where it stands: the next ship
        // handed the same claim can have a seat at this very coordinate, and re-gluing to it below would
        // carry the rider onto a ship he never boarded. Nothing re-seats such a rider — a crossing takes
        // its crew off their mounts before it cuts, and a seat taken before assembly is bound under no
        // ship. A seat merely gone (its block no longer standing) retires only a riderless mount: across
        // an assembly the pilot rides a mount bound to vacated coordinates until the rebind moves him.
        if (!world.isRemote && (outlivedItsShip() || (getPassengers().isEmpty() && !seatStands()))) {
            endWindow("void", "seatGone");
            for (Entity rider : new java.util.ArrayList<>(getPassengers())) {
                rider.dismountRidingEntity();
            }
            setDead();
            return;
        }
        if (getSeatPos() == null) {
            return;
        }
        followSeat();
        if (!world.isRemote) {
            keepDismountedPilotOnDeck();
            syncFlightTelemetry();
        }
    }

    /**
     * Vanilla's rider glue, and then the substrate's own drag of that rider disarmed.
     *
     * <p>A rider is placed by his seat and by nothing else. The physics substrate also carries every
     * body that recently touched a hull, at the end of the tick, by the hull's motion — riders
     * included — so a seated pilot was moved twice a tick, and the second carry lapsed whenever his
     * own move stopped meeting the hull: he sank against his seat for a second and a half and was
     * snapped back in one tick. This runs after the rider's own update and before the substrate's
     * end-of-tick carry, on both sides, so the carry finds nothing to apply.</p>
     */
    @Override
    public void updatePassenger(Entity passenger) {
        super.updatePassenger(passenger);
        if (getSeatPos() != null && isPassenger(passenger)) {
            VSIntegration.suppressShipDrag(passenger);
        }
    }

    @Override
    protected void readEntityFromNBT(NBTTagCompound compound) {
        if (compound.hasKey("seatX")) {
            // The binding as it was saved, ship included — never re-derived from the coordinate.
            this.dataManager.set(SEAT_POS, Optional.of(new BlockPos(compound.getInteger("seatX"),
                    compound.getInteger("seatY"), compound.getInteger("seatZ"))));
        }
        this.seatShip = compound.hasUniqueId("seatShip") ? compound.getUniqueId("seatShip") : null;
    }

    @Override
    protected void writeEntityToNBT(NBTTagCompound compound) {
        BlockPos seat = getSeatPos();
        if (seat != null) {
            compound.setInteger("seatX", seat.getX());
            compound.setInteger("seatY", seat.getY());
            compound.setInteger("seatZ", seat.getZ());
        }
        if (seatShip != null) {
            compound.setUniqueId("seatShip", seatShip);
        }
    }

    /**
     * Finish a terrain chunk's entity unload while keeping every ridden seat mount and its riders in
     * the world's entity lists and out of the unloading chunk's own lists.
     *
     * <p>Called from the redirect on {@code Chunk.onUnload}'s hand-off to {@link World#unloadEntities}.
     * Vanilla drops everything handed to {@code unloadEntities} from {@code loadedEntityList} without
     * killing it or dismounting anyone, relying on the chunk's saved {@code Entities} NBT to rebuild it
     * on a later load. Riding entities are never written at the top level of that NBT ({@code
     * writeToNBTOptional} skips them); they are written nested under their mount's {@code Passengers}.
     * That round-trip rebuilds a non-player passenger from the nesting, but never an {@code
     * EntityPlayer}, which chunk loading does not instantiate. The live player therefore stays bound to
     * an old mount instance the world has already dropped (and {@code removeAll} drops again on its
     * next tick if Forge's dormant chunk cache re-attached it during {@code onLoad}), while a later
     * load of that chunk's NBT spawns a second bound dummy beside it.</p>
     *
     * <p>Removing a ridden dummy and each entity riding a dummy from {@code entities} here keeps both
     * out of the chunk's {@code unloadEntities} batch and out of the {@code entityLists} that
     * {@code saveChunkData} serialises right after {@code onUnload}, so neither is evicted and no
     * duplicate is stored in this chunk's NBT. Both stay in {@code loadedEntityList} and the world's
     * id lookup, keep their {@code ridingEntity} / passenger links and entity ids, and stay subject to
     * the seat's own glue. Clearing {@code addedToChunk} records that they no longer sit in a chunk's
     * list; each one's next position write re-registers it into its current chunk. Riderless dummies
     * and entities riding non-dummy mounts follow ordinary chunk unloading.</p>
     */
    public static void unloadChunkEntities(World world, java.util.Collection<Entity> entities) {
        java.util.List<Entity> staying = new java.util.ArrayList<>();
        for (Entity entity : entities) {
            if (stayOnRiddenSeat(entity)) {
                staying.add(entity);
            }
        }
        for (Entity entity : staying) {
            entities.remove(entity);
            entity.addedToChunk = false;
        }
        world.unloadEntities(entities);
    }

    /**
     * Whether {@code entity} is a non-dead seat dummy carrying riders, or a non-dead rider mounted on a
     * dummy. Tested per entity so it holds even when a mount and its rider sit in two different vertical
     * sections of the chunk and are visited by two separate iterations.
     */
    private static boolean stayOnRiddenSeat(Entity entity) {
        if (entity.isDead) {
            return false;
        }
        boolean riddenDummy = entity instanceof EntityDummy && !entity.getPassengers().isEmpty();
        return riddenDummy || entity.getRidingEntity() instanceof EntityDummy;
    }

}
