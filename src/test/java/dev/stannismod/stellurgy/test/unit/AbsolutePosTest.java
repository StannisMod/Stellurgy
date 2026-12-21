package dev.stannismod.stellurgy.test.unit;

import dev.stannismod.stellurgy.space.AbsolutePos;
import dev.stannismod.stellurgy.space.GalacticCoord;
import dev.stannismod.stellurgy.test.contract.Pins;
import dev.stannismod.stellurgy.test.contract.RedWitness;
import org.junit.Test;

import static org.junit.Assert.*;

/**
 * Contract tests for the absolute position's own measure — the metric boundary's distance law.
 *
 * <p>Pins INV-MET-01 (docs/system/metric-boundary.md): the separation between two absolute positions
 * is computed from the two deltas, {@code dSector*CELL + dLocal} per axis, and is the true Euclidean
 * distance at ANY magnitude the sector lattice reaches. The two wrong answers the clause forbids are
 * both observable here: a materialised whole-block absolute (multiplying {@code sector*CELL} inside a
 * {@code long}) wraps past 2.9e11 sectors and comes back pointing anywhere, and a clamped per-axis
 * vector (what {@link AbsolutePos#minus} deliberately does, reporting it through
 * {@code BlockDelta.isSaturated()}) reads {@code Long.MAX_VALUE} where the true leg is larger.</p>
 *
 * <p>Does not see: the CHART-vs-WORLD half of the clause (no WORLD-metric length ever reaches this
 * type — that is a type-system fact, not a runtime decision this tier could witness), and
 * {@code BlockDelta}'s own saturation reporting, which universe-model owns.</p>
 */
public class AbsolutePosTest {

    /**
     * A constant: the verdict's tolerance, in ulps of the expected value. The subject computes in
     * IEEE-754 double; the worst case is the beyond-a-long region, where the squared sum (order
     * 1e39..1e41) rounds before the sqrt: the analytic error there is under 2 ulp (a perfect square
     * with a representable root, the small-magnitude case, comes back exact), so 16 ulp leaves an
     * order of margin while still refusing the wrong answers this clause forbids — a clamped axis
     * reads Long.MAX_VALUE (9.2e18) where a true leg is 3.2e19, five orders past this bound.
     */
    private static final double TOLERANCE_ULPS = 16d;

    /**
     * The law of INV-MET-01 in one place: the separation is the true Euclidean distance of the
     * {@code (dSector*CELL + dLocal)} legs.
     *
     * <p>The expected value is computed from the experiment's declared sector and local deltas and
     * the contract's own arithmetic (one sector is {@link GalacticCoord#CELL} blocks, stated by the
     * clause's document), never from the subject: for the multi-leg cases the closed form of the
     * chosen geometry (3-4-12 is 13) is the oracle, a different computation than the subject's
     * square-and-root.</p>
     */
    private static void assertTrueSeparation(String region, AbsolutePos from, AbsolutePos to,
                                             double expectedBlocks) {
        double got = from.distanceTo(to);
        assertEquals("INV-MET-01 (" + region + "): the separation must be the true (dSector*CELL"
                        + " + dLocal) distance, expected " + expectedBlocks + " blocks, got " + got,
                expectedBlocks, got, Math.ulp(expectedBlocks) * TOLERANCE_ULPS);
    }

    /**
     * <b>A distance is the true sector-and-local separation, at any magnitude.</b>
     *
     * <p>This test fails if production breaks the contract that <b>a separation is measured from the
     * two deltas and neither wraps nor clamps</b> — the clause's own numbers: the product
     * {@code sector*CELL} overflows a {@code long} at 2.9e11 sectors while the sector itself reaches
     * 9.2e18, so a distance computed through a materialised absolute would wrap, and one computed
     * through the saturating block vector would clamp; both come back as confident small numbers.</p>
     *
     * <p>Regions visited, stated because the clause quantifies over magnitude: a position to itself
     * (the degenerate case); within one cell (the 3-4-12 Euclidean composition); the widest
     * separation one cell can hold; across a cell face, one block apart though named in different
     * cells, in both directions; several cells apart with sector and local opposed; just inside the
     * {@code long} boundary (the last sector delta whose product fits); beyond that boundary on both
     * signs, the lattice's own ceiling ({@code Long.MAX_VALUE} sectors), and the 3-4-12 shape at
     * magnitude. The arrangement checks read the sectors back off the positions, so a red names a
     * region that was really visited.</p>
     */
    @Pins("INV-MET-01")
    @RedWitness(member = "AbsolutePos#distanceSqTo",
            at = "double dx = (double) (other.sectorX - sectorX) * GalacticCoord.CELL + (other.localX - localX);",
            replacedBy = "double dx = (double) saturatingBlocks(other.sectorX - sectorX, other.localX - localX);",
            fails = "INV-MET-01 (beyond a long of blocks): the separation must be the true (dSector*CELL"
                    + " + dLocal) distance, expected 3.2E19 blocks, got 9.223372036854776E18",
            on = "2026-12-21")
    @Test
    public void aDistanceIsTheTrueSectorAndLocalSeparationAtAnyMagnitude() {
        // Region: the degenerate case — a position is at zero separation from itself.
        AbsolutePos origin = AbsolutePos.of(0L, 0L, 0L);
        assertTrueSeparation("a position to itself", origin, origin, 0.0);

        // Region: within one cell — the three legs compose as the Euclidean norm (3-4-12 => 13).
        assertTrueSeparation("within one cell, three legs",
                AbsolutePos.of(0L, 0L, 0L), AbsolutePos.of(3L, 4L, 12L), 13.0);

        // Region: the widest separation one cell can hold, HALF_CELL-1 down to -HALF on one axis.
        assertTrueSeparation("the widest in-cell separation",
                AbsolutePos.ofSectorLocal(7L, 0L, 0L, GalacticCoord.HALF_CELL - 1L, 0L, 0L),
                AbsolutePos.ofSectorLocal(7L, 0L, 0L, -GalacticCoord.HALF_CELL, 0L, 0L),
                (double) (GalacticCoord.CELL - 1L));

        // Region: across a cell face — one block apart though named in different cells, both ways.
        // A reading that compared cell names would put these CELL+1 apart; the contract says 1.
        AbsolutePos topOfCell = AbsolutePos.ofSectorLocal(0L, 0L, 0L,
                GalacticCoord.HALF_CELL - 1L, 0L, 0L);
        AbsolutePos bottomOfNext = AbsolutePos.ofSectorLocal(1L, 0L, 0L,
                -GalacticCoord.HALF_CELL, 0L, 0L);
        assertEquals("arrangement: the two really are named in different cells", 1L,
                bottomOfNext.sectorX() - topOfCell.sectorX());
        assertTrueSeparation("across a cell face, upwards", topOfCell, bottomOfNext, 1.0);
        assertTrueSeparation("across a cell face, downwards", bottomOfNext, topOfCell, 1.0);

        // Region: several cells apart, sector and local opposed (2*CELL - 3 blocks).
        assertTrueSeparation("several cells apart",
                AbsolutePos.ofSectorLocal(5L, -3L, 2L, 100L, -200L, 300L),
                AbsolutePos.ofSectorLocal(7L, -3L, 2L, 97L, -200L, 300L),
                (double) (2L * GalacticCoord.CELL - 3L));

        // Region: just inside the long boundary — the LAST sector delta whose product fits a long.
        long fitsExactly = Long.MAX_VALUE / GalacticCoord.CELL;
        assertTrueSeparation("just inside the long boundary",
                AbsolutePos.of(0L, 0L, 0L),
                AbsolutePos.ofSectorLocal(fitsExactly, 0L, 0L, 0L, 0L, 0L),
                (double) fitsExactly * GalacticCoord.CELL);

        // Region: beyond a long of blocks — past where sector*CELL fits, where a materialised
        // absolute wraps and a clamped vector saturates. This is the clause's own ground.
        long dSector = 1_000_000_000_000L; // 3.5 orders past the overflow point
        assertTrue("arrangement: the sector delta must be past where sector*CELL fits a long",
                dSector > Long.MAX_VALUE / GalacticCoord.CELL);
        assertTrueSeparation("beyond a long of blocks",
                AbsolutePos.of(0L, 0L, 0L),
                AbsolutePos.ofSectorLocal(dSector, 0L, 0L, 0L, 0L, 0L),
                (double) dSector * GalacticCoord.CELL);
        assertTrueSeparation("beyond a long of blocks, the negative direction",
                AbsolutePos.ofSectorLocal(dSector, 0L, 0L, 0L, 0L, 0L),
                AbsolutePos.of(0L, 0L, 0L),
                (double) dSector * GalacticCoord.CELL);

        // Region: the lattice's own ceiling — the 9.2e18 the sector itself reaches.
        assertTrueSeparation("the lattice ceiling",
                AbsolutePos.of(0L, 0L, 0L),
                AbsolutePos.ofSectorLocal(Long.MAX_VALUE, 0L, 0L, 0L, 0L, 0L),
                (double) Long.MAX_VALUE * GalacticCoord.CELL);

        // Region: the 3-4-12 shape at magnitude — the same law twelve orders up, legs of
        // 3, 4 and 12 cells-of-sectors; the closed form 13*leg is the oracle.
        double leg = (double) dSector * GalacticCoord.CELL;
        assertTrueSeparation("the 3-4-12 shape at magnitude",
                AbsolutePos.of(0L, 0L, 0L),
                AbsolutePos.ofSectorLocal(3L * dSector, 4L * dSector, 12L * dSector, 0L, 0L, 0L),
                13d * leg);
    }
}
