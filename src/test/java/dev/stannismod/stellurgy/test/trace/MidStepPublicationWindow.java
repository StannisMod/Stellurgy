package dev.stannismod.stellurgy.test.trace;

import dev.stannismod.stellurgy.ship.control.FlightCommand;
import net.minecraft.world.World;

import java.util.List;

/**
 * What ONE flight computer's armed step flew when a publication was staged under it MID-STEP: the
 * velocity the solver carried into the step the seam staged on, the velocity it carried into the
 * next, and their difference — the step's own verdict on which command it flew.
 *
 * <h2>The dose, and why a hover</h2>
 *
 * <p>The staged command is a hover — a velocity of literal zeros, no rate, no attitude — because it
 * is the one command whose effect on a falling craft is the OPPOSITE of the released command's. The
 * released command holds an attitude but no velocity, so a step flying it asks no linear force and
 * the craft falls a full step of gravity; a step flying the hover is held, and a hover-capable craft
 * (the assembler's own first-press gate) delivers at least its weight, so its velocity change is at
 * worst zero. A step that flew the command it captured is therefore separated from a step that
 * re-read the reference by the full width of one step of gravity, on a craft where both outcomes are
 * deliverable. The staged command carries no attitude on purpose: a step that re-read the reference
 * flies the staged velocity together with the captured attitude — the velocity of one command with
 * the attitude of another, which is the shape the invariant names.</p>
 *
 * <h2>Where the seam sits</h2>
 *
 * <p>The controller captures its command once at the top of the step and flies that object alone.
 * The seam is the stretch between that capture and the first use: the test mixin at the controller's
 * supporting-contacts read — after the capture, before the velocity read — asks this window to
 * stage, and publishes the staged command over the computer's own reference as the game thread
 * would. A step already past its entry when the window opened cannot pair that entry with a verdict,
 * so it is not staged; the next step is. The staging happens exactly once per window.</p>
 *
 * <h2>What a sample is</h2>
 *
 * <p>Taken as the controller is ENTERED: the velocity the solver carries into this step, before
 * this step's controller force and gravity are added to it. Two consecutive samples therefore
 * differ by exactly one step's worth of everything that acts on the craft, so the difference across
 * the staged step is that step's whole verdict.</p>
 *
 * <h2>The record</h2>
 *
 * <p>Written once, from the physics thread, at the entry of the step AFTER the staged one — state
 * {@code measured} — carrying both entries, their difference, the staged step's own dt, and whether
 * the command standing at the capture asked for anything ({@code standing}: a step with nothing to
 * fly cannot show which command it flew, so a reader must be able to tell that case from a flown
 * one). {@code peek} writes the same numbers as they stand, state {@code open}; {@code close}
 * writes them again as {@code closed}.</p>
 *
 * <p>Test source set: absent from a released jar. The physics thread writes, the server thread
 * closes, so every field is read and written under the window's own monitor.</p>
 */
public final class MidStepPublicationWindow implements TraceWindow {

    private final int dim;
    private final int x;
    private final int y;
    private final int z;
    /**
     * The dose this window stages: a hover, with no attitude — see the class note. Built once per
     * window, an instance field: two windows never share a dose.
     */
    private final FlightCommand staged = FlightCommand.of(new double[]{0.0, 0.0, 0.0}, null, null);
    /** The handle the side registered this window under, for the record the window writes on its own. */
    private int handle;
    /** Whether the staged step has run — the verdict is written at the entry of the step after it. */
    private boolean stagedOnce;
    private boolean measured;
    /** The entry of the step that may stage: taken at that step's HEAD, committed when it stages. */
    private boolean haveEntry;
    private double pendingDt;
    private final double[] pendingV = new double[3];
    private double armedDt;
    private final double[] armedV = new double[3];
    /** Whether the command standing at the staged step's capture asked for nothing, as the mixin read it. */
    private boolean standingIdle;
    private final double[] nextV = new double[3];

    private MidStepPublicationWindow(int dim, int x, int y, int z) {
        this.dim = dim;
        this.x = x;
        this.y = y;
        this.z = z;
    }

    /** Open a window on the flight computer at this address (a subspace one on an assembled ship). */
    public static int open(int dim, int x, int y, int z) {
        return SideTrace.here().open(new MidStepPublicationWindow(dim, x, y, z));
    }

    /** Write the window's numbers as they stand, without ending it. */
    public static int peek(int handle) {
        SideTrace.here().window(handle, MidStepPublicationWindow.class).write(handle, "open");
        return handle;
    }

    /** End the window and write its record. */
    public static int close(int handle) {
        SideTrace.here().close(handle, MidStepPublicationWindow.class).write(handle, "closed");
        return handle;
    }

    /** Feed every open window watching this computer — called by the controller mixin at entry. */
    public static void enter(World world, int x, int y, int z, double dt, double vx, double vy, double vz) {
        List<MidStepPublicationWindow> open = SideTrace.of(world).windows(MidStepPublicationWindow.class);
        int dim = world.provider.getDimension();
        for (int i = 0; i < open.size(); i++) {
            MidStepPublicationWindow w = open.get(i);
            if (w.dim == dim && w.x == x && w.y == y && w.z == z) {
                w.enter(dt, vx, vy, vz);
            }
        }
    }

    /**
     * The staged command for the first window watching this computer that has an entry to pair — the
     * mixin publishes it over the computer's own reference — or {@code null} when none stages. A
     * window that has already staged, or whose entry was not seen (a step already past its HEAD when
     * the window opened), refuses; the first refusal is not the answer, so every window is asked.
     *
     * @param standingIdle whether the command standing at this step's capture asked for nothing, as
     *                     the mixin read it off the computer's own references — carried on the
     *                     record, because a step with nothing to fly cannot show which command it flew
     */
    public static FlightCommand stage(World world, int x, int y, int z, boolean standingIdle) {
        List<MidStepPublicationWindow> open = SideTrace.of(world).windows(MidStepPublicationWindow.class);
        int dim = world.provider.getDimension();
        for (int i = 0; i < open.size(); i++) {
            MidStepPublicationWindow w = open.get(i);
            if (w.dim == dim && w.x == x && w.y == y && w.z == z) {
                FlightCommand taken = w.stage(standingIdle);
                if (taken != null) {
                    return taken; // one publication per staging point: the first window that can pair
                }
            }
        }
        return null;
    }

    private synchronized FlightCommand stage(boolean idle) {
        if (stagedOnce || measured || !haveEntry) {
            return null;
        }
        stagedOnce = true;
        standingIdle = idle;
        armedDt = pendingDt;
        armedV[0] = pendingV[0];
        armedV[1] = pendingV[1];
        armedV[2] = pendingV[2];
        return staged;
    }

    private synchronized void enter(double dt, double vx, double vy, double vz) {
        if (measured) {
            return;
        }
        if (!stagedOnce) {
            haveEntry = true;
            pendingDt = dt;
            pendingV[0] = vx;
            pendingV[1] = vy;
            pendingV[2] = vz;
            return;
        }
        nextV[0] = vx;
        nextV[1] = vy;
        nextV[2] = vz;
        measured = true;
        write(handle, "measured");
    }

    private void write(int handle, String state) {
        StringBuilder p = new StringBuilder();
        p.append("\"handle\":").append(handle)
                .append(",\"state\":\"").append(state).append('"')
                .append(",\"dim\":").append(dim)
                .append(",\"afcX\":").append(x).append(",\"afcY\":").append(y).append(",\"afcZ\":").append(z)
                .append(",\"measured\":").append(measured)
                .append(",\"standing\":\"").append(measured ? (standingIdle ? "idle" : "asked") : "unseen")
                .append('"')
                .append(",\"dtArmed\":").append(measured ? num(armedDt) : "null");
        String[] axes = {"X", "Y", "Z"};
        for (int i = 0; i < 3; i++) {
            p.append(",\"v0").append(axes[i]).append("\":").append(measured ? num(armedV[i]) : "null")
                    .append(",\"v1").append(axes[i]).append("\":").append(measured ? num(nextV[i]) : "null")
                    .append(",\"dv").append(axes[i]).append("\":")
                    .append(measured ? num(nextV[i] - armedV[i]) : "null");
        }
        TestTrace.recordServer("mid_step_publication", p.toString());
    }

    /**
     * A double as the shortest text that reads back as the same double — full precision, because a
     * reader compares these against one step of gravity to parts in a billion and a fixed number of
     * printed figures would set that resolution instead of the craft. A non-finite value has no JSON
     * number and is written as null, which a reader must be able to tell from a measured zero.
     */
    private static String num(double v) {
        return Double.isNaN(v) || Double.isInfinite(v) ? "null" : Double.toString(v);
    }
}
