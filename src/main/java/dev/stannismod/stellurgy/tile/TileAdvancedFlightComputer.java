package dev.stannismod.stellurgy.tile;

import dev.stannismod.stellurgy.Stellurgy;
import dev.stannismod.stellurgy.api.FreeFlightInput;
import dev.stannismod.stellurgy.api.FreeFlightPhysics;
import dev.stannismod.stellurgy.api.StellurgyBlocks;
import dev.stannismod.stellurgy.api.satellite.ReleaseWant;
import dev.stannismod.stellurgy.api.satellite.SatelliteBase;
import dev.stannismod.stellurgy.integration.vs.VSIntegration;
import dev.stannismod.stellurgy.inventory.TextureResources;
import dev.stannismod.stellurgy.satellite.SatellitePlacement;
import dev.stannismod.stellurgy.satellite.SatelliteRelease;
import dev.stannismod.stellurgy.tile.hatch.TileSatelliteHatch;
import dev.stannismod.stellurgy.libvulpes.LibVulpes;
import dev.stannismod.stellurgy.libvulpes.inventory.GuiHandler;
import dev.stannismod.stellurgy.libvulpes.inventory.modules.IButtonInventory;
import dev.stannismod.stellurgy.libvulpes.inventory.modules.IGuiCallback;
import dev.stannismod.stellurgy.libvulpes.inventory.modules.IModularInventory;
import dev.stannismod.stellurgy.libvulpes.inventory.modules.ModuleBase;
import dev.stannismod.stellurgy.libvulpes.inventory.modules.ModuleButton;
import dev.stannismod.stellurgy.libvulpes.inventory.modules.ModuleNumericTextbox;
import dev.stannismod.stellurgy.libvulpes.inventory.modules.ModuleTab;
import dev.stannismod.stellurgy.libvulpes.inventory.modules.ModuleText;
import dev.stannismod.stellurgy.libvulpes.network.PacketHandler;
import dev.stannismod.stellurgy.libvulpes.util.INetworkMachine;
import dev.stannismod.stellurgy.libvulpes.util.MachineReach;
import net.minecraft.entity.player.EntityPlayer;
import net.minecraft.nbt.NBTTagCompound;
import net.minecraft.tileentity.TileEntity;
import net.minecraft.util.ITickable;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.ResourceLocation;
import org.joml.AxisAngle4d;
import org.joml.Quaterniond;
import org.joml.Vector3d;
import org.joml.Vector3dc;
import org.valkyrienskies.mod.common.config.VSConfig;
import org.valkyrienskies.mod.common.physics.IPhysicsBlockController;
import org.valkyrienskies.mod.common.physics.PhysicsCalculations;
import org.valkyrienskies.mod.common.ships.ship_transform.ShipTransform;
import org.valkyrienskies.mod.common.ships.ship_world.PhysicsObject;
import org.valkyrienskies.api.TransformType;

import io.netty.buffer.ByteBuf;
import net.minecraftforge.fml.relauncher.Side;
import net.minecraftforge.fml.relauncher.SideOnly;
import java.util.LinkedList;
import java.util.List;
import java.util.Locale;
import java.util.OptionalDouble;

/**
 * Advanced Flight Computer — the block that marks an assembled craft as a
 * <em>tier-2 movable ship</em> rather than a tier-1 rocket.
 *
 * <p>The launch-pad assembler decides a craft's tier from its content: a build
 * that contains an Advanced Flight Computer is assembled into a walk-on, physics
 * driven ship; without one it stays an ordinary rocket. Naming is deliberately
 * distinct from the Guidance Computer and other on-board computers so the two are
 * never confused in code or GUI.</p>
 *
 * <p>On a tier-2 ship this tile is the flight computer: a seated pilot's Free Flight
 * input, plus the ship's own attitude read back from the physics mod, drive a
 * velocity setpoint on the ship. That control loop lands in a later phase; the only
 * state persisted here is the pilot's Flight-Assist on/off choice (per the design,
 * the ship remembers only its FA setting — the velocity setpoint is captured live
 * on enable, and the engine-start ritual is not persisted).</p>
 *
 * <p>This class implements the physics engine's force-controller interface DIRECTLY, so it does
 * hard-depend on the engine. That is deliberate: the engine is vendored into this mod's own jar and
 * ships inside it, so it cannot be absent, and the alternative - bytecode-weaving the interface onto
 * a class we compile ourselves - was indirection paying for a case that can no longer occur. Calls
 * that do NOT need an engine type still go through the integration gate, which keeps them in one
 * place rather than because they might fail to resolve.</p>
 */
public class TileAdvancedFlightComputer extends TileEntity
        implements IModularInventory, ITickable, IPhysicsBlockController,
        dev.stannismod.stellurgy.network.IShipReadoutReceiver,
        INetworkMachine, IGuiCallback, IButtonInventory {

    private static final String NBT_FLIGHT_ASSIST = "faEnabled";
    private static final String NBT_STATION_KEEPING = "stationKeeping";
    private static final String NBT_SHIP_ID = "shipId";
    private static final String NBT_ENTRY_LATCHED = "entryLatched";
    private static final String NBT_CRUISE = "cruiseSetpoint";
    private static final String NBT_MOTION = "motionSlot";
    private static final String NBT_RELEASE_INCLINATION = "releaseInclination";

    // ---- The release tab ------------------------------------------------------------------------
    //
    // The ship-side satellite release's panel: the numbers are COMPUTED from where this craft
    // stands, never typed — the tab is the ship-side analogue of the rocket's guidance-computer
    // release screen with the redirect's difference. Its net ids are this tile's own space: the
    // computer extends no machine, so they start at zero.

    private static final byte NET_TAB_SWITCH = 0;
    private static final byte NET_RELEASE_INCLINATION = 1;
    private static final byte NET_RELEASE_CONFIRM = 2;
    private static final byte NET_RELEASE_PLAN = 3;

    private static final int TAB_FLIGHT = 0;
    private static final int TAB_RELEASE = 1;
    /**
     * Hatch rows the tab shows; a ship with more is told the count and served by the bay's own
     * button, which needs no manifest to name its hatch. The GUI is a fixed sheet, not a scroller.
     */
    private static final int MANIFEST_ROWS = 5;
    /** Confirm button ids start here, clear of the tab button ids (0 and 1) in this GUI. */
    private static final int BUTTON_CONFIRM = 100;

    /**
     * The GUI's tab row: flight readout (0) or the release panel (1). Transient screen state, and
     * per side — each side's own tile instance carries its own selection, the client's across the
     * re-opens a tab switch causes. Built LAZILY by {@link #tabRow()}: the row's names are read
     * through the mod's sided proxy, which Forge assigns at mod load, so a tile constructed outside
     * a loaded mod — a bare construction, as tests build one — must not build its GUI yet.
     */
    private ModuleTab tabModule;

    /**
     * The inclination stated on the release tab, degrees, with {@link #releaseInclinationStated}
     * false while the box is blank — blank means the purpose's default, whatever the hatch holds.
     * PERSISTED beside the flight settings for the same reason the guidance computer persists its
     * own: a typed course survives the screen closing.
     */
    private boolean releaseInclinationStated;
    private double releaseInclinationDeg;

    private ModuleNumericTextbox inclinationBox;
    /** What the server last said a release from here would get; {@link ReleasePlan#unknown()} until it has. */
    private ReleasePlan releasePlan = ReleasePlan.unknown();
    /** The hatch the pressed confirm button names, held only between the press and its packet. */
    private BlockPos confirmingHatch;

    /** The tab row, built on first ask — always from a GUI context, where the proxy is long assigned. */
    private ModuleTab tabRow() {
        if (tabModule == null) {
            tabModule = new ModuleTab(4, 0, 0, this, 2, new String[]{
                    LibVulpes.proxy.getLocalizedString("msg.afc.tab.flight"),
                    LibVulpes.proxy.getLocalizedString("msg.afc.tab.release")},
                    new ResourceLocation[][]{TextureResources.tabPlanetTracking, TextureResources.tabAsteroid});
        }
        return tabModule;
    }

    /**
     * The craft's MOTION slot: the one motion intent this computer flies when it is given one, its
     * state, and the guidance that turns it into {@link #flightCommand}. PERSISTED, with the reasoning
     * of {@link #velocitySetpoint}: crossings carry tile NBT verbatim, so an order outlives the craft
     * being cut out of one world and pasted into the next, and a chunk cycle under a parked craft.
     */
    private final dev.stannismod.stellurgy.ship.guidance.MotionSlot motion =
            new dev.stannismod.stellurgy.ship.guidance.MotionSlot();

    private final dev.stannismod.stellurgy.ship.driver.CommandDelegation commandDelegation =
            new dev.stannismod.stellurgy.ship.driver.CommandDelegation(
                    dev.stannismod.stellurgy.api.sensor.OrderProvenance.AUTONOMOUS, this::clearDelegatedCommand);

    public dev.stannismod.stellurgy.api.sensor.OrderProvenance commandWriter(
            dev.stannismod.stellurgy.api.event.ShipConditionEvent.Subsystem subsystem) {
        return commandDelegation.writer(subsystem);
    }

    /** The admitted station changes a writer; the computer discards the former writer's command. */
    public void handCommandTo(dev.stannismod.stellurgy.api.event.ShipConditionEvent.Subsystem subsystem,
                              dev.stannismod.stellurgy.api.sensor.OrderProvenance writer) {
        commandDelegation.handTo(subsystem, writer);
        markDirty();
    }

    public boolean submitCommand(dev.stannismod.stellurgy.api.event.ShipConditionEvent.Subsystem subsystem,
                                 dev.stannismod.stellurgy.api.sensor.OrderProvenance writer, Runnable command) {
        return commandDelegation.submit(subsystem, writer, command);
    }

    private void clearDelegatedCommand(dev.stannismod.stellurgy.api.event.ShipConditionEvent.Subsystem subsystem) {
        if (subsystem == dev.stannismod.stellurgy.api.event.ShipConditionEvent.Subsystem.MOTION) {
            motion.reclaim();
            if (guidanceSpooled) {
                jumpSpool.abort();
                guidanceSpooled = false;
            }
            pilotInput = null;
            velocitySetpoint = new double[3];
            return;
        }
        if (world == null || world.isRemote) return;
        String ship = dev.stannismod.stellurgy.integration.vs.VSIntegration.shipIdOfBlock(world, pos);
        if (ship == null) return;
        dev.stannismod.stellurgy.integration.vs.VSIntegration.visitShipBlocks(world, java.util.UUID.fromString(ship), block -> {
            if (!world.isBlockLoaded(block)) return;
            net.minecraft.tileentity.TileEntity tile = world.getTileEntity(block);
            if (subsystem == dev.stannismod.stellurgy.api.event.ShipConditionEvent.Subsystem.WEAPONS
                    && tile instanceof dev.stannismod.stellurgy.tile.weapon.TileWeaponConsole) {
                ((dev.stannismod.stellurgy.tile.weapon.TileWeaponConsole) tile).issueWeaponIntent(
                        dev.stannismod.stellurgy.ship.decision.DecisionBehaviour.Weapons.HOLD_FIRE, null,
                        commandDelegation.writer(subsystem));
            }
            if (subsystem == dev.stannismod.stellurgy.api.event.ShipConditionEvent.Subsystem.SENSORS
                    && tile instanceof dev.stannismod.stellurgy.tile.sensor.TileFireControlSensor) {
                ((dev.stannismod.stellurgy.tile.sensor.TileFireControlSensor) tile).setMode(
                        dev.stannismod.stellurgy.api.sensor.SensorMode.PASSIVE);
            }
        });
    }

    private final dev.stannismod.stellurgy.ship.driver.ShipControlStations controlStations =
            new dev.stannismod.stellurgy.ship.driver.ShipControlStations(this);

    public dev.stannismod.stellurgy.ship.driver.ShipControlStations controlStations() {
        return controlStations;
    }

    /**
     * The CRAFT's durable identity: a UUID minted once (at tier-2 assembly, or lazily on first
     * use for a pre-existing computer) and persisted in this tile's NBT. Crossings carry tile
     * NBT verbatim, so this id survives every jump and re-assembly — and more than that: a
     * player who dismantles the hull and rebuilds it around this computer still has the same
     * craft, with the same ledger entry and the same history.
     *
     * <p>The physics mod's ship UUID is a different thing, not a redundant one: it names the
     * BODY currently assembled out of blocks, and it ends when that body is taken apart. A
     * crossing keeps it — the re-assembly at the far end is told which identity to come back
     * under — so it is stable across a jump too; it is legitimately replaced only when a ship
     * is REBUILT rather than moved, which is precisely when the craft has not changed. Durable
     * state (ledger, transit, aboard records) therefore keys on THIS id, while a live lookup
     * meaning "which body do I act on right now" keys on the physics one.</p>
     */
    private java.util.UUID shipId = null;

    /**
     * Whether this ship holds station (hover + attitude) while unmanned. Set true while a pilot flies it,
     * and PERSISTED: the live {@link #attitudeReference} does not survive a world save/load, so without a
     * saved flag a hovering ship dropped out of the sky the instant its world was reloaded and then
     * tumbled inverted (live playtest 2026-07-11). Cleared on touchdown ({@link #touchedDown}): a craft
     * resting on the ground is parked, and a parked craft holds nothing.
     */
    private boolean stationKeeping = false;

    /**
     * Entry-trigger hysteresis after a descent. A descent puts the ship down in the AIR, well above
     * the destination's terrain — which can be ABOVE that dimension's own orbit line. The entry
     * on-ramp fires on "a piloted ship is above the orbit line", so without this the ship would be
     * taken straight back into space on the tick it arrived, and the pilot could never reach the
     * surface of a body whose orbit line sits low.
     *
     * <p>Set true by the descent as it commits the crossing, and cleared the first time this ship is
     * observed AT OR BELOW the effective entry line. It is a LATCH, not a countdown: a timer would
     * expire while the ship was still up high and let the bounce happen anyway. The clear condition
     * is the exact complement of the trigger condition ({@code y > line}), so one evaluation can
     * never both re-arm and fire.</p>
     *
     * <p>Persisted, and for the same reason {@link #stationKeeping} is: the state has to outlive a
     * relog, a server restart and the ship being unloaded and re-loaded, or a player who logs out
     * over a body and back in is bounced on his first tick of flight. It lives HERE rather than in
     * the ship ledger because a descended ship has LEFT the ledger (the descent drops its entry when
     * the crossing cuts it out of its cell), and because crossings carry tile NBT verbatim — so the
     * latch set on the source ship rides the crossing to the destination on its own.</p>
     *
     * <p>Absent key -&gt; false: an unmanned or newly assembled ship starts with entry ARMED. Only a
     * descent arrival ever latches it.</p>
     */
    private boolean entryLatched = false;

    /** Whether this computer has already said that its ledger row cannot answer a distance. Once per
     *  tile: the scan runs every tick, and the condition persists until the row is rewritten. */
    private boolean descentScanUnusableReported = false;

    /** Whether this computer has already said that its dimension has no orbit line. Once per tile. */
    private boolean noOrbitLineReported = false;

    /**
     * Said once per tile, not once per tick: a ship sitting against its cell's boundary would
     * otherwise report it twenty times a second. Not persisted — a fresh tile after a relocation
     * genuinely should say it again if the ship is still there.
     */
    private transient boolean cellEdgeReported = false;

    /**
     * Bring-up override for the force-mode flight controller, on THIS computer only: while it is
     * non-null the controller flies it instead of {@link #flightCommand}, so a caller can drive the
     * control law directly (raw velocity, raw angular velocity, absolute attitude hold) without a pilot
     * and without the Free Flight layer in between.
     *
     * <p><b>One reference, so all-or-nothing.</b> Per-part fallback would mix a fresh probe attitude
     * with a stale probe rate left by an earlier call, and the mixture is a command nobody wrote; four
     * fields written one by one could be read mid-replacement for the same reason. It outranks the pilot
     * command rather than yielding to it: a probe that silently lost to a ship's own autopilot would
     * report the command it never delivered.</p>
     *
     * <p><b>Per tile, and that is the whole point.</b> These began as {@code static volatile}
     * fields, which every flight computer in the JVM read as its fallback: a command meant for one
     * ship kept flying every other ship in the world until something cleared it, and the call that
     * issued it reported success either way. Keyed to one computer, a command names one craft, and
     * a caller that cannot resolve that craft gets a miss instead of somebody else's flight.</p>
     *
     * <p>Written on the server GAME thread (the probe command), read once per step on the Valkyrien
     * Skies PHYSICS thread by {@link #onPhysicsTick}; {@code volatile} for visibility, and the object is
     * immutable, so the reader sees one command or the next. Carries no physics-mod type, so this class
     * still loads without the physics mod installed.</p>
     */
    public volatile dev.stannismod.stellurgy.ship.control.FlightCommand probeCommand = null;

    /**
     * How many times the Valkyrien Skies physics thread has invoked THIS computer's force controller.
     *
     * <p>Diagnostic, and it answers a question nothing else in the tree can: "is this ship's
     * controller running at all". A ship that ignores every command has two readings — the controller
     * runs and its force is being overwritten, or the controller never runs — and they need opposite
     * fixes. Counted before the mixin's own early-out, so it means INVOKED, not "commanded
     * something". Not persisted; a fresh tile starts at zero, which is the honest baseline.</p>
     */
    public volatile long controllerTicks = 0L;

    /**
     * The seated pilot's live {@link FreeFlightInput} for THIS computer, or {@code null} when
     * nobody is piloting. Written from the server game thread when a pilot-seat packet arrives
     * (see {@code TilePilotSeat}); read by {@link #update()}. The ONLY input channel: a JVM-wide
     * static used to sit behind it as a test-probe fallback, which meant a probe throttle flew every
     * computer that had no pilot of its own. {@code volatile} for visibility across the seat-packet
     * and tick call sites.
     */
    public volatile FreeFlightInput pilotInput = null;

    /** What this client's pilot is commanding this ship; written only on the client. */
    private final dev.stannismod.stellurgy.client.PilotCommand pilotCommand =
            new dev.stannismod.stellurgy.client.PilotCommand();

    /** What this client's pilot is commanding this ship. */
    public dev.stannismod.stellurgy.client.PilotCommand pilotCommand() {
        return pilotCommand;
    }

    /**
     * The command this computer's own flight law publishes — from the pilot's input, the unmanned hold
     * or release, or the auto-takeoff climb — or {@code null} when it commands nothing. Written only on
     * the server GAME thread by {@link #update()}, read once per step on the PHYSICS thread by
     * {@link #onPhysicsTick}, which flies {@link #probeCommand} instead while that is set. One immutable
     * object behind one {@code volatile} reference: a step flies one command or the next, never the
     * velocity of one with the attitude of another.
     */
    public volatile dev.stannismod.stellurgy.ship.control.FlightCommand flightCommand = null;

    /**
     * Ship cruise speed cap (blocks/second) mapped from full throttle. Public because the flight HUD
     * scales its velocity bars by the craft's own top speed. {@code tunable}.
     *
     * <p><b>A STOPGAP.</b> Every craft has the same top speed because nothing yet derives one from
     * what the ship is built out of; when thrust is computed from the engines and the mass, this
     * constant is what that calculation replaces. Until then it is a flat number chosen for how long
     * a climb to orbit takes, not for physical plausibility.</p>
     *
     * <p>It bounds the Flight-Assist cruise and nothing else: with the assist off a held throttle
     * pushes at the hull's authority with no speed in it, and the physics mod's guard refuses only a
     * non-finite motion or a runaway spin ({@code PhysicsCalculations.isPhysicsBroken}). Near solid
     * ground the collider samples overlap once per physics step, so a craft much faster than
     * {@code 60·(L+6)} blocks/s, {@code L} its length along its velocity, can step past a wall.</p>
     */
    public static final double SHIP_MAX_SPEED = 40.0;

    /** Setpoint ramp (blocks/s per tick) while a throttle is held: full deflection sweeps an axis
     *  from rest to {@link #SHIP_MAX_SPEED} in 60 ticks (3 s), matching Free Flight's feel. */
    private static final double SHIP_SETPOINT_RAMP = SHIP_MAX_SPEED / 60.0;

    /**
     * The pilot's body-frame velocity setpoint (blocks/s) while Flight Assist is on - the ship's
     * cruise control. Holding a throttle ramps it; RELEASING LEAVES IT (the ship keeps cruising);
     * cut (X) or brake (Shift) zero it, and it is re-captured from the ship's actual velocity
     * whenever the pilot switches Flight Assist back on.
     *
     * <p><b>PERSISTED in this tile's NBT</b> ({@link #writeToNBT}/{@link #readFromNBT}), and so
     * carried by every move that carries tile NBT: a craft under way stays under way across leaving
     * a planet, landing on one, and crossing from one region of space to the next. That is the
     * design, not an accident of the save format. The tile is also reconstructed by any chunk cycle
     * under the ship, which is routine for a craft parked far from any player - so a cruise held
     * only in memory would silently stop such a craft with nothing to show for it.</p>
     */
    private double[] velocitySetpoint = new double[]{0.0, 0.0, 0.0};

    /** Set when the pilot enables Flight Assist, so the next tick seeds {@link #velocitySetpoint}
     *  from the ship's live velocity instead of jerking the ship to the stale setpoint. */
    private boolean captureSetpointOnNextTick = false;

    /**
     * Command this ship's CRUISE directly: the body-frame velocity setpoint
     * ({@code forward, right, up}, blocks/s) that Flight Assist holds.
     *
     * <p>The cruise is the thing that outlives a pilot — holding a throttle ramps it, releasing leaves
     * it, and an unmanned ship with Assist on goes on flying it. Until this existed the ONLY way to
     * establish one was to ramp it from a live pilot's held input, so anything wanting to fly a ship
     * without hands on the stick could not say what it wanted: an autopilot, an auto-takeoff, or an
     * arrangement that needs a deck already in motion.</p>
     *
     * <p>Two things it must do besides assigning, or it would be a setter that changes nothing:</p>
     * <ul>
     *   <li><b>Mark the ship as having been flown.</b> {@link #stationKeeping} is the persisted witness
     *       the unmanned branch of {@link #update()} gates on — a never-flown ship is released, not held —
     *       so a cruise commanded without it would be silently ignored. A touchdown seen before the command
     *       is dropped with it.</li>
     *   <li><b>Cancel a pending Assist re-capture.</b> {@link #captureSetpointOnNextTick} would
     *       otherwise overwrite this on the very next tick from the ship's live velocity.</li>
     * </ul>
     *
     * <p>Server-side. A zero cruise means hover, exactly as it does when a pilot brakes to zero.</p>
     *
     * <p><b>UNVERIFIED: that this makes a ship FLY.</b> What is verified is only what it assigns. Four
     * measurements, 2026-08-11, of a commanded cruise of 4 blocks/s body-up over 60 ticks on an
     * unmanned ship: <b>+0.036</b> blocks with the hull at rest on terrain, <b>-0.0015</b> with it
     * lifted into clear air, and an apparent <b>+11.27</b> in the one arrangement whose baseline was
     * taken while the hull was still moving from its own assembly — i.e. that reading was the assembly,
     * admitted by a control bound loose enough to let a 3.50-block drift pass. So this seam is written
     * against the fields the unmanned branch of {@link #update()} reads, and nothing yet shows the ship
     * responding. Either an arrangement is still missing (a genuinely flown ship; a ticking computer in
     * a far subspace) or an unmanned autopilot cruise does not fly, which would be a defect in its own
     * right. Do not cite this method as working propulsion until one of those is measured.</p>
     */
    public void commandCruise(double forward, double right, double up) {
        this.velocitySetpoint = new double[]{forward, right, up};
        this.captureSetpointOnNextTick = false;
        this.stationKeeping = true;
        // A touchdown seen before this command is older than it: the command re-arms the hold, and only a
        // touchdown the physics sees after it may disarm it again.
        this.touchedDown = false;
        markDirty();
    }

    /** Persist the cruise the pilot is ramping, so a tile reconstruction does not silently zero it. */
    private void markCruiseDirty() {
        markDirty();
    }

    /** This ship's commanded cruise ({@code forward, right, up}, blocks/s) — the twin of
     *  {@link #commandCruise}, for a caller that wants to read back what it set. */
    public double[] commandedCruise() {
        return new double[]{velocitySetpoint[0], velocitySetpoint[1], velocitySetpoint[2]};
    }

    /**
     * Bring-up: drive THIS computer's controller at a raw world-frame linear and angular velocity,
     * bypassing the Free Flight layer that would normally compute them. Either half may be
     * {@code null} for "nothing commanded on that channel"; any attitude hold is dropped, since a
     * rate command and a pose command are different intentions and the pose would outrank the rate.
     *
     * <p>The command STANDS until {@link #clearProbeCommand} or another probe command replaces it; it
     * lives on this tile instance, so a tile the chunk re-creates starts without one.</p>
     */
    public void commandProbeVelocity(double[] worldVelocity, double[] worldAngVel) {
        this.probeCommand = dev.stannismod.stellurgy.ship.control.FlightCommand.of(worldVelocity, worldAngVel, null);
    }

    /**
     * Bring-up: hold a target body&rarr;world attitude (quaternion {@code w,x,y,z}) on THIS
     * computer's controller while hovering — linear is commanded to zero, so the ship turns in
     * place rather than drifting off while it slews.
     */
    public void commandProbeAttitude(double qw, double qx, double qy, double qz) {
        this.probeCommand = dev.stannismod.stellurgy.ship.control.FlightCommand.of(
                new double[]{0.0, 0.0, 0.0}, null, new double[]{qw, qx, qy, qz});
    }

    /** Hand this computer back to its own pilot channels. Returns whether a probe command was in
     *  force, so a caller asserts the release rather than trusting it. */
    public boolean clearProbeCommand() {
        boolean was = probeCommand != null;
        this.probeCommand = null;
        return was;
    }

    /** Diagnostic only ({@code -Dstellurgy.tests=true}): last-logged presence of a live
     *  {@link #pilotInput}, so a playtest trace prints one line each time the seated pilot's input
     *  appears or is cleared. Not gameplay state. */
    private transient Boolean stellurgyLastPilotPresent = null;

    /**
     * How often the descend-target list is rebuilt while the ship stays in one cell. A safety net
     * only: the list is rebuilt IMMEDIATELY whenever the ship's cell changes, and this bounds how
     * long a universe edit made under a parked ship (a POI registered in its cell) can go unseen.
     */
    private static final int DESCEND_TARGET_RESOLVE_TICKS = 20;

    /** Cell key the cached {@link #descendTargets} were resolved for; {@code null} = never resolved. */
    private transient String descendTargetsCell = null;

    /**
     * The descend targets of the ship's own cell, held between ticks.
     *
     * <p><b>Why this is cached and the proximity check is not.</b> Which bodies are IN a cell is a
     * constant: a body's cell is its durable NAME, derived once at a fixed reference tick and
     * thereafter recorded, and the membership test is on that name. Where each body sits INSIDE the
     * cell is what moves. So the expensive half — {@code bodiesAt} re-deriving a whole system per
     * call, with no cache anywhere beneath it — recomputes an answer that does not change, while
     * the cheap half (one orbital evaluation and a distance compare per target) is the only part
     * that has to run per tick.</p>
     *
     * <p>Holding the body objects across ticks is safe BY THEIR DESIGN, not by luck: a
     * {@code SystemBody} carries its orbital LAW rather than a position, and the moment is chosen
     * by whoever asks — so {@code addressAt(now)} on a body resolved a second ago is still live.
     * A frozen list of frozen positions would be the bug; this is a frozen list of laws.</p>
     */
    private transient java.util.List<dev.stannismod.stellurgy.universe.SystemBody> descendTargets =
            java.util.Collections.emptyList();

    /**
     * The attitude the ship is being held at - a PERSISTENT reference the pilot's rates steer, not a
     * fresh reading of where the ship happens to be pointing.
     *
     * <p>This is the whole difference between a ship and a rocket. A rocket's attitude IS its state:
     * zero input freezes it, because there is nothing else moving it. A ship is a force-controlled
     * rigid body that carries angular momentum, so if the controller re-anchors its target to the
     * measured attitude every tick, a centred cursor commands "hold wherever you have drifted to" and
     * the spin never stops. Holding the reference makes zero input mean zero rotation, as the pilot
     * expects from Free Flight.</p>
     *
     * <p>Live state, not persisted. It is the pilot's own while he is turning; the moment he stops
     * asking for rotation it is pinned to wherever the ship actually is, so the controller brakes the
     * spin rather than hauling the craft back through the lag it had built up. It is also re-seeded
     * whenever the ship has been knocked far enough off it (a collision) that chasing it would lurch.</p>
     */
    private FreeFlightPhysics.Quat attitudeReference = null;

    /** Beyond this much orientation error (radians, ~60 degrees) the reference is abandoned and
     *  re-seeded from the ship's real attitude. Something the pilot did not command moved the ship -
     *  a collision, a chunk reload - and hauling it back would be a lurch, not a correction. */
    private static final double ATTITUDE_REFERENCE_RESEED = Math.PI / 3.0;

    /** Body-frame velocity (blocks/tick) and setpoint published for the pilot's HUD. Written every
     *  server tick, with or without pilot input; read by the seat's dummy to sync to the client. */
    private volatile double[] hudBodyVelocity = new double[]{0.0, 0.0, 0.0};
    private volatile double[] hudSetpoint = new double[]{0.0, 0.0, 0.0};

    /** Ticks per second, to convert the ship's blocks/second physics values into the blocks/tick the
     *  Free Flight HUD speaks (tier-1 fills the same fields from entity motion, which is per-tick). */
    private static final double TICKS_PER_SECOND = 20.0;

    /**
     * Set (or clear) the seated pilot's Free Flight input for this computer. Server-side; called
     * by the pilot seat when a control packet arrives, and with {@code null} when the pilot
     * leaves. A {@code null} pilotInput lets {@link #update()} fall back to the static bring-up
     * channel and, absent that, leaves the last command in place (the ship coasts). A pilot
     * wanting to stop sends an idle input, which {@link #update()} turns into a hover.
     *
     * <p>An input that ARRIVES is the pilot at the controls, and it takes the craft back: the motion
     * slot empties, whatever it held, and does not resume when he lets go. A {@code null} — the pilot
     * leaving — takes nothing back.</p>
     */
    public void setPilotInput(FreeFlightInput input) {
        if (input != null && (commandWriter(dev.stannismod.stellurgy.api.event.ShipConditionEvent.Subsystem.MOTION)
                != dev.stannismod.stellurgy.api.sensor.OrderProvenance.PLAYER || motion.holdsAnIntent())) {
            handCommandTo(dev.stannismod.stellurgy.api.event.ShipConditionEvent.Subsystem.MOTION,
                    dev.stannismod.stellurgy.api.sensor.OrderProvenance.PLAYER);
        }
        this.pilotInput = input;
    }

    /**
     * The pilot's control station was DESTROYED (his seat mined, blown up, or otherwise removed
     * outside a relocation) while this computer survives. Drop the live command state: the last
     * received input and the cruise setpoint are zeroed, so the ship reverts to an unmanned
     * station-hold instead of flying the destroyed station's last command forever (with Flight
     * Assist on, a held throttle would otherwise keep ramping the cruise — an uncontrollable
     * runaway). The Flight-Assist MODE and the station-keeping flag are settings, not commands —
     * both are retained.
     */
    public void onControlStationLost() {
        pilotInput = null;
        velocitySetpoint = new double[]{0.0, 0.0, 0.0};
    }

    /**
     * This tile is being removed (block broken, chunk cut for a relocation, world teardown). The
     * live command channels die with it: the physics-thread force controller reads them off the
     * tile object it captured, so a destroyed computer whose channels stayed set could keep
     * thrusting a ship nobody can control. A relocation's fresh tile starts with clean channels
     * anyway, so clearing here is always safe.
     */
    @Override
    public void invalidate() {
        super.invalidate();
        pilotInput = null;
        flightCommand = null;
        velocitySetpoint = new double[]{0.0, 0.0, 0.0};
    }

    /**
     * Server tick: when a Free Flight input is held and this tile's block is part of a physics
     * ship, run the FF decision layer and publish the command the controller realizes. Reads
     * the ship's current attitude from the physics mod (through the Stellurgy-core gate — no physics
     * type here), advances it by the pilot's body rates for the target attitude, and maps the
     * throttles into a world-frame desired velocity. A safe no-op without the physics mod, off
     * a ship, or with no input.
     */
    @Override
    public void update() {
        if (world == null || world.isRemote) {
            return;
        }
        serverTicks++;
        // The jump wind-up runs before anything else, and before the physics checks below can bail
        // out: a spool that quietly stopped counting because the ship's attitude was momentarily
        // unresolvable would leave a pilot waiting for a window that is never going to open.
        tickJumpSpool();
        // Same reasoning for the drive readout: a pilot mid-jump is exactly the pilot whose HUD must
        // keep saying something, and every gate below can decline to run for a ship in hyperspace.
        refreshHudDrive(world.getTotalWorldTime());
        // The mass this craft is actually carrying, re-measured on a slow round. Content and crew
        // change with no block ever changing - a tank empties, somebody steps aboard - so no block
        // event can catch them and there is nothing to subscribe to; a cadence is the only honest
        // answer. Cheap enough at this period: one pass over the hull every few seconds per ship.
        tickMassRound();
        // What this hull can do, re-derived when the hull or its load moved; then told to whoever is
        // looking. Before the physics gate for the same reason as the mass round: a parked craft is
        // still a craft whose console someone may open.
        tickFlightModel();
        announceLiveOnce();
        FreeFlightPhysics.Quat attitude = VSIntegration.getShipAttitude(world, getPos());
        if (attitude == null) {
            return; // not on a physics ship (or physics mod absent)
        }
        // Telemetry first, and unconditionally: the pilot's HUD must keep reading the ship's real
        // velocity while he holds no key at all, which is exactly when the input channel is idle.
        publishHudTelemetry(attitude);

        // Parked in hyperspace: FLIGHT input is ignored for the whole transit — the pilot must not
        // fight the park (the transit integrator owns the ship's coordinate; its physics is off).
        // The single source of this gate is the ship's presence in the shared hyperspace world:
        // ships exist there exactly while parked mid-transit. Deliberate-exit and the exit-warning
        // channel stay OUTSIDE this gate when they land — they are the survival path mid-transit.
        if (dev.stannismod.stellurgy.space.HyperspaceWorld.isHyperspace(world)) {
            // An order the jump is carrying reads its jump leg until the arrival, and is flown again there.
            motion.carriedByAJump();
            flightCommand = null;
            return;
        }

        // Settled in a cell: self-report the ship's galactic coordinate to the ledger each tick
        // (the inverse honest-3D pose mapping). The descent proximity check reads the ledger, so
        // no per-tick VS ship enumeration is ever needed — symmetric with the ascent ceiling read.
        if (world.provider instanceof dev.stannismod.stellurgy.space.WorldProviderSpaceSlot
                && shipId != null) {
            // ONE read of the server's space subsystem for this whole block: the seam carry below is
            // asked of the same stack whose ledger then takes the position report.
            dev.stannismod.stellurgy.space.SpaceSubsystem stack =
                    dev.stannismod.stellurgy.Stellurgy.spaceSubsystem();
            // THE CELL THIS SLOT IS, asked of the pool — never rebuilt from the slot's NAME. A
            // coordinate recovered from a key carries no lattice width (a key cannot spell one), and
            // this report is written straight into the ledger row that the descent scan below then
            // does arithmetic on. Rebuilding here destroyed the width of every zoned cell one tick
            // after a ship settled in it, and the scan took the server down on the next.
            dev.stannismod.stellurgy.space.GalacticCoord cell =
                    dev.stannismod.stellurgy.space.SpaceSlotPool
                            .cellCoordFor(world.provider.getDimension());
            if (stack != null && cell != null) {
                double[] pose = VSIntegration.getShipWorldPosition(world, getPos());
                if (pose != null) {
                    // FLYING OUT OF THE CELL. A ship far enough past its face is carried into the
                    // neighbour it left through - the crossing cuts this tile out of the world, so
                    // nothing below may run on this tick. The margin that "far enough" means, and the
                    // depth the ship arrives at, are the seam's; this call site only owns the ORDER:
                    // the carry is asked BEFORE the position is reported, because a report that
                    // saturates is what a ship gets when the carry was refused, not what it gets while
                    // one is available.
                    if (stack.cellCrossings.requestCarry(world.provider.getDimension(),
                            getPos(), shipId, cell, pose)) {
                        return;
                    }
                    // The carry did not happen (none was needed, or the pool refused one). A ship
                    // reports its position WITHIN its cell: the name is the world it is in, the slot it
                    // is bound to and the ledger row that protects that cell from collection, and none
                    // of those follow a pose over a cell face on their own. So a pose outside the local
                    // range is saturated - wrong by the overshoot, but naming a cell that exists.
                    // The hull is measured here, in the ship's own world, the one place it always is: a
                    // craft sent to this ship from beyond the next cell reads the size it keeps clear of
                    // off the ledger, whether or not this world is loaded then.
                    double[] hull = VSIntegration.hullAboutPosition(world, shipId);
                    stack.ledger.updatePosition(shipId, dev.stannismod.stellurgy.space.CellWorldMapper
                            .coordOfPoseWithin(cell, pose[0], pose[1], pose[2]),
                            hull == null ? Double.NaN : hull[0]);
                    // Only a SETTLED ship can be at its cell's edge by flying there. A ship mid-crossing
                    // sits in the paste band — far below the cell's own pose range — for the few ticks
                    // between the paste and the settle, which reads as an escape on every single
                    // arrival. Reporting it there would spend this tile's one report on a ship that has
                    // not moved a block, and the real edge would then pass in silence.
                    dev.stannismod.stellurgy.space.ShipLedger.Entry settledHere = stack.ledger.get(shipId);
                    if (!cellEdgeReported
                            && settledHere != null
                            && settledHere.state == dev.stannismod.stellurgy.space.ShipLedger.State.SETTLED
                            && dev.stannismod.stellurgy.space.CellWorldMapper
                            .poseEscapesCell(pose[0], pose[1], pose[2])) {
                        cellEdgeReported = true;
                        dev.stannismod.stellurgy.Stellurgy.logger.warn(
                                "[SPACE] ship {} is outside cell {} (pose {},{},{}) and was not carried "
                                        + "into the neighbour - its position is held at the boundary. "
                                        + "Either it has not yet passed the carry margin, or the carry was "
                                        + "refused (no free slot); the seam logs a refusal when it is one.",
                                shipId, cell.cellKey(), pose[0], pose[1], pose[2]);
                    }
                }
            }
        }

        // This computer's own pilot, and nobody else's. There is no fallback: an input that reaches
        // no seat reaches no ship.
        FreeFlightInput in = pilotInput;

        // NEITHER CROSSING ASKS WHETHER ANYONE IS AT THE CONTROLS. Both used to be gated on a
        // "flying" flag that meant "an input is held right now", which is not a property of the
        // world: an atmosphere does not check whose hands are on the stick, going in or coming out.
        // The gate's stated case — an unmanned hulk drifting up and launching itself — is a state
        // this same method does not produce: with no input a ship either falls (never flown, no
        // station-keeping) or is commanded to HOLD. The only way an unmanned ship rises is a
        // retained non-zero cruise setpoint, i.e. the autopilot, i.e. exactly the ship that SHOULD
        // cross. What the flag actually excluded was that autopilot: it would fly to a boundary and
        // then refuse to cross it, which is the one flight mode nobody is watching.
        boolean onPlanetSide =
                !(world.provider instanceof dev.stannismod.stellurgy.space.WorldProviderSpaceSlot);

        // Descent trigger (the inverse of the entry ceiling check): a SETTLED slot-world ship that
        // has crossed a landable body's descent shell drops into that body's planet dim, minting it
        // first if nobody has landed there. Proximity reads the ledger coord, not VS.
        if (!onPlanetSide && shipId != null) {
            dev.stannismod.stellurgy.space.SpaceSubsystem descentStack =
                    dev.stannismod.stellurgy.Stellurgy.spaceSubsystem();
            net.minecraft.server.MinecraftServer server = world.getMinecraftServer();
            if (descentStack != null && server != null) {
                dev.stannismod.stellurgy.space.ShipLedger.Entry settled = descentStack.ledger.get(shipId);
                if (settled != null
                        && settled.state == dev.stannismod.stellurgy.space.ShipLedger.State.SETTLED) {
                    dev.stannismod.stellurgy.universe.UniverseRegistry reg =
                            dev.stannismod.stellurgy.universe.UniverseRegistry.get(server);
                    dev.stannismod.stellurgy.space.GalacticCoord shipCoord = settled.coord;
                    // A LEDGER ROW THAT CANNOT DO ARITHMETIC DOES NOT TAKE THE SERVER WITH IT.
                    // Every distance method on a coordinate refuses a width-less one rather than
                    // multiplying by a stand-in — correct, and fatal here: this runs inside
                    // World.updateEntities, where vanilla turns any throw into a crash report and
                    // stops the server. So the proximity scan asks first, says once what it is not
                    // doing, and leaves the craft flyable; the pilot keeps full control and simply
                    // gets no automatic descent while the row is unusable.
                    if (shipCoord != null && !shipCoord.knowsItsLattice()) {
                        if (!descentScanUnusableReported) {
                            descentScanUnusableReported = true;
                            dev.stannismod.stellurgy.Stellurgy.logger.warn(
                                    "[SPACE] ship {} is ledgered at '{}', a cell whose lattice width "
                                            + "is unknown, so its descent proximity cannot be "
                                            + "computed and NO descent will be offered here. This is "
                                            + "not 'no body is close enough' - nothing was measured. "
                                            + "The row was written without a width; a cell recovered "
                                            + "from its key cannot carry one.",
                                    shipId, shipCoord.cellKey());
                        }
                        shipCoord = null;
                    }
                    if (reg != null && shipCoord != null) {
                        long clock = dev.stannismod.stellurgy.space.SpaceSubsystem.spaceClock();
                        // WHERE THE CRAFT IS, absolutely, at this tick — its cell's frame origin plus
                        // its offset inside that cell. The proximity test below compares two absolute
                        // positions, so it stays exact across cells; it used to difference two in-cell
                        // offsets, which is exact only while both endpoints share one frame.
                        dev.stannismod.stellurgy.space.AbsolutePos craftAt =
                                dev.stannismod.stellurgy.space.SpaceSubsystem
                                        .cellFrameOriginAt(shipCoord, clock)
                                        .plus(shipCoord.localX(), shipCoord.localY(),
                                                shipCoord.localZ());
                        // ONE candidate, the nearest, and no walk to the next one if it declines.
                        // The walk existed and was wrong in kind: a descent refused onto the body a
                        // pilot was flying at would silently divert him onto a further one. A
                        // refusal is transient (already crossing, or cooling down), so the right
                        // answer is to try the same body again next tick.
                        dev.stannismod.stellurgy.universe.SystemBody body =
                                dev.stannismod.stellurgy.space.DescentTrigger
                                        .nearestDescentTarget(descendTargetsIn(reg, shipCoord),
                                                craftAt, clock);
                        if (body != null) {
                            // A procedural body has no dimension until somebody flies down to it, so
                            // the world is minted HERE — once the ship is genuinely close enough to
                            // descend. The scan above must never allocate a dimension.
                            int targetDim = body.dimId();
                            if (targetDim == dev.stannismod.stellurgy.api.Constants.INVALID_PLANET) {
                                // The BODY, not its cell: a cell can hold more than one landable
                                // thing, and only the body says which of them was flown to.
                                targetDim = dev.stannismod.stellurgy.universe.PlanetRealizer
                                        .realize(server, body);
                            }
                            if (targetDim != dev.stannismod.stellurgy.api.Constants.INVALID_PLANET
                                    && descentStack.descent.requestDescent(
                                            world.provider.getDimension(), getPos(), shipId,
                                            targetDim)) {
                                // The crossing started: this tile was cut out of the slot world - stop
                                // publishing from a stale tick. The re-assembled ship resumes planet-side.
                                return;
                            }
                        }
                    }
                }
            }
        }

        // RE-ARM the post-descent entry latch. Runs whether or not anyone is flying: a ship that
        // drifts or is carried back down below the line has satisfied the condition just as much as
        // one that was flown down, and the pilot must not have to be at the controls at the exact
        // tick it happens. Costs a position read only while the latch is actually set, which is the
        // rare case (it is set by a descent arrival and cleared on the way down).
        java.util.OptionalInt line = onPlanetSide ? entryCeiling() : java.util.OptionalInt.empty();
        if (onPlanetSide && !line.isPresent()) {
            if (!noOrbitLineReported) {
                noOrbitLineReported = true;
                dev.stannismod.stellurgy.Stellurgy.logger.warn(
                        "[SPACE] dimension {} has no orbit line - it is not a body with a radius and its "
                                + "planet file states none - so the ship at {} can never enter space "
                                + "from here, however high it climbs.",
                        world.provider.getDimension(), getPos());
            }
        }
        if (onPlanetSide && entryLatched && line.isPresent()) {
            double[] latchPos = VSIntegration.getShipWorldPosition(world, getPos());
            if (latchPos != null && latchPos[1] <= line.getAsInt()) {
                entryLatched = false;
                markDirty();
            }
        }

        if (onPlanetSide && line.isPresent()) {
            dev.stannismod.stellurgy.space.SpaceSubsystem entryStack =
                    dev.stannismod.stellurgy.Stellurgy.spaceSubsystem();
            double[] shipPos = VSIntegration.getShipWorldPosition(world, getPos());
            int ceiling = line.getAsInt();
            if (entryStack != null && shipPos != null && !entryLatched
                    && dev.stannismod.stellurgy.space.ShipEntryController
                            .shouldTriggerEntry(false, shipPos[1], ceiling)
                    && entryStack.entry.requestEntry(world.provider.getDimension(), getPos(),
                            getOrCreateShipId())) {
                // The crossing started: this tile has just been cut out of the world - do not
                // publish commands from a stale tick. The re-assembled ship's own computer
                // resumes in the cell, still holding its motion slot. (A REFUSED entry falls through: the
                // pilot keeps full control to fly back below the ceiling; a craft climbing to orbit holds
                // its aim above the line for the next retry.)
                return;
            }
        }
        // A motion intent outranks the pilot's latched input and the unmanned hold: it was issued after
        // the last input reached this computer, since a later one would have emptied the slot.
        if (motion.holdsAnIntent() && flyMotionIntent(attitude)) {
            return;
        }
        // Playtest trace ([FF-TRACE/AFC], -Dstellurgy.tests=true): log each null<->set flip of
        // the seated pilot's input. If it flips to null while the pilot holds a key, the ship falls into
        // the station-keeping branch below and reads as "unresponsive"; a stable SET means the input
        // reaches the AFC and any freeze is downstream (mixin/VS). No-op in normal play.
        if (dev.stannismod.stellurgy.command.test.TestProbeCommandRegistration.isTestMode()) {
            boolean present = pilotInput != null;
            if (stellurgyLastPilotPresent == null || stellurgyLastPilotPresent != present) {
                dev.stannismod.stellurgy.Stellurgy.logger.info("[FF-TRACE/AFC] " + getPos()
                        + " pilotInput=" + (present ? "SET" : "null") + " stationKeeping=" + stationKeeping);
                stellurgyLastPilotPresent = present;
            }
        }
        // Touchdown disarms the hold: the controller saw the craft resting on the world under an idle
        // command, so it is parked, not hovering. Left armed, a parked craft whose ground gave way would
        // catch itself in mid-air and hang there burning propellant. A seated pilot re-arms it below.
        if (touchedDown) {
            touchedDown = false;
            if (stationKeeping) {
                stationKeeping = false;
                markDirty();
            }
        }
        if (in == null) {
            // Nobody is flying. The craft keeps EXECUTING its retained Flight-Assist setting: with FA on and a
            // non-zero cruise setpoint it KEEPS CRUISING at that setpoint (that is what makes it an
            // autopilot - the pilot dismounts mid-flight and the ship flies on); with a zero setpoint
            // it holds station: hover in place, at the attitude he left it, until a pilot returns.
            // With FA off it is released (below). A hovering craft is not coasting - it needs continuous force to
            // fight gravity, so the instant the controller stops commanding it falls out of the sky (the
            // playtest: stood up mid-hover, the ship dropped and took the pilot down with it).
            // The setpoint is deliberately NOT zeroed and NOT re-captured here: the dismounted pilot's
            // cruise setting is his to come back to, never a reset-from-live-velocity.
            // Physics ON regardless of whether anyone has ever flown this craft: a hull with a flight
            // computer should obey gravity, and until this line ran a newly built ship left at
            // altitude simply hung there - the solver steps only bodies whose physics is on. ONE
            // exception, owned in the bridge's enable: a deliberately PARKED craft (the handbrake)
            // is refused there, so a transit's, a relocation's or an explicit park holds.
            VSIntegration.ensureShipPhysicsEnabled(world, getPos());

            // WITH Flight Assist, an unmanned craft holds: it keeps executing the setting its pilot
            // left it with. WITHOUT it, it is released and falls. Flight Assist IS the mode switch -
            // the pilot's own on/off choice, persisted, and the same one that decides whether he gets
            // cruise control while flying.
            // A craft nobody has flown holds nothing either: the hold is armed by a pilot's first command
            // (stationKeeping), so a ship built and left alone is a body under gravity, not a hover that
            // burns its tanks waiting for a pilot.
            if (!flightAssistEnabled || !stationKeeping) {
                // Released. Not "commanded to zero": commanding zero velocity is a hover, and a hover
                // is assistance. The earlier revision did exactly that, on the reasoning that a
                // coasting craft falls - which is the intended behaviour, read as a defect.
                //
                // Only the LINEAR command is dropped. The attitude hold stays, so the craft falls
                // flat instead of tumbling: releasing thrust is what "no assist" means here, and
                // starting an uncommanded spin is a larger change than the mode switch asks for.
                if (attitudeReference == null) {
                    attitudeReference = attitude;
                }
                flightCommand = dev.stannismod.stellurgy.ship.control.FlightCommand.of(null,
                        new double[]{0.0, 0.0, 0.0}, new double[]{attitudeReference.w, attitudeReference.x,
                                attitudeReference.y, attitudeReference.z});
                return;
            }
            if (attitudeReference == null) {
                attitudeReference = attitude; // re-seed from the ship's current attitude after a reload
            }
            // FA on: an idle input over the retained setpoint IS the cruise command (zero setpoint =
            // hover), which is what makes this an autopilot rather than a parking brake - the pilot
            // stands up mid-flight and the ship flies on at the speed he left it at.
            flightCommand = dev.stannismod.stellurgy.ship.control.FlightCommand.of(
                    FreeFlightPhysics.shipVelocityCommand(FreeFlightInput.zero(), attitudeReference, true,
                            velocitySetpoint, SHIP_MAX_SPEED),
                    new double[]{0.0, 0.0, 0.0}, new double[]{attitudeReference.w, attitudeReference.x,
                            attitudeReference.y, attitudeReference.z});
            return;
        }
        // A pilot is flying: from now on this ship holds station when unmanned - persisted, so the hold
        // survives a world reload.
        if (!stationKeeping) {
            stationKeeping = true;
            markDirty();
        }
        VSIntegration.ensureShipPhysicsEnabled(world, getPos());

        double pitchRate = in.pitchInput * FreeFlightPhysics.MAX_PITCH_RATE;
        double yawRate = in.yawInput * FreeFlightPhysics.MAX_YAW_RATE;
        double rollRate = in.rollInput * FreeFlightPhysics.MAX_ROLL_RATE;
        boolean turning = pitchRate != 0.0 || yawRate != 0.0 || rollRate != 0.0;

        // The attitude the pilot is steering.
        //
        // While he asks for no rotation, the reference is pinned to where the ship IS. That makes the
        // controller a pure rate brake: "stop turning", not "fly back to where you were steering
        // toward". The two are very different to fly. A ship lags the reference it is chasing, so a
        // reference that stayed put the moment the pilot centred his controls would haul the craft back
        // through that lag - it would keep swinging after he asked it to stop, which is the very thing
        // he complained about. Once the spin is gone the reference stops moving with it, and the same
        // law holds the attitude against anything that tries to turn the ship.
        //
        // While he IS turning, the reference is his: advanced by his rates, independent of where the
        // ship has got to. Re-seeded only when something uncommanded threw the ship far off it.
        if (!turning || attitudeReference == null
                || attitudeError(attitudeReference, attitude) > ATTITUDE_REFERENCE_RESEED) {
            attitudeReference = attitude;
        }
        FreeFlightPhysics.Quat target = FreeFlightPhysics.integrateBodyRates(attitudeReference,
                pitchRate, yawRate, rollRate);
        attitudeReference = target;

        if (flightAssistEnabled) {
            // Engaging Flight Assist adopts the ship's CURRENT velocity as the cruise setpoint, so
            // the cruise control takes over smoothly instead of braking a coasting ship to a stop.
            if (captureSetpointOnNextTick) {
                double[] vWorld = VSIntegration.getShipVelocity(world, getPos());
                velocitySetpoint = vWorld == null
                        ? new double[]{0.0, 0.0, 0.0}
                        : FreeFlightPhysics.worldToBodyQ(vWorld[0], vWorld[1], vWorld[2], attitude);
                captureSetpointOnNextTick = false;
            }
            // Cruise control: held throttles ramp the setpoint, releasing keeps it, cut/brake zero it.
            double[] rampedSetpoint = FreeFlightPhysics.shipRampSetpoint(
                    velocitySetpoint[0], velocitySetpoint[1], velocitySetpoint[2],
                    in, SHIP_MAX_SPEED, SHIP_SETPOINT_RAMP);
            // Only when it actually CHANGED: this runs every tick a pilot is aboard, and marking a
            // tile dirty on every one of them would write the chunk twenty times a second.
            if (rampedSetpoint[0] != velocitySetpoint[0] || rampedSetpoint[1] != velocitySetpoint[1]
                    || rampedSetpoint[2] != velocitySetpoint[2]) {
                velocitySetpoint = rampedSetpoint;
                markCruiseDirty();
            }
        }

        // Published as ONE object: the controller runs on the physics thread and flies whatever it
        // last saw, so the velocity, the attitude target and that target's rate must reach it together.
        // The velocity honours the Flight-Assist mode + cut/brake (null means "coast"). The angular part
        // is an attitude target PLUS the rate that target is turning at: the rate is the feed-forward,
        // since a proportional law chasing a moving reference settles at a standing error of rate/gain,
        // and without it the ship visibly lags the pilot's hand.
        // With the assist off a held throttle is a push, not a velocity: it carries no speed, so nothing
        // bounds how fast the craft goes but how long it is held.
        double[] omega = FreeFlightPhysics.bodyRatesToWorldOmega(target, pitchRate, yawRate, rollRate);
        double[] att = new double[]{target.w, target.x, target.y, target.z};
        double[] thrust = FreeFlightPhysics.shipThrust(in, flightAssistEnabled);
        flightCommand = thrust != null
                ? dev.stannismod.stellurgy.ship.control.FlightCommand.pushing(thrust, omega, att)
                : dev.stannismod.stellurgy.ship.control.FlightCommand.of(
                        FreeFlightPhysics.shipVelocityCommand(in, target, flightAssistEnabled, velocitySetpoint,
                                SHIP_MAX_SPEED),
                        omega, att);
    }

    /**
     * The bodies a ship at {@code shipCoord} could descend onto — the whole SYSTEM's, not its
     * cell's — rebuilt only when the answer can have changed.
     *
     * <p><b>The system, because a body a craft can reach is no longer necessarily in its cell.</b>
     * A moon has a cell of its own inside its parent's zone, so a craft flying at one is in a
     * different cell from it for the whole approach; filtering the candidates by the craft's cell
     * therefore returned a list that could never contain a moon, and flying to a moon did nothing
     * at all. Which of these is actually in range is the proximity test's business
     * ({@link dev.stannismod.stellurgy.space.DescentTrigger#nearestDescentTarget}), and it
     * reads absolute positions, so being handed a candidate on the far side of the system costs a
     * comparison and decides nothing.</p>
     *
     * <p>{@code skyBodiesAt} rather than {@code systemBodiesAt}: it is the union with whatever is
     * keyed at the craft's own cell, so nothing the old cell-scoped list could see is lost — a
     * body in a cell no anchor attributes included.</p>
     *
     * <p>Rebuilt at once on a CELL CHANGE and otherwise once per
     * {@link #DESCEND_TARGET_RESOLVE_TICKS} as a bound on staleness. That bound is what makes the
     * wider list affordable: the WALK is slow and cached, and only the distance comparison runs
     * every tick. The slow rebuild is phased by this tile's own position rather than run on a
     * shared {@code % N} boundary, so a cell holding several ships does not stack every one of
     * their rebuilds onto the same tick.</p>
     */
    private java.util.List<dev.stannismod.stellurgy.universe.SystemBody> descendTargetsIn(
            dev.stannismod.stellurgy.universe.UniverseRegistry reg,
            dev.stannismod.stellurgy.space.GalacticCoord shipCoord) {
        String key = shipCoord.cellKey();
        boolean cellChanged = !key.equals(descendTargetsCell);
        boolean dueForRefresh = Math.floorMod(world.getTotalWorldTime(), DESCEND_TARGET_RESOLVE_TICKS)
                == Math.floorMod(getPos().hashCode(), DESCEND_TARGET_RESOLVE_TICKS);
        if (!cellChanged && !dueForRefresh) {
            return descendTargets;
        }
        java.util.List<dev.stannismod.stellurgy.universe.SystemBody> found =
                new java.util.ArrayList<>();
        for (dev.stannismod.stellurgy.universe.SystemBody b : reg.skyBodiesAt(shipCoord)) {
            // "Can a ship land here", not "does a world already exist". A procedural body has no
            // dimension until a descent mints one, so filtering on isDescendTarget() would hide
            // every world nobody has visited — and this list is the ONLY gate the descent loop
            // sees, so the principle has to live here rather than at the call site.
            if (b.kind().canDescend()) {
                found.add(b);
            }
        }
        descendTargets = found;
        descendTargetsCell = key;
        return found;
    }

    /** Length of a 3-vector channel, treating "no command" (null) as zero. */
    private static double magnitude(double[] v) {
        if (v == null || v.length < 3) {
            return 0.0;
        }
        return Math.sqrt(v[0] * v[0] + v[1] * v[1] + v[2] * v[2]);
    }

    /** The shortest-arc angle (radians) between two attitudes. */
    private static double attitudeError(FreeFlightPhysics.Quat a, FreeFlightPhysics.Quat b) {
        double dot = a.w * b.w + a.x * b.x + a.y * b.y + a.z * b.z;
        if (dot < 0.0) dot = -dot;
        if (dot > 1.0) dot = 1.0;
        return 2.0 * Math.acos(dot);
    }

    /** Snapshot the ship's body-frame velocity and the cruise setpoint, in blocks/tick, for the HUD. */
    private void publishHudTelemetry(FreeFlightPhysics.Quat attitude) {
        double[] vWorld = VSIntegration.getShipVelocity(world, getPos());
        if (vWorld == null) {
            hudBodyVelocity = new double[]{0.0, 0.0, 0.0};
        } else {
            double[] body = FreeFlightPhysics.worldToBodyQ(vWorld[0], vWorld[1], vWorld[2], attitude);
            hudBodyVelocity = new double[]{
                    body[0] / TICKS_PER_SECOND, body[1] / TICKS_PER_SECOND, body[2] / TICKS_PER_SECOND};
        }
        hudSetpoint = new double[]{
                velocitySetpoint[0] / TICKS_PER_SECOND,
                velocitySetpoint[1] / TICKS_PER_SECOND,
                velocitySetpoint[2] / TICKS_PER_SECOND};
    }

    /** The ship's body-frame velocity {forward, right, up} in blocks/tick, for the pilot's HUD. */
    public double[] getHudBodyVelocity() {
        return hudBodyVelocity;
    }

    /** The Flight-Assist cruise setpoint {forward, right, up} in blocks/tick, for the pilot's HUD. */
    public double[] getHudSetpoint() {
        return hudSetpoint;
    }

    // ── The drive readout the seated pilot gets ────────────────────────────────────────────────
    //
    // These ride the seat dummy's tracked data, like the velocity readout above, because that is
    // the channel a rider already has. They are server-authoritative for the same reason the
    // console's forecast is: the numbers come from block scans the client cannot do.

    /** No drive aboard / a drive but not armed / armed. Ordinals cross the wire. */
    public enum DriveReadout {
        NONE, IDLE, ARMED
    }

    private DriveReadout hudDrive = DriveReadout.NONE;
    private float hudDriveCharge = 0f;

    /**
     * Refresh the cached drive readout. Resolving the drive walks the ship's machines, which is far
     * too expensive to do per tick for a text line - the navigation console recomputes its own
     * forecast on the same cadence and for the same reason.
     *
     * <p>The cadence is phase-shifted by the computer's OWN position, not aligned on the shared
     * world clock: a fleet of ships would otherwise all rescan on the same tick, turning a spread
     * cost into one spike every {@value #DRIVE_REFRESH_TICKS} ticks. The period is unchanged; only
     * where in it each ship sits.</p>
     */
    private void refreshHudDrive(long now) {
        if (((now + Math.abs(getPos().hashCode())) % DRIVE_REFRESH_TICKS) != 0) {
            return;
        }
        dev.stannismod.stellurgy.hyperdrive.ShipDrive drive =
                new dev.stannismod.stellurgy.hyperdrive.ShipDrive(world, getPos());
        if (drive.generator() == null) {
            hudDrive = DriveReadout.NONE;
            hudDriveCharge = 0f;
            return;
        }
        long capacity = drive.capacitorCapacity();
        hudDriveCharge = capacity <= 0 ? 0f
                : (float) Math.min(1.0, (double) drive.capacitorCharge() / (double) capacity);
        dev.stannismod.stellurgy.navigation.ShipNavigation nav =
                new dev.stannismod.stellurgy.navigation.ShipNavigation(world, getPos(), shipId);
        dev.stannismod.stellurgy.tile.TileNavigationComputer computer = nav.findNavComputer();
        hudDrive = (computer != null && computer.isArmed()) ? DriveReadout.ARMED : DriveReadout.IDLE;
    }

    /** How often the drive readout is rescanned (ticks); a display cadence, not a mechanic. */
    private static final int DRIVE_REFRESH_TICKS = 20;

    /** The drive readout for the pilot's HUD, as last rescanned. */
    public DriveReadout getHudDrive() {
        return hudDrive;
    }

    /** Capacitor charge as a fraction of capacity (0..1) for the pilot's HUD, as last rescanned. */
    public float getHudDriveCharge() {
        return hudDriveCharge;
    }

    /** Ticks left in the jump wind-up, or 0 when not spooling. Cheap enough to read every tick. */
    public int getHudSpoolTicks() {
        long now = world == null ? 0L : world.getTotalWorldTime();
        return jumpSpool.spooling(now) ? (int) jumpSpool.remaining(now) : 0;
    }

    /**
     * Which phase of a jump this ship is in, or {@link ShipTransitManager.Phase#NONE} when it is not
     * in flight. The crew is shown a phase and never a countdown, so nothing here has to agree with
     * the server tick-for-tick.
     */
    public dev.stannismod.stellurgy.space.ShipTransitManager.Phase getHudTransitPhase() {
        // The primary fact - "this ship is in flight" - is the world it is in, not a lookup in a
        // registry. Ships are parked in the shared hyperspace world exactly while they are mid-jump,
        // which is the same single source the helm's own control gate keys on a few hundred lines up.
        // Asking the transit registry first would make the readout depend on the ship being findable
        // under the id the registry happens to use, and a pilot who is demonstrably in hyperspace
        // would then be told nothing at all.
        if (!dev.stannismod.stellurgy.space.HyperspaceWorld.isHyperspace(world)) {
            return dev.stannismod.stellurgy.space.ShipTransitManager.Phase.NONE;
        }
        // In hyperspace for certain. The registry only REFINES that into departing/arriving; when it
        // cannot say - it does not own this ship, or it is keyed differently - the honest answer is
        // still that the flight is under way.
        if (shipId != null) {
            dev.stannismod.stellurgy.space.SpaceSubsystem stack =
                    dev.stannismod.stellurgy.Stellurgy.spaceSubsystem();
            if (stack != null) {
                dev.stannismod.stellurgy.space.ShipTransitManager.Phase refined =
                        stack.transit.phaseOf(shipId.toString());
                if (refined != dev.stannismod.stellurgy.space.ShipTransitManager.Phase.NONE) {
                    return refined;
                }
            }
        }
        return dev.stannismod.stellurgy.space.ShipTransitManager.Phase.CRUISING;
    }

    /**
     * The pilot's auto-takeoff key (server side; the pilot seat forwards its packet here). Take-off is
     * an order like any other: {@code GO_TO} the orbit of the body whose surface this world is, handed to
     * the motion slot and flown by guidance — straight up, past the orbit line, where the entry crossing
     * takes the craft into space. Pressed while the slot is flying that very order, it takes the craft
     * back instead; pressed after the order was refused, it issues it afresh, so a pilot who has moved out
     * from under what blocked him tries again. Anywhere but a planet's surface there is no body under the
     * craft to take off from, and the key does nothing.
     */
    public void toggleAutoTakeoff() {
        if (world == null || world.provider instanceof dev.stannismod.stellurgy.space.WorldProviderSpaceSlot
                || dev.stannismod.stellurgy.space.HyperspaceWorld.isHyperspace(world)) {
            return;
        }
        dev.stannismod.stellurgy.ship.guidance.MotionIntent takeoff = dev.stannismod.stellurgy.ship.guidance
                .MotionIntent.goTo(dev.stannismod.stellurgy.ship.guidance.GuidanceTarget.orbit(
                        world.provider.getDimension()));
        dev.stannismod.stellurgy.ship.guidance.MotionSlot.Reading now = motion.reading();
        if (now.state() == dev.stannismod.stellurgy.ship.guidance.MotionSlot.State.ACTIVE
                && now.intent().kind() == takeoff.kind() && now.intent().target().equals(takeoff.target())) {
            motion.reclaim();
            markDirty();
            return;
        }
        issueMotion(takeoff);
    }

    /** Hand the craft's motion to {@code intent}, replacing whatever the slot held. Server side. */
    public void issueMotion(dev.stannismod.stellurgy.ship.guidance.MotionIntent intent) {
        motion.issue(intent);
        lastJumpFailure = null;
        markDirty();
    }

    /** What the craft's motion slot holds right now. */
    public dev.stannismod.stellurgy.ship.guidance.MotionSlot.Reading motionReading() {
        return motion.reading();
    }

    /** The space cell this computer's world realizes, or {@code null} for a world that is none. */
    private dev.stannismod.stellurgy.space.GalacticCoord spaceCellOfThisWorld() {
        return world.provider instanceof dev.stannismod.stellurgy.space.WorldProviderSpaceSlot
                ? dev.stannismod.stellurgy.space.SpaceSlotPool.cellCoordFor(world.provider.getDimension())
                : null;
    }

    /**
     * Fly one tick of the motion intent: hand guidance the craft as this computer reads it, publish
     * what guidance commands, and tell whoever must hear it when the intent arrives or is refused.
     * Returns whether guidance has the craft this tick — it publishes a command whenever the craft can be
     * read and its physics steps, a refused intent too, as a hover; while its physics does not step yet,
     * it holds the craft for the order and publishes nothing.
     */
    private boolean flyMotionIntent(FreeFlightPhysics.Quat attitude) {
        double[] pose = VSIntegration.getShipWorldPosition(world, getPos());
        double[] velocity = VSIntegration.getShipVelocity(world, getPos());
        if (pose == null || velocity == null) {
            return false;
        }
        if (!VSIntegration.shipPhysicsSteps(world, getPos())) {
            // A hull the substrate does not step yet — just assembled, or just pasted by a crossing or a
            // jump — reads at rest wherever it was put, and is not flying at all. The order waits for it:
            // nothing is judged against it, no arrival and no shortfall, and nothing else takes the craft.
            return true;
        }
        double[] gravity = new double[]{0.0, 0.0, 0.0};
        if (VSConfig.doGravity) {
            // The field the law's feed-forward cancels, through the same function: guidance plans the
            // stop on the authority left after holding the craft's weight in it — at the craft's own
            // position, the pose this method already read.
            Vector3dc g = dev.stannismod.stellurgy.integration.vs.StellurgyWorldGravity.of(world,
                    new net.minecraft.util.math.Vec3d(pose[0], pose[1], pose[2]));
            gravity = new double[]{g.x(), g.y(), g.z()};
        }
        dev.stannismod.stellurgy.ship.control.ShipFlightModel model = flightModel;
        java.util.UUID self = getOrCreateShipId();
        // The hull as the substrate's registry holds it: how far it reaches from the pose, so a target
        // ship is kept outside it and a landing puts its lowest point on the ground.
        double[] hull = VSIntegration.hullAboutPosition(world, self);
        dev.stannismod.stellurgy.space.GalacticCoord cell = spaceCellOfThisWorld();
        // The turn guidance plans is the one onPhysicsTick's attitude law will fly: its gain and slew cap.
        dev.stannismod.stellurgy.ship.guidance.MotionSlot.Step step = motion.fly(
                new dev.stannismod.stellurgy.ship.guidance.MotionSlot.Craft(self, world.provider.getDimension(),
                        cell, pose, velocity, attitude, model == null ? null : model.live(), gravity,
                        SHIP_MAX_SPEED, hull == null ? Double.NaN : hull[0], hull == null ? Double.NaN : hull[1],
                        AR_ATTITUDE_GAIN, AR_MAX_ANGULAR_SPEED),
                new dev.stannismod.stellurgy.ship.guidance.WorldSurroundings((net.minecraft.world.WorldServer) world,
                        cell, cell == null ? entryCeiling() : java.util.OptionalInt.empty(), this::jumpForGuidance));
        dev.stannismod.stellurgy.ship.guidance.MotionSlot.Reading held = motion.reading();
        if (held.state() != dev.stannismod.stellurgy.ship.guidance.MotionSlot.State.ACTIVE
                || held.leg() != dev.stannismod.stellurgy.ship.guidance.MotionSlot.Leg.JUMP) {
            // Off the jump leg — refused, arrived elsewhere, the target come into reach — a wind-up the
            // order started is the order's, and stops; the failure it ended in no longer speaks for anything.
            if (guidanceSpooled) {
                jumpSpool.abort();
                guidanceSpooled = false;
            }
            lastJumpFailure = null;
        }
        String durable = shipId == null ? null : shipId.toString();
        if (step.event() == dev.stannismod.stellurgy.ship.guidance.MotionSlot.Event.ARRIVED) {
            markDirty();
            net.minecraftforge.common.MinecraftForge.EVENT_BUS.post(
                    new dev.stannismod.stellurgy.api.event.ShipEvent.MotionIntentArrivedEvent(world, durable,
                            getPos(), held.intent()));
        } else if (step.event() == dev.stannismod.stellurgy.ship.guidance.MotionSlot.Event.REFUSED) {
            markDirty();
            messageSeatedPilot("msg.guidance.refused."
                    + held.refusal().name().toLowerCase(java.util.Locale.ROOT));
            if (held.declinedBy() != null) {
                messageSeatedPilot(held.declinedBy());
            }
            net.minecraftforge.common.MinecraftForge.EVENT_BUS.post(
                    new dev.stannismod.stellurgy.api.event.ShipEvent.MotionIntentRefusedEvent(world, durable,
                            getPos(), held.intent(), held.refusal(), held.declinedBy()));
        }
        dev.stannismod.stellurgy.ship.control.FlightCommand command = step.command();
        if (command == null) {
            return false;
        }
        VSIntegration.ensureShipPhysicsEnabled(world, getPos());
        // Whoever takes the craft next holds the attitude guidance left it in, not one from before.
        double[] held4 = command.attitude();
        attitudeReference = new FreeFlightPhysics.Quat(held4[0], held4[1], held4[2], held4[3]);
        if (!stationKeeping) {
            stationKeeping = true;
            markDirty();
        }
        flightCommand = command;
        return true;
    }

    /**
     * Send a translation-key message to the pilot seated on THIS ship, if any. The AFC has no
     * stored back-link to its seat, so it locates the seated rider by the seat&harr;AFC offset that
     * survives relocation: find a bound pilot dummy whose seat's flight computer is this tile.
     * One-shot events only (a decline), so the small enumeration cost is acceptable.
     */
    private void messageSeatedPilot(String langKey) {
        if (!(world instanceof net.minecraft.world.WorldServer)) {
            return;
        }
        for (Object obj : ((net.minecraft.world.WorldServer) world).loadedEntityList) {
            if (!(obj instanceof dev.stannismod.stellurgy.entity.EntityDummy)) {
                continue;
            }
            dev.stannismod.stellurgy.entity.EntityDummy dummy =
                    (dev.stannismod.stellurgy.entity.EntityDummy) obj;
            dev.stannismod.stellurgy.tile.TilePilotSeat seat =
                    dev.stannismod.stellurgy.tile.TilePilotSeat.forRider(dummy, world);
            if (seat == null || !getPos().equals(seat.getFlightComputerPos())) {
                continue;
            }
            for (net.minecraft.entity.Entity rider : dummy.getPassengers()) {
                if (rider instanceof net.minecraft.entity.player.EntityPlayerMP) {
                    rider.sendMessage(new net.minecraft.util.text.TextComponentTranslation(langKey));
                }
            }
        }
    }

    /**
     * The altitude this dimension's entry on-ramp fires above: the dimension's own orbit line, capped
     * below the physics mod's pose clamp. ONE owner, so the trigger, the latch's re-arm and anything
     * reporting the gate read the same line — a readout that recomputes it is a second owner and will
     * eventually disagree with the trigger.
     *
     * <p>Empty where the dimension has no line ({@link
     * dev.stannismod.stellurgy.dimension.DimensionProperties#orbitLine}): no atmosphere ends there, so
     * no climb reaches space from it, and the trigger says so once rather than firing at a made-up
     * height.</p>
     */
    public java.util.OptionalInt entryCeiling() {
        java.util.OptionalInt line = dev.stannismod.stellurgy.dimension.DimensionManager.getInstance()
                .orbitLineOf(world.provider.getDimension());
        if (!line.isPresent()) {
            return line;
        }
        return java.util.OptionalInt.of(dev.stannismod.stellurgy.space.ShipEntryController.effectiveEntryCeiling(
                line.getAsInt(), VSIntegration.shipYPositionMaximum(world)));
    }

    /**
     * Hold the entry on-ramp off this ship until it has next been at or below the entry line — what a
     * descent calls as it commits, so its own in-air arrival cannot be read as a climb to orbit. See
     * {@link #entryLatched}. Idempotent.
     */
    public void latchEntryUntilBelowTheLine() {
        if (!entryLatched) {
            entryLatched = true;
            markDirty();
        }
    }

    /** Whether the entry on-ramp is currently held off this ship. Read-only; for probes and tests. */
    public boolean isEntryLatched() {
        return entryLatched;
    }

    /**
     * The ship's durable id, minting one if this computer has none yet (see {@link #shipId}).
     * Server-side; the mint is persisted immediately.
     */
    public java.util.UUID getOrCreateShipId() {
        if (shipId == null) {
            shipId = java.util.UUID.randomUUID();
            markDirty();
        }
        return shipId;
    }

    /** The ship's durable id, or {@code null} if none has been minted yet. */
    public java.util.UUID shipIdOrNull() {
        return shipId;
    }

    /** First contact for a replacement computer: the existing physical hull supplies its identity. */
    public void adoptExistingHullIdentity() {
        if (world == null || world.isRemote) {
            throw new IllegalStateException("Hull identity adoption requires a placed server-side computer");
        }
        String hull = VSIntegration.shipIdOfBlock(world, getPos());
        if (hull == null) {
            throw new IllegalStateException("No existing hull at replacement computer " + getPos());
        }
        java.util.UUID physicalIdentity = java.util.UUID.fromString(hull);
        if (!physicalIdentity.equals(shipId)) {
            shipId = physicalIdentity;
            markDirty();
        }
    }

    /**
     * Give this computer a NEW durable id, abandoning the one it carried.
     *
     * <p>For one case only: this computer is about to assemble a craft while a LIVE ship already
     * holds the id it carries. That happens when the tile itself was duplicated — a cloned or
     * copied flight computer carries the original's id in its NBT — and the duplicate is a different
     * craft that has inherited a name it has no claim to. Re-minting here is what lets the assembly
     * proceed under the invariant that a ship's identity is one value: the duplicate becomes its own
     * ship, which is what a player who copied a computer expects, and the original keeps everything
     * keyed on its name.</p>
     *
     * <p>Not a general setter, and deliberately not one: everything durable about a craft — the
     * ledger row, the transit, every aboard tag — is keyed on this value, so re-minting outside that
     * one case orphans the craft's whole history.</p>
     */
    public java.util.UUID mintNewShipId() {
        shipId = java.util.UUID.randomUUID();
        markDirty();
        return shipId;
    }

    /** Server ticks this computer has actually been given — "this tile is never ticked" is a finding of
     *  its own, and a parked hull's computer is one (it sits in the ticking set and is never ticked). */
    private long serverTicks;

    /** @see #serverTicks */
    public String tickCensus() {
        return String.valueOf(serverTicks);
    }

    /**
     * How many ticks between two full mass measurements of this ship. `tunable`. Slow on purpose: the
     * per-block delta path keeps structure current between rounds, and this exists for what that path
     * cannot see.
     */
    public static final int MASS_ROUND_TICKS = 100;

    /**
     * Re-measure this ship's mass on a slow round, on a phase of this ship's OWN.
     *
     * <p>The phase comes from the ship's identity rather than from the clock, so a fleet of craft does
     * not put every hull walk on the same tick and leave the other ninety-nine idle. That is the whole
     * reason the offset is here and not a bare {@code % 100}.</p>
     */
    private void tickMassRound() {
        String vsShipId = dev.stannismod.stellurgy.integration.vs.VSIntegration
                .shipIdOfBlock(world, getPos());
        if (vsShipId == null) {
            return; // not aboard a ship, or the mod is absent: nothing to weigh
        }
        java.util.UUID uuid;
        try {
            uuid = java.util.UUID.fromString(vsShipId);
        } catch (IllegalArgumentException notAUuid) {
            return;
        }
        // The round's phase is this ship's own (FlightComputerCadence), so a fleet of craft does
        // not put every hull walk on the same tick and leave the other ninety-nine idle.
        if (!dev.stannismod.stellurgy.ship.control.FlightComputerCadence.identityRoundDue(
                world.getTotalWorldTime(), uuid.getLeastSignificantBits(), MASS_ROUND_TICKS)) {
            return;
        }
        dev.stannismod.stellurgy.integration.vs.ShipMassTrigger.backgroundRound(world, uuid);
    }

    // ─── The flight model: what this hull can do ───────────────────────────────

    /**
     * The fewest ticks between two surveys a changing hull can cause. `tunable`. A player building
     * places a block a tick; surveying after each one would walk the hull twenty times a second for a
     * figure nobody reads that fast. Coalesced here, so a burst of changes costs one survey.
     */
    private static final int SURVEY_MIN_TICKS = 10;

    /** The fewest ticks between two readout pushes to one player when only the live slice changed. `tunable`. */
    private static final int READOUT_PUSH_TICKS = 10;


    /**
     * The derived flight model, rebuilt from the hull; {@code null} until the first survey, and for a
     * computer not on a ship. Never saved (a derived stat persisted is a stale stat). Read by the
     * physics thread, hence volatile, and immutable, so that thread sees one model or the next.
     */
    private volatile dev.stannismod.stellurgy.ship.control.ShipFlightModel flightModel = null;

    /** Counts rebuilds of {@link #flightModel}; its revision. */
    private long flightModelRevision = 0L;

    /** The ship record's construction count the current model was surveyed at. */
    private int surveyedConstruction = Integer.MIN_VALUE;

    private long lastSurveyTick = Long.MIN_VALUE;

    /**
     * How much momentum each reaction wheel aboard has already given the hull. Durable state, owned
     * by the wheels' own tiles: seeded from a wheel's tile when that tile is first seen, booked here
     * by the physics step, and written back to that same tile every tick.
     */
    private final dev.stannismod.stellurgy.ship.control.MomentumStore momentum =
            new dev.stannismod.stellurgy.ship.control.MomentumStore();

    /**
     * The tile each stored-momentum actuator was seeded from. Keyed by the tile INSTANCE, not only by
     * the position: a wheel broken and replaced at the same spot is a different wheel, and it starts
     * from its own NBT rather than from the saturation of the one it replaced.
     */
    private final java.util.Map<dev.stannismod.stellurgy.ship.control.ActuatorId, TileReactionWheel> seededWheels =
            new java.util.HashMap<>();

    private final dev.stannismod.stellurgy.ship.control.ControlScheme scheme =
            dev.stannismod.stellurgy.ship.control.ControlScheme.cleanAxes();

    /** Whether the last physics step delivered less than it was asked for; the HUD says so. */
    private volatile boolean lastSaturated = false;

    /**
     * This craft's propellant account between the step that ejects it and the tick that drains it
     * (C10 STAT-39, STAT-40). Written by both threads, through its own lock only.
     */
    private final dev.stannismod.stellurgy.ship.control.PropellantLedger propellantLedger =
            new dev.stannismod.stellurgy.ship.control.PropellantLedger();

    /**
     * The pressure outside, Pa, as the game tick last read it: written on the game thread every tick,
     * read by the physics step; one primitive, so {@code volatile} makes each read whole. NaN until the
     * first tick, which the step reads as "the pressure the model was solved at".
     */
    private volatile double ambientPascals = Double.NaN;

    /** Game thread only: the pool's holders, the drives idle for want of propellant, and what was aboard, as the current model was surveyed. */
    private dev.stannismod.stellurgy.integration.vs.ShipPropellant surveyedPropellant = null;
    private java.util.List<String> surveyedStarved = java.util.Collections.emptyList();
    private boolean surveyedMetered = false;
    private java.util.Set<String> surveyedFed = java.util.Collections.emptySet();
    /** Game thread only: the bill of the current model, taken where the ship stood when it was surveyed (C10 STAT-25). */
    private dev.stannismod.stellurgy.ship.control.FlightBill surveyedBill = null;

    /** Per player: the model revision and the tick of the last readout pushed to them. */
    private final java.util.Map<java.util.UUID, long[]> readoutSent = new java.util.HashMap<>();

    /** Client side: the last readout received for this computer, or {@code null}. */
    private dev.stannismod.stellurgy.ship.control.ShipReadout clientReadout = null;
    private boolean clientSaturated = false;
    private double clientWheelFill = 0.0D;

    private void tickFlightModel() {
        String vsShipId = VSIntegration.shipIdOfBlock(world, getPos());
        if (vsShipId == null) {
            flightModel = null;
            return;
        }
        java.util.UUID uuid;
        try {
            uuid = java.util.UUID.fromString(vsShipId);
        } catch (IllegalArgumentException notAUuid) {
            return;
        }
        long now = world.getTotalWorldTime();
        int construction = dev.stannismod.stellurgy.integration.vs.HullSurvey
                .currentConstructionRevision(world, uuid);
        boolean hullChanged = construction != surveyedConstruction;
        // The load round shares the mass round's period and the ship's own phase of it
        // (FlightComputerCadence): one cadence per ship, phased once.
        boolean loadRound = dev.stannismod.stellurgy.ship.control.FlightComputerCadence
                .identityRoundDue(now, uuid.getLeastSignificantBits(), MASS_ROUND_TICKS);
        boolean liveMoved = tickPropellant(uuid);
        boolean due = flightModel == null
                || loadRound
                || ((hullChanged || liveMoved) && now - lastSurveyTick >= SURVEY_MIN_TICKS);
        if (due) {
            rebuildFlightModel(uuid, now);
        }
        writeWheelsBack();
        pushReadouts(now);
    }

    private void rebuildFlightModel(java.util.UUID uuid, long now) {
        lastSurveyTick = now;
        dev.stannismod.stellurgy.integration.vs.HullSurvey survey =
                dev.stannismod.stellurgy.integration.vs.HullSurvey.ofShip(world, uuid);
        if (survey == null) {
            flightModel = null;
            return;
        }
        surveyedConstruction = survey.constructionRevision();
        java.util.Set<dev.stannismod.stellurgy.ship.control.ActuatorId> aboard = new java.util.HashSet<>();
        for (dev.stannismod.stellurgy.ship.control.Actuator a : survey.design()) {
            if (!a.isSustained()) {
                aboard.add(a.id());
                reconcileWheel(a.id());
            }
        }
        java.util.Iterator<dev.stannismod.stellurgy.ship.control.ActuatorId> seeded =
                seededWheels.keySet().iterator();
        while (seeded.hasNext()) {
            dev.stannismod.stellurgy.ship.control.ActuatorId id = seeded.next();
            if (!aboard.contains(id)) {
                seeded.remove();
                momentum.restore(id, 0.0D);
            }
        }
        surveyedPropellant = survey.propellant();
        surveyedStarved = survey.starved();
        surveyedMetered = survey.metered();
        surveyedFed = fedFluids(survey.poolKg());
        if (survey.metered()) {
            propellantLedger.settle(java.util.Collections.<String, Double>emptyMap(), survey.poolKg());
        } else {
            propellantLedger.unmetered();
        }
        dev.stannismod.stellurgy.ship.control.ShipFlightModel model =
                dev.stannismod.stellurgy.ship.control.ShipFlightModel.solve(++flightModelRevision,
                        survey.mass(), survey.design(), survey.live(),
                        dev.stannismod.stellurgy.ship.control.ControlFrame.HELM);
        flightModel = model;
        surveyedBill = dev.stannismod.stellurgy.integration.vs.FlightBillSurvey.of(world, uuid, getPos(),
                model.live(), survey.metered() ? survey.poolKg() : null, localGravity(world, getPos()), entryCeiling());
        net.minecraftforge.common.MinecraftForge.EVENT_BUS.post(
                new dev.stannismod.stellurgy.api.event.ShipEvent.FlightModelChangedEvent(world,
                        shipId == null ? null : shipId.toString(), getPos(),
                        readoutOf(model)));
    }

    private static java.util.Set<String> fedFluids(java.util.Map<String, Double> poolKg) {
        java.util.Set<String> fed = new java.util.TreeSet<>();
        for (java.util.Map.Entry<String, Double> e : poolKg.entrySet()) {
            if (e.getValue() > 0.0D) {
                fed.add(e.getKey());
            }
        }
        return fed;
    }

    /**
     * The game tick's half of consumption (C10 STAT-38..40, STAT-43): read the pressure outside; when
     * metered, take what the physics steps ejected out of the holders as whole millibuckets — the
     * physics record losing the same mass at the same holders — and settle what the holders now hold.
     *
     * @return whether the LIVE capability is stale: the set of fluids aboard changed (a pool ran dry or
     *         was filled), the flag changed since the survey, or the pressure left the band the model
     *         was solved over
     */
    private boolean tickPropellant(java.util.UUID physicsId) {
        double pascals = dev.stannismod.stellurgy.api.AtmosphereDensity.pascals(world);
        ambientPascals = pascals;
        dev.stannismod.stellurgy.ship.control.ShipFlightModel model = flightModel;
        if (model == null) {
            return false;
        }
        boolean bandLeft = !model.live().holdsAt(pascals) || !model.design().holdsAt(pascals);
        if (!dev.stannismod.stellurgy.integration.vs.ShipPropellant.metered()) {
            propellantLedger.unmetered();
            return surveyedMetered || bandLeft;
        }
        if (!surveyedMetered || surveyedPropellant == null) {
            return true;
        }
        dev.stannismod.stellurgy.integration.vs.ShipPropellant.Drained drained =
                surveyedPropellant.drainFromShip(world, physicsId, propellantLedger.undrained());
        java.util.Map<String, Double> before = propellantLedger.aboard();
        java.util.Map<String, Double> pool = surveyedPropellant.measure(world);
        propellantLedger.settle(drained.kg, pool);
        if (grew(before, drained.kg, pool)) {
            // A fill: the record has not been given this mass, and the next drain would take it off.
            dev.stannismod.stellurgy.integration.vs.ShipMassTrigger.backgroundRound(world, physicsId);
        }
        return !fedFluids(pool).equals(surveyedFed) || bandLeft;
    }

    /**
     * Whether some fluid of the pool holds more than it held at the last settle less what was just drained
     * — by more than a millibucket's worth of rounding, which a drain's own arithmetic never reaches.
     */
    private boolean grew(java.util.Map<String, Double> before, java.util.Map<String, Double> drained,
                         java.util.Map<String, Double> now) {
        for (java.util.Map.Entry<String, Double> e : now.entrySet()) {
            double expected = before.getOrDefault(e.getKey(), 0.0D) - drained.getOrDefault(e.getKey(), 0.0D);
            net.minecraftforge.fluids.Fluid fluid = net.minecraftforge.fluids.FluidRegistry.getFluid(e.getKey());
            double perMb = fluid == null ? 0.0D : dev.stannismod.stellurgy.Stellurgy.weights().massPerMillibucket(fluid);
            if (e.getValue() - expected > 0.5D * perMb) {
                return true;
            }
        }
        return false;
    }

    /** The readout of {@code model} with what is aboard now, what idles for want of it, and the model's bill. */
    private dev.stannismod.stellurgy.ship.control.ShipReadout readoutOf(
            dev.stannismod.stellurgy.ship.control.ShipFlightModel model) {
        return model.readout(localGravity(world, getPos())).withPropellant(propellantLedger.aboard(), surveyedStarved)
                .withBill(surveyedBill);
    }

    private void writeWheelsBack() {
        for (dev.stannismod.stellurgy.ship.control.ActuatorId id :
                new java.util.ArrayList<>(seededWheels.keySet())) {
            TileReactionWheel wheel = reconcileWheel(id);
            if (wheel != null) {
                wheel.setMomentum(id.index(), momentum.given(id));
            }
        }
    }

    /**
     * The wheel tile that now stands at {@code id}'s position, with the store agreeing with it. A tile
     * not seen before — a replacement, or the same wheel reloaded from its chunk — is seeded from its
     * own NBT, which holds what was last written back; a position with no wheel left is forgotten, its
     * momentum leaving with the wheel that carried it.
     *
     * @return the wheel, or {@code null} when none stands there
     */
    private TileReactionWheel reconcileWheel(dev.stannismod.stellurgy.ship.control.ActuatorId id) {
        TileEntity te = world.getTileEntity(new BlockPos(id.x(), id.y(), id.z()));
        if (!(te instanceof TileReactionWheel)) {
            seededWheels.remove(id);
            momentum.restore(id, 0.0D);
            return null;
        }
        TileReactionWheel wheel = (TileReactionWheel) te;
        if (seededWheels.get(id) != wheel) {
            seededWheels.put(id, wheel);
            momentum.restore(id, wheel.momentum(id.index()));
        }
        return wheel;
    }

    /** Whether the last physics step delivered less than the flight law asked for. */
    public boolean isDeliveringLessThanAsked() {
        return lastSaturated;
    }

    /** How full the fullest reaction wheel aboard is, 0 to 1. */
    public double wheelFill() {
        dev.stannismod.stellurgy.ship.control.ShipFlightModel model = flightModel;
        if (model == null) {
            return 0.0D;
        }
        double fill = 0.0D;
        for (dev.stannismod.stellurgy.ship.control.Actuator a : model.design().actuators()) {
            if (!a.isSustained()) {
                fill = Math.max(fill, Math.abs(momentum.given(a.id())) / a.momentumCapacity());
            }
        }
        return fill;
    }

    /**
     * This ship's readout, as the server has it right now; {@code null} before the first survey or off
     * a ship. What the pilot and the console are sent, for a reader on the server.
     */
    public dev.stannismod.stellurgy.ship.control.ShipReadout readout() {
        dev.stannismod.stellurgy.ship.control.ShipFlightModel model = flightModel;
        return model == null ? null : readoutOf(model);
    }

    /**
     * The magnitude of {@code world}'s field in m/s², through the same port the physics loop asks, so
     * a readout's thrust-to-weight is about the gravity the craft will actually feel — read at
     * {@code at}, the place the craft stands.
     */
    static double localGravity(net.minecraft.world.World world, net.minecraft.util.math.BlockPos at) {
        if (!VSConfig.doGravity) {
            return 0.0D;
        }
        Vector3dc g = dev.stannismod.stellurgy.integration.vs.StellurgyWorldGravity.of(world,
                new net.minecraft.util.math.Vec3d(at));
        return g.length() / dev.stannismod.stellurgy.integration.vs.PhysicsUnits.ACCELERATION;
    }

    /**
     * Send the readout to the two kinds of player who get one: the pilot at this ship's helm, and
     * anyone with this computer's console open. On a new model at once; on a changed live slice at
     * most every {@link #READOUT_PUSH_TICKS}. Nobody else is sent a byte.
     */
    private void pushReadouts(long now) {
        dev.stannismod.stellurgy.ship.control.ShipFlightModel model = flightModel;
        if (model == null || !(world instanceof net.minecraft.world.WorldServer)) {
            return;
        }
        java.util.Set<java.util.UUID> audience = new java.util.HashSet<>();
        for (EntityPlayer player : world.playerEntities) {
            if (isReadoutAudience(player)) {
                audience.add(player.getUniqueID());
                long[] sent = readoutSent.get(player.getUniqueID());
                boolean fresh = sent == null || sent[0] != model.revision();
                boolean liveDue = sent != null && now - sent[1] >= READOUT_PUSH_TICKS;
                if (fresh || liveDue) {
                    readoutSent.put(player.getUniqueID(), new long[] {model.revision(), now});
                    dev.stannismod.stellurgy.libvulpes.network.PacketHandler.sendToPlayer(
                            new dev.stannismod.stellurgy.network.PacketShipReadout(getPos(),
                                    readoutOf(model), lastSaturated, wheelFill()),
                            player);
                }
            }
        }
        readoutSent.keySet().retainAll(audience);
    }

    private boolean isReadoutAudience(EntityPlayer player) {
        if (player.openContainer instanceof dev.stannismod.stellurgy.libvulpes.inventory.ContainerModular
                && ((dev.stannismod.stellurgy.libvulpes.inventory.ContainerModular) player.openContainer)
                        .getModularInventory() == this) {
            return true;
        }
        TilePilotSeat seat = TilePilotSeat.forShipPilot(player.getRidingEntity(), world);
        return seat != null && seat.getFlightComputer() == this;
    }

    /** Client side: a readout arrived for this computer. */
    @Override
    public void acceptReadout(dev.stannismod.stellurgy.ship.control.ShipReadout readout, boolean saturated,
                              double wheelFill) {
        this.clientReadout = readout;
        this.clientSaturated = saturated;
        this.clientWheelFill = wheelFill;
    }

    /** Client side: the last readout received, or {@code null} when none has been. */
    public dev.stannismod.stellurgy.ship.control.ShipReadout clientReadout() {
        return clientReadout;
    }

    /** Client side: whether the ship was delivering less than asked when the readout was sent. */
    public boolean clientSaturated() {
        return clientSaturated;
    }

    /** Client side: how full the fullest reaction wheel was when the readout was sent, 0 to 1. */
    public double clientWheelFill() {
        return clientWheelFill;
    }

    /** Whether THIS instance has already announced itself; see {@link #announceLiveOnce()}. */
    private boolean announcedLive = false;

    /**
     * Say once, on the bus, that this computer can now be found in this world by its durable id.
     *
     * <p><b>The fact a waiting consumer actually needs, and the one nothing published.</b> Resolving
     * a durable ship id means finding THIS tile among the world's loaded ones, so a consumer holding
     * such an id — a login restore putting a crew member back on his deck, a jump resolving its
     * craft — is waiting for the tile, not for the craft's physics. Those two are the same moment
     * for a craft that loads while somebody watches, and come apart for one that was kept loaded
     * while nobody was: its physics readiness edge passed long ago, and the arrival of its blocks
     * moves no flag at all. A consumer subscribed to the readiness edge then waits for a transition
     * that has been and gone, which is a wait that never ends.</p>
     *
     * <p>Announced from the tick loop rather than from {@code validate()} on purpose: a tile is
     * constructed before it is bound to a ship and before its chunk is ticking, and an announcement
     * made there would name an id this computer does not yet carry. Here it is one flag test per
     * tick after the first, and the claim is exactly what the name says.</p>
     */
    private void announceLiveOnce() {
        if (announcedLive || shipId == null) {
            return;
        }
        announcedLive = true;
        net.minecraftforge.common.MinecraftForge.EVENT_BUS.post(
                new dev.stannismod.stellurgy.api.event.ShipEvent.FlightComputerLiveEvent(
                        world, shipId.toString(), getPos()));
    }

    /** Flight Assist on/off — the one piece of flight state the ship remembers.
     *  Defaults ON, matching Free Flight's default. */
    private boolean flightAssistEnabled = true;

    public boolean isFlightAssistEnabled() {
        return flightAssistEnabled;
    }

    public void setFlightAssistEnabled(boolean enabled) {
        if (enabled && !this.flightAssistEnabled) {
            // Re-engaging: seed the cruise setpoint from the ship's live velocity next tick.
            this.captureSetpointOnNextTick = true;
        }
        this.flightAssistEnabled = enabled;
        markDirty();
    }

    // ─── Jumping ───────────────────────────────────────────────────────────────

    /**
     * The wind-up between the pilot committing and the window opening. Lives here because this
     * computer is the ship's command authority and the only thing aboard that ticks every tick.
     * Deliberately not persisted: a spool a restart interrupted resolves exactly like an abort, and
     * a jump that never happened must not cost anything.
     */
    private final dev.stannismod.stellurgy.hyperdrive.JumpSpool jumpSpool =
            new dev.stannismod.stellurgy.hyperdrive.JumpSpool();

    /**
     * One press of the helm's jump key. Free in every branch — it refuses, warns, winds up or stops
     * winding up, and none of those spend anything.
     *
     * <p>Pressed on the motion slot's jump leg, including before a wind-up starts, it is the pilot's
     * hand on the controls: like any input of his
     * ({@link #setPilotInput}) it takes the craft back — the slot empties, and the order does not ask for
     * the jump again.</p>
     */
    public void onJumpKey() {
        if (world == null || world.isRemote) {
            return;
        }
        boolean takingBackMotion = guidanceSpooled
                || motion.reading().leg() == dev.stannismod.stellurgy.ship.guidance.MotionSlot.Leg.JUMP;
        dev.stannismod.stellurgy.hyperdrive.JumpTrigger.Result result =
                dev.stannismod.stellurgy.hyperdrive.JumpTrigger.press(world, getPos(),
                        shipIdOrNull(), jumpSpool,
                        dev.stannismod.stellurgy.space.SpaceSubsystem.spaceClock());
        messageSeatedPilot(result.langKey());
        if (takingBackMotion) {
            motion.reclaim();
            guidanceSpooled = false;
            lastJumpFailure = null;
            markDirty();
            return;
        }
        if (result.outcome() == dev.stannismod.stellurgy.hyperdrive.JumpTrigger.Outcome.WARNED) {
            // An ADVISORY is a question, and a question the game never asks reads as a refusal: the
            // pilot is told "the window does not enclose the whole hull" and nothing says the press
            // that raised it is also the press that can be repeated to go anyway. The confirm line
            // existed unused - measured in playtest 2026-07-28, where an advisory was reported as a
            // blocker.
            messageSeatedPilot(dev.stannismod.stellurgy.hyperdrive.JumpTrigger.MSG_CONFIRM);
        }
    }

    /** Whether the drive is currently winding up. Read by tests and readouts, never by the flight. */
    public boolean isSpooling() {
        return jumpSpool.spooling(
                dev.stannismod.stellurgy.space.SpaceSubsystem.spaceClock());
    }

    private void tickJumpSpool() {
        long now = dev.stannismod.stellurgy.space.SpaceSubsystem.spaceClock();
        if (!jumpSpool.ready(now)) {
            return;
        }
        dev.stannismod.stellurgy.hyperdrive.JumpTrigger.Result result =
                dev.stannismod.stellurgy.hyperdrive.JumpTrigger.commit(world, getPos(),
                        shipIdOrNull(), jumpSpool, now);
        messageSeatedPilot(result.langKey());
        if (guidanceSpooled) {
            guidanceSpooled = false;
            // A commit that FAILED — paid for or not — is not tried again by the order: it is what declines
            // the jump from then on, until the order is refused for it. A REFUSED one is the gate changing
            // its mind during the wind-up, and the next ask meets the gate afresh.
            if (result.outcome() == dev.stannismod.stellurgy.hyperdrive.JumpTrigger.Outcome.FAILED
                    || result.outcome() == dev.stannismod.stellurgy.hyperdrive.JumpTrigger.Outcome.NOT_ON_SHIP) {
                lastJumpFailure = result.langKey();
            }
        }
    }

    /** Whether the wind-up running now was started by the motion slot's jump leg, not by the pilot's key. */
    private boolean guidanceSpooled;

    /** How the last jump the motion slot committed failed; {@code null} when none did since the order. */
    private String lastJumpFailure;

    /**
     * The motion slot's jump leg asking this craft's drive to take it to {@code destination}
     * ({@code Surroundings#jump}): aim the navigation computer there and arm it — the same two acts a
     * pilot makes at the console — then press the helm's key unattended
     * ({@link dev.stannismod.stellurgy.hyperdrive.JumpTrigger#pressUnattended}). While the wind-up runs the
     * aim is left alone; the commit at its end is the helm's own ({@link #tickJumpSpool}).
     *
     * <p>A press that begins the wind-up through the gate's advisories reports each of them where a pilot
     * would have read it — to a seated pilot, as the helm shows a warning — and posts
     * {@link dev.stannismod.stellurgy.api.event.ShipEvent.MotionIntentJumpAdvisedEvent}; the slot keeps
     * them in its reading from the answer.</p>
     */
    private dev.stannismod.stellurgy.ship.guidance.Surroundings.JumpAnswer jumpForGuidance(
            dev.stannismod.stellurgy.ship.guidance.JumpDestination destination) {
        if (lastJumpFailure != null) {
            return dev.stannismod.stellurgy.ship.guidance.Surroundings.JumpAnswer.declined(lastJumpFailure);
        }
        long now = dev.stannismod.stellurgy.space.SpaceSubsystem.spaceClock();
        if (!jumpSpool.spooling(now)) {
            dev.stannismod.stellurgy.tile.TileNavigationComputer computer =
                    new dev.stannismod.stellurgy.navigation.ShipNavigation(world, getPos(), shipIdOrNull())
                            .findNavComputer();
            if (computer != null) {
                boolean aimed = computer.getTargetDim() == destination.body()
                        && (destination.body() != dev.stannismod.stellurgy.api.Constants.INVALID_PLANET
                        || destination.address().equals(computer.getTarget()));
                if (!aimed) {
                    computer.setTargetBody(destination.body(), destination.address());
                }
                if (!computer.isArmed()) {
                    computer.arm();
                }
            }
        }
        dev.stannismod.stellurgy.hyperdrive.JumpTrigger.Result pressed =
                dev.stannismod.stellurgy.hyperdrive.JumpTrigger.pressUnattended(world, getPos(),
                        shipIdOrNull(), jumpSpool, now);
        if (pressed.outcome() == dev.stannismod.stellurgy.hyperdrive.JumpTrigger.Outcome.SPOOLING) {
            if (guidanceSpooled) {
                return dev.stannismod.stellurgy.ship.guidance.Surroundings.JumpAnswer.underWay();
            }
            guidanceSpooled = true;
            messageSeatedPilot(pressed.langKey());
            java.util.List<String> advisories = pressed.advisoriesGoneThrough();
            if (!advisories.isEmpty()) {
                messageSeatedPilot(MSG_JUMP_ADVISED);
                for (String advisory : advisories) {
                    messageSeatedPilot(advisory);
                }
                net.minecraftforge.common.MinecraftForge.EVENT_BUS.post(
                        new dev.stannismod.stellurgy.api.event.ShipEvent.MotionIntentJumpAdvisedEvent(world,
                                shipId == null ? null : shipId.toString(), getPos(), motion.reading().intent(),
                                advisories));
            }
            return dev.stannismod.stellurgy.ship.guidance.Surroundings.JumpAnswer.began(advisories);
        }
        return dev.stannismod.stellurgy.ship.guidance.Surroundings.JumpAnswer.declined(pressed.langKey());
    }

    /** What a seated pilot reads before the advisories the autopilot's jump went past. */
    private static final String MSG_JUMP_ADVISED = "msg.guidance.jumpadvised";

    // ─── The hull's own size ───────────────────────────────────────────────────

    private static final String NBT_HULL = "hullExtent";

    /**
     * The craft's bounding box, as offsets from this computer. Recorded by the assembler, which is
     * the one moment anything knows the whole craft's extent — after assembly the blocks are a
     * physics body and re-deriving the box means walking it.
     *
     * <p>Offsets rather than positions, for the same reason every other ship link is an offset: the
     * ship moves as a rigid body, so the offsets stay true and the positions do not. {@code null}
     * until an assembly records it.</p>
     */
    private int[] hullExtent;

    /** Record the craft's bounding box relative to this computer. Called on the pad, once. */
    public void setHullExtent(int minDx, int minDy, int minDz, int maxDx, int maxDy, int maxDz) {
        this.hullExtent = new int[] {minDx, minDy, minDz, maxDx, maxDy, maxDz};
        markDirty();
    }

    /**
     * The hull box in world coordinates as {@code {minX,minY,minZ,maxX,maxY,maxZ}}, or {@code null}
     * when no assembly ever recorded one.
     */
    public int[] hullBox() {
        if (hullExtent == null) {
            return null;
        }
        return new int[] {
            pos.getX() + hullExtent[0], pos.getY() + hullExtent[1], pos.getZ() + hullExtent[2],
            pos.getX() + hullExtent[3], pos.getY() + hullExtent[4], pos.getZ() + hullExtent[5]
        };
    }

    @Override
    public NBTTagCompound writeToNBT(NBTTagCompound nbt) {
        super.writeToNBT(nbt);
        controlStations.write(nbt);
        net.minecraft.nbt.NBTTagList commandWriters = new net.minecraft.nbt.NBTTagList();
        commandDelegation.snapshot().forEach((subsystem, writer) -> {
            NBTTagCompound row = new NBTTagCompound();
            row.setString("subsystem", subsystem.name());
            row.setString("writer", writer.name());
            commandWriters.appendTag(row);
        });
        nbt.setTag("commandWriters", commandWriters);
        nbt.setBoolean(NBT_FLIGHT_ASSIST, flightAssistEnabled);
        nbt.setBoolean(NBT_STATION_KEEPING, stationKeeping);
        nbt.setBoolean(NBT_ENTRY_LATCHED, entryLatched);
        // The cruise the pilot left the ship holding. Persisted for the same reason
        // stationKeeping is: they are one piece of state read together by the unmanned branch of
        // update(), and half of it surviving a reload is worse than neither half doing so — the ship
        // comes back marked "has been flown" with a zeroed cruise, i.e. it silently stops flying.
        // A computer's tile is reconstructed more often than a world reload: any chunk cycle under
        // the ship does it, which is routine for a craft parked in a space cell.
        nbt.setDouble(NBT_CRUISE + "F", velocitySetpoint[0]);
        nbt.setDouble(NBT_CRUISE + "R", velocitySetpoint[1]);
        nbt.setDouble(NBT_CRUISE + "U", velocitySetpoint[2]);
        if (shipId != null) {
            nbt.setString(NBT_SHIP_ID, shipId.toString());
        }
        if (hullExtent != null) {
            nbt.setIntArray(NBT_HULL, hullExtent);
        }
        NBTTagCompound slot = new NBTTagCompound();
        motion.writeToNBT(slot);
        nbt.setTag(NBT_MOTION, slot);
        // The release tab's typed inclination; absent means the box was left blank, which is the
        // purpose's default, so a fresh computer starts there too.
        if (releaseInclinationStated) {
            nbt.setDouble(NBT_RELEASE_INCLINATION, releaseInclinationDeg);
        }
        return nbt;
    }

    @Override
    public void handleUpdateTag(NBTTagCompound tag) {
        // Vanilla chunk tags contain identity only; persistent control state uses a different shape.
        super.readFromNBT(tag);
    }

    @Override
    public void readFromNBT(NBTTagCompound nbt) {
        super.readFromNBT(nbt);
        controlStations.read(nbt);
        net.minecraft.nbt.NBTTagList commandWriters = nbt.getTagList("commandWriters", 10);
        java.util.Map<dev.stannismod.stellurgy.api.event.ShipConditionEvent.Subsystem,
                dev.stannismod.stellurgy.api.sensor.OrderProvenance> writers =
                new java.util.EnumMap<>(dev.stannismod.stellurgy.api.event.ShipConditionEvent.Subsystem.class);
        for (int index = 0; index < commandWriters.tagCount(); index++) {
            NBTTagCompound row = commandWriters.getCompoundTagAt(index);
            writers.put(dev.stannismod.stellurgy.api.event.ShipConditionEvent.Subsystem.valueOf(row.getString("subsystem")),
                    dev.stannismod.stellurgy.api.sensor.OrderProvenance.valueOf(row.getString("writer")));
        }
        commandDelegation.restore(writers);
        // Absent key -> default ON (a freshly-placed computer, or a pre-FA save).
        flightAssistEnabled = !nbt.hasKey(NBT_FLIGHT_ASSIST) || nbt.getBoolean(NBT_FLIGHT_ASSIST);
        // Absent key -> not station-keeping (a fresh, never-flown ship stays inert).
        stationKeeping = nbt.getBoolean(NBT_STATION_KEEPING);
        // Absent key -> entry ARMED. Only a descent arrival latches it; a fresh or unmanned ship
        // must never load latched, or it could never leave the planet it was built on.
        entryLatched = nbt.getBoolean(NBT_ENTRY_LATCHED);
        // Absent keys -> a zero cruise, which is a hover: the same thing a never-flown ship has.
        velocitySetpoint = new double[]{nbt.getDouble(NBT_CRUISE + "F"),
                nbt.getDouble(NBT_CRUISE + "R"), nbt.getDouble(NBT_CRUISE + "U")};
        // Absent/malformed key -> no id yet (minted on first use); never re-mint over a valid one.
        hullExtent = null;
        if (nbt.hasKey(NBT_HULL)) {
            int[] stored = nbt.getIntArray(NBT_HULL);
            if (stored.length == 6) {
                hullExtent = stored;
            }
        }
        shipId = null;
        if (nbt.hasKey(NBT_SHIP_ID)) {
            try {
                shipId = java.util.UUID.fromString(nbt.getString(NBT_SHIP_ID));
            } catch (IllegalArgumentException ignored) {
                // corrupt id: treat as unminted rather than crash the tile load
            }
        }
        // Absent key -> an empty slot: nobody has given this craft an order.
        if (!motion.readFromNBT(nbt.getCompoundTag(NBT_MOTION))) {
            dev.stannismod.stellurgy.Stellurgy.logger.warn("[GUIDANCE] the flight computer at {} carried a "
                    + "motion order that could not be read back ({}); the slot is EMPTY, so the craft is "
                    + "not flying it — it was not carried out, it was lost", getPos(), nbt.getTag(NBT_MOTION));
        }
        // Absent key -> the release tab's box is blank: the purpose's default.
        releaseInclinationStated = nbt.hasKey(NBT_RELEASE_INCLINATION);
        releaseInclinationDeg = releaseInclinationStated ? nbt.getDouble(NBT_RELEASE_INCLINATION) : 0d;
    }

    @Override
    public List<ModuleBase> getModules(int ID, EntityPlayer player) {
        List<ModuleBase> modules = new LinkedList<>();
        modules.add(tabRow());
        if (tabRow().getTab() == TAB_RELEASE) {
            // The release panel. Only the server knows the universe, so the open screen is told what
            // a release from here would get (NET_RELEASE_PLAN) and renders what it was told.
            if (world.isRemote) {
                buildReleaseTab(modules);
            } else {
                sendReleasePlan(player);
            }
            return modules;
        }
        // The ship's readout. Anyone who opens the console reads it, own ship or not: the audience is
        // the container itself, which the server tick finds and sends to (see pushReadouts).
        modules.add(new dev.stannismod.stellurgy.inventory.ModuleShipReadout(8, 18, this));
        return modules;
    }

    // ---- The release tab's wiring --------------------------------------------------------------

    /**
     * The satellite hatches this computer's own craft carries, as the ship's blocks are visited:
     * {@code null} when the craft is named but its hull cannot be surveyed — an unknown that must not
     * read as "none", or a five-hatch ship would show an empty manifest and nothing would say so. An
     * acting tile riding no craft carries none, which is a true empty list.
     */
    private List<TileSatelliteHatch> shipHatches() {
        List<TileSatelliteHatch> hatches = new LinkedList<>();
        if (world == null) {
            return hatches;
        }
        String ship = VSIntegration.shipIdOfBlock(world, pos);
        if (ship == null) {
            return hatches;
        }
        boolean surveyed = VSIntegration.visitShipBlocks(world, java.util.UUID.fromString(ship), block -> {
            if (!world.isBlockLoaded(block)) {
                return;
            }
            TileEntity tile = world.getTileEntity(block);
            if (tile instanceof TileSatelliteHatch) {
                hatches.add((TileSatelliteHatch) tile);
            }
        });
        return surveyed ? hatches : null;
    }

    /** Tell the opening player what a release from where this craft stands would get. */
    private void sendReleasePlan(EntityPlayer player) {
        releasePlan = computeReleasePlan();
        PacketHandler.sendToPlayer(new dev.stannismod.stellurgy.libvulpes.network.PacketMachine(this, NET_RELEASE_PLAN), player);
    }

    private ReleasePlan computeReleasePlan() {
        SatellitePlacement.Answer<SatelliteRelease.Site> site = SatelliteRelease.siteOf(this);
        if (!site.isPresent()) {
            return ReleasePlan.refused(site.refusal());
        }
        SatelliteRelease.Site where = site.get();
        SatellitePlacement.Answer<SatellitePlacement.AltitudeBounds> bounds =
                SatellitePlacement.boundsAbout(where.reg, where.body, where.props, where.tick);
        if (!bounds.isPresent()) {
            return ReleasePlan.refused(bounds.refusal());
        }
        List<TileSatelliteHatch> hatches = shipHatches();
        boolean manifestKnown = hatches != null;
        if (!manifestKnown) {
            hatches = new LinkedList<>();
        }
        hatches.removeIf(hatch -> hatch.getStackInSlot(0).isEmpty());
        ReleasePlan.Row[] rows = new ReleasePlan.Row[Math.min(hatches.size(), MANIFEST_ROWS)];
        for (int i = 0; i < rows.length; i++) {
            rows[i] = rowOf(hatches.get(i));
        }
        double latitudeRad = SatellitePlacement.latitudeOf(where.positionM);
        double[] range = SatellitePlacement.admissibleInclinations(latitudeRad);
        return new ReleasePlan(true, null, where.altitudeM() / 1000d, where.periodTicks(),
                Math.toDegrees(latitudeRad), Math.toDegrees(range[0]), Math.toDegrees(range[1]),
                bounds.get().lowestM / 1000d, bounds.get().highestM / 1000d,
                rows, hatches.size() - rows.length, manifestKnown);
    }

    private ReleasePlan.Row rowOf(TileSatelliteHatch hatch) {
        SatelliteBase satellite = hatch.getSatellite();
        if (satellite != null) {
            return new ReleasePlan.Row(hatch.getPos(), satellite.getName(), satellite.releaseWant());
        }
        net.minecraft.item.ItemStack stack = hatch.getStackInSlot(0);
        String holds = stack.getItem() == dev.stannismod.stellurgy.api.StellurgyItems.itemSpaceStation
                ? LibVulpes.proxy.getLocalizedString("msg.afc.releaseStation")
                : LibVulpes.proxy.getLocalizedString("msg.afc.releaseUnresolvable");
        return new ReleasePlan.Row(hatch.getPos(), holds, ReleaseWant.of(ReleaseWant.Optimand.NONE));
    }

    /** The inclination stated on the release tab, radians; empty while the box is blank. */
    private OptionalDouble statedInclination() {
        return releaseInclinationStated ? OptionalDouble.of(Math.toRadians(releaseInclinationDeg))
                : OptionalDouble.empty();
    }

    private void confirmRelease(EntityPlayer player, BlockPos hatchPos) {
        TileEntity tile = world.getTileEntity(hatchPos);
        if (!(tile instanceof TileSatelliteHatch)) {
            player.sendMessage(new net.minecraft.util.text.TextComponentTranslation("msg.afc.releaseGone"));
            return;
        }
        SatellitePlacement.Answer<String> outcome =
                SatelliteRelease.releaseAt(this, (TileSatelliteHatch) tile, statedInclination());
        if (!outcome.isPresent()) {
            // Refuse-and-stay: the hatch keeps what it holds and the actor is told the reason, never
            // a silent press.
            Stellurgy.logger.warn("[RELEASE] a release from the computer at " + pos + " was refused: "
                    + outcome.refusal());
            player.sendMessage(new net.minecraft.util.text.TextComponentTranslation(
                    "msg.afc.releaseRefused", outcome.refusal()));
            return;
        }
        Stellurgy.logger.info("[RELEASE] " + outcome.get());
        // Re-open on the release tab: the manifest the player just acted on, as it now is.
        player.openGui(Stellurgy.instance, GuiHandler.guiId.MODULARNOINV.ordinal(),
                getWorld(), pos.getX(), pos.getY(), pos.getZ());
    }

    // ---- The release tab's client face ---------------------------------------------------------

    private void buildReleaseTab(List<ModuleBase> modules) {
        modules.add(new ModuleText(8, 18, LibVulpes.proxy.getLocalizedString("msg.afc.releaseInclination"), 0x2a2a2a));
        inclinationBox = new ModuleNumericTextbox(this, 120, 16, 48, 12, 3);
        inclinationBox.setText(releaseInclinationStated
                ? String.valueOf(Math.round(releaseInclinationDeg)) : "");
        modules.add(inclinationBox);
        modules.add(new ModuleText(8, 34, rangeLine(), 0x2a2a2a));
        modules.add(new ModuleText(8, 46, planLine(), 0x2a2a2a));
        int y = 58;
        if (!releasePlan.manifestKnown) {
            // The hull could not be surveyed: an unknown, shown as one — the bay's own button needs
            // no manifest, so it stays the way to act.
            modules.add(new ModuleText(8, y, LibVulpes.proxy.getLocalizedString("msg.afc.releaseManifestUnavailable"), 0x2a2a2a));
            return;
        }
        for (int i = 0; i < releasePlan.rows.length; i++, y += 22) {
            ReleasePlan.Row row = releasePlan.rows[i];
            modules.add(new ModuleText(8, y, row.holds, 0x2a2a2a));
            modules.add(new ModuleText(8, y + 10, wantLine(row), 0x2a2a2a));
            modules.add(new ModuleButton(124, y, BUTTON_CONFIRM + i,
                    LibVulpes.proxy.getLocalizedString("msg.afc.releaseConfirm"), this,
                    dev.stannismod.stellurgy.libvulpes.inventory.TextureResources.buttonBuild,
                    wantTooltip(row), 48, 16));
        }
        if (releasePlan.overflow > 0) {
            modules.add(new ModuleText(8, y, String.format(Locale.ROOT, "+%d — %s", releasePlan.overflow,
                    LibVulpes.proxy.getLocalizedString("msg.afc.releaseAtTheBay")), 0x2a2a2a));
        }
    }

    /** The inclinations a release from here admits, rounded OUTWARD so every degree shown is one. */
    private String rangeLine() {
        if (!releasePlan.known || releasePlan.refusal != null) {
            return "";
        }
        return String.format(Locale.ROOT, "%s %.0f°–%.0f° (%.0f°%s)",
                LibVulpes.proxy.getLocalizedString("msg.afc.releaseRange"),
                Math.ceil(releasePlan.lowDeg), Math.floor(releasePlan.highDeg),
                Math.abs(releasePlan.latitudeDeg), releasePlan.latitudeDeg >= 0d ? "N" : "S");
    }

    private String planLine() {
        if (!releasePlan.known) {
            return "";
        }
        if (releasePlan.refusal != null) {
            return releasePlan.refusal;
        }
        return String.format(Locale.ROOT, "%s %.0f km · %.0f min",
                LibVulpes.proxy.getLocalizedString("msg.afc.releaseHere"),
                releasePlan.altitudeKm, releasePlan.periodTicks / 1200d);
    }

    /** The row's want phrase: what the type optimizes, the inclination it prefers, and — shown,
     *  never enforced — how the typed one differs. */
    private String wantLine(ReleasePlan.Row row) {
        ReleaseWant want = row.want;
        StringBuilder line = new StringBuilder(LibVulpes.proxy.getLocalizedString(wantKey(want.optimand())));
        if (want.preferredInclinationRad().isPresent()) {
            long preferred = Math.round(Math.toDegrees(want.preferredInclinationRad().getAsDouble()));
            line.append(' ').append(preferred).append("°");
            if (releaseInclinationStated && Math.round(releaseInclinationDeg) != preferred) {
                line.append(" / ").append(Math.round(releaseInclinationDeg)).append("°");
            }
        }
        return line.toString();
    }

    private String wantTooltip(ReleasePlan.Row row) {
        ReleaseWant want = row.want;
        String tip = row.holds + "\n" + LibVulpes.proxy.getLocalizedString(wantSentenceKey(want.optimand()));
        if (want.preferredInclinationRad().isPresent()) {
            long preferred = Math.round(Math.toDegrees(want.preferredInclinationRad().getAsDouble()));
            tip += "\n" + String.format(Locale.ROOT, "%s %d°",
                    LibVulpes.proxy.getLocalizedString("msg.afc.releasePrefers"), preferred);
            if (preferred < Math.ceil(releasePlan.lowDeg) || preferred > Math.floor(releasePlan.highDeg)) {
                tip += " — " + LibVulpes.proxy.getLocalizedString("msg.afc.releaseNotFromHere");
            }
            if (releaseInclinationStated && Math.round(releaseInclinationDeg) != preferred) {
                tip += "\n" + String.format(Locale.ROOT, "%s %d°",
                        LibVulpes.proxy.getLocalizedString("msg.afc.releaseTyped"), Math.round(releaseInclinationDeg));
            }
        }
        return tip;
    }

    private static String wantKey(ReleaseWant.Optimand optimand) {
        switch (optimand) {
            case COVERAGE: return "msg.afc.want.coverage";
            case WINDOWS: return "msg.afc.want.windows";
            case POWER: return "msg.afc.want.power";
            case OVER_TARGET: return "msg.afc.want.overTarget";
            default: return "msg.afc.want.none";
        }
    }

    private static String wantSentenceKey(ReleaseWant.Optimand optimand) {
        switch (optimand) {
            case COVERAGE: return "msg.afc.wantSentence.coverage";
            case WINDOWS: return "msg.afc.wantSentence.windows";
            case POWER: return "msg.afc.wantSentence.power";
            case OVER_TARGET: return "msg.afc.wantSentence.overTarget";
            default: return "msg.afc.wantSentence.none";
        }
    }

    // ---- IGuiCallback / IButtonInventory -------------------------------------------------------

    @Override
    public void onModuleUpdated(ModuleBase module) {
        if (module == tabModule) {
            PacketHandler.sendToServer(new dev.stannismod.stellurgy.libvulpes.network.PacketMachine(this, NET_TAB_SWITCH));
        } else if (module == inclinationBox) {
            String text = inclinationBox.getText();
            releaseInclinationStated = !text.isEmpty() && !"-".equals(text);
            try {
                releaseInclinationDeg = releaseInclinationStated ? Long.parseLong(text) : 0d;
            } catch (NumberFormatException tooLong) {
                releaseInclinationStated = false;
            }
            PacketHandler.sendToServer(new dev.stannismod.stellurgy.libvulpes.network.PacketMachine(this, NET_RELEASE_INCLINATION));
        }
    }

    @Override
    @SideOnly(Side.CLIENT)
    public void onInventoryButtonPressed(int buttonId) {
        if (buttonId >= BUTTON_CONFIRM && buttonId < BUTTON_CONFIRM + releasePlan.rows.length) {
            confirmingHatch = releasePlan.rows[buttonId - BUTTON_CONFIRM].hatch;
            PacketHandler.sendToServer(new dev.stannismod.stellurgy.libvulpes.network.PacketMachine(this, NET_RELEASE_CONFIRM));
        }
    }

    // ---- INetworkMachine -----------------------------------------------------------------------

    @Override
    public boolean canBeUsedBy(EntityPlayer player) {
        return MachineReach.reaches(player, this);
    }

    @Override
    public void writeDataToNetwork(ByteBuf out, byte id) {
        if (id == NET_TAB_SWITCH) {
            out.writeShort(tabRow().getTab());
        } else if (id == NET_RELEASE_INCLINATION) {
            out.writeBoolean(releaseInclinationStated);
            out.writeDouble(releaseInclinationDeg);
        } else if (id == NET_RELEASE_CONFIRM) {
            out.writeInt(confirmingHatch.getX());
            out.writeInt(confirmingHatch.getY());
            out.writeInt(confirmingHatch.getZ());
        } else if (id == NET_RELEASE_PLAN) {
            releasePlan.write(out);
        }
    }

    @Override
    public void readDataFromNetwork(ByteBuf in, byte packetId, NBTTagCompound nbt) {
        if (packetId == NET_TAB_SWITCH) {
            nbt.setShort("tab", in.readShort());
        } else if (packetId == NET_RELEASE_INCLINATION) {
            nbt.setBoolean("stated", in.readBoolean());
            nbt.setDouble("inclination", in.readDouble());
        } else if (packetId == NET_RELEASE_CONFIRM) {
            nbt.setInteger("hx", in.readInt());
            nbt.setInteger("hy", in.readInt());
            nbt.setInteger("hz", in.readInt());
        } else if (packetId == NET_RELEASE_PLAN) {
            ReleasePlan.readInto(in, nbt);
        }
    }

    @Override
    public void useNetworkData(EntityPlayer player, Side side, byte id, NBTTagCompound nbt) {
        if (side.isServer()) {
            if (id == NET_TAB_SWITCH) {
                tabRow().setTab(nbt.getShort("tab"));
                player.openGui(Stellurgy.instance, GuiHandler.guiId.MODULARNOINV.ordinal(),
                        getWorld(), pos.getX(), pos.getY(), pos.getZ());
            } else if (id == NET_RELEASE_INCLINATION) {
                releaseInclinationStated = nbt.getBoolean("stated");
                releaseInclinationDeg = nbt.getDouble("inclination");
                markDirty();
            } else if (id == NET_RELEASE_CONFIRM) {
                confirmRelease(player, new BlockPos(nbt.getInteger("hx"), nbt.getInteger("hy"),
                        nbt.getInteger("hz")));
            }
        } else if (id == NET_RELEASE_PLAN) {
            releasePlan = ReleasePlan.read(nbt);
        }
    }

    /** What the server last said a release from here would get, as the open screen renders it. */
    private static final class ReleasePlan {
        static ReleasePlan unknown() {
            return new ReleasePlan(false, null, 0d, 0L, 0d, 0d, 0d, 0d, 0d, new Row[0], 0, true);
        }

        static ReleasePlan refused(String why) {
            return new ReleasePlan(true, why, 0d, 0L, 0d, 0d, 0d, 0d, 0d, new Row[0], 0, true);
        }

        final boolean known;
        /** Why no release can be computed from here; {@code null} when one can. */
        final String refusal;
        final double altitudeKm;
        final long periodTicks;
        final double latitudeDeg;
        final double lowDeg;
        final double highDeg;
        final double boundsLowKm;
        final double boundsHighKm;
        final Row[] rows;
        final int overflow;
        /** Whether the manifest rows are the craft's hatches; false means the hull could not be surveyed. */
        final boolean manifestKnown;

        ReleasePlan(boolean known, String refusal, double altitudeKm, long periodTicks,
                    double latitudeDeg, double lowDeg, double highDeg, double boundsLowKm,
                    double boundsHighKm, Row[] rows, int overflow, boolean manifestKnown) {
            this.known = known;
            this.refusal = refusal;
            this.altitudeKm = altitudeKm;
            this.periodTicks = periodTicks;
            this.latitudeDeg = latitudeDeg;
            this.lowDeg = lowDeg;
            this.highDeg = highDeg;
            this.boundsLowKm = boundsLowKm;
            this.boundsHighKm = boundsHighKm;
            this.rows = rows;
            this.overflow = overflow;
            this.manifestKnown = manifestKnown;
        }

        void write(ByteBuf out) {
            out.writeBoolean(known);
            if (!known) {
                return;
            }
            out.writeBoolean(refusal != null);
            if (refusal != null) {
                new net.minecraft.network.PacketBuffer(out).writeString(refusal);
                return;
            }
            out.writeDouble(altitudeKm);
            out.writeLong(periodTicks);
            out.writeDouble(latitudeDeg);
            out.writeDouble(lowDeg);
            out.writeDouble(highDeg);
            out.writeDouble(boundsLowKm);
            out.writeDouble(boundsHighKm);
            out.writeByte(rows.length);
            net.minecraft.network.PacketBuffer strings = new net.minecraft.network.PacketBuffer(out);
            for (Row row : rows) {
                out.writeInt(row.hatch.getX());
                out.writeInt(row.hatch.getY());
                out.writeInt(row.hatch.getZ());
                strings.writeString(row.holds);
                out.writeByte(row.want.optimand().ordinal());
                if (row.want.preferredInclinationRad().isPresent()) {
                    out.writeBoolean(true);
                    out.writeDouble(row.want.preferredInclinationRad().getAsDouble());
                } else {
                    out.writeBoolean(false);
                }
            }
            out.writeInt(overflow);
            out.writeBoolean(manifestKnown);
        }

        static void readInto(ByteBuf in, NBTTagCompound nbt) {
            nbt.setBoolean("pKnown", in.readBoolean());
            if (!nbt.getBoolean("pKnown")) {
                return;
            }
            if (in.readBoolean()) {
                nbt.setString("pRefusal", new net.minecraft.network.PacketBuffer(in).readString(32767));
                return;
            }
            nbt.setDouble("pAlt", in.readDouble());
            nbt.setLong("pPer", in.readLong());
            nbt.setDouble("pLat", in.readDouble());
            nbt.setDouble("pLow", in.readDouble());
            nbt.setDouble("pHigh", in.readDouble());
            nbt.setDouble("pBLo", in.readDouble());
            nbt.setDouble("pBHi", in.readDouble());
            int count = in.readUnsignedByte();
            net.minecraft.network.PacketBuffer strings = new net.minecraft.network.PacketBuffer(in);
            net.minecraft.nbt.NBTTagList rowList = new net.minecraft.nbt.NBTTagList();
            for (int i = 0; i < count; i++) {
                NBTTagCompound row = new NBTTagCompound();
                row.setInteger("hx", in.readInt());
                row.setInteger("hy", in.readInt());
                row.setInteger("hz", in.readInt());
                row.setString("holds", strings.readString(32767));
                row.setInteger("wOpt", in.readUnsignedByte());
                boolean has = in.readBoolean();
                row.setBoolean("wHas", has);
                if (has) {
                    row.setDouble("wDeg", in.readDouble());
                }
                rowList.appendTag(row);
            }
            nbt.setTag("pRows", rowList);
            nbt.setInteger("pOver", in.readInt());
            nbt.setBoolean("pMan", in.readBoolean());
        }

        static ReleasePlan read(NBTTagCompound nbt) {
            if (!nbt.getBoolean("pKnown")) {
                return unknown();
            }
            if (nbt.hasKey("pRefusal")) {
                return refused(nbt.getString("pRefusal"));
            }
            net.minecraft.nbt.NBTTagList rowList = nbt.getTagList("pRows", 10);
            Row[] rows = new Row[rowList.tagCount()];
            for (int i = 0; i < rows.length; i++) {
                NBTTagCompound row = rowList.getCompoundTagAt(i);
                ReleaseWant want = row.getBoolean("wHas")
                        ? ReleaseWant.of(ReleaseWant.Optimand.values()[row.getInteger("wOpt")],
                                row.getDouble("wDeg"))
                        : ReleaseWant.of(ReleaseWant.Optimand.values()[row.getInteger("wOpt")]);
                rows[i] = new Row(new BlockPos(row.getInteger("hx"), row.getInteger("hy"),
                        row.getInteger("hz")), row.getString("holds"), want);
            }
            return new ReleasePlan(true, null, nbt.getDouble("pAlt"), nbt.getLong("pPer"),
                    nbt.getDouble("pLat"), nbt.getDouble("pLow"), nbt.getDouble("pHigh"),
                    nbt.getDouble("pBLo"), nbt.getDouble("pBHi"), rows, nbt.getInteger("pOver"),
                    nbt.getBoolean("pMan"));
        }

        static final class Row {
            final BlockPos hatch;
            final String holds;
            final ReleaseWant want;

            Row(BlockPos hatch, String holds, ReleaseWant want) {
                this.hatch = hatch;
                this.holds = holds;
                this.want = want;
            }
        }
    }

    @Override
    public String getModularInventoryName() {
        return StellurgyBlocks.blockAdvancedFlightComputer.getLocalizedName();
    }

    @Override
    public boolean canInteractWithContainer(EntityPlayer entity) {
        return MachineReach.reaches(entity, this);
    }

    // ---- Force controller ------------------------------------------------------------------
    //
    // This tile IS the ship's force controller. The physics mod collects a ship's controller tiles
    // when they are set into the world and calls onPhysicsTick on each one every physics step, ON
    // THE PHYSICS THREAD - the only place a force actually integrates into ship motion (a velocity
    // setpoint or a game-thread force are both overwritten by the solver, confirmed at runtime).
    //
    // Control law: the flight law says what motion it WANTS — a deadbeat toward the commanded world
    // velocity plus the gravity feed-forward, and an attitude hold — and the hull's own actuators
    // decide what it GETS: the wanted accelerations are handed to the control scheme, which delivers
    // them through this ship's clean recipes up to its authority in each signed direction. A craft
    // with nothing aboard that can push does not move under command; a heavy one accelerates slowly.
    // The command is this tile's own FlightCommand (the probe's, or its flight law's), published on the
    // game thread and read here ONCE per step, so a step flies one command whole.

    /** Below this commanded angular speed (rad/s) a RAW angular-velocity command counts as absent.
     *  Only the probe channel uses that command; the attitude-hold path below brakes residual spin. */
    private static final double AR_ANGULAR_CMD_EPSILON = 1.0e-4;
    /** Attitude-hold P gain: desired angular speed per radian of orientation error (1/s). */
    private static final double AR_ATTITUDE_GAIN = 2.0;
    /** Cap on the attitude-hold desired angular speed (rad/s). Also the ceiling on how fast the ship
     *  slews toward a large commanded change, so a hard flick of the mouse is a sweep, not a snap. Sits
     *  just above the fastest rate the pilot can command (5 deg/tick of roll = 1.75 rad/s), so a ship at
     *  full deflection tracks its attitude reference instead of forever lagging it. Two orders of
     *  magnitude below the physics mod's ~223 rad/s sanity freeze. */
    private static final double AR_MAX_ANGULAR_SPEED = 2.0;

    private int stellurgyFlightControllerPriority;

    /**
     * Set on the PHYSICS thread when the controller finds the craft resting on its support under an idle
     * command; taken on the game thread by {@link #update()}, which disarms the hold. Not persisted: the
     * hold it clears is.
     */
    private volatile boolean touchedDown = false;

    /**
     * Neither a velocity, nor a push, nor a turn is asked for — the hold's zero setpoint, or no
     * linear command under an attitude hold. Exactly zero: an idle hold publishes literal zeros,
     * and any input at all is a command. A push carries no velocity (a throttle, not a speed), so
     * idleness must ask the thrust too: velocity alone cannot tell a held throttle from hands off.
     */
    private static boolean isIdle(double[] vCmd, double[] thrustCmd, double[] wCmd) {
        return isZero(vCmd) && isZero(thrustCmd) && isZero(wCmd);
    }

    private static boolean isZero(double[] c) {
        return c == null || c.length < 3 || (c[0] == 0.0 && c[1] == 0.0 && c[2] == 0.0);
    }

    @Override
    public void onPhysicsTick(PhysicsObject physo, PhysicsCalculations calc, double dt) {
        if (dt <= 0.0) {
            return;
        }
        // This computer's own command, and nobody else's: a bring-up probe aimed at THIS tile while
        // one stands, otherwise what this tile's own server tick published. Each reference is read
        // ONCE, here; everything below flies that one object.
        //
        // Counted BEFORE the early-out below: the question this answers is whether the physics
        // thread reaches this computer at all, which is a different question from whether it had
        // anything to command.
        controllerTicks++;
        dev.stannismod.stellurgy.ship.control.FlightCommand flying = probeCommand;
        if (flying == null) {
            flying = flightCommand;
        }
        // Taken every step, so a support never carries over from a step this controller skipped.
        org.valkyrienskies.mod.common.collision.WorldPhysicsCollider.Support support =
                calc.getWorldCollision().takeSupportingContacts();
        if (flying == null || flying.asksNothing()) {
            return;
        }
        // Where this craft is, in its world's own blocks: the gravity it is asked about is the law
        // AT that position — in a cell the field is radial about the world's origin.
        net.minecraft.util.math.Vec3d shipAt = physo.getShipTransformationManager()
                .getCurrentPhysicsTransform().getShipPositionVec3d();
        double[] vCmd = flying.velocity();
        double[] thrustCmd = flying.thrust();
        double[] wCmd = flying.angularVelocity();
        double[] attCmd = flying.attitude();
        // A craft resting on something under an idle command is held up by it, not by its engines:
        // commanding a hover there spends propellant to push against the ground, or against the deck of
        // the ship it stands on. "Resting" is the collider's (Support#holdsAtRest): carried from below in
        // the last step, and moving relative to what carried it by no more than two steps of free fall.
        // Any command that asks for motion lifts it as before.
        // The flight law's own command only: a bring-up probe's is flown exactly as written.
        if (flying != probeCommand && support.count() > 0 && isIdle(vCmd, thrustCmd, wCmd) && support.holdsAtRest(
                calc.getLinearVelocity(), dev.stannismod.stellurgy.integration.vs.StellurgyWorldGravity.of(world, shipAt).length(),
                dt)) {
            touchedDown = true;
            return;
        }

        // Linear: deadbeat toward the commanded world velocity, PLUS a gravity feed-forward; force =
        // mass * accel (mass cancels, so the ship accelerates as commanded regardless of how heavy it
        // is). The solver runs applyGravity() before this controller in the same physics step and
        // reads the velocity BEFORE the controller's force is integrated, so it adds gravity*dt to the
        // ship's velocity every tick no matter what we command. A bare deadbeat therefore settles at
        // vCmd + gravity*dt - a ship told to hover sinks at a steady -g*dt (~0.16 blk/s at 9.8/60, the
        // -0.01/tick HUD residual). Feeding gravity forward cancels the velocity the solver is about
        // to add, so vCmd is truly held and a zero command is a real hover.
        // What the law WANTS, in the engine's units and the world frame. Nothing here is capped: the
        // cap is this hull's authority, applied per signed direction by the scheme below.
        ShipTransform physicsPose = physo.getShipTransformationManager().getCurrentPhysicsTransform();
        dev.stannismod.stellurgy.ship.control.ShipFlightModel model = flightModel;
        double[] wantLinear = null;
        if (vCmd != null && vCmd.length >= 3) {
            Vector3d v = calc.getLinearVelocity();
            double gx = 0.0, gy = 0.0, gz = 0.0;
            if (VSConfig.doGravity) {
                // THIS world's gravity, through the same function the solver uses. The feed-forward
                // cancels what the solver is about to add, so two answers would leave a craft told to
                // hover climbing or sinking by their difference - and on a low-gravity body that
                // difference is most of the field. Both ask at the craft's own position.
                Vector3dc g = dev.stannismod.stellurgy.integration.vs.StellurgyWorldGravity.of(world, shipAt);
                gx = g.x(); gy = g.y(); gz = g.z();
            }
            wantLinear = FreeFlightPhysics.shipControlAccel(vCmd[0], vCmd[1], vCmd[2],
                    v.x, v.y, v.z, dt, gx, gy, gz, Double.POSITIVE_INFINITY);
        }

        // Angular: a PD law. An attitude-hold target wins - read the ship's current orientation, turn
        // the shortest-arc error into a desired rate (P, capped), then deadbeat toward that rate. When
        // the error is already null the desired rate is ZERO and the deadbeat becomes -w/dt: it BRAKES
        // residual spin. That braking is the point. A rocket's attitude is kinematic state, so a
        // centred cursor freezes it; a ship is a rigid body carrying angular momentum, so a centred
        // cursor must actively stop it, or it keeps turning until something else bleeds the spin.
        //
        // An earlier revision disengaged inside a 0.03 rad dead-band, believing the brake tripped the
        // solver's "ship moving too fast" guard. It does not: that guard trips at |w|^2 > 50000
        // (|w| > ~223 rad/s), some 150x above AR_MAX_ANGULAR_SPEED, or on a non-finite velocity. The
        // real historical cause was a NaN torque from a scalar inertia, which the MOI tensor below
        // already fixed.
        Vector3d w = calc.getAngularVelocity();
        double[] angAccel = null;
        if (attCmd != null && attCmd.length >= 4) {
            Quaterniond current = physo.getShipTransform().rotationQuaternion(TransformType.SUBSPACE_TO_GLOBAL);
            Quaterniond target = new Quaterniond(attCmd[1], attCmd[2], attCmd[3], attCmd[0]); // JOML x,y,z,w
            Quaterniond err = new Quaterniond(target).mul(new Quaterniond(current).conjugate()).normalize();
            AxisAngle4d aa = new AxisAngle4d().set(err);
            double angle = aa.angle > Math.PI ? aa.angle - 2.0 * Math.PI : aa.angle; // shortest arc
            // At exact identity JOML answers a non-finite axis at angle 0. Everything downstream
            // multiplies that axis by quantities that are zero there (the P term, the stoppable
            // rate's angle), so its VALUE cannot matter - only its finiteness does, and a
            // non-finite axis would propagate NaN into the rate cap before the law ever sees it.
            if (!(Double.isFinite(aa.x) && Double.isFinite(aa.y) && Double.isFinite(aa.z))) {
                aa.x = 0.0; aa.y = 0.0; aa.z = 1.0;
            }
            // With an attitude target, an angular-velocity command is the rate that target is TURNING
            // at - the feed-forward, not an independent command.
            double ffX = 0.0, ffY = 0.0, ffZ = 0.0;
            if (wCmd != null && wCmd.length >= 3) {
                ffX = wCmd[0]; ffY = wCmd[1]; ffZ = wCmd[2];
            }
            // The slew rate is capped where this hull can still stop it: a craft that approaches its
            // target at a rate its authority cannot brake from overshoots, and on a weak hull the old
            // flat cap was exactly such a rate. sqrt(2·α·angle) is the fastest rate from which α stops
            // the turn in the angle left.
            // Never below the rate the target itself turns at, or the craft could not follow a pilot's
            // steady turn at all.
            double stoppable = Math.max(
                    stoppableRate(model, physicsPose, aa.x, aa.y, aa.z, Math.abs(angle)),
                    Math.sqrt(ffX * ffX + ffY * ffY + ffZ * ffZ));
            angAccel = FreeFlightPhysics.attitudeHoldAngAccel(aa.x, aa.y, aa.z, angle,
                    ffX, ffY, ffZ, w.x, w.y, w.z, dt,
                    AR_ATTITUDE_GAIN, Math.min(AR_MAX_ANGULAR_SPEED, stoppable), Double.POSITIVE_INFINITY);
        } else if (wCmd != null && wCmd.length >= 3
                && (wCmd[0] * wCmd[0] + wCmd[1] * wCmd[1] + wCmd[2] * wCmd[2])
                        > AR_ANGULAR_CMD_EPSILON * AR_ANGULAR_CMD_EPSILON) {
            // Raw rate command (probe channel only): deadbeat toward it, no attitude reference.
            angAccel = new double[]{(wCmd[0] - w.x) / dt, (wCmd[1] - w.y) / dt, (wCmd[2] - w.z) / dt};
        }

        // What the hull GETS: the wanted accelerations, in SI and the ship's own frame, allocated over
        // this ship's working actuators; the resulting wrench, back in the world frame and the
        // engine's units, is what is applied. The scheme reports when it delivered less than asked.
        Vector3d force = new Vector3d();
        Vector3d torque = new Vector3d();
        boolean asked = wantLinear != null || thrustCmd != null || angAccel != null;
        boolean saturated = asked && model == null;
        if (asked && model != null) {
            double k = dev.stannismod.stellurgy.integration.vs.PhysicsUnits.ACCELERATION;
            Vector3d a = wantLinear == null ? new Vector3d()
                    : new Vector3d(wantLinear[0], wantLinear[1], wantLinear[2]).div(k);
            Vector3d alpha = angAccel == null ? new Vector3d()
                    : new Vector3d(angAccel[0], angAccel[1], angAccel[2]).div(k);
            physicsPose.transformDirection(a, TransformType.GLOBAL_TO_SUBSPACE);
            if (thrustCmd != null) {
                // Already in the ship's own frame and in SI: what the hull can hold in the held directions.
                a.add(dev.stannismod.stellurgy.ship.control.ShipThrust.wanted(thrustCmd, model.readout(0.0D),
                        dev.stannismod.stellurgy.ship.control.ControlFrame.HELM));
            }
            physicsPose.transformDirection(alpha, TransformType.GLOBAL_TO_SUBSPACE);
            // The SI seconds of this step: the clock the force is integrated over, so the mass booked is
            // the mass the delivered impulse carried (C10 STAT-24). No engine has a boost regime yet, so
            // the ship-wide boost switch is not built and the step runs on cruise columns.
            double seconds = dt * dev.stannismod.stellurgy.integration.vs.PhysicsUnits.SECONDS;
            dev.stannismod.stellurgy.ship.control.ActuatorCommand command = scheme.allocate(model.live(), a,
                    alpha, momentum, seconds, dev.stannismod.stellurgy.ship.control.StepConditions.of(
                            propellantLedger.budget(), ambientPascals, false));
            propellantLedger.book(command.ejectedKg());
            force.set(command.force()).mul(k);
            torque.set(command.torque()).mul(k);
            physicsPose.transformDirection(force, TransformType.SUBSPACE_TO_GLOBAL);
            physicsPose.transformDirection(torque, TransformType.SUBSPACE_TO_GLOBAL);
            saturated = command.isSaturated();
        }
        lastSaturated = saturated;

        calc.addForceAndTorque(force, torque);
    }

    /**
     * The fastest rate, in the engine's rad/s, from which this hull's authority about {@code axis}
     * (a world-frame unit vector) still stops a turn within {@code angle} radians. Unbounded when
     * there is no model to ask — the old cap then stands alone — and zero when the hull has no
     * authority about any component of that axis.
     */
    private static double stoppableRate(dev.stannismod.stellurgy.ship.control.ShipFlightModel model,
                                        ShipTransform pose, double ax, double ay, double az, double angle) {
        if (model == null) {
            return Double.POSITIVE_INFINITY;
        }
        Vector3d axis = new Vector3d(ax, ay, az);
        pose.transformDirection(axis, TransformType.GLOBAL_TO_SUBSPACE);
        dev.stannismod.stellurgy.ship.control.ShipCapability live = model.live();
        double alpha = Double.POSITIVE_INFINITY;
        for (dev.stannismod.stellurgy.ship.control.ControlAxis c
                : dev.stannismod.stellurgy.ship.control.ControlAxis.values()) {
            if (!c.isRotation()) {
                continue;
            }
            double part = axis.dot(live.frame().axis(c));
            if (Math.abs(part) < 1.0e-6) {
                continue;
            }
            double authority = live.authority(
                    dev.stannismod.stellurgy.ship.control.ControlDirection.of(c, part > 0.0),
                    dev.stannismod.stellurgy.ship.control.Endurance.BURST);
            alpha = Math.min(alpha, authority / Math.abs(part));
        }
        if (Double.isInfinite(alpha)) {
            return Double.POSITIVE_INFINITY;
        }
        return Math.sqrt(2.0 * alpha * dev.stannismod.stellurgy.integration.vs.PhysicsUnits.ACCELERATION * angle);
    }

    @Override
    public BlockPos getNodePos() {
        return getPos();
    }

    @Override
    public int getPriority() {
        return stellurgyFlightControllerPriority;
    }

    @Override
    public void setPriority(int priority) {
        this.stellurgyFlightControllerPriority = priority;
    }
}
