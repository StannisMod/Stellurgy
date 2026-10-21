package dev.stannismod.stellurgy.test.trace;

import net.minecraft.world.World;
import org.valkyrienskies.mod.common.ships.ship_world.PhysicsObject;

import java.util.Arrays;
import java.util.List;

/**
 * What the physics mod's world collider SPENT on one ship, step by step, between a test's {@code open} and
 * its {@code close}: how many contacts it found and how many it handed to the contact solve, and the wall
 * time of the collider's sequential phases on the physics thread.
 *
 * <h2>Which ship</h2>
 *
 * <p>Opened on a flight computer's SUBSPACE address; the window binds to the first ship whose own block set
 * holds that address, and from then on counts only that ship. A step the collider runs for any other ship
 * is not counted.</p>
 *
 * <h2>What a step is, and what each number covers</h2>
 *
 * <p>A step closes when the collider's {@code resolveContacts} returns for the bound ship — the last thing
 * the collider does for it in a physics step. Per step:</p>
 * <ul>
 *   <li>{@code found} — calls of the collider's {@code handleCollision}: every contact the narrowphase
 *       produced, before anything merges them;</li>
 *   <li>{@code solved} — the size of the list handed to {@code ContactSolve.solve};</li>
 *   <li>{@code cacheNs} — {@code tickUpdatingTheCollisionCache}: the candidate scan of the world blocks
 *       near the hull;</li>
 *   <li>{@code processNs} — every {@code processCollisionTask} of the ship in the step: the per-pair
 *       sample-point test, on the physics loop's own thread;</li>
 *   <li>{@code resolveNs} — {@code resolveContacts}: the contact solve and its bookkeeping.</li>
 * </ul>
 * <p>What it does NOT time: the 27-cell neighbourhood search of the collision tasks, which runs in
 * parallel on the physics pool between the cache update and the processing.</p>
 *
 * <p>Wall time is the box's, not the craft's: the record names how many steps it covers, and its
 * percentiles are over those steps. Test source set: absent from a released jar. The physics thread
 * writes, the server thread closes, so the window is read and written under its own monitor.</p>
 */
public final class ContactCostWindow implements TraceWindow {

    /**
     * The most steps one window keeps: a minute of physics at the engine's 60 steps a second, which is
     * longer than any window a scenario opens; a step past it is counted in {@code steps} and dropped from
     * the percentiles, and the record says how many were kept. A constant: a compile-time {@code int}.
     */
    private static final int KEPT = 3600;

    private final int dim;
    private final int x;
    private final int y;
    private final int z;

    private Object ship;
    private int steps;
    private int kept;
    private final int[] found = new int[KEPT];
    private final int[] solved = new int[KEPT];
    private final long[] cacheNs = new long[KEPT];
    private final long[] processNs = new long[KEPT];
    private final long[] resolveNs = new long[KEPT];

    // The step in progress: what the collider has reported for the bound ship since its last resolve.
    private int stepFound;
    private int stepSolved;
    private long stepCacheNs;
    private long stepProcessNs;
    private long phaseStart;

    private ContactCostWindow(int dim, int x, int y, int z) {
        this.dim = dim;
        this.x = x;
        this.y = y;
        this.z = z;
    }

    /** Open a window on the ship carrying the flight computer at this subspace address. */
    public static int open(int dim, int x, int y, int z) {
        return SideTrace.here().open(new ContactCostWindow(dim, x, y, z));
    }

    /** End the window and write its record. */
    public static int close(int handle) {
        SideTrace.here().close(handle, ContactCostWindow.class).write(handle);
        return handle;
    }

    /** A phase of the collider began for {@code ship}, at {@code nanos}. */
    public static void begin(PhysicsObject ship, long nanos) {
        List<ContactCostWindow> open = windowsOf(ship);
        for (int i = 0; i < open.size(); i++) {
            open.get(i).phaseBegan(ship, nanos);
        }
    }

    /** The candidate scan ended for {@code ship}, at {@code nanos}. */
    public static void cacheEnded(PhysicsObject ship, long nanos) {
        List<ContactCostWindow> open = windowsOf(ship);
        for (int i = 0; i < open.size(); i++) {
            open.get(i).phaseEnded(ship, nanos, 0);
        }
    }

    /** One collision task's processing ended for {@code ship}, at {@code nanos}. */
    public static void processEnded(PhysicsObject ship, long nanos) {
        List<ContactCostWindow> open = windowsOf(ship);
        for (int i = 0; i < open.size(); i++) {
            open.get(i).phaseEnded(ship, nanos, 1);
        }
    }

    /** The narrowphase reported one contact for {@code ship}. */
    public static void found(PhysicsObject ship) {
        List<ContactCostWindow> open = windowsOf(ship);
        for (int i = 0; i < open.size(); i++) {
            open.get(i).contactFound(ship);
        }
    }

    /** {@code count} contacts were handed to the solve for {@code ship}. */
    public static void solving(PhysicsObject ship, int count) {
        List<ContactCostWindow> open = windowsOf(ship);
        for (int i = 0; i < open.size(); i++) {
            open.get(i).handedToSolve(ship, count);
        }
    }

    /** The resolve ended for {@code ship}, at {@code nanos}: the step is complete. */
    public static void resolveEnded(PhysicsObject ship, long nanos) {
        List<ContactCostWindow> open = windowsOf(ship);
        for (int i = 0; i < open.size(); i++) {
            open.get(i).stepEnded(ship, nanos);
        }
    }

    private static List<ContactCostWindow> windowsOf(PhysicsObject ship) {
        World world = ship.getWorld();
        return SideTrace.of(world).windows(ContactCostWindow.class);
    }

    /** Whether this window counts {@code of}; binds it on the first step of a ship that holds the address. */
    private boolean watches(PhysicsObject of) {
        if (ship != null) {
            return ship == of;
        }
        if (of.getWorld().provider.getDimension() == dim && of.getBlockPositions().contains(x, y, z)) {
            ship = of;
            return true;
        }
        return false;
    }

    private synchronized void phaseBegan(PhysicsObject of, long nanos) {
        if (watches(of)) {
            phaseStart = nanos;
        }
    }

    private synchronized void phaseEnded(PhysicsObject of, long nanos, int phase) {
        if (!watches(of)) {
            return;
        }
        if (phase == 0) {
            stepCacheNs += nanos - phaseStart;
        } else {
            stepProcessNs += nanos - phaseStart;
        }
    }

    private synchronized void contactFound(PhysicsObject of) {
        if (watches(of)) {
            stepFound++;
        }
    }

    private synchronized void handedToSolve(PhysicsObject of, int count) {
        if (watches(of)) {
            stepSolved = count;
        }
    }

    private synchronized void stepEnded(PhysicsObject of, long nanos) {
        if (!watches(of)) {
            return;
        }
        if (kept < KEPT) {
            found[kept] = stepFound;
            solved[kept] = stepSolved;
            cacheNs[kept] = stepCacheNs;
            processNs[kept] = stepProcessNs;
            resolveNs[kept] = nanos - phaseStart;
            kept++;
        }
        steps++;
        stepFound = 0;
        stepSolved = 0;
        stepCacheNs = 0;
        stepProcessNs = 0;
    }

    private synchronized void write(int handle) {
        StringBuilder p = new StringBuilder();
        p.append("\"handle\":").append(handle)
                .append(",\"dim\":").append(dim)
                .append(",\"afcX\":").append(x).append(",\"afcY\":").append(y).append(",\"afcZ\":").append(z)
                .append(",\"bound\":").append(ship != null)
                .append(",\"steps\":").append(steps)
                .append(",\"kept\":").append(kept);
        percentiles(p, "found", toLongs(found));
        percentiles(p, "solved", toLongs(solved));
        percentiles(p, "cacheNs", cacheNs);
        percentiles(p, "processNs", processNs);
        percentiles(p, "resolveNs", resolveNs);
        TestTrace.recordServer("contact_cost_window", p.toString());
    }

    private long[] toLongs(int[] values) {
        long[] out = new long[kept];
        for (int i = 0; i < kept; i++) {
            out[i] = values[i];
        }
        return out;
    }

    /** Median, 99th percentile and maximum over the kept steps, or nulls when none was kept. */
    private void percentiles(StringBuilder p, String name, long[] values) {
        long[] sorted = Arrays.copyOf(values, kept);
        Arrays.sort(sorted);
        String median = kept == 0 ? "null" : Long.toString(sorted[kept / 2]);
        String p99 = kept == 0 ? "null" : Long.toString(sorted[Math.min(kept - 1, (int) (kept * 0.99))]);
        String max = kept == 0 ? "null" : Long.toString(sorted[kept - 1]);
        p.append(",\"").append(name).append("Median\":").append(median)
                .append(",\"").append(name).append("P99\":").append(p99)
                .append(",\"").append(name).append("Max\":").append(max);
    }
}
