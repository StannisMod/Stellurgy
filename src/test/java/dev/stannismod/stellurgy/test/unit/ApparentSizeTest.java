package dev.stannismod.stellurgy.test.unit;

import dev.stannismod.stellurgy.client.render.planet.ApparentSize;
import dev.stannismod.stellurgy.space.DescentShell;
import dev.stannismod.stellurgy.test.contract.Pins;
import dev.stannismod.stellurgy.test.contract.RedWitness;
import dev.stannismod.stellurgy.util.AstronomicalBodyHelper;
import org.junit.Test;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

/**
 * A fed body is drawn at the angle it truly subtends, {@code asin(r / d)}, and never smaller than a
 * visible marker.
 */
public class ApparentSizeTest {

    /** A constant: a primitive. An Earth's radius in the chart blocks the feed sends. */
    private static final double EARTH_R = AstronomicalBodyHelper.EARTH_RADIUS_BLOCKS;

    /** A constant: a primitive. The floor on a 1377-pixel-tall frame showing Minecraft's default 70 degrees. */
    private static final double FLOOR = ApparentSize.markerHalfAngle(70.0d, 1377);

    /**
     * This test fails if {@code ApparentSize#markerHalfAngle} stops deciding that the floor is a couple of
     * PIXELS of the screen — and grows into a size that swallows a real disc: the Sun seen from Earth, half
     * a degree across, about ten pixels, must be drawn at its true angle and not at the floor.
     */
    @Pins("CON-C14-16")
    @RedWitness(member = "ApparentSize#markerHalfAngle", at = "(MARKER_DIAMETER_PIXELS / 2.0d)",
            replacedBy = "(MARKER_DIAMETER_PIXELS * 20.0d)",
            fails = "the Sun seen from Earth is drawn at its true angle", on = "2026-10-29")
    @Test
    public void theSunSeenFromEarthIsADiscAtItsTrueAngleNotAMarker() {
        double sunRadius = AstronomicalBodyHelper.EARTH_RADII_PER_SOLAR_RADIUS * EARTH_R;
        double oneAu = AstronomicalBodyHelper.DISTANCE_UNITS_PER_AU * (double) AstronomicalBodyHelper.BLOCKS_PER_DISTANCE_UNIT;
        double truth = Math.asin(sunRadius / oneAu);
        assertEquals("the Sun seen from Earth is drawn at its true angle", truth,
                ApparentSize.halfAngleFor(sunRadius, oneAu, FLOOR), 1e-12);
    }

    /**
     * This test fails if {@code ApparentSize#halfAngleFor} stops deciding that a body near enough to
     * show its size is drawn at the angle it truly subtends: an Earth seen from twice its descent shell —
     * where an entering ship spawns — is ~29.5 degrees in radius, and one seen from its own shell nearly
     * fills half the sky.
     */
    @Pins("CON-C14-16")
    @RedWitness(member = "ApparentSize#halfAngleFor", at = "Math.asin(ratio)",
            replacedBy = "Math.min(Math.asin(ratio), Math.atan(16.0d / 90.0d))",
            fails = "a body near enough to show its size is drawn at the angle it truly subtends",
            on = "2026-10-28")
    @Test
    public void aBodyNearEnoughToShowItsSizeIsDrawnAtItsTrueAngle() {
        double shell = EARTH_R * (1d + DescentShell.ATMOSPHERE_FRACTION);
        for (double d : new double[] {2d * shell, shell, 10d * shell, 50d * shell}) {
            double truth = Math.asin(EARTH_R / d);
            dev.stannismod.stellurgy.test.ArrangementFailure.requireArranged("the true angle at " + d
                    + " blocks must be above the floor", truth > FLOOR);
            assertEquals("a body near enough to show its size is drawn at the angle it truly subtends (at "
                    + d + " blocks)", truth, ApparentSize.halfAngleFor(EARTH_R, d, FLOOR), 1e-9);
        }
    }

    /**
     * This test fails if {@code ApparentSize#halfAngleFor} stops deciding that a body too far to see is
     * still drawn, at the floor, rather than at its true sub-pixel angle.
     */
    @Pins("CON-C14-16")
    @RedWitness(member = "ApparentSize#halfAngleFor",
            at = "Math.max(floorHalfAngle, Math.min(MAX_HALF_ANGLE, angle))",
            replacedBy = "Math.min(MAX_HALF_ANGLE, angle)",
            fails = "a body too far to see is still drawn at the floor", on = "2026-10-28")
    @Test
    public void aBodyTooFarToSeeIsStillDrawnAtTheFloor() {
        double far = 1.0e15d;
        dev.stannismod.stellurgy.test.ArrangementFailure.requireArranged(
                "the true angle there must be below the floor", Math.asin(EARTH_R / far) < FLOOR);
        assertEquals("a body too far to see is still drawn at the floor", FLOOR,
                ApparentSize.halfAngleFor(EARTH_R, far, FLOOR), 1e-12);
    }

    /**
     * This test fails if {@code ApparentSize#halfAngleFor} stops refusing a body with no radius — giving it
     * a size instead, a marker that would pass for a distant world.
     */
    @Pins("CON-C14-16")
    @RedWitness(member = "ApparentSize#halfAngleFor",
            at = "throw new IllegalArgumentException(\"a body with no radius (\" + radiusBlocks"
                    + " + \") has no angular size; it is not drawn as a sphere\");",
            replacedBy = "return floorHalfAngle;", fails = "a body with no radius", on = "2026-10-28")
    @Test
    public void aBodyWithNoRadiusHasNoAngularSize() {
        for (double r : new double[] {0d, -3d, Double.NaN}) {
            try {
                ApparentSize.halfAngleFor(r, 100_000d, FLOOR);
                org.junit.Assert.fail("a body with no radius (" + r + ") was given an angular size");
            } catch (IllegalArgumentException refused) {
                // the decision under test
            }
        }
    }

    /**
     * This test fails if {@code ApparentSize#halfAngleFor} stops deciding that a distance that could not
     * be measured — or an observer at or inside the surface — is drawn as near as the representation
     * allows, rather than silently vanishing from the sky.
     */
    @Test
    public void aNonsenseDistanceIsTreatedAsNearRatherThanInvisible() {
        assertEquals(ApparentSize.MAX_HALF_ANGLE, ApparentSize.halfAngleFor(EARTH_R, Double.NaN, FLOOR), 1e-12);
        assertEquals(ApparentSize.MAX_HALF_ANGLE, ApparentSize.halfAngleFor(EARTH_R, -5d, FLOOR), 1e-12);
        assertEquals(ApparentSize.MAX_HALF_ANGLE, ApparentSize.halfAngleFor(EARTH_R, 0d, FLOOR), 1e-12);
        assertEquals(ApparentSize.MAX_HALF_ANGLE, ApparentSize.halfAngleFor(EARTH_R, EARTH_R / 2d, FLOOR), 1e-12);
    }

    @dev.stannismod.stellurgy.test.contract.Pins("CON-C14-17")
    @dev.stannismod.stellurgy.test.contract.RedWitness(member = "ApparentSize#formatChartDistance",
            at = "* AstronomicalBodyHelper.METRES_PER_CHART_BLOCK", replacedBy = "/ AstronomicalBodyHelper.METRES_PER_CHART_BLOCK",
            fails = "displayed chart ranges preserve physical length within their printed unit's rounding", on = "2026-12-07")
    @dev.stannismod.stellurgy.test.contract.RedWitness(member = "ApparentSize#formatDistance",
            at = "d / 1_000d", replacedBy = "d / 100d",
            fails = "displayed chart ranges preserve physical length within their printed unit's rounding", on = "2026-12-07")
    @dev.stannismod.stellurgy.test.contract.RedWitness(member = "ApparentSize#formatDistance",
            at = "d / 1_000_000d", replacedBy = "d / 100_000d",
            fails = "displayed chart ranges preserve physical length within their printed unit's rounding", on = "2026-12-07")
    @dev.stannismod.stellurgy.test.contract.RedWitness(member = "ApparentSize#formatDistance",
            at = "d / 1_000_000_000d", replacedBy = "d / 100_000_000d",
            fails = "displayed chart ranges preserve physical length within their printed unit's rounding", on = "2026-12-07")
    @Test
    public void aDisplayedChartRangeKeepsItsPhysicalLengthWithoutSharingTheFormatterOracle() {
        java.util.Map<String, Double> metresPerUnit = new java.util.LinkedHashMap<>();
        metresPerUnit.put("m", 1D);
        metresPerUnit.put("km", 1_000D);
        metresPerUnit.put("Mm", 1_000_000D);
        metresPerUnit.put("Gm", 1_000_000_000D);
        java.util.List<Double> inputs = new java.util.ArrayList<>(java.util.Arrays.asList(-1D, 0D, 1.0E-6D,
                0.5D / AstronomicalBodyHelper.METRES_PER_CHART_BLOCK, 1D, 1.0E18D));
        java.util.Random random = new java.util.Random(629L);
        for (int i = 0; i < 512; i++) inputs.add(Math.pow(10D, -6D + 24D * random.nextDouble()));
        java.util.Set<String> seenUnits = new java.util.HashSet<>();
        boolean correct = true;
        for (double blocks : inputs) {
            String[] printed = ApparentSize.formatChartDistance(blocks).split(" ");
            if (printed.length != 2 || !metresPerUnit.containsKey(printed[1])) { correct = false; continue; }
            seenUnits.add(printed[1]);
            double unitMetres = metresPerUnit.get(printed[1]);
            double expectedMetres = Math.max(0D, blocks) * AstronomicalBodyHelper.METRES_PER_CHART_BLOCK;
            // Whole printed units have a half-unit rounding interval; ulps cover double arithmetic.
            double toleranceMetres = unitMetres / 2D + 8D * Math.ulp(expectedMetres);
            try {
                double displayedMetres = Long.parseLong(printed[0]) * unitMetres;
                correct &= Math.abs(displayedMetres - expectedMetres) <= toleranceMetres;
            } catch (NumberFormatException invalidLength) { correct = false; }
        }
        System.out.println("SKY range units=" + seenUnits + " inputs=" + inputs.size());
        assertTrue("displayed chart ranges preserve physical length within their printed unit's rounding",
                correct && seenUnits.containsAll(metresPerUnit.keySet()));
    }

    @Test
    public void aDistanceLabelIsLegibleAcrossTheWholeRange() {
        // The label has to read at a glance over six decades; "1183472901 m" does not.
        assertEquals("500 m", ApparentSize.formatDistance(500d));
        assertEquals("120 km", ApparentSize.formatDistance(120_000d));
        assertEquals("45 Mm", ApparentSize.formatDistance(45_000_000d));
        assertEquals("12 Gm", ApparentSize.formatDistance(12_000_000_000d));
    }

    /**
     * This test fails if production breaks the contract that a range shown to a pilot is a range in
     * the units the label claims — so a chart length is converted before it is printed under a unit
     * of length, rather than having its block count relabelled as metres.
     */
    @Test
    public void aChartRangeIsPrintedInRealUnitsAndNotInBlocksWearingThem() {
        // One chart block is 250 m, so the two forms of the same call must differ by exactly that.
        assertEquals(ApparentSize.formatDistance(500d * AstronomicalBodyHelper.METRES_PER_CHART_BLOCK),
                ApparentSize.formatChartDistance(500d));
        assertEquals("125 km", ApparentSize.formatChartDistance(500d));

        // The measured case: Earth read from a parked ship at 5 657 554 chart blocks. Printing the
        // block count gave "6 Mm"; the range is 1.414e9 m, which this ladder spells "1414 Mm"
        // (the Gm step is at 10 Gm, so a gigametre-scale range still reads in Mm).
        assertEquals("1414 Mm", ApparentSize.formatChartDistance(5_657_554d));

        // A negative range is clamped before conversion, not after — the sign must not survive the
        // multiply and come back as a large positive number.
        assertEquals("0 m", ApparentSize.formatChartDistance(-1d));
    }
}
