package dev.stannismod.stellurgy.test;

import static dev.stannismod.stellurgy.test.ArrangementFailure.requireArranged;

/**
 * A craft's own gravity device for a scenario: an area gravity block built in the craft's subspace BESIDE its
 * deck, formed, switched on and set to a uniform field toward subspace −Y — into the deck — and the link that
 * its own update has placed that field among its world's sources ({@code gravity_source_placed} naming its
 * cell).
 *
 * <p>Beside the deck on purpose: under a pilot-deck craft stand its tanks (measured 2026-10-21: a fuel tank
 * two under the seat), and blocks over the deck would be a roof, which keeps a body the deck would otherwise
 * let go. The controller stands {@link #OFF_THE_SEAT} blocks along the craft's +X from the seat and one along
 * +Z, on the deck's own level; its cross of half-width one stands from 4 to 6 off the seat, past a 5×5 deck's
 * far edge at 2.5, and the block's reach (at least ten blocks) covers that whole deck. A field into the deck
 * adds nothing ALONG it.</p>
 *
 * <p>An instrument shared by the server and the client tier, because both need a craft that HAS a device:
 * since the hold became the craft's field, a craft without one holds nobody once built-in ship gravity is
 * off. Premises, each read rather than assumed: the cells are air before; the multiblock forms; the block's
 * own update places its field. Whether the field covers a given point is the caller's question
 * ({@link #requireFieldAt}).</p>
 */
public final class CraftGravityDevice {

    /** How far along the craft's +X from the seat the controller stands. */
    public static final int OFF_THE_SEAT = 5;

    /** The controller's cell, in the craft's subspace. */
    public final int x, y, z;
    private final int dim;

    private CraftGravityDevice(int dim, int x, int y, int z) {
        this.dim = dim;
        this.x = x;
        this.y = y;
        this.z = z;
    }

    /**
     * Build the device beside the deck whose seat stands at subspace {@code (seatX, seatY, seatZ)} in
     * {@code dim}, with a pull of {@code hundredths} of a g into the deck, and wait up to {@code linkTicks} on
     * {@code serverLog} — the server's log — for its field to be placed.
     */
    public static CraftGravityDevice besideTheDeck(Events.Probe read, Events.Probe arrange, Events.Probe act,
                                                   Events serverLog, int linkTicks, int dim, double seatX,
                                                   double seatY, double seatZ, int hundredths) throws Exception {
        return offTheSeat(read, arrange, act, serverLog, linkTicks, dim, seatX, seatY, seatZ, OFF_THE_SEAT,
                hundredths);
    }

    /**
     * {@link #besideTheDeck}, with the controller {@code offX} blocks along the craft's +X from the seat instead
     * of {@link #OFF_THE_SEAT} — for a field whose region a scenario places against the deck on purpose. The
     * cells it fills must be the craft's (on a strip the scenario laid, or beside the deck), and air.
     */
    public static CraftGravityDevice offTheSeat(Events.Probe read, Events.Probe arrange, Events.Probe act,
                                                Events serverLog, int linkTicks, int dim, double seatX,
                                                double seatY, double seatZ, int offX, int hundredths)
            throws Exception {
        int x = (int) Math.floor(seatX) + offX, y = (int) Math.floor(seatY), z = (int) Math.floor(seatZ) + 1;
        int[][] cells = {{x, y, z}, {x, y - 1, z}, {x + 1, y - 1, z}, {x - 1, y - 1, z}, {x, y - 1, z + 1},
                {x, y - 1, z - 1}};
        for (int[] c : cells) {
            Reply at = Reply.of(read.exec("stellurgytest block at " + dim + " " + c[0] + " " + c[1] + " " + c[2]));
            requireArranged("the device's cell beside the deck must be air before it is built: " + at,
                    "minecraft:air".equals(at.textOr("block", "")));
        }
        Reply.of(arrange.exec("stellurgytest fixture multiblock gravity-controller " + dim + " " + x + " " + y + " "
                + z)).requireOk("build the device's multiblock");
        // A machine is built off and switched on by its player (TileMultiPowerConsumer starts disabled).
        requireArranged("the device's multiblock must form on the craft",
                Reply.of(act.exec("stellurgytest machine try-complete " + dim + " " + x + " " + y + " " + z))
                        .bool("isComplete"));
        Reply.of(arrange.exec("stellurgytest machine set-enabled " + dim + " " + x + " " + y + " " + z + " true"))
                .requireOk("switch the device on");
        long mark = serverLog.markInstrumented();
        Reply.of(arrange.exec("stellurgytest arrange gravity-field " + dim + " " + x + " " + y + " " + z + " down "
                + hundredths)).requireOk("set the device's field");
        serverLog.awaitRecordWithFields(mark, "gravity_source_placed", "the craft's device must place its field",
                linkTicks, "x", String.valueOf(x), "y", String.valueOf(y), "z", String.valueOf(z));
        return new CraftGravityDevice(dim, x, y, z);
    }

    /** Premise: production's own resolution reads a field at world point {@code (wx, wy, wz)}. */
    public void requireFieldAt(Events.Probe read, double wx, double wy, double wz, String where) throws Exception {
        double g = fieldAt(read, wx, wy, wz);
        requireArranged("the craft's device must make a field " + where + ": " + g + " g", g > 0);
    }

    /** Premise: production's own resolution reads NO field at world point {@code (wx, wy, wz)}. */
    public void requireNoFieldAt(Events.Probe read, double wx, double wy, double wz, String where) throws Exception {
        double g = fieldAt(read, wx, wy, wz);
        requireArranged("the craft's device must make no field " + where + ": " + g + " g", g == 0);
    }

    private double fieldAt(Events.Probe read, double wx, double wy, double wz) throws Exception {
        Reply field = Reply.of(read.exec("stellurgytest gravity field-at " + dim + " " + wx + " " + wy + " " + wz));
        return Math.sqrt(field.number("x") * field.number("x") + field.number("y") * field.number("y")
                + field.number("z") * field.number("z"));
    }

    /** Break the controller: the block's field goes with it. */
    public void breakIt(Events.Probe arrange) throws Exception {
        Reply.of(arrange.exec("stellurgytest place " + dim + " " + x + " " + y + " " + z + " minecraft:air"))
                .requireOk("break the device");
    }
}
