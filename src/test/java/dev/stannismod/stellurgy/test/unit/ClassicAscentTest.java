package dev.stannismod.stellurgy.test.unit;

import dev.stannismod.stellurgy.util.ClassicAscent;
import dev.stannismod.stellurgy.test.contract.Pins;
import org.junit.Test;

import static org.junit.Assert.*;

/** Discrete powered climb and coast, independent of registries, world and fuel choice. */
public class ClassicAscentTest {
    @Test
    @Pins("INV-RKT-27")
    @dev.stannismod.stellurgy.test.contract.RedWitness(verdict = "coast", member = "dev.stannismod.stellurgy.util.ClassicAscent#reachesTransferLine",
            at = "return climbed + coast > heightBlocks;", replacedBy = "return climbed > heightBlocks;",
            fails = "strict crossing", on = "2026-11-25")
    @dev.stannismod.stellurgy.test.contract.RedWitness(verdict = "strict crossing", member = "dev.stannismod.stellurgy.util.ClassicAscent#reachesTransferLine",
            at = "return climbed + coast > heightBlocks;", replacedBy = "return climbed + coast >= heightBlocks;",
            fails = "strict crossing", on = "2026-11-25")
    public void constantBurnsReachExactlyTheirDiscreteApex() {
        int boundaries = 0;
        for (int ticks = 0; ticks <= 80; ticks++) {
            for (int accelerationUnits = 1; accelerationUnits <= 5; accelerationUnits++) {
                double acceleration = accelerationUnits / 8d;
                double gravity = 0.125d;
                double endVelocity = ticks * acceleration;
                double rising = Math.max(0, endVelocity / gravity - 1);
                double apex = acceleration * ticks * (ticks + 1) / 2
                        + rising * endVelocity - gravity * rising * (rising + 1) / 2;
                for (double target : new double[]{Math.nextDown(apex), apex, Math.nextUp(apex)}) {
                    assertEquals("strict crossing at " + apex + ", target " + target,
                            target < apex, ClassicAscent.reachesTransferLine(target, 0, gravity,
                                    ticks, step -> acceleration));
                    boundaries++;
                }
            }
        }
        assertEquals(1215, boundaries);
    }

    @Test
    @Pins("INV-RKT-27")
    @dev.stannismod.stellurgy.test.contract.RedWitness(verdict = "burn before acceleration", member = "dev.stannismod.stellurgy.util.ClassicAscent#reachesTransferLine",
            at = "accelerationAfterBurn.applyAsDouble(step + 1)", replacedBy = "accelerationAfterBurn.applyAsDouble(step)",
            fails = "later burns use their post-burn acceleration", on = "2026-11-25")
    public void laterAccelerationAndCoastRemainAvailableAfterTheFuelIsSpent() {
        // Three burns at 1, 2, 3 produce velocity 6 and height 10;
        // gravity 1 adds five rising steps (5+4+3+2+1), giving apex 25.
        assertTrue("later burns use their post-burn acceleration",
                ClassicAscent.reachesTransferLine(24.999, 0, 1, 3, step -> step));
        assertFalse(ClassicAscent.reachesTransferLine(25, 0, 1, 3, step -> step));
        assertFalse(ClassicAscent.reachesTransferLine(24.999, 0, 1, 3, step -> 1));
        assertTrue(ClassicAscent.reachesTransferLine(1e12, 2, 0, 0, step -> 0));
        assertFalse(ClassicAscent.reachesTransferLine(1, 0, 0, 0, step -> 0));
    }
}
