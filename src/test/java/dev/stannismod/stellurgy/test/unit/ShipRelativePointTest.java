package dev.stannismod.stellurgy.test.unit;

import dev.stannismod.stellurgy.space.ShipRelativePoint;
import dev.stannismod.stellurgy.test.contract.Pins;
import dev.stannismod.stellurgy.test.contract.RedWitness;
import net.minecraft.util.math.BlockPos;
import org.junit.Test;

import java.util.Arrays;
import java.util.Random;

import static org.junit.Assert.assertArrayEquals;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNull;

/**
 * Contract tests for the ship-relative point: the deck position that a durable aboard record stores
 * and a login restore reads back.
 *
 * <p>Two things are being pinned, and both are about the pair of directions AGREEING, never about
 * how either one is spelled. First, the round trip: a point stored relative to a ship's flight
 * computer comes back as the same point. A hidden half-block on one side only (the seat helper
 * carries exactly such a fudge) is a drift that repeats on every save/load cycle and would be
 * invisible to a one-direction test. Second, invariance under re-assembly: a ship is rebuilt into a
 * FRESH subspace on every jump, entry and descent, so a stored position is only worth storing if it
 * still denotes the same spot on the deck once the whole ship has moved.</p>
 */
public class ShipRelativePointTest {

    /**
     * A constant: a {@code BlockPos} built with {@code new} is immutable: three final ints (not the mutable
     * subclass).
     */
    private static final BlockPos AFC = new BlockPos(1024, 96, -2048);

    @Test
    public void aDeckPointRoundTripsThroughItsOffset() {
        double sx = 1027.375, sy = 97.0, sz = -2051.5;

        double[] offset = ShipRelativePoint.offsetOfSubspacePoint(AFC, sx, sy, sz);
        double[] back = ShipRelativePoint.subspacePointOf(AFC, offset[0], offset[1], offset[2]);

        assertEquals("x must survive the round trip exactly", sx, back[0], 0.0D);
        assertEquals("y must survive the round trip exactly", sy, back[1], 0.0D);
        assertEquals("z must survive the round trip exactly", sz, back[2], 0.0D);
    }

    @Test
    public void aDeckPointSurvivesTheShipBeingRebuiltElsewhere() {
        // The same crew member, standing on the same spot of the same deck, before and after a
        // crossing rebuilds the ship at a completely different subspace address. The offset is what
        // travels; what must be preserved is where it lands RELATIVE to the rebuilt ship.
        double sx = 1021.5, sy = 100.25, sz = -2044.0;
        double[] offset = ShipRelativePoint.offsetOfSubspacePoint(AFC, sx, sy, sz);

        BlockPos rebuiltAfc = new BlockPos(-500_000, 40, 777_216);
        double[] after = ShipRelativePoint.subspacePointOf(
                rebuiltAfc, offset[0], offset[1], offset[2]);

        assertEquals(sx - AFC.getX(), after[0] - rebuiltAfc.getX(), 0.0D);
        assertEquals(sy - AFC.getY(), after[1] - rebuiltAfc.getY(), 0.0D);
        assertEquals(sz - AFC.getZ(), after[2] - rebuiltAfc.getZ(), 0.0D);
    }

    @Test
    public void aMissingComputerYieldsNoPointRatherThanThrowing() {
        // Both directions run on paths where the ship may simply not be loaded yet - a login tick
        // during an asynchronous re-assembly. They answer "not now", never with an exception.
        assertNull(ShipRelativePoint.subspacePointOf(null, 1.0, 2.0, 3.0));
        assertNull(ShipRelativePoint.offsetOfSubspacePoint(null, 1.0, 2.0, 3.0));
    }

    /**
     * A constant: a primitive literal. The seed of the PRES-5 sweep, so a red reproduces bit for bit.
     */
    private static final long PRES5_SEED = 0x5052_4553_0005L;
    /**
     * A constant: a primitive literal. Cases in the PRES-5 sweep — an experiment's dose: each case is
     * independent and exact, so the count buys coverage of computer positions and relocations across
     * the subspace, nothing statistical.
     */
    private static final int PRES5_CASES = 200;
    /**
     * A constant: a primitive literal. The farthest a swept computer or relocation reaches on X/Z, in
     * blocks — an input of the experiment, chosen past the shipyard coordinates the physics substrate
     * hands out so a re-assembly can move the ship anywhere it really goes.
     */
    private static final int PRES5_REACH = 30_000_000;
    /**
     * A constant: a primitive literal. Half the edge of the deck a swept point stands on, in blocks — an
     * input of the experiment.
     */
    private static final int PRES5_DECK = 64;

    /**
     * Pins PRES-5 (its ship-relative-point half): a point on a ship is stored relative to the ship's
     * flight computer, never as a raw subspace coordinate, so the stored reference survives a
     * re-assembly that rebuilds the whole ship somewhere else in subspace.
     *
     * <p>Swept over seeded computer positions, deck points at an eighth of a block (every value exact in
     * a {@code double} at these magnitudes, so the verdicts compare exactly) and relocations across the
     * subspace. Per case, three verdicts on the writer and the reader production pairs: the offset
     * written after the relocation is the offset written before it; that offset is the point's
     * displacement from the computer's block origin, as DECLARED by the case; and the reader, given the
     * rebuilt computer, lands on the relocated point.</p>
     *
     * <p>What it does NOT see: the clause's other half — that the ship is named by its durable id, never
     * the physics substrate's — which is decided against a loaded flight computer in a world.</p>
     */
    @Pins("PRES-5")
    @RedWitness(verdict = "survives a re-assembly", member = "ShipRelativePoint#offsetOfSubspacePoint",
            at = "sx - afcPos.getX()", replacedBy = "sx",
            fails = "PRES-5: the stored offset survives a re-assembly", on = "2026-10-21")
    @RedWitness(verdict = "measured from the computer", member = "ShipRelativePoint#offsetOfSubspacePoint",
            at = "sx - afcPos.getX()", replacedBy = "sx - (afcPos.getX() + 0.5D)",
            fails = "PRES-5: the stored offset is measured from the computer", on = "2026-10-21")
    @RedWitness(verdict = "the reader lands on the relocated point", member = "ShipRelativePoint#subspacePointOf",
            at = "afcPos.getX() + dx", replacedBy = "afcPos.getX() - dx",
            fails = "PRES-5: the reader lands on the relocated point", on = "2026-10-21")
    @Test
    public void aStoredDeckPointIsMeasuredFromTheComputerAndSurvivesAnyReassembly() {
        Random random = new Random(PRES5_SEED);
        for (int i = 0; i < PRES5_CASES; i++) {
            BlockPos afc = new BlockPos(random.nextInt(2 * PRES5_REACH) - PRES5_REACH, random.nextInt(256),
                    random.nextInt(2 * PRES5_REACH) - PRES5_REACH);
            double[] deck = {eighths(random), eighths(random), eighths(random)};
            double[] point = {afc.getX() + deck[0], afc.getY() + deck[1], afc.getZ() + deck[2]};
            int[] move = {random.nextInt(2 * PRES5_REACH) - PRES5_REACH, random.nextInt(201) - 100,
                    random.nextInt(2 * PRES5_REACH) - PRES5_REACH};
            BlockPos rebuilt = afc.add(move[0], move[1], move[2]);
            String which = "case " + i + ": computer " + afc + ", deck " + Arrays.toString(deck)
                    + ", moved by " + Arrays.toString(move);

            double[] before = ShipRelativePoint.offsetOfSubspacePoint(afc, point[0], point[1], point[2]);
            double[] after = ShipRelativePoint.offsetOfSubspacePoint(rebuilt,
                    point[0] + move[0], point[1] + move[1], point[2] + move[2]);
            double[] readBack = ShipRelativePoint.subspacePointOf(rebuilt, before[0], before[1], before[2]);
            double[] relocated = {point[0] + move[0], point[1] + move[1], point[2] + move[2]};
            assertArrayEquals("PRES-5: the stored offset survives a re-assembly, " + which,
                    before, after, 0.0D);
            assertArrayEquals("PRES-5: the stored offset is measured from the computer, " + which,
                    deck, before, 0.0D);
            assertArrayEquals("PRES-5: the reader lands on the relocated point, " + which,
                    relocated, readBack, 0.0D);
        }
    }

    /** A deck displacement on one axis: a whole number of eighths of a block, within the deck. */
    private static double eighths(Random random) {
        return (random.nextInt(2 * PRES5_DECK * 8 + 1) - PRES5_DECK * 8) / 8.0D;
    }
}
