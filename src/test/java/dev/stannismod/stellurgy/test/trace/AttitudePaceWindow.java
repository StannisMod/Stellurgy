package dev.stannismod.stellurgy.test.trace;

import net.minecraft.entity.player.EntityPlayer;
import net.minecraft.world.World;

import java.util.List;
import java.util.UUID;

/**
 * One record per PHYSICS STEP and one per GAME TICK of a single watched craft, each stamped with the
 * wall clock and the physics step count — and, per step, the causal chain that produced that step's
 * attitude: the wrench each force application handed the solver, the velocity those forces left
 * before the collision phase, the contacts the collision phase found and solved, and the attitude the
 * integration published; per game tick, the place of every player in the world.
 *
 * <h2>The questions this window exists to answer</h2>
 *
 * <p><b>The pace question.</b> The physics loop runs on its own thread at its own wall-clock rate,
 * while a test window counts game ticks; a spinning craft's attitude drifts by however many physics
 * steps fit before the tick the reader reads. Carrying the step count and the wall clock on every
 * record makes the two candidate paces distinguishable: if the attitude at tick N tracks the elapsed
 * wall-clock across runs, the drift is wall-clock-paced; if it tracks N itself, it is tick-paced.</p>
 *
 * <p><b>The source question.</b> An attitude that diverges can be driven by a controller's wrench, by
 * a contact the collision solver answered, or by a velocity written past both — and no attitude-only
 * record can tell them apart. The chain closes that: a wrench record names its caller and carries its
 * vector; the pre-step velocity record holds what the forces left before the collision phase; the
 * step record holds the velocity after it; the contact summary holds what the solver saw. A reader
 * asking "what changed at step N" reads, for that one step, whether a new wrench appeared, whether
 * the velocity moved between the two records with no wrench to move it, or whether the contacts
 * changed — three answers for three different sources, and the step count joins them all.</p>
 *
 * <h2>What a sample is and when it is taken</h2>
 *
 * <p>A physics step of the watched ship runs its force phase, then its collision phase, then its
 * integration. The window takes: a wrench record at every force application inside the step; a
 * pre-step record at the end of the force phase (the velocity the forces left, the transform-pin flag
 * as it stood); a contact record at the end of the step (how many contacts the collision phase
 * handled, how many touched, the deepest one's depth and axis, the solved island's size); and the
 * step record after the integration (the up axis and the velocity the collision phase left). The
 * {@code steps} field on a wrench or pre-step record is the count of steps COMPLETED before this step
 * began; on a contact or step record, the count including this step. A tick sample is the window's
 * step count and last up axis at the END phase of the world tick, with the wall clock; the tick itself
 * is the record's envelope. The player records name every player in the world at that tick with
 * position, motion and ground state.</p>
 *
 * <h2>Threads</h2>
 *
 * <p>The physics thread writes the step-side records (a ship's collision search may run on the
 * physics pool, still within that ship's step), the server thread writes the tick and player records,
 * so every field is read and written under the window's own monitor. Both feeds ask the side's window
 * registry for the windows watching that world, which is a live list safe to read from either
 * thread.</p>
 *
 * <p>Test source set: absent from a released jar.</p>
 */
public final class AttitudePaceWindow implements TraceWindow {

    private final int dim;
    private final UUID shipUuid;
    private int handle;
    /** Physics steps of the watched ship since the window opened; the physics thread's to increment. */
    private long steps;
    private double lastUpX = Double.NaN;
    private double lastUpY = Double.NaN;
    private double lastUpZ = Double.NaN;
    /** Contacts the current step's collision phase has handled so far; reset at the force phase's end. */
    private int stepContacts;
    /** Of those, the ones whose depth says the hull has reached the terrain (depth &ge; 0). */
    private int stepTouching;
    private double stepMaxDepth;
    private double stepAxisX;
    private double stepAxisY;
    private double stepAxisZ;
    /** The solved island's size for the current step; negative until a settle runs. */
    private int stepIsland = -1;

    private AttitudePaceWindow(int dim, UUID shipUuid) {
        this.dim = dim;
        this.shipUuid = shipUuid;
    }

    /**
     * Watch the ship named by {@code shipUuid} in {@code dim}: a record per physics step of that
     * ship and per END-phase world tick of that dimension, from now until {@link #close}.
     */
    public static int open(int dim, String shipUuid) {
        AttitudePaceWindow window = new AttitudePaceWindow(dim, UUID.fromString(shipUuid));
        synchronized (window) {
            window.handle = SideTrace.here().open(window);
            return window.handle;
        }
    }

    /** Stop watching. The per-sample records were already written; this only releases the handle. */
    public static int close(int handle) {
        SideTrace.here().close(handle, AttitudePaceWindow.class);
        return handle;
    }

    /**
     * The force phase of a step of the watched ship ended: {@code wx..vz} is the velocity the step's
     * forces left (water forces and the collision phase come after this), {@code pinned} whether the
     * step will reset its transform to the game tick's. Called from the physics thread; resets the
     * contact accumulators for the step about to collide.
     */
    public static void preCol(World world, UUID ship, double wx, double wy, double wz,
                              double vx, double vy, double vz, boolean pinned) {
        for (AttitudePaceWindow w : SideTrace.of(world).windows(AttitudePaceWindow.class)) {
            if (w.dim == world.provider.getDimension() && w.shipUuid.equals(ship)) {
                w.pre(wx, wy, wz, vx, vy, vz, pinned);
            }
        }
    }

    /**
     * A wrench handed the solver for the watched ship — a controller's or the water task's, in the
     * world frame, in the units the solver integrates — with the caller frames that name who applied
     * it. Called from the physics thread.
     */
    public static void forceApplied(World world, UUID ship, double fx, double fy, double fz,
                                    double tx, double ty, double tz, String caller) {
        for (AttitudePaceWindow w : SideTrace.of(world).windows(AttitudePaceWindow.class)) {
            if (w.dim == world.provider.getDimension() && w.shipUuid.equals(ship)) {
                w.force(fx, fy, fz, tx, ty, tz, caller);
            }
        }
    }

    /**
     * A force at a point handed the solver for the watched ship — gravity and any force-providing
     * block — the point offset from the ship's center of mass in the world frame, with the caller
     * frames. Called from the physics thread.
     */
    public static void pointForce(World world, UUID ship, double px, double py, double pz,
                                  double fx, double fy, double fz, String caller) {
        for (AttitudePaceWindow w : SideTrace.of(world).windows(AttitudePaceWindow.class)) {
            if (w.dim == world.provider.getDimension() && w.shipUuid.equals(ship)) {
                w.point(px, py, pz, fx, fy, fz, caller);
            }
        }
    }

    /**
     * One contact the collision phase is handling for the watched ship: {@code depth} how far the
     * contact's point sits into the terrain (negative: a gap the hull could still close), {@code
     * ax..az} the contact axis. Accumulated into the step's contact summary; called from the physics
     * thread or its pool.
     */
    public static void contact(World world, UUID ship, double depth, double ax, double ay, double az) {
        for (AttitudePaceWindow w : SideTrace.of(world).windows(AttitudePaceWindow.class)) {
            if (w.dim == world.provider.getDimension() && w.shipUuid.equals(ship)) {
                w.contact(depth, ax, ay, az);
            }
        }
    }

    /**
     * The collision phase's island solve for the watched ship completed, holding {@code island}
     * contacts. Accumulated into the step's contact summary; called from the physics thread.
     */
    public static void settled(World world, UUID ship, int island) {
        for (AttitudePaceWindow w : SideTrace.of(world).windows(AttitudePaceWindow.class)) {
            if (w.dim == world.provider.getDimension() && w.shipUuid.equals(ship)) {
                w.settled(island);
            }
        }
    }

    /**
     * One physics step of the watched ship completed, its rotation integrated — called from the
     * physics thread by the physics-seam mixin. {@code upX..upZ} is the craft's up axis in world
     * coordinates, computed from the same quaternion the attitude oracle reads from the transform;
     * {@code wx..wz} is the velocity the collision phase left.
     */
    public static void physicsStep(World world, UUID ship, double upX, double upY, double upZ,
                                   double wx, double wy, double wz) {
        for (AttitudePaceWindow w : SideTrace.of(world).windows(AttitudePaceWindow.class)) {
            if (w.dim == world.provider.getDimension() && w.shipUuid.equals(ship)) {
                w.sample(upX, upY, upZ, wx, wy, wz);
            }
        }
    }

    /** One END-phase world tick of the window's dimension — called from the server thread by the
     *  game-tick mixin. */
    public static void worldTick(World world) {
        List<AttitudePaceWindow> open = SideTrace.of(world).windows(AttitudePaceWindow.class);
        int dim = world.provider.getDimension();
        for (int i = 0; i < open.size(); i++) {
            AttitudePaceWindow w = open.get(i);
            if (w.dim == dim) {
                w.tick(world);
            }
        }
    }

    private synchronized void pre(double wx, double wy, double wz,
                                  double vx, double vy, double vz, boolean pinned) {
        stepContacts = 0;
        stepTouching = 0;
        stepMaxDepth = Double.NaN;
        stepAxisX = Double.NaN;
        stepAxisY = Double.NaN;
        stepAxisZ = Double.NaN;
        stepIsland = -1;
        TestTrace.recordServer("attitude_pace_pre", "\"handle\":" + handle
                + ",\"wallNs\":" + System.nanoTime()
                + ",\"steps\":" + steps
                + ",\"wx\":" + num(wx) + ",\"wy\":" + num(wy) + ",\"wz\":" + num(wz)
                + ",\"vx\":" + num(vx) + ",\"vy\":" + num(vy) + ",\"vz\":" + num(vz)
                + ",\"pinned\":" + pinned);
    }

    private synchronized void force(double fx, double fy, double fz,
                                    double tx, double ty, double tz, String caller) {
        TestTrace.recordServer("attitude_pace_force", "\"handle\":" + handle
                + ",\"wallNs\":" + System.nanoTime()
                + ",\"steps\":" + steps
                + ",\"fx\":" + num(fx) + ",\"fy\":" + num(fy) + ",\"fz\":" + num(fz)
                + ",\"tx\":" + num(tx) + ",\"ty\":" + num(ty) + ",\"tz\":" + num(tz)
                + ",\"caller\":\"" + caller + "\"");
    }

    private synchronized void point(double px, double py, double pz,
                                    double fx, double fy, double fz, String caller) {
        TestTrace.recordServer("attitude_pace_pointforce", "\"handle\":" + handle
                + ",\"wallNs\":" + System.nanoTime()
                + ",\"steps\":" + steps
                + ",\"px\":" + num(px) + ",\"py\":" + num(py) + ",\"pz\":" + num(pz)
                + ",\"fx\":" + num(fx) + ",\"fy\":" + num(fy) + ",\"fz\":" + num(fz)
                + ",\"caller\":\"" + caller + "\"");
    }

    private synchronized void contact(double depth, double ax, double ay, double az) {
        stepContacts++;
        if (depth >= 0.0D) {
            stepTouching++;
        }
        if (!(depth <= stepMaxDepth) || Double.isNaN(stepMaxDepth)) {
            stepMaxDepth = depth;
            stepAxisX = ax;
            stepAxisY = ay;
            stepAxisZ = az;
        }
    }

    private synchronized void settled(int island) {
        stepIsland = island;
    }

    private synchronized void sample(double upX, double upY, double upZ,
                                     double wx, double wy, double wz) {
        steps++;
        lastUpX = upX;
        lastUpY = upY;
        lastUpZ = upZ;
        TestTrace.recordServer("attitude_pace_step", "\"handle\":" + handle
                + ",\"wallNs\":" + System.nanoTime()
                + ",\"steps\":" + steps
                + ",\"upX\":" + num(upX) + ",\"upY\":" + num(upY) + ",\"upZ\":" + num(upZ)
                + ",\"wx\":" + num(wx) + ",\"wy\":" + num(wy) + ",\"wz\":" + num(wz));
        TestTrace.recordServer("attitude_pace_contact", "\"handle\":" + handle
                + ",\"wallNs\":" + System.nanoTime()
                + ",\"steps\":" + steps
                + ",\"count\":" + stepContacts
                + ",\"touching\":" + stepTouching
                + ",\"maxDepth\":" + num(stepMaxDepth)
                + ",\"ax\":" + num(stepAxisX) + ",\"ay\":" + num(stepAxisY) + ",\"az\":" + num(stepAxisZ)
                + ",\"island\":" + stepIsland);
    }

    private synchronized void tick(World world) {
        TestTrace.recordServer("attitude_pace_tick", "\"handle\":" + handle
                + ",\"wallNs\":" + System.nanoTime()
                + ",\"steps\":" + steps
                + ",\"upY\":" + num(lastUpY));
        for (EntityPlayer player : world.playerEntities) {
            TestTrace.recordServer("attitude_pace_player", "\"handle\":" + handle
                    + ",\"wallNs\":" + System.nanoTime()
                    + ",\"steps\":" + steps
                    + ",\"name\":\"" + player.getName().replace("\\", "\\\\").replace("\"", "\\\"") + "\""
                    + ",\"px\":" + num(player.posX) + ",\"py\":" + num(player.posY) + ",\"pz\":" + num(player.posZ)
                    + ",\"mx\":" + num(player.motionX) + ",\"my\":" + num(player.motionY) + ",\"mz\":" + num(player.motionZ)
                    + ",\"ground\":" + player.onGround);
        }
    }

    /** A double as the shortest text that reads back as the same double; a non-finite value has no
     *  JSON number and is written as null, which a reader must be able to tell from a measured zero. */
    private static String num(double v) {
        return Double.isNaN(v) || Double.isInfinite(v) ? "null" : Double.toString(v);
    }
}
