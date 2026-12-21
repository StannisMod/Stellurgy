package dev.stannismod.stellurgy.test.unit;

import dev.stannismod.stellurgy.environment.PointMassGravity;
import dev.stannismod.stellurgy.test.contract.Pins;
import dev.stannismod.stellurgy.util.AstronomicalBodyHelper;
import org.junit.Test;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.fail;

/**
 * The one law of a body's own gravity: the surface value held flat at and below the surface, the
 * inverse square of the radius over distance above it. Every consumer — the entity mixin's baseline,
 * the space cells, the ships' physics, the rocket ascent — reads this same function, so its pins are
 * the pins of all of them.
 */
public class PointMassGravityTest {

    @Test
    @Pins("MECH-ENV-20")
    @dev.stannismod.stellurgy.test.contract.RedWitness(member = "PointMassGravity#perGAt(double,double,double)",
            at = "return surfacePerG;",
            replacedBy = "return surfacePerG / 4d;",
            fails = "the surface value is held flat at and below the surface", on = "2026-12-21")
    public void theSurfaceValueIsHeldFlatAtAndBelowTheSurface() {
        PointMassGravity law = PointMassGravity.of(0.5d, 1000d);
        assertEquals("at the centre", 0.5d, law.perGAt(0d), 0d);
        assertEquals("at half the radius, underground", 0.5d, law.perGAt(500d), 0d);
        assertEquals("at the surface itself", 0.5d, law.perGAt(1000d), 0d);
    }

    @Test
    @Pins("MECH-ENV-20")
    public void gravityAboveTheSurfaceFallsAsTheInverseSquareOfDistance() {
        PointMassGravity law = PointMassGravity.of(2d, 100d);
        assertEquals("at twice the radius, a quarter", 0.5d, law.perGAt(200d), 1e-12);
        assertEquals("at ten radii, a hundredth", 0.02d, law.perGAt(1000d), 1e-12);
        assertEquals("at a hundred radii, four orders down — the span across an influence zone",
                2e-4d, law.perGAt(10000d), 1e-15);
        // The stored law and the two-number form are ONE formula: the descriptor's numbers answer
        // exactly what the captured law does.
        assertEquals(0.5d, PointMassGravity.perGAt(2d, 100d, 200d), 0d);
    }

    @Test
    @Pins({"MECH-ENV-20", "BODY-19"})
    @dev.stannismod.stellurgy.test.contract.RedWitness(member = "PointMassGravity#perGAt(double,double,double)",
            at = "return surfacePerG * ratio * ratio;",
            replacedBy = "return surfacePerG;",
            fails = "at Earth's own line a craft still weighs most of its surface weight", on = "2026-12-21")
    public void atEarthsOwnLineACraftStillWeighsMostOfItsSurfaceWeight() {
        // Earth: surface gravity one gee, radius 6 378 137 m, its orbit line 100 112 world blocks
        // above surface level. There is no parking in the atmosphere: the line is not a place a
        // craft stops weighing anything — (1/(1 + 100112/6378137))² = 0.9693 gee.
        double perG = PointMassGravity.perGAt(1d, AstronomicalBodyHelper.EARTH_RADIUS_METRES,
                AstronomicalBodyHelper.EARTH_RADIUS_METRES + 100_112d);
        assertEquals(0.969d, perG, 5e-4d);
    }

    @Test
    @Pins("BODY-19")
    public void aBodyThatIsNotASphereDefinesNoLaw() {
        // A belt, a point of interest: no radius, no surface to stand on, no outside to fall
        // towards. Such a body defines no law — the cell it stands in is weightless by absence —
        // and the law says so by refusing to be constructed, never by inventing a number.
        try {
            PointMassGravity.of(1d, 0d);
            fail("a body with no radius must be refused, not lawed");
        } catch (IllegalArgumentException refused) {
            // the refusal is the answer
        }
        try {
            PointMassGravity.of(1d, -6378137d);
            fail("a negative radius is no radius");
        } catch (IllegalArgumentException refused) {
            // the refusal is the answer
        }
        try {
            PointMassGravity.of(Double.NaN, 6378137d);
            fail("a surface gravity that is not a number would reach a solver as a vanished craft");
        } catch (IllegalArgumentException refused) {
            // the refusal is the answer
        }
    }
}
