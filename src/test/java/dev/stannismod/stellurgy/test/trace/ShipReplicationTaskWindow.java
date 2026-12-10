package dev.stannismod.stellurgy.test.trace;

import dev.stannismod.stellurgy.test.mixin.ShipIndexPacketView;
import dev.stannismod.stellurgy.test.mixin.ShipPosePacketView;
import java.lang.ref.WeakReference;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.Arrays;
import net.minecraft.client.Minecraft;
import net.minecraft.client.network.NetHandlerPlayClient;
import net.minecraft.world.World;
import net.minecraftforge.fml.common.network.simpleimpl.MessageContext;
import org.valkyrienskies.mod.common.network.ShipIndexDataMessage;
import org.valkyrienskies.mod.common.network.ShipTransformUpdateMessage;
import org.valkyrienskies.mod.common.ships.QueryableShipData;
import org.valkyrienskies.mod.common.ships.ship_world.PhysicsObject;
import org.valkyrienskies.mod.common.ships.interpolation.ITransformInterpolator;
import org.valkyrienskies.mod.common.util.ValkyrienUtils;
import org.joml.Vector3dc;

/**
 * Holds actual decoded replication jobs for one named ship's receiving connection and dimension.
 * The bridge arms/releases flags; the original job runs from a client tick or loadWorld return.
 * The window does not substitute a handler, alter its message, or write the registry/queues.
 * Close discards an unfinished input batch, so failed arrangements cannot leak into another test.
 */
public final class ShipReplicationTaskWindow implements TraceWindow {
    /** A constant: one percent of the smallest calibration input component, in blocks/second. */
    private static final double LINEAR_SIGNAL_BLOCKS_PER_SECOND = 0.01;
    /** A constant: one percent of the smallest commanded angular component, in radians/second. */
    private static final double ANGULAR_SIGNAL_RADIANS_PER_SECOND = 0.001;
    private enum Kind { INDEX, LINEAR_POSE, ANGULAR_POSE }
    private final Kind kind;
    private final UUID ship;
    private final NetHandlerPlayClient connection;
    private final WeakReference<World> sourceWorld;
    private final int dimension;
    private final List<Runnable> pending = new ArrayList<>();
    private int handle;
    private boolean captured;
    private boolean releaseAtTick;
    private boolean releaseAtUnload;
    private boolean completed;
    private boolean executing;
    private int expectedEntries;
    private int expectedLoads;
    private int expectedUnloads;
    private int registryWrites;
    private int loads;
    private int unloads;
    private double[] expectedMotion;
    private long expectedPoseTick;
    private boolean unloadReported;
    private boolean currentPoseReported;
    private boolean calibrated;
    private boolean calibrating;
    private int calibrationPoseCalls;
    private int poseCalls;
    private int expectedPoseCalls;
    private WeakReference<PhysicsObject> calibrationBody;
    private double[] calibratedMotion;

    private ShipReplicationTaskWindow(Kind kind, UUID ship, World world, NetHandlerPlayClient connection) {
        this.kind = kind;
        this.ship = ship;
        this.sourceWorld = new WeakReference<>(world);
        this.connection = connection;
        this.dimension = world.provider.getDimension();
    }

    /** UUID as four unsigned bit patterns, carried by the integer-only client arming bridge. */
    public static int openIndex(int a, int b, int c, int d) {
        return open(Kind.INDEX, a, b, c, d);
    }

    public static int openLinearPose(int a, int b, int c, int d) {
        return open(Kind.LINEAR_POSE, a, b, c, d);
    }

    public static int openAngularPose(int a, int b, int c, int d) {
        return open(Kind.ANGULAR_POSE, a, b, c, d);
    }

    private static int open(Kind kind, int a, int b, int c, int d) {
        Minecraft minecraft = Minecraft.getMinecraft();
        if (minecraft.world == null || minecraft.getConnection() == null) {
            throw new IllegalStateException("an index window needs a current world and connection");
        }
        UUID ship = new UUID(((long) a << 32) | (b & 0xffffffffL), ((long) c << 32) | (d & 0xffffffffL));
        ShipReplicationTaskWindow window = new ShipReplicationTaskWindow(kind, ship, minecraft.world, minecraft.getConnection());
        window.handle = SideTrace.client().open(window);
        return window.handle;
    }

    public static void release(int handle) {
        SideTrace.client().window(handle, ShipReplicationTaskWindow.class).releaseAtTick = true;
    }

    public static void releaseOnWorldUnload(int handle) {
        SideTrace.client().window(handle, ShipReplicationTaskWindow.class).releaseAtUnload = true;
    }

    public static void close(int handle) {
        SideTrace.client().close(handle, ShipReplicationTaskWindow.class).pending.clear();
    }

    public static void receivedIndex(Runnable original, ShipIndexDataMessage message, MessageContext context) {
        ShipIndexPacketView packet = (ShipIndexPacketView) message;
        for (ShipReplicationTaskWindow window : SideTrace.client().windows(ShipReplicationTaskWindow.class)) {
            if (window.kind != Kind.INDEX || window.completed || context.getClientHandler() != window.connection
                    || packet.stellurgyTest$dimension() != window.dimension) continue;
            if (!window.captured && packet.stellurgyTest$index().stream()
                    .noneMatch(data -> window.ship.equals(data.getUuid()))) continue;
            window.pending.add(original);
            window.expectedEntries += packet.stellurgyTest$index().size();
            window.expectedLoads += packet.stellurgyTest$loads().stream().filter(window.ship::equals).count();
            window.expectedUnloads += packet.stellurgyTest$unloads().stream().filter(window.ship::equals).count();
            TestTrace.recordHere("ship_index_task_buffered", "\"handle\":" + window.handle
                    + ",\"ship\":\"" + window.ship + "\",\"load\":" + packet.stellurgyTest$loads().contains(window.ship)
                    + ",\"unload\":" + packet.stellurgyTest$unloads().contains(window.ship));
            if (!window.captured) {
                window.captured = true;
                TestTrace.instrumentHere("ship_index_task_window");
                TestTrace.recordHere("ship_index_task_held", "\"handle\":" + window.handle
                        + ",\"ship\":\"" + window.ship + "\",\"dimension\":" + window.dimension
                        + ",\"entries\":" + packet.stellurgyTest$index().size());
            }
            return;
        }
        original.run();
    }

    public static void clientTick() {
        for (ShipReplicationTaskWindow window : SideTrace.client().windows(ShipReplicationTaskWindow.class)) {
            if (window.releaseAtTick && !window.completed && window.captured) window.drain();
        }
    }

    public static void worldUnloaded() {
        for (ShipReplicationTaskWindow window : SideTrace.client().windows(ShipReplicationTaskWindow.class)) {
            if (!window.unloadReported && window.captured && !window.completed) {
                window.unloadReported = true;
                TestTrace.recordHere("ship_replication_world_unloaded", "\"handle\":" + window.handle
                        + ",\"ship\":\"" + window.ship + "\",\"worldAbsent\":" + (Minecraft.getMinecraft().world == null));
            }
            if (window.releaseAtUnload && !window.completed && window.captured) window.drain();
        }
    }

    public static void registryApplied(World world) {
        for (ShipReplicationTaskWindow window : SideTrace.client().windows(ShipReplicationTaskWindow.class)) {
            if (window.executing && world.isRemote) window.registryWrites++;
        }
    }

    public static void queued(UUID ship, boolean load) {
        for (ShipReplicationTaskWindow window : SideTrace.client().windows(ShipReplicationTaskWindow.class)) {
            if (!window.executing || !window.ship.equals(ship)) continue;
            if (load) window.loads++; else window.unloads++;
        }
    }

    private void drain() {
        completed = true;
        Minecraft minecraft = Minecraft.getMinecraft();
        World world = minecraft.world;
        boolean registeredBefore = world != null && QueryableShipData.get(world).getShip(ship).isPresent();
        PhysicsObject beforeBody = physicalBody(world);
        double[] beforeMotion = motion(beforeBody);
        int errors = 0;
        String error = "";
        executing = true;
        try {
            for (Runnable original : pending) {
                try {
                    original.run();
                } catch (RuntimeException failed) {
                    // Minecraft's scheduled FutureTask normally captures this exception too. Here the
                    // explicit error verdict observes it without turning a baseline into a game crash.
                    errors++;
                    error = failed.getClass().getName();
                }
            }
        } finally {
            executing = false;
            int jobs = pending.size();
            pending.clear();
            boolean registeredAfter = world != null && QueryableShipData.get(world).getShip(ship).isPresent();
            TestTrace.instrumentHere("ship_index_task_window");
            PhysicsObject afterBody = physicalBody(world);
            TestTrace.recordHere(kind == Kind.INDEX ? "ship_index_tasks_completed" : "ship_pose_tasks_completed", "\"handle\":" + handle
                    + ",\"ship\":\"" + ship + "\",\"jobs\":" + jobs
                    + ",\"worldPresent\":" + (world != null)
                    + ",\"sourceDimension\":" + dimension
                    + ",\"dimension\":" + (world == null ? "null" : world.provider.getDimension())
                    + ",\"sameWorld\":" + (world != null && world == sourceWorld.get())
                    + ",\"sameConnection\":" + (minecraft.getConnection() == connection)
                    + ",\"expectedEntries\":" + expectedEntries + ",\"expectedLoads\":" + expectedLoads
                    + ",\"expectedUnloads\":" + expectedUnloads + ",\"registryWrites\":" + registryWrites
                    + ",\"loads\":" + loads + ",\"unloads\":" + unloads
                    + ",\"registeredBefore\":" + registeredBefore + ",\"registeredAfter\":" + registeredAfter
                    + ",\"samePhysicsBody\":" + (beforeBody != null && beforeBody == afterBody)
                    + ",\"sameAsCalibrationBody\":" + (beforeBody != null && calibrationBody != null && beforeBody == calibrationBody.get())
                    + ",\"poseCalls\":" + poseCalls + ",\"expectedPoseCalls\":" + expectedPoseCalls
                    + ",\"expectedMotion\":" + array(expectedMotion)
                    + ",\"beforeMotion\":" + array(beforeMotion) + ",\"afterMotion\":" + array(motion(afterBody))
                    + ",\"expectedPoseTick\":" + expectedPoseTick
                    + ",\"errors\":" + errors + ",\"error\":\"" + TestTrace.json(error) + "\"");
        }
    }

    public static void receivedPose(Runnable original, ShipTransformUpdateMessage message, MessageContext context) {
        ShipPosePacketView packet = (ShipPosePacketView) message;
        for (ShipReplicationTaskWindow window : SideTrace.client().windows(ShipReplicationTaskWindow.class)) {
            if (window.kind == Kind.INDEX || window.completed || context.getClientHandler() != window.connection
                    || message.getDimensionID() != window.dimension) continue;
            ShipTransformUpdateMessage.ShipPoseAndMotion pose = packet.stellurgyTest$poses().get(window.ship);
            if (!window.captured && (pose == null || !window.allComparedAxesMoving(values(pose)))) continue;
            if (!window.calibrated) {
                window.calibrated = true;
                window.calibrating = true;
                try {
                    original.run();
                } finally {
                    window.calibrating = false;
                }
                PhysicsObject body = window.physicalBody(Minecraft.getMinecraft().world);
                window.calibrationBody = new WeakReference<>(body);
                window.calibratedMotion = values(pose);
                TestTrace.recordHere("ship_pose_calibrated", "\"handle\":" + window.handle
                        + ",\"ship\":\"" + window.ship + "\",\"poseCalls\":" + window.calibrationPoseCalls
                        + ",\"expectedMotion\":" + array(values(pose)) + ",\"actualMotion\":" + array(motion(body)));
                return;
            }
            window.pending.add(original);
            window.expectedEntries += packet.stellurgyTest$poses().size();
            if (pose != null) {
                window.expectedPoseCalls++;
                window.expectedMotion = values(pose);
                window.expectedPoseTick = message.getServerTick();
                if (window.allComparedAxesDiffer(window.expectedMotion, window.calibratedMotion)) {
                    TestTrace.recordHere("ship_pose_input_changed", "\"handle\":" + window.handle
                            + ",\"ship\":\"" + window.ship + "\",\"expectedMotion\":" + array(window.expectedMotion));
                }
            }
            if (!window.captured) {
                window.captured = true;
                TestTrace.instrumentHere("ship_pose_task_window");
                TestTrace.recordHere("ship_pose_task_held", "\"handle\":" + window.handle
                        + ",\"ship\":\"" + window.ship + "\",\"dimension\":" + window.dimension
                        + ",\"expectedMotion\":" + array(window.expectedMotion));
            }
            return;
        }
        original.run();
        for (ShipReplicationTaskWindow window : SideTrace.client().windows(ShipReplicationTaskWindow.class)) {
            if (window.kind == Kind.INDEX || window.completed || !window.captured || window.currentPoseReported
                    || context.getClientHandler() == window.connection
                    || context.getClientHandler() != Minecraft.getMinecraft().getConnection()
                    || message.getDimensionID() != window.dimension) continue;
            ShipTransformUpdateMessage.ShipPoseAndMotion pose = packet.stellurgyTest$poses().get(window.ship);
            double[] current = motion(window.physicalBody(Minecraft.getMinecraft().world));
            if (pose == null || current == null || !window.allComparedAxesDiffer(current, window.expectedMotion)) continue;
            window.currentPoseReported = true;
            TestTrace.recordHere("ship_pose_current_delivered", "\"handle\":" + window.handle
                    + ",\"ship\":\"" + window.ship + "\",\"expectedMotion\":" + array(values(pose))
                    + ",\"actualMotion\":" + array(current) + ",\"serverTick\":" + message.getServerTick());
        }
    }

    public static void poseDelivered(ITransformInterpolator receiver) {
        for (ShipReplicationTaskWindow window : SideTrace.client().windows(ShipReplicationTaskWindow.class)) {
            if (window.kind == Kind.INDEX || (!window.calibrating && !window.executing)) continue;
            PhysicsObject body = window.physicalBody(Minecraft.getMinecraft().world);
            if (body == null || body.getTransformInterpolator() != receiver) continue;
            if (window.calibrating) window.calibrationPoseCalls++;
            if (window.executing) window.poseCalls++;
        }
    }

    private boolean allComparedAxesMoving(double[] motion) {
        int first = kind == Kind.LINEAR_POSE ? 0 : 3;
        double minimumSignal = kind == Kind.LINEAR_POSE ? LINEAR_SIGNAL_BLOCKS_PER_SECOND : ANGULAR_SIGNAL_RADIANS_PER_SECOND;
        return Math.abs(motion[first]) > minimumSignal && Math.abs(motion[first + 1]) > minimumSignal
                && Math.abs(motion[first + 2]) > minimumSignal;
    }

    private boolean allComparedAxesDiffer(double[] current, double[] old) {
        int first = kind == Kind.LINEAR_POSE ? 0 : 3;
        double minimumSignal = kind == Kind.LINEAR_POSE ? LINEAR_SIGNAL_BLOCKS_PER_SECOND : ANGULAR_SIGNAL_RADIANS_PER_SECOND;
        return Math.abs(current[first] - old[first]) > minimumSignal
                && Math.abs(current[first + 1] - old[first + 1]) > minimumSignal
                && Math.abs(current[first + 2] - old[first + 2]) > minimumSignal;
    }

    private PhysicsObject physicalBody(World world) {
        return world == null ? null : ValkyrienUtils.getPhysObjWorld(world).getPhysObjectFromUUID(ship);
    }

    private static double[] motion(PhysicsObject body) {
        if (body == null) return null;
        Vector3dc linear = body.getShipData().getPhysicsData().getLinearVelocity();
        Vector3dc angular = body.getShipData().getPhysicsData().getAngularVelocity();
        return new double[]{linear.x(), linear.y(), linear.z(), angular.x(), angular.y(), angular.z()};
    }

    private static double[] values(ShipTransformUpdateMessage.ShipPoseAndMotion pose) {
        return new double[]{pose.linearX, pose.linearY, pose.linearZ, pose.angularX, pose.angularY, pose.angularZ};
    }

    private static String array(double[] values) {
        return values == null ? "null" : Arrays.toString(values);
    }
}
