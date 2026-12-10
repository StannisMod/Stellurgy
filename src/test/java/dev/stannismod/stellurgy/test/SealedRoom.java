package dev.stannismod.stellurgy.test;

import static dev.stannismod.stellurgy.test.ArrangementFailure.requireArranged;

/**
 * A ROOM A ZONE PORT CAN SEAL: a one-block stone shell around a box of air, and an oxygen vent set into
 * its west wall that is switched on and powered — the arrangement every scenario about a room's seal
 * needs, built once here instead of once per test.
 *
 * <h2>What it builds, block by block</h2>
 *
 * <ul>
 *   <li>{@link #shell}: stone over the whole box from {@code (minX-1, minY-1, minZ-1)} to
 *       {@code (maxX+1, maxY+1, maxZ+1)}, then air over the interior {@code (minX..maxX, minY..maxY,
 *       minZ..maxZ)}. Each fill's {@code placed} count is checked: the interior must have had exactly
 *       its own volume turned back to air, which is what says the shell stands where this thinks.</li>
 *   <li>{@link #placeVent}: a redstone block at {@code (minX-2, minY, minZ)}, OUTSIDE the shell, then
 *       the vent at {@code (minX-1, minY, minZ)} in the west wall, then energy into the vent. The
 *       redstone is there because a vent as placed obeys redstone ({@code RedstoneState.ON}: it runs
 *       only while powered), and a block a player can place is the way a player switches it on — no
 *       field of the vent is written. The vent's face to the room is the interior cell
 *       {@code (minX, minY, minZ)}.</li>
 * </ul>
 *
 * <h2>What it is not</h2>
 *
 * <p>It does not run a seal check, and it does not wait for one: from the moment the vent stands, is
 * powered and has energy, the vent's OWN tick asks for its seal (a zone that is not sealed asks on its
 * first tick and then every interval). A scenario that wants the answer takes a mark BEFORE
 * {@link #placeVent} and waits for {@code zone_seal_checked} at {@link #ventPos()}. It does not give the
 * vent oxygen: whether a room is closed does not depend on what the vent has to put in it. It does not
 * choose its own coordinates — the caller passes a box inside its own plot, already cleared.</p>
 */
public final class SealedRoom {

    /** Enough energy that the vent's per-operation draw never browns it out within a scenario. */
    private static final int VENT_ENERGY = 1_000_000;

    public final int dim;
    public final int minX;
    public final int minY;
    public final int minZ;
    public final int maxX;
    public final int maxY;
    public final int maxZ;

    private SealedRoom(int dim, int minX, int minY, int minZ, int maxX, int maxY, int maxZ) {
        this.dim = dim;
        this.minX = minX;
        this.minY = minY;
        this.minZ = minZ;
        this.maxX = maxX;
        this.maxY = maxY;
        this.maxZ = maxZ;
    }

    /**
     * Stand the shell and empty the interior; the vent comes later ({@link #placeVent}), so a scenario
     * can change the world around the shell before the first seal check runs.
     *
     * @param arrange how the caller sends an ARRANGE command (its role is the caller's)
     * @param width   interior cells along X; {@code height} along Y; {@code depth} along Z — each at least 1
     */
    public static SealedRoom shell(Events.Probe arrange, int dim, int minX, int minY, int minZ,
                                   int width, int height, int depth) throws Exception {
        requireArranged("a room needs at least one interior cell on each axis (" + width + "x" + height
                + "x" + depth + ")", width >= 1 && height >= 1 && depth >= 1);
        SealedRoom room = new SealedRoom(dim, minX, minY, minZ,
                minX + width - 1, minY + height - 1, minZ + depth - 1);
        Reply stone = Reply.of(arrange.exec("stellurgytest fill " + dim + " " + (minX - 1) + " " + (minY - 1)
                + " " + (minZ - 1) + " " + (room.maxX + 1) + " " + (room.maxY + 1) + " " + (room.maxZ + 1)
                + " minecraft:stone"));
        requireArranged("the room's stone shell must be laid: " + stone, stone.ok());
        Reply air = Reply.of(arrange.exec("stellurgytest fill " + dim + " " + minX + " " + minY + " " + minZ
                + " " + room.maxX + " " + room.maxY + " " + room.maxZ + " minecraft:air"));
        requireArranged("the room's interior must be emptied, every one of its " + room.interiorCells()
                        + " cells turned from the shell's stone back to air: " + air,
                air.ok() && air.integer("placed") == room.interiorCells());
        return room;
    }

    /** How many cells the shell encloses. */
    public int interiorCells() {
        return (maxX - minX + 1) * (maxY - minY + 1) * (maxZ - minZ + 1);
    }

    public int ventX() {
        return minX - 1;
    }

    public int ventY() {
        return minY;
    }

    public int ventZ() {
        return minZ;
    }

    /** The vent's position as the zone records write it: {@code x,y,z}. */
    public String ventPos() {
        return ventX() + "," + ventY() + "," + ventZ();
    }

    /**
     * Switch the room's vent on: the redstone block behind it, the vent in the wall, energy into it. After
     * this the vent's own tick runs the seal check.
     */
    public void placeVent(Events.Probe arrange) throws Exception {
        Reply power = Reply.of(arrange.exec("stellurgytest place " + dim + " " + (ventX() - 1) + " " + ventY()
                + " " + ventZ() + " minecraft:redstone_block"));
        requireArranged("the redstone block that switches the vent on must stand behind it: " + power,
                power.bool("placed"));
        Reply vent = Reply.of(arrange.exec("stellurgytest place " + dim + " " + ventX() + " " + ventY() + " "
                + ventZ() + " stellurgy:oxygenVent"));
        requireArranged("the vent must stand in the west wall: " + vent, vent.bool("placed"));
        Reply energy = Reply.of(arrange.exec("stellurgytest energy inject " + dim + " " + ventX() + " "
                + ventY() + " " + ventZ() + " " + VENT_ENERGY));
        requireArranged("the vent must hold energy to run its seal check: " + energy, energy.ok());
    }
}
