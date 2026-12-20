package dev.stannismod.stellurgy.test.trace;

import net.minecraft.world.World;

import java.util.List;

/**
 * What ONE flight computer's model publication did to its wheels' seeds: at the publication itself —
 * the write of the solved model into the computer's published reference, inside
 * {@code rebuildFlightModel} — which momentum-storing actuators the published model lists, and which
 * of those have their seed landed.
 *
 * <h2>What the window answers</h2>
 *
 * <p>The store a physics step books into ({@code MomentumStore#absorb}) is seeded by the survey
 * ({@code MomentumStore#restore}, through {@code reconcileWheel}) before the model listing the wheel
 * is published — that ORDER is the whole invariant, because the map is concurrent but the pair of a
 * seed and a booking on one wheel is not. The order's observable claim, at the one point it is
 * decided, is: <b>every wheel the published model lists has its seed landed already</b>. This window
 * takes that claim as the publication hands it over — the mixin at the publication write counts the
 * model's momentum-storing actuators and asks the seeded set about each — so any production change
 * that publishes before seeding, or seeds not at all, is read here as a wheel the model lists
 * without a seed under it.</p>
 *
 * <h2>Which publication, and which computer</h2>
 *
 * <p>The FIRST publication the window sees in the dimension it was opened on. The window matches the
 * dimension, not an address, on purpose: the publication that matters — the one at which a freshly
 * built craft's wheels first enter its model — happens aboard the craft's ship, where the computer's
 * address is the ship's own subspace one, not knowable before the ship spawns; the record carries
 * that address, so a reader ties the record to the craft it built and a publication of any other
 * computer is told apart by the very fields the reader waits on. A window opened before the ship
 * exists still sees it: the record fires at the first {@code rebuildFlightModel} of any flight
 * computer in the dimension. Later publications (load rounds, hull changes) are not recorded; the
 * window writes its one record and stands closed for them.</p>
 *
 * <h2>The record</h2>
 *
 * <p>Written once, from the game thread, at that first publication — state {@code published} —
 * carrying the publishing computer's subspace address ({@code afcX}/{@code afcY}/{@code afcZ}), how
 * many momentum-storing actuators the model lists ({@code wheelsListed}), how many of those are in
 * the seeded set ({@code wheelsSeeded}), and both sets' coordinates ({@code wheels},
 * {@code unseeded}: {@code x,y,z,index} quadruples joined by {@code ;}, empty for none — a wheel is
 * three actuators, one per axis, so a one-wheel craft lists three entries at one address).
 * {@code peek} writes the same numbers as they stand, state {@code open}; {@code close} writes them
 * again as {@code closed}. Before the first publication every verdict field is null and
 * {@code publications} is the count of the ones seen, so a reader can tell "no publication yet" from
 * "a publication that listed no wheels".</p>
 *
 * <p>Test source set: absent from a released jar. The game thread writes, the server thread closes,
 * so every field is read and written under the window's own monitor.</p>
 */
public final class WheelSeedPublicationWindow implements TraceWindow {

    private final int dim;
    /** The handle the side registered this window under, for the record the window writes on its own. */
    private int handle;
    /** How many publications fed this window — the first one wrote the record; the rest are counted. */
    private int publications;
    private boolean wroteRecord;
    /** The publishing computer's subspace address, as the mixin read it off the computer it rode. */
    private int afcX;
    private int afcY;
    private int afcZ;
    private int wheelsListed;
    private int wheelsSeeded;
    private String wheels;
    private String unseeded;

    private WheelSeedPublicationWindow(int dim) {
        this.dim = dim;
    }

    /**
     * Open a window on the next model publication any flight computer of this dimension makes — the
     * dimension, not an address, because the publication that matters is the first one aboard a ship
     * not spawned yet; the record carries the address for the reader to tie to its craft.
     */
    public static int open(int dim) {
        return SideTrace.here().open(new WheelSeedPublicationWindow(dim));
    }

    /** Write the window's numbers as they stand, without ending it. */
    public static int peek(int handle) {
        SideTrace.here().window(handle, WheelSeedPublicationWindow.class).write(handle, "open");
        return handle;
    }

    /** End the window and write its record. */
    public static int close(int handle) {
        SideTrace.here().close(handle, WheelSeedPublicationWindow.class).write(handle, "closed");
        return handle;
    }

    /**
     * Feed every open window watching this dimension — called by the publication mixin, with the
     * counts it took of the model just published and the address of the computer that published it.
     *
     * @param listed   how many momentum-storing actuators the published model lists
     * @param seeded   how many of those are in the computer's seeded set
     * @param wheels   the listed actuators, {@code x,y,z,index} quadruples joined by {@code ;}
     * @param unseeded the listed-but-unseeded actuators, the same shape, empty for none
     */
    public static void published(World world, int x, int y, int z, int listed, int seeded,
                                 String wheels, String unseeded) {
        List<WheelSeedPublicationWindow> open = SideTrace.of(world).windows(WheelSeedPublicationWindow.class);
        int dim = world.provider.getDimension();
        for (int i = 0; i < open.size(); i++) {
            WheelSeedPublicationWindow w = open.get(i);
            if (w.dim == dim) {
                w.note(x, y, z, listed, seeded, wheels, unseeded);
            }
        }
    }

    private synchronized void note(int x, int y, int z, int listed, int seeded, String wheels, String unseeded) {
        publications++;
        if (wroteRecord) {
            return; // the verdict is the first publication; the later ones are only counted
        }
        wroteRecord = true;
        this.afcX = x;
        this.afcY = y;
        this.afcZ = z;
        this.wheelsListed = listed;
        this.wheelsSeeded = seeded;
        this.wheels = wheels;
        this.unseeded = unseeded;
        write(handle, "published");
    }

    private void write(int handle, String state) {
        StringBuilder p = new StringBuilder();
        p.append("\"handle\":").append(handle)
                .append(",\"state\":\"").append(state).append('"')
                .append(",\"dim\":").append(dim)
                .append(",\"afcX\":").append(wroteRecord ? String.valueOf(afcX) : "null")
                .append(",\"afcY\":").append(wroteRecord ? String.valueOf(afcY) : "null")
                .append(",\"afcZ\":").append(wroteRecord ? String.valueOf(afcZ) : "null")
                .append(",\"publications\":").append(publications)
                .append(",\"wheelsListed\":").append(wroteRecord ? String.valueOf(wheelsListed) : "null")
                .append(",\"wheelsSeeded\":").append(wroteRecord ? String.valueOf(wheelsSeeded) : "null")
                .append(",\"wheels\":\"").append(wroteRecord ? wheels : "").append('"')
                .append(",\"unseeded\":\"").append(wroteRecord ? unseeded : "").append('"');
        TestTrace.recordServer("wheel_seed_publication", p.toString());
    }
}
