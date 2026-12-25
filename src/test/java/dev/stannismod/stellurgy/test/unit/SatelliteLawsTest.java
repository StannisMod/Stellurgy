package dev.stannismod.stellurgy.test.unit;

import dev.stannismod.stellurgy.api.DataStorage;
import dev.stannismod.stellurgy.api.satellite.InstrumentSubject;
import dev.stannismod.stellurgy.api.satellite.ReleaseWant;
import dev.stannismod.stellurgy.api.satellite.SatelliteBase;
import dev.stannismod.stellurgy.api.satellite.SatelliteOrbit;
import dev.stannismod.stellurgy.environment.BodyRotation;
import dev.stannismod.stellurgy.environment.MagnetosphereDerivation;
import dev.stannismod.stellurgy.environment.PlanetEnvironment;
import dev.stannismod.stellurgy.satellite.DoseReadings;
import dev.stannismod.stellurgy.satellite.Downlink;
import dev.stannismod.stellurgy.satellite.FailureJournal;
import dev.stannismod.stellurgy.satellite.HeldModel;
import dev.stannismod.stellurgy.satellite.RadiationWear;
import dev.stannismod.stellurgy.satellite.SatelliteAccrual;
import dev.stannismod.stellurgy.satellite.SatelliteAttitude;
import dev.stannismod.stellurgy.satellite.SatelliteBiomeChanger;
import dev.stannismod.stellurgy.satellite.SatelliteComposition;
import dev.stannismod.stellurgy.satellite.SatelliteData;
import dev.stannismod.stellurgy.satellite.SatelliteDensity;
import dev.stannismod.stellurgy.satellite.SatelliteDosimeter;
import dev.stannismod.stellurgy.satellite.SatelliteLife;
import dev.stannismod.stellurgy.satellite.SatelliteMassScanner;
import dev.stannismod.stellurgy.satellite.SatelliteMicrowaveEnergy;
import dev.stannismod.stellurgy.satellite.SatelliteOptical;
import dev.stannismod.stellurgy.satellite.SatelliteOreMapping;
import dev.stannismod.stellurgy.satellite.SatellitePlacement;
import dev.stannismod.stellurgy.satellite.SatelliteWeatherController;
import dev.stannismod.stellurgy.space.AbsolutePos;
import dev.stannismod.stellurgy.test.MinecraftBootstrap;
import dev.stannismod.stellurgy.test.contract.Pins;
import dev.stannismod.stellurgy.test.contract.RedWitness;
import dev.stannismod.stellurgy.test.contract.Regions;
import dev.stannismod.stellurgy.tile.satellite.TerminalReadout;
import dev.stannismod.stellurgy.util.WeightEngine;
import net.minecraft.nbt.NBTTagCompound;
import net.minecraft.nbt.NBTTagList;
import org.joml.Vector3d;
import org.joml.Vector3dc;
import org.junit.BeforeClass;
import org.junit.Test;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import java.util.Optional;
import java.util.SplittableRandom;
import java.util.TreeSet;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;
import static org.junit.Assert.fail;

/**
 * The laws of a satellite on its orbit (`satellite`): INV-SAT-11..15, of the dose on its parts:
 * INV-SAT-21, -23..-25, -27..-31, of the quantity a data satellite collects, INV-SAT-34, of the
 * downlink: INV-SAT-35..37, and of the readout's pages: INV-SAT-40. Of the ship-side release's own
 * elements, C34-1..C34-6: the sixth element, the orbit through a position, the inclinations a
 * latitude admits, the position a displacement realizes, and the per-type want.
 *
 * <p>Every orbit here is released by production ({@link SatelliteOrbit#releasedAt}) about a body the test
 * states — a gravitational parameter, a radius, a rotation — and every expected value is the test's own
 * Kepler and vector arithmetic on those inputs. What it does NOT see: where production takes a body's
 * mass, radius and rotation from, the universe lookup that finds the body and its stars, and the entity
 * that carries the attitude to a client — those are the wiring, held in the harness.</p>
 */
public class SatelliteLawsTest {

    /** Earth's gravitational parameter, m³/s² — an input of the experiment. */
    private static final double EARTH_GM = 3.986004418e14d;
    /** A 400 km orbit about Earth's 6 371 km, m — an input of the experiment. */
    private static final double LOW_ORBIT_RADIUS_M = 6.771e6d;
    /** Seconds per tick, one game day standing for one Earth day — MECH-SAT-14's convention. */
    private static final double SECONDS_PER_TICK = 3.6d;
    /** One turn of the body, ticks — an input of the experiment: an Earth day. */
    private static final long ROTATION_TICKS = 24_000L;
    /** Metres per chart block: the scale MECH-SAT-15 carries a place onto the cell's axes at. */
    private static final double METRES_PER_BLOCK = 250d;
    /** Ticks at which satellites are released: the start of a turn, and three points inside it. A fresh array each call. */
    private static long[] releaseTicks() {
        return new long[]{0L, 7_000L, 13_333L, 23_999L};
    }

    @BeforeClass
    public static void bootstrap() {
        MinecraftBootstrap.ensure();
    }

    private static BodyRotation earthDay() {
        return BodyRotation.of(ROTATION_TICKS, 0d);
    }

    /** The orbit's period in ticks by Kepler's third law, unrounded. */
    private static double keplerPeriodTicks(double radiusM) {
        return 2d * Math.PI * Math.sqrt(radiusM * radiusM * radiusM / EARTH_GM) / SECONDS_PER_TICK;
    }

    /**
     * Meridian 0's angle at {@code tick}, the body turning once a day from angle zero at tick zero, clockwise
     * about z — the way a body turns (`environment` MECH-ENV-06).
     */
    private static double meridianAt(long tick) {
        return -2d * Math.PI * Math.floorMod(tick, ROTATION_TICKS) / ROTATION_TICKS;
    }

    /**
     * A body-centred release position at latitude {@code latitudeDeg} (north positive, so north is
     * −z — the frame {@code Downlink.under} measures latitude in) and longitude
     * {@code longitudeDeg}, at the low orbit's radius — an input of the experiment.
     */
    private static Vector3d positionAtLatitude(double latitudeDeg, double longitudeDeg) {
        double latitude = Math.toRadians(latitudeDeg);
        double longitude = Math.toRadians(longitudeDeg);
        return new Vector3d(Math.cos(latitude) * Math.cos(longitude),
                Math.cos(latitude) * Math.sin(longitude), -Math.sin(latitude))
                .mul(LOW_ORBIT_RADIUS_M);
    }

    /** The angle from {@code b} to {@code a} as one turn's worth of difference, in (−π, π]. */
    private static double angleFrom(double a, double b) {
        double difference = (a - b) % (2d * Math.PI);
        if (difference > Math.PI) {
            difference -= 2d * Math.PI;
        }
        if (difference <= -Math.PI) {
            difference += 2d * Math.PI;
        }
        return difference;
    }

    /**
     * INV-SAT-11: at every tick the position lies at the orbit's radius; one Kepler period on, it is where it
     * was; at release it lies at the node under meridian 0; a quarter period after the node, at the
     * latitude of its inclination.
     *
     * <p>A tick is the clock's quantum, and a period is not a whole number of ticks: comparing across one
     * rounded period or quarter leaves up to half a tick of motion, which bounds those two checks.</p>
     */
    @Pins("INV-SAT-11")
    @Regions(of = "INV-SAT-11", value = {"equatorial", "inclined", "polar", "retrograde", "u0 ≠ 0"})
    @RedWitness(verdict = "latitude", member = "SatelliteOrbit#positionAt", at = "sinU * Math.sin(inclinationRad)",
            replacedBy = "-sinU * Math.sin(inclinationRad)", fails = "INV-SAT-11: a quarter", on = "2026-10-21")
    @RedWitness(verdict = "node", member = "SatelliteOrbit#releasedAt", at = "rotation.angleAt(tick)",
            replacedBy = "0d", fails = "INV-SAT-11: at release", on = "2026-10-21")
    @RedWitness(verdict = "period", member = "SatelliteOrbit#meanMotionPerTick",
            at = "muM3S2 / (radiusM * radiusM * radiusM)", replacedBy = "muM3S2 / (radiusM * radiusM)",
            fails = "INV-SAT-11: one period", on = "2026-10-21")
    @Test
    public void thePhaseIsTheClocks() {
        double r = LOW_ORBIT_RADIUS_M;
        double period = keplerPeriodTicks(r);
        // Half a tick of motion along the orbit, as a distance: what rounding a period to ticks can leave.
        double halfTickArc = r * Math.PI / period;
        double[] inclinationsDeg = {0d, 51.6d, 90d, 120d};
        int[] visited = new int[inclinationsDeg.length];
        long[] releases = releaseTicks();
        for (int k = 0; k < inclinationsDeg.length; k++) {
            double inclination = Math.toRadians(inclinationsDeg[k]);
            for (long release : releases) {
                SatelliteOrbit orbit = SatelliteOrbit.releasedAt(r, inclination, EARTH_GM, earthDay(), release);
                String c = " (i=" + inclinationsDeg[k] + "°, released at " + release + ")";

                for (long t = release; t < release + 2L * Math.round(period); t += 97L) {
                    assertEquals("INV-SAT-11: off its radius at " + t + c, r, orbit.positionAt(t).length(), r * 1e-12d);
                }

                Vector3dc atRelease = orbit.positionAt(release);
                double node = meridianAt(release);
                Vector3d expectedNode = new Vector3d(Math.cos(node), Math.sin(node), 0d).mul(r);
                assertTrue("INV-SAT-11: at release it is not at the node under meridian 0" + c + ": " + atRelease
                        + " vs " + expectedNode, atRelease.distance(expectedNode) <= r * 1e-12d);

                Vector3dc later = orbit.positionAt(release + Math.round(period));
                assertTrue("INV-SAT-11: one period on, it is " + later.distance(atRelease) + " m from where it was" + c,
                        later.distance(atRelease) <= halfTickArc);

                Vector3dc quarter = orbit.positionAt(release + Math.round(period / 4d));
                assertEquals("INV-SAT-11: a quarter period after the node it is not at its inclination's latitude" + c,
                        r * Math.sin(inclination), quarter.z(), halfTickArc);
                visited[k]++;
            }
        }
        for (int k = 0; k < visited.length; k++) {
            assertEquals("arrangement: every inclination region visited at every release tick",
                    releases.length, visited[k]);
        }

        // C34-1's law at u0 ≠ 0 (INV-SAT-11's last region): released THROUGH a position, the orbit
        // keeps the clock's law — on its radius, back after one period — with the epoch argument
        // the position set.
        Vector3d throughPosition = positionAtLatitude(30d, 40d);
        SatelliteOrbit through = SatelliteOrbit.releasedThrough(throughPosition, Math.toRadians(60d),
                EARTH_GM, earthDay(), 7_000L);
        for (long t = 7_000L; t < 7_000L + 2L * Math.round(period); t += 97L) {
            assertEquals("INV-SAT-11: off its radius at " + t + " (released through a position)",
                    r, through.positionAt(t).length(), r * 1e-12d);
        }
        Vector3dc backThrough = through.positionAt(7_000L + Math.round(period));
        assertTrue("INV-SAT-11: one period on, a release through a position is "
                + backThrough.distance(throughPosition) + " m from where it was released",
                backThrough.distance(throughPosition) <= halfTickArc);
    }

    /**
     * INV-SAT-12: the standing point lies at the orbit's radius along its place at release, and carrying it
     * onto the cell's axes keeps every length and the handedness of the frame: the body's x, y and z
     * become cell vectors whose cross product of the first two is the third.
     */
    @Pins("INV-SAT-12")
    @RedWitness(member = "SatellitePlacement#cellOffsetBlocks", at = "Math.round(-metres.y() / perBlock)",
            replacedBy = "Math.round(metres.y() / perBlock)", fails = "INV-SAT-12: the cell's axes", on = "2026-10-21")
    @Test
    public void standingStillIsOrbiting() {
        for (long release : releaseTicks()) {
            SatelliteOrbit orbit = SatelliteOrbit.releasedAt(LOW_ORBIT_RADIUS_M, Math.toRadians(51.6d), EARTH_GM,
                    earthDay(), release);
            Vector3dc standing = orbit.standingOffset();
            assertTrue("INV-SAT-12: the standing point is not its place at release (released at " + release + ")",
                    standing.distance(orbit.positionAt(release)) <= LOW_ORBIT_RADIUS_M * 1e-12d);
            long[] blocks = SatellitePlacement.cellOffsetBlocks(standing);
            double length = Math.sqrt((double) blocks[0] * blocks[0] + (double) blocks[1] * blocks[1]
                    + (double) blocks[2] * blocks[2]);
            // Rounding each axis to a whole block moves the point by at most half a block's diagonal.
            assertEquals("INV-SAT-12: the cell's axes changed its distance from the body (released at " + release + ")",
                    LOW_ORBIT_RADIUS_M / METRES_PER_BLOCK, length, Math.sqrt(3d) / 2d);
        }

        Vector3d x = cell(new Vector3d(1e6d, 0d, 0d));
        Vector3d y = cell(new Vector3d(0d, 1e6d, 0d));
        Vector3d z = cell(new Vector3d(0d, 0d, 1e6d));
        Vector3d xCrossY = new Vector3d(x).cross(y).normalize();
        assertTrue("INV-SAT-12: the cell's axes do not keep the frame's handedness: x × y = " + xCrossY + ", z = " + z,
                xCrossY.distance(new Vector3d(z).normalize()) < 1e-9d);
        assertEquals("INV-SAT-12: the cell's axes changed a length", 1e6d / METRES_PER_BLOCK, x.length(), 0.5d);
        assertEquals("INV-SAT-12: the cell's axes changed a length", 1e6d / METRES_PER_BLOCK, y.length(), 0.5d);
        assertEquals("INV-SAT-12: the cell's axes changed a length", 1e6d / METRES_PER_BLOCK, z.length(), 0.5d);
        assertEquals("INV-SAT-12: the spin axis is not the cell's up", 1d, new Vector3d(z).normalize().y, 1e-12d);
    }

    private static Vector3d cell(Vector3dc metres) {
        long[] b = SatellitePlacement.cellOffsetBlocks(metres);
        return new Vector3d(b[0], b[1], b[2]);
    }

    /**
     * INV-SAT-13: released onto one orbit at two ticks of one turn, two satellites stand apart, by the angle
     * the body turned between the two releases; at one tick, at one point.
     */
    @Pins("INV-SAT-13")
    @RedWitness(member = "SatelliteOrbit#releasedAt", at = "rotation.angleAt(tick)", replacedBy = "0d",
            fails = "INV-SAT-13: released", on = "2026-10-21")
    @Test
    public void releasesAtDifferentTicksStandApart() {
        double inclination = Math.toRadians(51.6d);
        long[] releases = releaseTicks();
        for (int a = 0; a < releases.length; a++) {
            for (int b = 0; b < releases.length; b++) {
                Vector3dc first = SatelliteOrbit.releasedAt(LOW_ORBIT_RADIUS_M, inclination, EARTH_GM, earthDay(),
                        releases[a]).standingOffset();
                Vector3dc second = SatelliteOrbit.releasedAt(LOW_ORBIT_RADIUS_M, inclination, EARTH_GM, earthDay(),
                        releases[b]).standingOffset();
                double turned = meridianAt(releases[b]) - meridianAt(releases[a]);
                double expectedApart = 2d * LOW_ORBIT_RADIUS_M * Math.abs(Math.sin(turned / 2d));
                assertEquals("INV-SAT-13: released at " + releases[a] + " and " + releases[b]
                                + ", they stand " + first.distance(second) + " m apart",
                        expectedApart, first.distance(second), LOW_ORBIT_RADIUS_M * 1e-9d);
            }
        }
    }

    /**
     * C34-1: the phase is the angle from the ascending node; at the epoch it is the argument of
     * latitude the position set, it advances at √(μ/r³) — one tick standing for 3.6 s — and it is
     * wrapped into [0, 2π). A position ON the node under meridian 0 releases onto the node-start
     * factory's own orbit: u0 = 0 is one case of one law, not a law of its own.
     *
     * <p>Every expected phase is the test's own spherical arithmetic on the staged position and
     * inclination — the ascending-branch argument of latitude of the position — never a value read
     * back from the orbit.</p>
     */
    @Pins("C34-1")
    @Regions(of = "C34-1", value = {"u0 = 0", "u0 ≠ 0", "wrap", "one period"})
    @RedWitness(verdict = "the epoch's argument", member = "SatelliteOrbit#phaseAt",
            at = "epochPhaseRad + meanMotionPerTick() * (tick - epochTick)",
            replacedBy = "meanMotionPerTick() * (tick - epochTick)",
            fails = "C34-1: at the epoch the phase is not the position's argument of latitude", on = "2026-12-21")
    @Test
    public void thePhaseIsTheClocksThroughItsEpochArgument() {
        double meanMotion = 2d * Math.PI / keplerPeriodTicks(LOW_ORBIT_RADIUS_M);
        long periodTicks = Math.round(keplerPeriodTicks(LOW_ORBIT_RADIUS_M));
        Object[][] rows = {
                {"north mid-latitude", 30d, 40d, 60d},
                {"south mid-latitude", -45d, 130d, 90d},
                {"the boundary inclination", 30d, -70d, 30d},
                {"the pole", 90d, 0d, 90d},
        };
        for (Object[] row : rows) {
            Vector3d position = positionAtLatitude((Double) row[1], (Double) row[2]);
            double inclination = Math.toRadians((Double) row[3]);
            // The argument of latitude the ascending branch gives the position: sin u0 is the
            // height over the equator in units of sin i, and the rising half is the asin of it.
            double u0 = Math.asin(position.z() / LOW_ORBIT_RADIUS_M / Math.sin(inclination));
            for (long release : releaseTicks()) {
                SatelliteOrbit orbit = SatelliteOrbit.releasedThrough(position, inclination, EARTH_GM,
                        earthDay(), release);
                String c = " (" + row[0] + ", released at " + release + ")";
                assertEquals("C34-1: at the epoch the phase is not the position's argument of latitude" + c,
                        0d, Math.abs(angleFrom(orbit.phaseAt(release), u0)), 1e-9d);
                for (long delta : new long[]{1L, 97L, 1_000L}) {
                    assertEquals("C34-1: the phase does not advance at √(μ/r³) over " + delta + " ticks" + c,
                            0d, Math.abs(angleFrom(orbit.phaseAt(release + delta), u0 + meanMotion * delta)), 1e-9d);
                }
                for (long t : new long[]{release + 9_999L, release - 500L, release + 5L * periodTicks}) {
                    double phase = orbit.phaseAt(t);
                    assertTrue("C34-1: the phase " + phase + " is not wrapped into [0, 2π)" + c,
                            phase >= 0d && phase < 2d * Math.PI);
                }
                assertEquals("C34-1: one period on, the phase has not come round" + c, 0d,
                        Math.abs(angleFrom(orbit.phaseAt(release + periodTicks), u0)), meanMotion / 2d);
            }
        }

        // u0 = 0: a position on the node under meridian 0 releases onto the node-start factory's
        // own orbit — the two factories are one law.
        for (long release : releaseTicks()) {
            double node = meridianAt(release);
            Vector3d atNode = new Vector3d(Math.cos(node), Math.sin(node), 0d).mul(LOW_ORBIT_RADIUS_M);
            SatelliteOrbit through = SatelliteOrbit.releasedThrough(atNode, Math.toRadians(40d), EARTH_GM,
                    earthDay(), release);
            SatelliteOrbit nodeStart = SatelliteOrbit.releasedAt(LOW_ORBIT_RADIUS_M, Math.toRadians(40d),
                    EARTH_GM, earthDay(), release);
            for (long t = release; t < release + 2L * periodTicks; t += 97L) {
                assertTrue("C34-1: a node-start through-release is not the node-start factory's orbit at " + t,
                        through.positionAt(t).distance(nodeStart.positionAt(t)) <= LOW_ORBIT_RADIUS_M * 1e-9d);
            }
        }
    }

    /**
     * C34-2: a release through a position is put on the plane inclined as asked that CONTAINS the
     * position — the radius is the position's own distance, the satellite starts AT that position
     * on the ascending branch, an equatorial inclination keeps the node-start node rule carrying
     * the longitude in the phase, and an inclination the latitude does not admit, or one outside
     * 0–180°, is refused naming the admissible range and the latitude.
     */
    @Pins("C34-2")
    @Regions(of = "C34-2", value = {"ascending branch", "equatorial", "retrograde equatorial",
            "boundary i = |φ|", "pole", "both hemispheres", "inadmissible", "outside 0–180"})
    @RedWitness(verdict = "starts at that position", member = "SatelliteOrbit#releasedThrough",
            at = "double node = Math.atan2(py, px) - Math.atan2(sinU * cosI, Math.cos(u0));",
            replacedBy = "double node = Math.atan2(py, px);",
            fails = "C34-2: the satellite does not start at the position (north mid-latitude", on = "2026-12-21")
    @RedWitness(verdict = "the equatorial node rule", member = "SatelliteOrbit#releasedThrough",
            at = "double node = rotation.angleAt(tick);", replacedBy = "double node = rotation.angleAt(tick) + 0.5d;",
            fails = "C34-2: an equatorial through-release does not keep the node-start node rule", on = "2026-12-21")
    @RedWitness(verdict = "the rising half", member = "SatelliteOrbit#releasedThrough",
            at = "double u0 = Math.asin(sinU);", replacedBy = "double u0 = Math.PI - Math.asin(sinU);",
            fails = "C34-2: the release sits on the descending half (north mid-latitude", on = "2026-12-21")
    @Test
    public void aReleaseThroughAPositionStartsAtThatPosition() {
        Object[][] rows = {
                {"north mid-latitude", 30d, 40d, 60d},
                {"south mid-latitude", -45d, 130d, 90d},
                {"the boundary i = |φ|, north", 30d, -70d, 30d},
                {"the boundary i = |φ|, south", -60d, 10d, 120d},
                {"equatorial, inclined plane", 0d, 55d, 25d},
                {"equatorial", 0d, 55d, 0d},
                {"retrograde equatorial", 0d, 55d, 180d},
                {"the north pole", 90d, 0d, 90d},
                {"the south pole", -90d, 0d, 90d},
        };
        for (Object[] row : rows) {
            Vector3d position = positionAtLatitude((Double) row[1], (Double) row[2]);
            double inclination = Math.toRadians((Double) row[3]);
            for (long release : releaseTicks()) {
                SatelliteOrbit orbit = SatelliteOrbit.releasedThrough(position, inclination, EARTH_GM,
                        earthDay(), release);
                String c = " (" + row[0] + ", released at " + release + ")";
                Vector3dc started = orbit.positionAt(release);
                assertTrue("C34-2: the satellite does not start at the position" + c + ": " + started
                        + " vs " + position, started.distance(position) <= LOW_ORBIT_RADIUS_M * 1e-9d);
                for (long t = release; t < release + 2L * Math.round(keplerPeriodTicks(LOW_ORBIT_RADIUS_M));
                     t += 97L) {
                    assertEquals("C34-2: off its radius at " + t + c, LOW_ORBIT_RADIUS_M,
                            orbit.positionAt(t).length(), LOW_ORBIT_RADIUS_M * 1e-12d);
                }
            }
        }

        // The branch is not the caller's to choose: wherever the position admits both halves, the
        // release sits on the rising one, its height over the equator growing.
        for (Object[] row : new Object[][]{{"north mid-latitude", 30d, 40d, 60d},
                {"south mid-latitude", -45d, 130d, 90d}}) {
            Vector3d position = positionAtLatitude((Double) row[1], (Double) row[2]);
            double inclination = Math.toRadians((Double) row[3]);
            for (long release : releaseTicks()) {
                SatelliteOrbit orbit = SatelliteOrbit.releasedThrough(position, inclination, EARTH_GM,
                        earthDay(), release);
                double climb = orbit.positionAt(release + 1L).z() - orbit.positionAt(release).z();
                assertTrue("C34-2: the release sits on the descending half (" + row[0] + ", released at "
                        + release + "): it climbs " + climb + " m per tick", climb > 0d);
            }
        }

        // An equatorial plane keeps the node-start node rule and carries the position's longitude
        // in the phase, prograde or retrograde.
        for (Object[] row : new Object[][]{{"equatorial", 0d, 55d, 0d},
                {"retrograde equatorial", 0d, 55d, 180d}}) {
            Vector3d position = positionAtLatitude(0d, (Double) row[2]);
            double inclination = Math.toRadians((Double) row[3]);
            for (long release : releaseTicks()) {
                SatelliteOrbit orbit = SatelliteOrbit.releasedThrough(position, inclination, EARTH_GM,
                        earthDay(), release);
                double longitude = Math.atan2(position.y(), position.x());
                double node = meridianAt(release);
                double expected = (Double) row[3] == 0d ? longitude - node : node - longitude;
                String c = " (" + row[0] + ", released at " + release + ")";
                assertEquals("C34-2: an equatorial through-release does not keep the node-start node rule" + c,
                        0d, Math.abs(angleFrom(orbit.phaseAt(release), expected)), 1e-9d);
            }
        }

        Vector3d at30North = positionAtLatitude(30d, 40d);
        for (double inclinationDeg : new double[]{29d, 151d}) {
            try {
                SatelliteOrbit.releasedThrough(at30North, Math.toRadians(inclinationDeg), EARTH_GM,
                        earthDay(), 0L);
                fail("C34-2: an inadmissible inclination of " + inclinationDeg + "° was accepted");
            } catch (IllegalArgumentException refused) {
                assertTrue("C34-2: the refusal does not name the latitude and the admissible range: "
                        + refused.getMessage(), refused.getMessage().contains("latitude 30")
                        && refused.getMessage().contains("between 30")
                        && refused.getMessage().contains("150"));
            }
        }
        for (double inclinationDeg : new double[]{-5d, 185d}) {
            try {
                SatelliteOrbit.releasedThrough(at30North, Math.toRadians(inclinationDeg), EARTH_GM,
                        earthDay(), 0L);
                fail("C34-2: an inclination of " + inclinationDeg + "° outside 0–180° was accepted");
            } catch (IllegalArgumentException refused) {
                assertTrue("C34-2: the refusal does not say the inclination is outside 0–180°: "
                        + refused.getMessage(), refused.getMessage().contains("outside the 0–180°"));
            }
        }
    }

    /**
     * C34-3: a u0 of zero writes NO u0 key — every node-start release saves exactly the five keys
     * it always did — and a u0 that is not zero is saved and survives the round trip; a compound
     * saved before the sixth element reads back as the orbit it was, its phase at the node.
     */
    @Pins("C34-3")
    @Regions(of = "C34-3", value = {"u0 = 0", "u0 ≠ 0"})
    @RedWitness(verdict = "no key at zero", member = "SatelliteOrbit#writeToNBT",
            at = "if (epochPhaseRad != 0d) {", replacedBy = "if (Boolean.TRUE) {",
            fails = "C34-3: a node-start release saves more than the five keys it always had", on = "2026-12-21")
    @Test
    public void anOrbitSavesItsEpochArgumentOnlyWhenItHasOne() {
        SatelliteOrbit nodeStart = SatelliteOrbit.releasedAt(LOW_ORBIT_RADIUS_M, Math.toRadians(51.6d),
                EARTH_GM, earthDay(), 7_000L);
        NBTTagCompound saved = new NBTTagCompound();
        nodeStart.writeToNBT(saved);
        assertEquals("C34-3: a node-start release saves more than the five keys it always had",
                new TreeSet<>(Arrays.asList("radius", "inclination", "node", "mu", "epoch")),
                new TreeSet<>(saved.getKeySet()));
        assertFalse("C34-3: a node-start release saves a u0 key", saved.hasKey("u0"));
        SatelliteOrbit readBack = SatelliteOrbit.readFromNBT(saved);
        for (long t = 7_000L; t < 7_000L + 2L * Math.round(keplerPeriodTicks(LOW_ORBIT_RADIUS_M));
             t += 97L) {
            assertTrue("C34-3: an orbit saved with no epoch argument does not read back as itself at " + t,
                    readBack.positionAt(t).distance(nodeStart.positionAt(t)) <= LOW_ORBIT_RADIUS_M * 1e-12d);
        }

        Vector3d position = positionAtLatitude(30d, 40d);
        SatelliteOrbit through = SatelliteOrbit.releasedThrough(position, Math.toRadians(60d), EARTH_GM,
                earthDay(), 7_000L);
        NBTTagCompound savedThrough = new NBTTagCompound();
        through.writeToNBT(savedThrough);
        assertTrue("C34-3: a through-release does not save its epoch argument", savedThrough.hasKey("u0"));
        SatelliteOrbit readThrough = SatelliteOrbit.readFromNBT(savedThrough);
        for (long t = 7_000L; t < 7_000L + 2L * Math.round(keplerPeriodTicks(LOW_ORBIT_RADIUS_M));
             t += 97L) {
            assertTrue("C34-3: the saved epoch argument does not survive the round trip at " + t,
                    readThrough.positionAt(t).distance(through.positionAt(t)) <= LOW_ORBIT_RADIUS_M * 1e-12d);
        }
    }

    /**
     * C34-4: the inclinations a latitude admits are exactly [|φ|, 180°−|φ|] — both ends the planes
     * that graze the latitude, the sign of the latitude irrelevant — and the range the placement
     * states is the range the factory enforces: every inclination inside it is accepted, every one
     * outside refused.
     */
    @Pins("C34-4")
    @Regions(of = "C34-4", value = {"equator", "pole", "mid-latitude", "both signs"})
    @RedWitness(verdict = "the upper end", member = "SatellitePlacement#admissibleInclinations",
            at = "return new double[]{abs, Math.PI - abs};", replacedBy = "return new double[]{abs, Math.PI / 2};",
            fails = "C34-4: the upper end is not 180°−|φ|", on = "2026-12-21")
    @Test
    public void theInclinationsALatitudeAdmits() {
        for (double latitudeDeg : new double[]{0d, 30d, -30d, 60d, 77d, 90d, -90d}) {
            double latitude = Math.toRadians(latitudeDeg);
            double abs = Math.abs(latitude);
            double[] admitted = SatellitePlacement.admissibleInclinations(latitude);
            String c = " (latitude " + latitudeDeg + "°)";
            assertEquals("C34-4: the lower end is not |φ|" + c, abs, admitted[0], 1e-12d);
            assertEquals("C34-4: the upper end is not 180°−|φ|" + c, Math.PI - abs, admitted[1], 1e-12d);
            assertEquals("C34-4: the range is not keyed on the latitude the position measures" + c, latitude,
                    SatellitePlacement.latitudeOf(positionAtLatitude(latitudeDeg, 40d)), 1e-12d);
        }

        // The range shown is the range the factory enforces, at a mid-latitude of each sign.
        for (double latitudeDeg : new double[]{30d, -45d}) {
            Vector3d position = positionAtLatitude(latitudeDeg, 40d);
            double[] admitted = SatellitePlacement.admissibleInclinations(
                    SatellitePlacement.latitudeOf(position));
            double lowDeg = Math.toDegrees(admitted[0]);
            double highDeg = Math.toDegrees(admitted[1]);
            for (double inclinationDeg : new double[]{lowDeg, highDeg, (lowDeg + highDeg) / 2d,
                    lowDeg - 1d, highDeg + 1d}) {
                boolean inside = inclinationDeg >= lowDeg && inclinationDeg <= highDeg;
                boolean refused = false;
                try {
                    SatelliteOrbit.releasedThrough(position, Math.toRadians(inclinationDeg), EARTH_GM,
                            earthDay(), 0L);
                } catch (IllegalArgumentException admissibleRefusal) {
                    refused = true;
                }
                assertFalse("C34-4: an inclination outside the range shown was accepted (latitude "
                        + latitudeDeg + "°, inclination " + inclinationDeg + "°)", inside && refused);
                assertTrue("C34-4: an inclination inside the range shown was refused (latitude "
                        + latitudeDeg + "°, inclination " + inclinationDeg + "°)", !inside || !refused);
            }
        }
    }

    /**
     * C34-5: a displacement of (dx, dy, dz) blocks realizes the body-centred position
     * (dx, −dz, dy) chart blocks — 250 m each, the world's Y the spin axis, the world's Z the
     * frame's −y — the inverse of the standing-point mapping: whole blocks round-trip exactly, and
     * a release through a pose offset in whole blocks stands at that same offset.
     */
    @Pins("C34-5")
    @Regions(of = "C34-5", value = {"whole blocks", "each axis", "round trip"})
    @RedWitness(verdict = "each axis", member = "SatellitePlacement#positionThrough",
            at = "return new Vector3d(dx * perBlock, -dz * perBlock, dy * perBlock);",
            replacedBy = "return new Vector3d(dx * perBlock, dz * perBlock, dy * perBlock);",
            fails = "C34-5: +z blocks do not realize −y metres", on = "2026-12-21")
    @Test
    public void aDisplacementRealizesThePositionItsStandingPointReports() {
        Vector3dc x = SatellitePlacement.positionThrough(3d, 0d, 0d);
        assertEquals("C34-5: +x blocks do not realize +x metres", 750d, x.x(), 0d);
        assertEquals("C34-5: +x blocks move the other axes", 0d, x.y(), 0d);
        assertEquals("C34-5: +x blocks move the other axes", 0d, x.z(), 0d);
        Vector3dc y = SatellitePlacement.positionThrough(0d, 3d, 0d);
        assertEquals("C34-5: +y blocks do not realize +z metres", 750d, y.z(), 0d);
        assertEquals("C34-5: +y blocks move the other axes", 0d, y.x(), 0d);
        assertEquals("C34-5: +y blocks move the other axes", 0d, y.y(), 0d);
        Vector3dc z = SatellitePlacement.positionThrough(0d, 0d, 3d);
        assertEquals("C34-5: +z blocks do not realize −y metres", -750d, z.y(), 0d);
        assertEquals("C34-5: +z blocks move the other axes", 0d, z.x(), 0d);
        assertEquals("C34-5: +z blocks move the other axes", 0d, z.z(), 0d);

        long[][] displacements = {{3, -2, 5}, {-10, 4, -7}, {27, 0, -14}, {0, 0, 0}, {-1, -1, -1}};
        for (long[] d : displacements) {
            Vector3dc metres = SatellitePlacement.positionThrough(d[0], d[1], d[2]);
            long[] back = SatellitePlacement.cellOffsetBlocks(metres);
            assertTrue("C34-5: the whole-block displacement (" + d[0] + ", " + d[1] + ", " + d[2]
                            + ") does not round-trip: (" + back[0] + ", " + back[1] + ", " + back[2] + ")",
                    back[0] == d[0] && back[1] == d[1] && back[2] == d[2]);
        }
        // A release through a pose offset in whole blocks stands at that same offset — 90° admits
        // every latitude, so the offset's latitude is never the refusal's.
        for (long[] d : new long[][]{{3, -2, 5}, {-10, 4, -7}, {27, 0, -14}, {-1, -1, -1}}) {
            Vector3dc metres = SatellitePlacement.positionThrough(d[0], d[1], d[2]);
            SatelliteOrbit orbit = SatelliteOrbit.releasedThrough(metres, Math.PI / 2d, EARTH_GM,
                    earthDay(), 0L);
            long[] stood = SatellitePlacement.cellOffsetBlocks(orbit.standingOffset());
            assertTrue("C34-5: a release through the pose offset (" + d[0] + ", " + d[1] + ", " + d[2]
                            + ") stands at (" + stood[0] + ", " + stood[1] + ", " + stood[2] + ")",
                    stood[0] == d[0] && stood[1] == d[1] && stood[2] == d[2]);
        }

        // From metres: the round trip rounds each axis to whole blocks, moving no axis by more
        // than half a block.
        Vector3d metres = new Vector3d(1_234_567d, -89d, 10_001d);
        long[] blocks = SatellitePlacement.cellOffsetBlocks(metres);
        Vector3dc realized = SatellitePlacement.positionThrough(blocks[0], blocks[1], blocks[2]);
        assertTrue("C34-5: the inverse mapping moves a position by more than half a block on an axis",
                Math.abs(realized.x() - metres.x()) <= 125d && Math.abs(realized.y() - metres.y()) <= 125d
                        && Math.abs(realized.z() - metres.z()) <= 125d);
    }

    /**
     * C34-6: each satellite type states what its purpose wants of the orbit it is released on —
     * the quantity its function optimizes and the inclination it prefers when it has one — derived
     * from the type, never stored: the body-survey scanners a polar band, the dosimeter the belt
     * band's mid inclination, the ore mapper power, the microwave downlink windows, the biome
     * changer and the weather controller their target's band, and a type with no positional want
     * says none.
     */
    @Pins("C34-6")
    @Regions(of = "C34-6", value = {"coverage", "windows", "power", "over target", "none"})
    @RedWitness(verdict = "coverage", member = "SatelliteDensity#releaseWant",
            at = "return ReleaseWant.of(ReleaseWant.Optimand.COVERAGE, Math.toRadians(90d));",
            replacedBy = "return ReleaseWant.of(ReleaseWant.Optimand.NONE);",
            fails = "C34-6: the density scanner does not state its optimand", on = "2026-12-21")
    @RedWitness(verdict = "windows", member = "SatelliteMicrowaveEnergy#releaseWant",
            at = "return ReleaseWant.of(ReleaseWant.Optimand.WINDOWS);",
            replacedBy = "return ReleaseWant.of(ReleaseWant.Optimand.NONE);",
            fails = "C34-6: the microwave downlink does not state its optimand", on = "2026-12-21")
    @RedWitness(verdict = "the preferred inclination", member = "SatelliteDosimeter#releaseWant",
            at = "return ReleaseWant.of(ReleaseWant.Optimand.COVERAGE, Math.toRadians(51.6d));",
            replacedBy = "return ReleaseWant.of(ReleaseWant.Optimand.COVERAGE, Math.toRadians(90d));",
            fails = "C34-6: the dosimeter does not state the inclination its purpose prefers", on = "2026-12-21")
    @Test
    public void eachPurposeStatesTheOrbitItWants() {
        Object[][] rows = {
                {"the density scanner", new SatelliteDensity(), ReleaseWant.Optimand.COVERAGE, Math.toRadians(90d)},
                {"the composition scanner", new SatelliteComposition(), ReleaseWant.Optimand.COVERAGE, Math.toRadians(90d)},
                {"the mass scanner", new SatelliteMassScanner(), ReleaseWant.Optimand.COVERAGE, Math.toRadians(90d)},
                {"the dosimeter", new SatelliteDosimeter(), ReleaseWant.Optimand.COVERAGE, Math.toRadians(51.6d)},
                {"the ore mapper", new SatelliteOreMapping(), ReleaseWant.Optimand.POWER, null},
                {"the microwave downlink", new SatelliteMicrowaveEnergy(), ReleaseWant.Optimand.WINDOWS, null},
                {"the biome changer", new SatelliteBiomeChanger(), ReleaseWant.Optimand.OVER_TARGET, null},
                {"the weather controller", new SatelliteWeatherController(), ReleaseWant.Optimand.OVER_TARGET, null},
                {"the optical telescope", new SatelliteOptical(), ReleaseWant.Optimand.NONE, null},
        };
        for (Object[] row : rows) {
            ReleaseWant want = ((SatelliteBase) row[1]).releaseWant();
            assertEquals("C34-6: " + row[0] + " does not state its optimand", row[2], want.optimand());
            if (row[3] == null) {
                assertFalse("C34-6: " + row[0] + " states a preferred inclination it does not have",
                        want.preferredInclinationRad().isPresent());
            } else {
                assertTrue("C34-6: " + row[0] + " states no preferred inclination",
                        want.preferredInclinationRad().isPresent());
                assertEquals("C34-6: " + row[0] + " does not state the inclination its purpose prefers",
                        (Double) row[3], want.preferredInclinationRad().getAsDouble(), 1e-12d);
            }
        }
    }

    /**
     * INV-SAT-14: the attitude points from the satellite's point to the NEAREST star and to its body, and
     * follows a star that has moved; with no star there is none.
     */
    @Pins("INV-SAT-14")
    @Regions(of = "INV-SAT-14", value = {"one star", "two stars", "moved star", "no star"})
    @RedWitness(verdict = "nearest", member = "SatelliteAttitude#facing", at = "toStar.length() < nearest.length()",
            replacedBy = "toStar.length() > nearest.length()", fails = "INV-SAT-14: two stars", on = "2026-10-21")
    @RedWitness(verdict = "from its point", member = "SatelliteAttitude#facing",
            at = "body.plus(offsetBlocks[0], offsetBlocks[1], offsetBlocks[2])", replacedBy = "body",
            fails = "INV-SAT-14: one star", on = "2026-10-21")
    @Test
    public void theAttitudeIsComputedFromTheTick() {
        AbsolutePos body = AbsolutePos.of(5_000_000L, 0L, 0L);
        long[] offset = {0L, 0L, 27_084L};
        AbsolutePos at = AbsolutePos.of(5_000_000L, 0L, 27_084L);
        AbsolutePos star = AbsolutePos.of(0L, 0L, 0L);

        Optional<SatelliteAttitude> oneStar = SatelliteAttitude.facing(body, Collections.singletonList(star), offset);
        assertTrue("INV-SAT-14: one star — no attitude was given for a satellite off its body's centre",
                oneStar.isPresent());
        SatelliteAttitude one = oneStar.get();
        assertTrue("INV-SAT-14: one star — the panels do not face it from the satellite's point: " + one.toStar(),
                one.toStar().distance(direction(at, star)) < 1e-12d);
        assertTrue("INV-SAT-14: one star — the dish does not face the body: " + one.toBody(),
                one.toBody().distance(direction(at, body)) < 1e-12d);

        // Kept inside one sector, so the test's own arithmetic on local offsets is the whole distance.
        AbsolutePos far = AbsolutePos.of(15_000_000L, 0L, 0L);
        List<AbsolutePos> both = Arrays.asList(far, star);
        SatelliteAttitude two = SatelliteAttitude.facing(body, both, offset).get();
        assertTrue("INV-SAT-14: two stars — the panels do not face the nearest: " + two.toStar(),
                two.toStar().distance(direction(at, star)) < 1e-12d);

        AbsolutePos movedStar = AbsolutePos.of(5_000_000L, 0L, -4_000_000L);
        SatelliteAttitude moved = SatelliteAttitude.facing(body, Collections.singletonList(movedStar), offset).get();
        assertTrue("INV-SAT-14: moved star — the panels did not follow it: " + moved.toStar(),
                moved.toStar().distance(direction(at, movedStar)) < 1e-12d);
        assertTrue("arrangement: the star moved enough for the attitude to change",
                moved.toStar().distance(one.toStar()) > 0.5d);

        assertFalse("INV-SAT-14: no star — an attitude was given", SatelliteAttitude.facing(body,
                Collections.<AbsolutePos>emptyList(), offset).isPresent());
    }

    private static Vector3d direction(AbsolutePos from, AbsolutePos to) {
        return new Vector3d((double) to.localX() - from.localX(), (double) to.localY() - from.localY(),
                (double) to.localZ() - from.localZ()).normalize();
    }

    /**
     * INV-SAT-15: distance faces space, every property of the body faces the body, an undefined quantity
     * neither — and a data satellite faces as its quantity does.
     */
    @Pins("INV-SAT-15")
    @Regions(of = "INV-SAT-15", value = {"space survey", "body survey", "undefined"})
    @RedWitness(verdict = "space survey", member = "DataType#subject",
            at = "case DISTANCE: return java.util.Optional.of(dev.stannismod.stellurgy.api.satellite.InstrumentSubject.SPACE);",
            replacedBy = "case DISTANCE:", fails = "INV-SAT-15: space survey", on = "2026-10-21")
    @Test
    public void theQuantityDecidesTheInstruments() {
        for (DataStorage.DataType type : DataStorage.DataType.values()) {
            Optional<InstrumentSubject> subject = type.subject();
            if (type == DataStorage.DataType.DISTANCE) {
                assertEquals("INV-SAT-15: space survey — distance does not face space", Optional.of(InstrumentSubject.SPACE), subject);
            } else if (type == DataStorage.DataType.UNDEFINED) {
                assertEquals("INV-SAT-15: undefined — an undefined quantity faces something", Optional.empty(), subject);
            } else {
                assertEquals("INV-SAT-15: body survey — " + type.name() + " does not face the body",
                        Optional.of(InstrumentSubject.BODY), subject);
            }
        }
        assertEquals("INV-SAT-15: space survey — the optical satellite does not face space",
                Optional.of(InstrumentSubject.SPACE), new SatelliteOptical().instrumentSubject());
        assertEquals("INV-SAT-15: body survey — the composition satellite does not face the body",
                Optional.of(InstrumentSubject.BODY), new SatelliteComposition().instrumentSubject());
        assertEquals("INV-SAT-15: body survey — the mass scanner does not face the body",
                Optional.of(InstrumentSubject.BODY), new SatelliteMassScanner().instrumentSubject());
    }

    /**
     * INV-SAT-34: each data satellite's buffer holds the one quantity it collects, refuses a point of any
     * other and takes one of its own. The buffer is given room first: with none, a refusal would be the
     * capacity's, not the quantity's. Does not see how a point reaches the buffer — that is the accrual's.
     */
    @Pins("INV-SAT-34")
    @Regions(of = "INV-SAT-34", value = {"distance", "atmosphere density", "mass", "composition", "one quantity"})
    @RedWitness(verdict = "distance", member = "SatelliteOptical#SatelliteOptical",
            at = "data.lockDataType(DataType.DISTANCE);", replacedBy = "data.lockDataType(DataType.MASS);",
            fails = "INV-SAT-34: distance", on = "2026-10-21")
    @RedWitness(verdict = "atmosphere density", member = "SatelliteDensity#SatelliteDensity",
            at = "data.lockDataType(DataStorage.DataType.ATMOSPHEREDENSITY);",
            replacedBy = "data.lockDataType(DataStorage.DataType.MASS);",
            fails = "INV-SAT-34: atmosphere density", on = "2026-10-21")
    @RedWitness(verdict = "mass", member = "SatelliteMassScanner#SatelliteMassScanner",
            at = "data.lockDataType(DataStorage.DataType.MASS);",
            replacedBy = "data.lockDataType(DataStorage.DataType.COMPOSITION);",
            fails = "INV-SAT-34: mass", on = "2026-10-21")
    @RedWitness(verdict = "composition", member = "SatelliteComposition#SatelliteComposition",
            at = "data.lockDataType(DataStorage.DataType.COMPOSITION);",
            replacedBy = "data.lockDataType(DataStorage.DataType.MASS);",
            fails = "INV-SAT-34: composition", on = "2026-10-21")
    @RedWitness(verdict = "one quantity", member = "SatelliteDensity#SatelliteDensity",
            at = "data.lockDataType(DataStorage.DataType.ATMOSPHEREDENSITY);", replacedBy = "",
            fails = "INV-SAT-34: one quantity", on = "2026-10-21")
    @Test
    public void eachDataSatelliteCollectsItsOneQuantity() {
        Object[][] satellites = {
                {"distance", new SatelliteOptical(), DataStorage.DataType.DISTANCE},
                {"atmosphere density", new SatelliteDensity(), DataStorage.DataType.ATMOSPHEREDENSITY},
                {"mass", new SatelliteMassScanner(), DataStorage.DataType.MASS},
                {"composition", new SatelliteComposition(), DataStorage.DataType.COMPOSITION},
        };
        for (Object[] row : satellites) {
            SatelliteData satellite = (SatelliteData) row[1];
            assertEquals("INV-SAT-34: " + row[0] + " — " + satellite.getClass().getSimpleName()
                    + " collects another quantity", row[2], satellite.data.getDataType());
        }
        for (Object[] row : satellites) {
            SatelliteData satellite = (SatelliteData) row[1];
            DataStorage.DataType own = (DataStorage.DataType) row[2];
            satellite.data.setMaxData(10);
            assertEquals("INV-SAT-34: one quantity — " + satellite.getClass().getSimpleName()
                    + " refuses a point of its own quantity", 1, satellite.data.addData(1, own, false));
            assertEquals("INV-SAT-34: one quantity — " + satellite.getClass().getSimpleName()
                    + " takes a point of temperature", 0,
                    satellite.data.addData(1, DataStorage.DataType.TEMPERATURE, false));
        }
    }

    // ---- the dose on its parts: INV-SAT-21, -23..-25, -27..-30 -------------------------------------------
    //
    // Every satellite below is a list of parts, a payload and a state built here, advanced by production's
    // own accrual (SatelliteAccrual#advance) about a body whose field production derives from inputs the
    // test states (MagnetosphereDerivation#derive). Where a verdict needs the field's dose, it reads the
    // satellite's parts, never the field. What these laws do NOT see: where production takes a body's
    // inputs and its star from, the parts as items on a chassis, and who calls the accrual — the wiring,
    // held in the harness.

    /** One Earth radius, m — an input of the experiment: the radius the body is stated with. */
    private static final double BODY_RADIUS_M = 6.371e6d;
    /** A large solar panel's power per tick — an input of the experiment. */
    private static final double PANEL_POWER = 40d;
    /** A data instrument's ticks of work per point — an input of the experiment. */
    private static final double COLLECTION_TICKS = 100d;
    /** A data instrument's draw per tick — an input of the experiment. */
    private static final double INSTRUMENT_DRAW = 2d;
    /** A dosimeter's draw per tick — an input of the experiment. */
    private static final double DOSIMETER_DRAW = 1d;
    /** A data unit's capacity, points — an input of the experiment. */
    private static final int DATA_UNIT_POINTS = 1000;
    /** A battery's capacity — an input of the experiment, large enough that no eclipse empties it. */
    private static final double BIG_BATTERY = 100_000d;
    /** The seed of the experiment's field. Any seed gives an offset dipole and so an anomaly. */
    private static final long FIELD_SEED = 20_261_021L;
    /** One game day, ticks (MECH-SAT-14: one tick stands for 3.6 s). */
    private static final long DAY_TICKS = 24_000L;

    private static SatelliteAccrual.Rules wearOn() {
        return new SatelliteAccrual.Rules(true, 1d);
    }

    /** An Earth-like body's environment: one Earth mass and radius, a day's spin, rocky, with air, at 1 AU. */
    private static PlanetEnvironment earthLikeField() {
        return PlanetEnvironment.of(MagnetosphereDerivation.derive(1d, 1d, ROTATION_TICKS, false, true, 1d, FIELD_SEED),
                Optional.empty(), Optional.empty(), ROTATION_TICKS, 0d);
    }

    /** A body that keeps no field. */
    private static PlanetEnvironment noField() {
        return PlanetEnvironment.of(Optional.empty(), Optional.empty(), Optional.empty(), ROTATION_TICKS, 0d);
    }

    /** A star fixed along +x of the orbit's frame. */
    private static Optional<Vector3dc> starAlongX(long tick) {
        return Optional.of(new Vector3d(1d, 0d, 0d));
    }

    private static SatelliteOrbit orbitAt(double radiusM, double inclinationDeg) {
        return SatelliteOrbit.releasedAt(radiusM, Math.toRadians(inclinationDeg), EARTH_GM, earthDay(), 0L);
    }

    private static SatelliteAccrual.Body about(SatelliteOrbit orbit, PlanetEnvironment field) {
        return new SatelliteAccrual.Body(orbit, Optional.of(field), SatelliteLawsTest::starAlongX, BODY_RADIUS_M);
    }

    /** A data satellite: its primary function, one large panel, one data unit and a battery; a shield when asked. */
    private static List<SatelliteAccrual.Part> dataSatellite(boolean shielded, double primaryDoseGy) {
        List<SatelliteAccrual.Part> parts = new ArrayList<>();
        parts.add(new SatelliteAccrual.Part(0, SatelliteAccrual.PartKind.ELECTRONICS, true, 0d, 0, primaryDoseGy));
        parts.add(new SatelliteAccrual.Part(1, SatelliteAccrual.PartKind.POWER_GENERATION, false, PANEL_POWER, 0, 0d));
        parts.add(new SatelliteAccrual.Part(4, SatelliteAccrual.PartKind.ELECTRONICS, false, 0d, DATA_UNIT_POINTS, 0d));
        parts.add(new SatelliteAccrual.Part(5, SatelliteAccrual.PartKind.INERT, false, 0d, 0, 0d));
        if (shielded) {
            parts.add(new SatelliteAccrual.Part(6, SatelliteAccrual.PartKind.SHIELD, false, 0d, 0, 0d));
        }
        return parts;
    }

    private static SatelliteAccrual.Payload collector() {
        return new SatelliteAccrual.Payload(true, false, COLLECTION_TICKS, INSTRUMENT_DRAW);
    }

    private static SatelliteAccrual.Payload dosimeter() {
        return new SatelliteAccrual.Payload(false, true, 0d, DOSIMETER_DRAW);
    }

    private static SatelliteAccrual.State freshState(double energyCap, boolean withReadings) {
        return new SatelliteAccrual.State(0L, 0d, energyCap, 0L, 0d, new FailureJournal(),
                withReadings ? new DoseReadings() : null);
    }

    private static SatelliteAccrual.Part slot(List<SatelliteAccrual.Part> parts, int slot) {
        for (SatelliteAccrual.Part part : parts) {
            if (part.slot() == slot) {
                return part;
            }
        }
        throw new AssertionError("no part in slot " + slot);
    }

    private static int lostPoints(FailureJournal journal) {
        int lost = 0;
        for (FailureJournal.Entry e : journal.entries()) {
            if (e.kind == FailureJournal.Kind.DATA_LOST) {
                lost += e.count;
            }
        }
        return lost;
    }

    /**
     * The relative difference INV-SAT-21 allows between two values the arithmetic rounds: a transcendental
     * function's result may differ by one unit in the last place (1.1e-16 of it) between an interpreted and
     * a compiled call, and a dose sums a few thousand segments, so honest rounding stays below 1e-12. A
     * grid that moved with the call would shift every sample point and change a dose by percent.
     */
    private static final double ROUNDING = 1e-9d;

    /** What INV-SAT-21 holds exactly: the data, the progress, the journal, the readings' ticks and phases. */
    private static String exactPartOf(SatelliteAccrual.State state) {
        StringBuilder out = new StringBuilder("data=").append(state.data()).append(" segments=").append(state.segmentsDone())
                .append(" journal=");
        for (FailureJournal.Entry e : state.journal().entries()) {
            out.append(e.tick).append('/').append(e.phaseRad).append('/').append(e.kind).append('/').append(e.count)
                    .append('/').append(e.slot).append(';');
        }
        out.append("dropped=").append(state.journal().dropped());
        if (state.readings() != null) {
            out.append(" readings=");
            for (DoseReadings.Reading r : state.readings().readings()) {
                out.append(r.tick).append('/').append(r.phaseRad).append('/').append(r.gyPerS().isPresent()).append(';');
            }
        }
        return out.toString();
    }

    /** What INV-SAT-21 holds to rounding: the energy, the carry, every part's dose, the rates read. */
    private static List<Double> roundedPartOf(SatelliteAccrual.State state, List<SatelliteAccrual.Part> parts) {
        List<Double> out = new ArrayList<>();
        out.add(state.energy());
        out.add(state.collectionCarry());
        for (SatelliteAccrual.Part part : parts) {
            out.add(part.doseGy());
        }
        if (state.readings() != null) {
            for (DoseReadings.Reading r : state.readings().readings()) {
                out.add(r.gyPerS().orElse(0d));
            }
        }
        return out;
    }

    private static void assertRounded(String message, List<Double> expected, List<Double> actual) {
        assertEquals(message + " — not the same values", expected.size(), actual.size());
        for (int i = 0; i < expected.size(); i++) {
            double e = expected.get(i);
            assertEquals(message + " — value " + i, e, actual.get(i), Math.abs(e) * ROUNDING);
        }
    }

    /**
     * INV-SAT-21: one satellite brought to the same tick in one catch-up, segment by segment, and in
     * irregular pieces ends in one state — energy, data, every part's dose, the journal and the readings.
     * The run crosses the anomaly of a low inclined orbit for three days, so the journal is not empty and
     * the equality is between states that lost points, not between three empty ones.
     */
    @Pins("INV-SAT-21")
    @Regions(of = "INV-SAT-21", value = {"one catch-up", "per segment", "irregular pieces"})
    @RedWitness(verdict = "exact", member = "SatelliteAccrual#advance",
            at = "new SplittableRandom(seedOf(satelliteId, state.segmentsDone))",
            replacedBy = "new SplittableRandom(seedOf(satelliteId, now))",
            fails = "INV-SAT-21: per segment — data, journal or readings differ", on = "2026-10-21")
    @RedWitness(verdict = "rounded", member = "SatelliteAccrual#advance",
            at = "protonGy = dose.get().protonGyPerS() * seconds * rules.wearScale;",
            replacedBy = "protonGy = dose.get().protonGyPerS() * seconds * rules.wearScale * (1d + 1e-6d * (now % 3L));",
            fails = "INV-SAT-21: irregular pieces — energy, doses or rates differ", on = "2026-10-21")
    @Test
    public void askingDoesNotChangeTheAnswer() {
        SatelliteOrbit orbit = orbitAt(LOW_ORBIT_RADIUS_M, 51.6d);
        SatelliteAccrual.Body body = about(orbit, earthLikeField());
        long step = SatelliteAccrual.segmentTicks(orbit);
        long end = 3L * DAY_TICKS;
        SatelliteAccrual.Payload[] payloads = {collector(), dosimeter()};
        int[] calls = new int[3];
        for (SatelliteAccrual.Payload payload : payloads) {
            boolean reads = payload == payloads[1];
            String[] exact = new String[3];
            List<List<Double>> rounded = new ArrayList<>();
            for (int mode = 0; mode < 3; mode++) {
                List<SatelliteAccrual.Part> parts = dataSatellite(false, 0d);
                SatelliteAccrual.State state = freshState(BIG_BATTERY, reads);
                SplittableRandom pieces = new SplittableRandom(mode);
                long now = 0L;
                while (now < end) {
                    now = mode == 0 ? end : mode == 1 ? Math.min(end, now + step) : Math.min(end, now + 1L + pieces.nextInt(5_000));
                    SatelliteAccrual.advance(body, parts, payload, state, wearOn(), 42L, now);
                    calls[mode]++;
                }
                exact[mode] = exactPartOf(state);
                rounded.add(roundedPartOf(state, parts));
                if (mode == 0) {
                    assertTrue("arrangement: the run crossed the anomaly and lost points (" + exact[0] + ")",
                            reads || lostPoints(state.journal()) > 0);
                    assertTrue("arrangement: the dosimeter read something", !reads || !state.readings().readings().isEmpty());
                }
            }
            for (int mode = 1; mode < 3; mode++) {
                String name = mode == 1 ? "per segment" : "irregular pieces";
                assertEquals("INV-SAT-21: " + name + " — data, journal or readings differ from one catch-up",
                        exact[0], exact[mode]);
                assertRounded("INV-SAT-21: " + name + " — energy, doses or rates differ from one catch-up",
                        rounded.get(0), rounded.get(mode));
            }
        }
        assertTrue("arrangement: one catch-up per run", calls[0] == payloads.length);
        assertTrue("arrangement: per segment took every segment as its own call", calls[1] >= payloads.length * end / step);
        assertTrue("arrangement: irregular pieces were many and uneven", calls[2] >= payloads.length * 20);
    }

    /**
     * INV-SAT-23: the electronics arm is an unscreened data satellite on a low inclined orbit for a day —
     * the anomaly destroys points while its panel's dose is a thousandth of a gray; the panels arm is a
     * shielded one on an equatorial orbit at the outer belt's peak shell, which holds electrons and no
     * protons, for a hundred days — its panel fades and no point is lost.
     */
    @Pins("INV-SAT-23")
    @Regions(of = "INV-SAT-23", value = {"electronics exposed", "panels exposed"})
    @RedWitness(verdict = "electronics exposed", member = "RadiationWear#pointLossProbability",
            at = "return protonGy > 0d ? -Math.expm1(-UPSETS_PER_POINT_PER_GY * protonGy) : 0d;", replacedBy = "return 0d;",
            fails = "INV-SAT-23: electronics exposed — no point was lost", on = "2026-10-21")
    @RedWitness(verdict = "panels fade", member = "SatelliteAccrual#advance",
            at = "part.doseGy += protonGy + electronGy;", replacedBy = "part.doseGy += inside;",
            fails = "INV-SAT-23: panels exposed — the panel did not fade", on = "2026-10-21")
    @RedWitness(verdict = "nothing lost", member = "SatelliteAccrual#advance",
            at = "double memoryProtons = RadiationWear.insideProtons(protonGy, shielded);",
            replacedBy = "double memoryProtons = protonGy + electronGy;",
            fails = "INV-SAT-23: panels exposed — points were lost behind the shield", on = "2026-10-21")
    @Test
    public void eachPartAnswersToItsOwnDose() {
        List<SatelliteAccrual.Part> exposedElectronics = dataSatellite(false, 0d);
        SatelliteAccrual.State electronics = new SatelliteAccrual.State(0L, BIG_BATTERY, BIG_BATTERY, DATA_UNIT_POINTS, 0d,
                new FailureJournal(), null);
        SatelliteAccrual.advance(about(orbitAt(LOW_ORBIT_RADIUS_M, 51.6d), earthLikeField()), exposedElectronics,
                collector(), electronics, wearOn(), 1L, DAY_TICKS);
        double electronicsArmPower = slot(exposedElectronics, 1).powerPerTick(wearOn()) / PANEL_POWER;
        assertTrue("INV-SAT-23: electronics exposed — no point was lost on the anomaly's orbit",
                lostPoints(electronics.journal()) > 0);
        assertTrue("INV-SAT-23: electronics exposed — the panel fell below 0.999 of its power: " + electronicsArmPower,
                electronicsArmPower >= 0.999d);

        List<SatelliteAccrual.Part> exposedPanels = dataSatellite(true, 0d);
        SatelliteAccrual.State panels = freshState(BIG_BATTERY, false);
        SatelliteAccrual.advance(about(orbitAt(4.5d * BODY_RADIUS_M, 0d), earthLikeField()), exposedPanels,
                collector(), panels, wearOn(), 2L, 100L * DAY_TICKS);
        double panelsArmPower = slot(exposedPanels, 1).powerPerTick(wearOn()) / PANEL_POWER;
        assertTrue("arrangement: the shielded satellite collected points to lose",
                panels.data() + lostPoints(panels.journal()) > 0L);
        assertTrue("INV-SAT-23: panels exposed — the panel did not fade below 0.99: " + panelsArmPower,
                panelsArmPower < 0.99d);
        assertEquals("INV-SAT-23: panels exposed — points were lost behind the shield", 0, lostPoints(panels.journal()));
    }

    /**
     * INV-SAT-24: one satellite with and without a shield part, on the same orbit for the same day. On an
     * equatorial orbit at the inner belt's peak shell the dose is protons, so what is inside takes it
     * thinned by the proton factor (117/64.7, MECH-SAT-25); at the outer belt's peak it is electrons,
     * thinned by the electron factor (1266/1.5). The panels take the same dose either way.
     */
    @Pins("INV-SAT-24")
    @Regions(of = "INV-SAT-24", value = {"inner belt", "outer belt"})
    @RedWitness(verdict = "inner belt", member = "RadiationWear#SHIELD_PROTON_FACTOR", at = "117d / 64.7d",
            replacedBy = "1266d / 1.5d", fails = "INV-SAT-24: inner belt — the primary function is not thinned", on = "2026-10-21")
    @RedWitness(verdict = "outer belt", member = "RadiationWear#SHIELD_ELECTRON_FACTOR", at = "1266d / 1.5d",
            replacedBy = "117d / 64.7d", fails = "INV-SAT-24: outer belt — the primary function is not thinned", on = "2026-10-21")
    @RedWitness(verdict = "data unit", member = "SatelliteAccrual#advance", at = "part.doseGy += inside;",
            replacedBy = "part.doseGy += part.primary ? inside : protonGy + electronGy;",
            fails = "INV-SAT-24: inner belt — the data unit is not thinned like the primary function", on = "2026-10-21")
    @RedWitness(verdict = "panels", member = "SatelliteAccrual#advance", at = "part.doseGy += protonGy + electronGy;",
            replacedBy = "part.doseGy += inside;",
            fails = "INV-SAT-24: inner belt — the shield changed the panel's dose", on = "2026-10-21")
    @Test
    public void aShieldThinsWhatIsInsideNotThePanels() {
        double[][] cases = {{1.5d * BODY_RADIUS_M, 117d / 64.7d}, {4.5d * BODY_RADIUS_M, 1266d / 1.5d}};
        String[] names = {"inner belt", "outer belt"};
        for (int i = 0; i < cases.length; i++) {
            SatelliteAccrual.Body body = about(orbitAt(cases[i][0], 0d), earthLikeField());
            List<SatelliteAccrual.Part> bare = dataSatellite(false, 0d);
            List<SatelliteAccrual.Part> shielded = dataSatellite(true, 0d);
            SatelliteAccrual.advance(body, bare, collector(), freshState(BIG_BATTERY, false), wearOn(), 3L, DAY_TICKS);
            SatelliteAccrual.advance(body, shielded, collector(), freshState(BIG_BATTERY, false), wearOn(), 3L, DAY_TICKS);
            double bareInside = slot(bare, 0).doseGy();
            assertTrue("arrangement: " + names[i] + " — the orbit took a dose", bareInside > 0d);
            double ratio = bareInside / slot(shielded, 0).doseGy();
            assertEquals("INV-SAT-24: " + names[i] + " — the primary function is not thinned by the belt's factor",
                    cases[i][1], ratio, cases[i][1] * 0.01d);
            assertEquals("INV-SAT-24: " + names[i] + " — the data unit is not thinned like the primary function",
                    slot(bare, 4).doseGy() / slot(shielded, 4).doseGy(), ratio, ratio * 1e-9d);
            assertEquals("INV-SAT-24: " + names[i] + " — the shield changed the panel's dose",
                    slot(bare, 1).doseGy(), slot(shielded, 1).doseGy(), 0d);
        }
    }

    /**
     * INV-SAT-25: on an equatorial orbit at the outer belt's peak (electrons only, so no upsets blur the
     * data), a dosimeter whose electronics start just under the budget reads while under it, stops at it
     * and journals that once; renewed, it reads again. A data satellite whose first data unit starts just
     * under the budget loses that unit's capacity, and the points over what is left are journalled.
     */
    @Pins("INV-SAT-25")
    @Regions(of = "INV-SAT-25", value = {"below budget", "at budget", "renewed", "data unit"})
    @RedWitness(verdict = "below budget", member = "SatelliteAccrual#advance",
            at = "if (works && payload.readsDose && here.isPresent()) {", replacedBy = "if (Boolean.FALSE) {",
            fails = "INV-SAT-25: below budget — a working dosimeter did not read", on = "2026-12-17")
    @RedWitness(verdict = "at budget", member = "RadiationWear#electronicsWork",
            at = "return doseGy < ELECTRONICS_BUDGET_GY;", replacedBy = "return true;",
            fails = "INV-SAT-25: at budget — the primary function works past its budget", on = "2026-10-21")
    @RedWitness(verdict = "journalled once", member = "SatelliteAccrual#advance",
            at = "state.journal.record(mid, phase, FailureJournal.Kind.PART_FAILED, 1, part.slot);", replacedBy = "",
            fails = "INV-SAT-25: at budget — the stop is not journalled exactly once", on = "2026-10-21")
    @RedWitness(verdict = "renewed", member = "SatelliteAccrual#advance",
            at = "boolean functioning = primary.isPresent() && primary.get().works(rules);",
            replacedBy = "boolean functioning = primary.isPresent() && primary.get().works(rules) && state.journal.entries().isEmpty();",
            fails = "INV-SAT-25: renewed — a renewed primary function did not read again", on = "2026-10-21")
    @RedWitness(verdict = "data unit cut", member = "SatelliteAccrual#advance", at = "state.data = newCap;", replacedBy = "",
            fails = "INV-SAT-25: data unit — the buffer is not cut", on = "2026-10-21")
    @RedWitness(verdict = "overflow journalled", member = "SatelliteAccrual#advance",
            at = "state.journal.record(mid, phase, FailureJournal.Kind.DATA_OVERFLOWED, (int) (state.data - newCap), -1);",
            replacedBy = "", fails = "INV-SAT-25: data unit — the points over the new capacity are not journalled", on = "2026-10-21")
    @Test
    public void pastItsBudgetAPartStops() {
        SatelliteOrbit orbit = orbitAt(4.5d * BODY_RADIUS_M, 0d);
        SatelliteAccrual.Body body = about(orbit, earthLikeField());
        long step = SatelliteAccrual.segmentTicks(orbit);
        double budget = 50d;
        List<SatelliteAccrual.Part> parts = dataSatellite(false, budget - 1d);
        SatelliteAccrual.State state = freshState(BIG_BATTERY, true);
        int below = 0;
        int stoppedCalls = 0;
        for (int k = 1; k <= 400; k++) {
            int readingsBefore = state.readings().readings().size();
            boolean worked = slot(parts, 0).works(wearOn());
            SatelliteAccrual.advance(body, parts, dosimeter(), state, wearOn(), 4L, k * step);
            int read = state.readings().readings().size() - readingsBefore;
            if (worked) {
                below++;
                assertEquals("INV-SAT-25: below budget — a working dosimeter did not read at segment " + k, 1, read);
            } else {
                stoppedCalls++;
                assertEquals("INV-SAT-25: at budget — a stopped dosimeter read at segment " + k, 0, read);
            }
            assertEquals("INV-SAT-25: at budget — the primary function works past its budget at segment " + k
                    + " (dose " + slot(parts, 0).doseGy() + ")", slot(parts, 0).doseGy() < budget, slot(parts, 0).works(wearOn()));
        }
        assertTrue("arrangement: it read below the budget", below > 0);
        assertTrue("arrangement: it reached the budget", stoppedCalls > 0);
        int stopEntries = 0;
        for (FailureJournal.Entry e : state.journal().entries()) {
            if (e.kind == FailureJournal.Kind.PART_FAILED) {
                stopEntries++;
                assertEquals("INV-SAT-25: at budget — the stop names the wrong slot", 0, e.slot);
            }
        }
        assertEquals("INV-SAT-25: at budget — the stop is not journalled exactly once", 1, stopEntries);

        List<SatelliteAccrual.Part> renewed = new ArrayList<>(parts);
        renewed.set(0, new SatelliteAccrual.Part(0, SatelliteAccrual.PartKind.ELECTRONICS, true, 0d, 0, 0d));
        int readingsBefore = state.readings().readings().size();
        SatelliteAccrual.advance(body, renewed, dosimeter(), state, wearOn(), 4L, 410L * step);
        assertEquals("INV-SAT-25: renewed — a renewed primary function did not read again", 10,
                state.readings().readings().size() - readingsBefore);

        List<SatelliteAccrual.Part> twoUnits = dataSatellite(false, 0d);
        twoUnits.set(2, new SatelliteAccrual.Part(4, SatelliteAccrual.PartKind.ELECTRONICS, false, 0d, DATA_UNIT_POINTS, budget - 0.05d));
        twoUnits.add(new SatelliteAccrual.Part(3, SatelliteAccrual.PartKind.ELECTRONICS, false, 0d, DATA_UNIT_POINTS / 2, 0d));
        SatelliteAccrual.State data = new SatelliteAccrual.State(0L, BIG_BATTERY, BIG_BATTERY, 1200L, 0d, new FailureJournal(), null);
        long dataBefore = 0L;
        for (int k = 1; k <= 400 && slot(twoUnits, 4).works(wearOn()); k++) {
            dataBefore = data.data();
            SatelliteAccrual.advance(body, twoUnits, collector(), data, wearOn(), 5L, k * step);
        }
        assertTrue("arrangement: data unit — the first unit reached its budget", !slot(twoUnits, 4).works(wearOn()));
        assertEquals("INV-SAT-25: data unit — the buffer is not cut to the unit that is left",
                DATA_UNIT_POINTS / 2, data.data());
        int overflowed = 0;
        for (FailureJournal.Entry e : data.journal().entries()) {
            if (e.kind == FailureJournal.Kind.DATA_OVERFLOWED) {
                overflowed += e.count;
            }
        }
        long mostCollected = (long) Math.ceil(step / COLLECTION_TICKS);
        assertTrue("INV-SAT-25: data unit — the points over the new capacity are not journalled: " + overflowed
                        + " journalled, " + dataBefore + " held before the stop",
                overflowed >= dataBefore - DATA_UNIT_POINTS / 2 && overflowed <= dataBefore + mostCollected - DATA_UNIT_POINTS / 2);
    }

    /**
     * INV-SAT-27: a satellite without an instrument on an equatorial low orbit under a star along +x,
     * segment by segment — in the body's shadow (the test's own cylinder on the segment's middle) its
     * battery only pays the upkeep, in light it gains the panel's power less the upkeep, never past its
     * capacity or below empty. A data satellite with its buffer full does not run its instrument. Then, on a
     * polar orbit square to the star, so always lit: two satellites whose panels give 4 and 40 — both over
     * the draw — collect the same points; one with a 40 panel collects a point per its instrument's time; one
     * whose panel only pays its upkeep and whose battery holds less than a segment's draw collects nothing
     * and keeps its battery; and a dosimeter so powered records no reading where one with a 40 panel records
     * one a segment.
     */
    @Pins("INV-SAT-27")
    @Regions(of = "INV-SAT-27", value = {"light", "shadow", "full buffer", "larger panels", "short of power",
            "unpowered dosimeter"})
    @RedWitness(verdict = "light", member = "SatelliteAccrual#advance",
            at = "double generation = sunlit(position, star, body.radiusM) ? generation(parts, rules) : 0d;",
            replacedBy = "double generation = sunlit(position, star, body.radiusM) ? generation(parts, rules) / 2d : 0d;",
            fails = "INV-SAT-27: light — energy at segment", on = "2026-10-21")
    @RedWitness(verdict = "shadow", member = "SatelliteAccrual#sunlit", at = "return across.length() >= radiusM;",
            replacedBy = "return true;", fails = "INV-SAT-27: shadow — energy at segment", on = "2026-10-21")
    @RedWitness(verdict = "capacity", member = "SatelliteAccrual#advance",
            at = "state.data = Math.min(dataCap, state.data + points);", replacedBy = "state.data = state.data + points;",
            fails = "INV-SAT-27: full buffer — the buffer went past its capacity", on = "2026-10-21")
    @RedWitness(verdict = "full buffer idle", member = "SatelliteAccrual#advance",
            at = "boolean collecting = payload.collectsData && state.data < dataCap;",
            replacedBy = "boolean collecting = payload.collectsData;",
            fails = "INV-SAT-27: full buffer — a full buffer still spent power collecting", on = "2026-10-22")
    @RedWitness(verdict = "larger panels", member = "SatelliteAccrual#advance",
            at = "state.collectionCarry += step;", replacedBy = "state.collectionCarry += step * generation / 4d;",
            fails = "INV-SAT-27: larger panels", on = "2026-10-22")
    @RedWitness(verdict = "collection time", member = "SatelliteAccrual#advance",
            at = "state.collectionCarry += step;", replacedBy = "state.collectionCarry += 2d * step;",
            fails = "INV-SAT-27: light — not one point per collection time", on = "2026-10-22")
    @RedWitness(verdict = "short of power", member = "SatelliteAccrual#advance",
            at = "boolean works = functioning && (collecting || payload.readsDose) && available >= need;",
            replacedBy = "boolean works = functioning && (collecting || payload.readsDose);",
            fails = "INV-SAT-27: short of power", on = "2026-10-22")
    @RedWitness(verdict = "unpowered dosimeter", member = "SatelliteAccrual#advance",
            at = "if (works && payload.readsDose && here.isPresent()) {",
            replacedBy = "if (functioning && payload.readsDose && here.isPresent()) {",
            fails = "INV-SAT-27: unpowered dosimeter", on = "2026-10-22")
    @Test
    public void powerBoundsWhatIsCollected() {
        SatelliteOrbit orbit = orbitAt(LOW_ORBIT_RADIUS_M, 0d);
        SatelliteAccrual.Body body = about(orbit, noField());
        long step = SatelliteAccrual.segmentTicks(orbit);
        double cap = 30_000d;
        List<SatelliteAccrual.Part> parts = dataSatellite(false, 0d);
        SatelliteAccrual.State bare = new SatelliteAccrual.State(0L, cap / 2d, cap, 0L, 0d, new FailureJournal(), null);
        SatelliteAccrual.Payload none = new SatelliteAccrual.Payload(false, false, 0d, 0d);
        int lit = 0;
        int dark = 0;
        for (int k = 1; k <= 3 * 64; k++) {
            long mid = (k - 1) * step + step / 2L;
            Vector3dc at = orbit.positionAt(mid);
            boolean shadow = at.x() < 0d && Math.hypot(at.y(), at.z()) < BODY_RADIUS_M;
            double before = bare.energy();
            SatelliteAccrual.advance(body, parts, none, bare, wearOn(), 6L, k * step);
            double expected = Math.min(cap, Math.max(0d, before + ((shadow ? 0d : PANEL_POWER) - 1d) * step));
            assertEquals("INV-SAT-27: " + (shadow ? "shadow" : "light") + " — energy at segment " + k,
                    expected, bare.energy(), 1e-6d);
            if (shadow) {
                dark++;
            } else {
                lit++;
            }
        }
        assertTrue("arrangement: segments in light and in shadow (" + lit + ", " + dark + ")", lit > 64 && dark > 16);

        // A buffer one point short fills and stops at its capacity — on a high orbit, whose segments are
        // long enough to bring several points at once; a full one does not run the instrument, so its
        // battery ends where that of a satellite with no instrument does.
        SatelliteOrbit high = orbitAt(6.6d * BODY_RADIUS_M, 0d);
        assertTrue("arrangement: a segment of the high orbit brings several points",
                SatelliteAccrual.segmentTicks(high) >= 2d * COLLECTION_TICKS);
        SatelliteAccrual.State nearlyFull = new SatelliteAccrual.State(0L, cap, cap, DATA_UNIT_POINTS - 1, 0d, new FailureJournal(), null);
        SatelliteAccrual.advance(about(high, noField()), dataSatellite(false, 0d), collector(), nearlyFull, wearOn(), 7L, DAY_TICKS);
        assertEquals("INV-SAT-27: full buffer — the buffer went past its capacity", DATA_UNIT_POINTS, nearlyFull.data());
        SatelliteAccrual.State full = new SatelliteAccrual.State(0L, cap / 2d, cap, DATA_UNIT_POINTS, 0d, new FailureJournal(), null);
        SatelliteAccrual.State idle = new SatelliteAccrual.State(0L, cap / 2d, cap, 0L, 0d, new FailureJournal(), null);
        SatelliteAccrual.advance(body, dataSatellite(false, 0d), collector(), full, wearOn(), 7L, DAY_TICKS);
        SatelliteAccrual.advance(body, dataSatellite(false, 0d), none, idle, wearOn(), 7L, DAY_TICKS);
        assertEquals("INV-SAT-27: full buffer — a full buffer still spent power collecting", idle.energy(), full.energy(), 1e-6d);

        // A polar orbit whose node is along x, under a star along y: the star is square to the orbit's
        // plane, so no point of it is ever in the shadow.
        SatelliteAccrual.Body litAlways = new SatelliteAccrual.Body(orbitAt(LOW_ORBIT_RADIUS_M, 90d), Optional.of(noField()),
                tick -> Optional.of(new Vector3d(0d, 1d, 0d)), BODY_RADIUS_M);
        long ticks = 200L * step;
        assertTrue("arrangement: a 4-unit panel covers the instrument's draw after upkeep",
                4d - 1d >= INSTRUMENT_DRAW);
        SatelliteAccrual.State small = new SatelliteAccrual.State(0L, 0d, cap, 0L, 0d, new FailureJournal(), null);
        SatelliteAccrual.State large = new SatelliteAccrual.State(0L, 0d, cap, 0L, 0d, new FailureJournal(), null);
        SatelliteAccrual.advance(litAlways, withPanel(4d), collector(), small, wearOn(), 8L, ticks);
        SatelliteAccrual.advance(litAlways, withPanel(PANEL_POWER), collector(), large, wearOn(), 8L, ticks);
        assertEquals("INV-SAT-27: larger panels — a 40 panel's instrument collected unlike a 4 panel's",
                small.data(), large.data());
        assertEquals("INV-SAT-27: light — not one point per collection time in full power",
                Math.floor(ticks / COLLECTION_TICKS), large.data(), 1d);

        double held = 10d;
        assertTrue("arrangement: the battery holds less than one segment's draw", held < INSTRUMENT_DRAW * step);
        SatelliteAccrual.State starved = new SatelliteAccrual.State(0L, held, cap, 0L, 0d, new FailureJournal(), null);
        SatelliteAccrual.advance(litAlways, withPanel(1d), collector(), starved, wearOn(), 9L, ticks);
        assertEquals("INV-SAT-27: short of power — an instrument its power cannot cover collected", 0L, starved.data());
        assertEquals("INV-SAT-27: short of power — an idle instrument spent the battery", held, starved.energy(), 1e-9d);

        SatelliteAccrual.State unpowered = new SatelliteAccrual.State(0L, 0d, cap, 0L, 0d, new FailureJournal(), new DoseReadings());
        SatelliteAccrual.State powered = new SatelliteAccrual.State(0L, 0d, cap, 0L, 0d, new FailureJournal(), new DoseReadings());
        SatelliteAccrual.advance(litAlways, withPanel(1d), dosimeter(), unpowered, wearOn(), 10L, ticks);
        SatelliteAccrual.advance(litAlways, withPanel(PANEL_POWER), dosimeter(), powered, wearOn(), 10L, ticks);
        assertEquals("arrangement: a powered dosimeter reads once a segment", ticks / step,
                powered.readings().readings().size());
        assertEquals("INV-SAT-27: unpowered dosimeter — a dosimeter its power cannot cover read", 0,
                unpowered.readings().readings().size());
    }

    /** {@link #dataSatellite} with its one panel giving {@code power} per tick. */
    private static List<SatelliteAccrual.Part> withPanel(double power) {
        List<SatelliteAccrual.Part> parts = dataSatellite(false, 0d);
        parts.set(1, new SatelliteAccrual.Part(1, SatelliteAccrual.PartKind.POWER_GENERATION, false, power, 0, 0d));
        return parts;
    }

    /**
     * INV-SAT-28: after a run that lost points, read a dosimeter and journalled them, what the writers put
     * in NBT is the progress, the carries, the journal's entries and the readings — the key sets the clause
     * names, and no other.
     */
    @Pins("INV-SAT-28")
    @RedWitness(verdict = "life record", member = "SatelliteLife.Progress#writeToNBT",
            at = "nbt.setLong(\"segments\", segmentsDone);",
            replacedBy = "nbt.setLong(\"segments\", segmentsDone); nbt.setBoolean(\"wasInRegion\", true);",
            fails = "INV-SAT-28: the life record holds more than its progress and journal", on = "2026-10-21")
    @RedWitness(verdict = "journal", member = "FailureJournal#writeToNBT", at = "nbt.setLong(\"dropped\", dropped);",
            replacedBy = "nbt.setLong(\"dropped\", dropped); nbt.setBoolean(\"wasInRegion\", true);",
            fails = "INV-SAT-28: the journal holds more than its entries", on = "2026-10-21")
    @RedWitness(verdict = "journal entry", member = "FailureJournal#writeToNBT",
            at = "tag.setByte(\"slot\", (byte) e.slot);",
            replacedBy = "tag.setByte(\"slot\", (byte) e.slot); tag.setBoolean(\"inRegion\", true);",
            fails = "INV-SAT-28: a journal entry holds more than a dated failure", on = "2026-10-21")
    @RedWitness(verdict = "readings", member = "DoseReadings#writeToNBT", at = "nbt.setLong(\"dropped\", dropped);",
            replacedBy = "nbt.setLong(\"dropped\", dropped); nbt.setBoolean(\"wasInRegion\", true);",
            fails = "INV-SAT-28: the readings hold more than their entries", on = "2026-10-21")
    @RedWitness(verdict = "reading", member = "DoseReadings#writeToNBT", at = "tag.setDouble(\"phase\", r.phaseRad);",
            replacedBy = "tag.setDouble(\"phase\", r.phaseRad); tag.setBoolean(\"inRegion\", true);",
            fails = "INV-SAT-28: a reading holds more than a dated rate", on = "2026-10-21")
    @Test
    public void nothingRecordsWhereItHasBeen() {
        SatelliteAccrual.Body body = about(orbitAt(LOW_ORBIT_RADIUS_M, 51.6d), earthLikeField());
        SatelliteAccrual.State collected = freshState(BIG_BATTERY, false);
        SatelliteAccrual.advance(body, dataSatellite(false, 0d), collector(), collected, wearOn(), 10L, 2L * DAY_TICKS);
        SatelliteAccrual.State read = freshState(BIG_BATTERY, true);
        SatelliteAccrual.advance(body, dataSatellite(false, 0d), dosimeter(), read, wearOn(), 10L, DAY_TICKS);
        assertTrue("arrangement: something was journalled and read",
                !collected.journal().entries().isEmpty() && !read.readings().readings().isEmpty());

        NBTTagCompound progress = new NBTTagCompound();
        new SatelliteLife.Progress().writeToNBT(progress);
        assertEquals("INV-SAT-28: the life record holds more than its progress and journal",
                new TreeSet<>(Arrays.asList("segments", "energyCarry", "collectionCarry", "journal")),
                new TreeSet<>(progress.getKeySet()));
        NBTTagCompound journal = new NBTTagCompound();
        collected.journal().writeToNBT(journal);
        assertEquals("INV-SAT-28: the journal holds more than its entries",
                new TreeSet<>(Arrays.asList("entries", "dropped")), new TreeSet<>(journal.getKeySet()));
        assertEquals("INV-SAT-28: a journal entry holds more than a dated failure",
                new TreeSet<>(Arrays.asList("tick", "phase", "kind", "count", "slot")),
                new TreeSet<>(journal.getTagList("entries", 10).getCompoundTagAt(0).getKeySet()));
        NBTTagCompound readings = new NBTTagCompound();
        read.readings().writeToNBT(readings);
        assertEquals("INV-SAT-28: the readings hold more than their entries",
                new TreeSet<>(Arrays.asList("readings", "dropped")), new TreeSet<>(readings.getKeySet()));
        assertEquals("INV-SAT-28: a reading holds more than a dated rate",
                new TreeSet<>(Arrays.asList("tick", "phase", "rate", "protonRate", "electronRate")),
                new TreeSet<>(readings.getTagList("readings", 10).getCompoundTagAt(0).getKeySet()));
    }

    /**
     * INV-SAT-29: the same data satellite and dosimeter on the anomaly's orbit for a day, the wear on and
     * off. Off, no part took dose, no point was lost, nothing was journalled and the panel gives its full
     * power; the dosimeter read the same readings both ways — compared as INV-SAT-21 compares recomputations:
     * tick and phase exactly, the rate within rounding, because the rate runs through Math.pow and Math.exp,
     * whose results the JVM may legitimately differ on by an ulp between interpreted and compiled execution.
     * On, the parts took dose and points were lost.
     */
    @Pins("INV-SAT-29")
    @Regions(of = "INV-SAT-29", value = {"wear on", "wear off"})
    @RedWitness(verdict = "on: dose", member = "SatelliteAccrual#advance", at = "if (rules.wearEnabled && dose.isPresent()) {",
            replacedBy = "if (!rules.wearEnabled && dose.isPresent()) {",
            fails = "INV-SAT-29: wear on — the parts took no dose", on = "2026-10-21")
    @RedWitness(verdict = "on: loss", member = "RadiationWear#pointLossProbability",
            at = "return protonGy > 0d ? -Math.expm1(-UPSETS_PER_POINT_PER_GY * protonGy) : 0d;", replacedBy = "return 0d;",
            fails = "INV-SAT-29: wear on — no point was lost", on = "2026-10-21")
    @RedWitness(verdict = "off: dose", member = "SatelliteAccrual#advance", at = "if (rules.wearEnabled && dose.isPresent()) {",
            replacedBy = "if (dose.isPresent()) {", fails = "INV-SAT-29: wear off — slot 0 took dose", on = "2026-10-21")
    @RedWitness(verdict = "off: journal", member = "SatelliteAccrual#advance",
            at = "double memoryProtons = RadiationWear.insideProtons(protonGy, shielded);",
            replacedBy = "double memoryProtons = RadiationWear.insideProtons(dose.isPresent() ? dose.get().protonGyPerS() * seconds : 0d, shielded);",
            fails = "INV-SAT-29: wear off — something was journalled", on = "2026-10-21")
    @RedWitness(verdict = "off: power", member = "SatelliteAccrual.Part#powerPerTick",
            at = "return rules.wearEnabled ? nominalPowerPerTick * RadiationWear.panelPowerFraction(doseGy) : nominalPowerPerTick;",
            replacedBy = "return nominalPowerPerTick * RadiationWear.panelPowerFraction(doseGy + 1e5d);",
            fails = "INV-SAT-29: wear off — the panel does not give its full power", on = "2026-10-21")
    @RedWitness(verdict = "off: readings", member = "SatelliteAccrual#advance",
            at = "if (works && payload.readsDose && here.isPresent()) {",
            replacedBy = "if (works && payload.readsDose && here.isPresent() && rules.wearEnabled) {",
            fails = "INV-SAT-29: wear off — the dosimeter read differently", on = "2026-10-22")
    @Test
    public void switchedOffTheDoseDoesNothing() {
        SatelliteAccrual.Body body = about(orbitAt(LOW_ORBIT_RADIUS_M, 51.6d), earthLikeField());
        SatelliteAccrual.Rules off = new SatelliteAccrual.Rules(false, 1d);
        @SuppressWarnings("unchecked")
        List<DoseReadings.Reading>[] readings = new List[2];
        for (int arm = 0; arm < 2; arm++) {
            SatelliteAccrual.Rules rules = arm == 0 ? wearOn() : off;
            String name = arm == 0 ? "wear on" : "wear off";
            List<SatelliteAccrual.Part> parts = dataSatellite(false, 0d);
            SatelliteAccrual.State collected = freshState(BIG_BATTERY, false);
            SatelliteAccrual.advance(body, parts, collector(), collected, rules, 11L, 2L * DAY_TICKS);
            SatelliteAccrual.State read = freshState(BIG_BATTERY, true);
            SatelliteAccrual.advance(body, dataSatellite(false, 0d), dosimeter(), read, rules, 11L, DAY_TICKS);
            readings[arm] = read.readings().readings();
            if (arm == 0) {
                assertTrue("INV-SAT-29: wear on — the parts took no dose", slot(parts, 0).doseGy() > 0d && slot(parts, 1).doseGy() > 0d);
                assertTrue("INV-SAT-29: wear on — no point was lost", lostPoints(collected.journal()) > 0);
            } else {
                for (SatelliteAccrual.Part part : parts) {
                    assertEquals("INV-SAT-29: " + name + " — slot " + part.slot() + " took dose", 0d, part.doseGy(), 0d);
                }
                assertTrue("INV-SAT-29: " + name + " — something was journalled", collected.journal().entries().isEmpty());
                assertEquals("INV-SAT-29: " + name + " — the panel does not give its full power",
                        PANEL_POWER, slot(parts, 1).powerPerTick(rules), 0d);
            }
        }
        assertTrue("arrangement: the dosimeter read something", !readings[0].isEmpty());
        assertEquals("INV-SAT-29: wear off — the dosimeter read differently", readings[0].size(), readings[1].size());
        for (int i = 0; i < readings[0].size(); i++) {
            DoseReadings.Reading wearOn = readings[0].get(i);
            DoseReadings.Reading wearOff = readings[1].get(i);
            assertEquals("INV-SAT-29: wear off — entry " + i + " read a different tick", wearOn.tick, wearOff.tick);
            assertEquals("INV-SAT-29: wear off — entry " + i + " read a different phase",
                    wearOn.phaseRad, wearOff.phaseRad, 0d);
            assertEquals("INV-SAT-29: wear off — entry " + i + " read a different rate",
                    wearOn.gyPerS().orElse(0d), wearOff.gyPerS().orElse(0d),
                    Math.abs(wearOn.gyPerS().orElse(0d)) * ROUNDING);
        }
    }

    /**
     * INV-SAT-31: the shield part's mass, read through a weight engine this test owns (seeded with no
     * tables, so nothing a pack wrote stands in front of the component's own default) for an item this
     * test owns under the shield's registry name, is 2.465 g/cm² × 10 kg/m² per g/cm² × 6 m²; and it is
     * a mass, so the part adds weight to whatever it is built into.
     */
    @Pins("INV-SAT-31")
    @RedWitness(member = "ThermalMaterials#volumeMillilitres(String)", at = "return 54_778L;",
            replacedBy = "return 111_111L;", fails = "INV-SAT-31: the shield part does not weigh its aluminium",
            on = "2026-11-04")
    @Test
    public void aShieldPartWeighsItsAluminium() {
        double expected = (3.00d - 0.535d) * 10d * 6d;
        double materialMass = dev.stannismod.stellurgy.subsystem.heat.ThermalMaterials.INSTANCE
                .byName("aluminum").densityKgPerCubicMetre()
                * dev.stannismod.stellurgy.subsystem.heat.ThermalMaterials.volumeMillilitres("sheetAluminum") / 1_000_000d;
        assertEquals("INV-SAT-31: the shield part does not weigh its aluminium", expected,
                materialMass, 0.01d);
    }

    /**
     * INV-SAT-30: the panel curve against the datasheet's three points (0.91, 0.87, 0.73 at 5e14, 1e15 and
     * 5e15 e/cm²), each fluence carried onto our dose by the clause's design point — 1e15 e/cm² is fifteen
     * years of a geostationary 0.2 Gy/day — within the clause's 0.02; and electronics against 5 krad(Si).
     */
    @Pins("INV-SAT-30")
    @RedWitness(verdict = "panel", member = "RadiationWear#PANEL_DECADE_LOSS", at = "0.2d", replacedBy = "0.3d",
            fails = "INV-SAT-30: the panel at 5.0E14", on = "2026-10-21")
    @RedWitness(verdict = "electronics", member = "RadiationWear#electronicsWork", at = "return doseGy < ELECTRONICS_BUDGET_GY;",
            replacedBy = "return doseGy <= ELECTRONICS_BUDGET_GY;", fails = "INV-SAT-30: electronics work at 5 krad", on = "2026-10-21")
    @Test
    public void theBudgetsAreTheMeasuredOnes() {
        double designPointGy = 15d * 365.25d * 0.2d;
        double[][] datasheet = {{5e14d, 0.91d}, {1e15d, 0.87d}, {5e15d, 0.73d}};
        for (double[] point : datasheet) {
            double dose = designPointGy * point[0] / 1e15d;
            assertEquals("INV-SAT-30: the panel at " + point[0] + " e/cm² (" + dose + " Gy)", point[1],
                    RadiationWear.panelPowerFraction(dose), 0.02d);
        }
        double fiveKrad = 5_000d / 100d;
        assertTrue("INV-SAT-30: electronics stop below 5 krad", RadiationWear.electronicsWork(Math.nextDown(fiveKrad)));
        assertFalse("INV-SAT-30: electronics work at 5 krad", RadiationWear.electronicsWork(fiveKrad));
    }

    // ---- the downlink: INV-SAT-35..37 ---------------------------------------------------------------------
    //
    // The terminal's place and the line of sight are pure geometry, entered here with a body the test states;
    // the readout is fed journals and readings read from the NBT production writes them as. What these laws
    // do NOT see: where the terminal takes its body, its rotation and the satellite's orbit from, and the
    // terminal's tries — the wiring, held in the harness (SatelliteTerminalChipRecognitionTest).

    /** A body's radius for the downlink's geometry, m — an input of the experiment. */
    private static final double DOWNLINK_BODY_RADIUS_M = 1.0e6d;
    /** The geometry's tolerance, m: far below any distance the laws tell apart, far above double rounding of a megametre. */
    private static final double PLACE_TOLERANCE_M = 1e-3d;

    /**
     * INV-SAT-35: the origin on the equator under meridian 0; a quarter of the circumference east, a quarter
     * turn round the way the body turns (clockwise about z, to −y); an eighth north, 45° up the meridian
     * toward −z; past the pole by 0.3 rad, 0.3 rad down the far side; and a quarter of the sidereal period
     * later, the origin a quarter turn round, clockwise. Each expected point is the test's own spherical
     * arithmetic on a body of radius {@link #DOWNLINK_BODY_RADIUS_M} turning once in 400 ticks.
     */
    @Pins("INV-SAT-35")
    @Regions(of = "INV-SAT-35", value = {"origin", "east", "north", "over the pole", "turning"})
    @RedWitness(verdict = "origin", member = "Downlink#surfacePoint", at = "double cosNorth = Math.cos(north);",
            replacedBy = "double cosNorth = Math.sin(north);", fails = "INV-SAT-35: origin", on = "2026-10-21")
    @RedWitness(verdict = "east", member = "Downlink#surfacePoint", at = "rotation.angleAt(tick) - x / radiusM",
            replacedBy = "rotation.angleAt(tick) + x / radiusM", fails = "INV-SAT-35: east", on = "2026-10-24")
    @RedWitness(verdict = "north", member = "Downlink#surfacePoint", at = "double north = -z / radiusM;",
            replacedBy = "double north = z / radiusM;", fails = "INV-SAT-35: north", on = "2026-10-21")
    @RedWitness(verdict = "over the pole", member = "Downlink#surfacePoint", at = "double north = -z / radiusM;",
            replacedBy = "double north = Math.max(-Math.PI / 2d, Math.min(Math.PI / 2d, -z / radiusM));",
            fails = "INV-SAT-35: over the pole", on = "2026-10-21")
    @RedWitness(verdict = "turning", member = "Downlink#surfacePoint", at = "rotation.angleAt(tick) - x / radiusM",
            replacedBy = "0d - x / radiusM", fails = "INV-SAT-35: turning", on = "2026-10-24")
    @Test
    public void aTerminalStandsWhereItsBlockFallsOnItsTurningBody() {
        BodyRotation day = BodyRotation.of(400L, 0d);
        double r = DOWNLINK_BODY_RADIUS_M;
        assertPlace("origin", new Vector3d(r, 0d, 0d), Downlink.surfacePoint(0d, 0d, r, day, 0L));
        assertPlace("east", new Vector3d(0d, -r, 0d), Downlink.surfacePoint(r * Math.PI / 2d, 0d, r, day, 0L));
        double half = Math.sqrt(0.5d) * r;
        assertPlace("north", new Vector3d(half, 0d, -half), Downlink.surfacePoint(0d, -r * Math.PI / 4d, r, day, 0L));
        assertPlace("over the pole", new Vector3d(-r * Math.sin(0.3d), 0d, -r * Math.cos(0.3d)),
                Downlink.surfacePoint(0d, -r * (Math.PI / 2d + 0.3d), r, day, 0L));
        assertPlace("turning", new Vector3d(0d, -r, 0d), Downlink.surfacePoint(0d, 0d, r, day, 100L));
    }

    private static void assertPlace(String region, Vector3dc expected, Vector3dc actual) {
        assertTrue("INV-SAT-35: " + region + " — the terminal stands at " + actual + ", not " + expected,
                new Vector3d(expected).sub(actual).length() < PLACE_TOLERANCE_M);
    }

    /**
     * INV-SAT-36: a terminal on the equator of a body of radius R at the origin, and satellites placed
     * against it by the test: three R out overhead; on its horizon; a little below it; eight R out with a
     * body of radius R standing at five R between them; and three R off that body's side, where the line
     * passes it at 2.4 R.
     */
    @Pins("INV-SAT-36")
    @Regions(of = "INV-SAT-36", value = {"overhead", "on the horizon", "below the horizon", "behind a body", "beside a body"})
    @RedWitness(verdict = "overhead", member = "Downlink#sees",
            at = "return hidingRadiusM <= 0d || !passesThrough(terminal, line, hidingCentre, hidingRadiusM);",
            replacedBy = "return false;", fails = "INV-SAT-36: overhead", on = "2026-10-21")
    @RedWitness(verdict = "on the horizon", member = "Downlink#sees", at = "line.dot(terminal) < 0d",
            replacedBy = "line.dot(terminal) <= 0d", fails = "INV-SAT-36: on the horizon", on = "2026-10-21")
    @RedWitness(verdict = "below the horizon", member = "Downlink#sees", at = "line.dot(terminal) < 0d",
            replacedBy = "false", fails = "INV-SAT-36: below the horizon", on = "2026-10-21")
    @RedWitness(verdict = "behind a body", member = "Downlink#sees",
            at = "return hidingRadiusM <= 0d || !passesThrough(terminal, line, hidingCentre, hidingRadiusM);",
            replacedBy = "return true;", fails = "INV-SAT-36: behind a body", on = "2026-10-21")
    @RedWitness(verdict = "beside a body", member = "Downlink#passesThrough",
            at = "return nearest.lengthSquared() < radiusM * radiusM;",
            replacedBy = "return nearest.lengthSquared() < 9d * radiusM * radiusM;", fails = "INV-SAT-36: beside a body",
            on = "2026-10-21")
    @Test
    public void theDishSeesTheTerminalOnlyAboveItsHorizonAndPastEveryBody() {
        double r = DOWNLINK_BODY_RADIUS_M;
        Vector3d terminal = new Vector3d(r, 0d, 0d);
        Vector3d none = new Vector3d();
        assertTrue("INV-SAT-36: overhead — a satellite straight above is not seen",
                Downlink.sees(terminal, new Vector3d(3d * r, 0d, 0d), none, 0d));
        assertTrue("INV-SAT-36: on the horizon — a satellite on the horizon is not seen",
                Downlink.sees(terminal, new Vector3d(r, 2d * r, 0d), none, 0d));
        assertFalse("INV-SAT-36: below the horizon — a satellite below the horizon is seen",
                Downlink.sees(terminal, new Vector3d(0.5d * r, 2d * r, 0d), none, 0d));
        Vector3d between = new Vector3d(5d * r, 0d, 0d);
        assertFalse("INV-SAT-36: behind a body — a satellite behind a body is seen",
                Downlink.sees(terminal, new Vector3d(8d * r, 0d, 0d), between, r));
        assertTrue("INV-SAT-36: beside a body — a satellite whose line passes a body at 2.4 R is not seen",
                Downlink.sees(terminal, new Vector3d(5d * r, 3d * r, 0d), between, r));
    }

    /**
     * INV-SAT-37: one terminal's readout over five contacts — the first with one loss and two readings; the
     * same again; then a part failure and an overflow added; then a journal that dropped its oldest seven
     * while the terminal had read three; then another satellite. Every expected row and count is read off
     * the journals the test wrote.
     */
    /** INV-SAT-37 is about which rows a contact brings, not where they were read: every row at one place. */
    private static TerminalReadout.GroundTrack atOnePlace() {
        return tick -> new Downlink.GroundPoint(0d, 0d);
    }

    @Pins("INV-SAT-37")
    @Regions(of = "INV-SAT-37", value = {"first contact", "nothing new", "new failures", "journal overran", "another satellite"})
    @RedWitness(verdict = "first contact", member = "TerminalReadout#take",
            at = "fresh.add(placed(track, e.tick, e.phaseRad, kindOf(e.kind), e.count, e.slot, Double.NaN));",
            replacedBy = "", fails = "INV-SAT-37: first contact", on = "2026-10-25")
    @RedWitness(verdict = "nothing new", member = "TerminalReadout#take", at = "journalNext = journal.recorded();",
            replacedBy = "", fails = "INV-SAT-37: nothing new", on = "2026-10-21")
    @RedWitness(verdict = "new failures", member = "TerminalReadout#take", at = "parts++;", replacedBy = "",
            fails = "INV-SAT-37: new failures", on = "2026-10-21")
    @RedWitness(verdict = "journal overran", member = "TerminalReadout#take",
            at = "long missed = Math.max(0L, journal.dropped() - journalNext);", replacedBy = "long missed = 0L;",
            fails = "INV-SAT-37: journal overran", on = "2026-10-21")
    @RedWitness(verdict = "another satellite", member = "TerminalReadout#take", at = "rows.clear();", replacedBy = "",
            fails = "INV-SAT-37: another satellite", on = "2026-10-21")
    @Test
    public void eachContactBringsWhatWasRecordedSinceTheOneBefore() {
        TerminalReadout readout = new TerminalReadout();
        long[][] lossAt10 = {{10L, FailureJournal.Kind.DATA_LOST.ordinal(), 3, -1}};
        DoseReadings readings = readingsOf(new long[]{15L, 25L}, new double[]{1e-5d, Double.NaN});

        TerminalReadout.Contact first = readout.take(7L, journalOf(0L, lossAt10), readings, 5, 0, 0, 0, atOnePlace(), 256, null);
        assertEquals("INV-SAT-37: first contact — the rows, by tick",
                "10 DATA_LOST 3 | 15 DOSE_RATE 1.0E-5 | 25 DOSE_RATE absent", rowsOf(readout));
        assertEquals("INV-SAT-37: first contact — received, lost aboard, parts, readings, missed",
                "5 3 0 2 0", countsOf(first));

        TerminalReadout.Contact again = readout.take(7L, journalOf(0L, lossAt10), readings, 0, 0, 0, 0, atOnePlace(), 256, null);
        assertEquals("INV-SAT-37: nothing new — the rows", "10 DATA_LOST 3 | 15 DOSE_RATE 1.0E-5 | 25 DOSE_RATE absent",
                rowsOf(readout));
        assertEquals("INV-SAT-37: nothing new — the counts", "0 0 0 0 0", countsOf(again));
        assertFalse("INV-SAT-37: nothing new — a contact that brought nothing says it brought something",
                again.broughtAnything());

        long[][] withTwoMore = {lossAt10[0], {30L, FailureJournal.Kind.PART_FAILED.ordinal(), 1, 2},
                {40L, FailureJournal.Kind.DATA_OVERFLOWED.ordinal(), 4, -1}};
        TerminalReadout.Contact more = readout.take(7L, journalOf(0L, withTwoMore), readings, 0, 0, 0, 0, atOnePlace(), 256, null);
        assertEquals("INV-SAT-37: new failures — received, lost aboard, parts, readings, missed",
                "0 4 1 0 0", countsOf(more));
        assertEquals("INV-SAT-37: new failures — the rows",
                "10 DATA_LOST 3 | 15 DOSE_RATE 1.0E-5 | 25 DOSE_RATE absent | 30 PART_FAILED slot 2 | 40 DATA_OVERFLOWED 4",
                rowsOf(readout));

        long[][] afterSevenDropped = {{90L, FailureJournal.Kind.DATA_LOST.ordinal(), 1, -1}};
        TerminalReadout.Contact overran = readout.take(7L, journalOf(7L, afterSevenDropped), readings, 0, 0, 0, 0, atOnePlace(), 256, null);
        assertEquals("INV-SAT-37: journal overran — received, lost aboard, parts, readings, missed (entries 3..6 gone)",
                "0 1 0 0 4", countsOf(overran));

        long[][] otherPart = {{5L, FailureJournal.Kind.PART_FAILED.ordinal(), 1, 1}};
        readout.take(8L, journalOf(0L, otherPart), null, 0, 0, 0, 0, atOnePlace(), 256, null);
        assertEquals("INV-SAT-37: another satellite — the rows", "5 PART_FAILED slot 1", rowsOf(readout));
    }

    /** A journal as production reads one back: {@code dropped} entries gone, then each {tick, kind, count, slot}. */
    private static FailureJournal journalOf(long dropped, long[][] entries) {
        NBTTagCompound nbt = new NBTTagCompound();
        net.minecraft.nbt.NBTTagList list = new net.minecraft.nbt.NBTTagList();
        for (long[] e : entries) {
            NBTTagCompound tag = new NBTTagCompound();
            tag.setLong("tick", e[0]);
            tag.setDouble("phase", 0d);
            tag.setByte("kind", (byte) e[1]);
            tag.setInteger("count", (int) e[2]);
            tag.setByte("slot", (byte) e[3]);
            list.appendTag(tag);
        }
        nbt.setTag("entries", list);
        nbt.setLong("dropped", dropped);
        FailureJournal journal = new FailureJournal();
        journal.readFromNBT(nbt);
        return journal;
    }

    /** A dosimeter's readings as production reads them back; a NaN rate is "absent here". */
    private static DoseReadings readingsOf(long[] ticks, double[] rates) {
        NBTTagCompound nbt = new NBTTagCompound();
        net.minecraft.nbt.NBTTagList list = new net.minecraft.nbt.NBTTagList();
        for (int i = 0; i < ticks.length; i++) {
            NBTTagCompound tag = new NBTTagCompound();
            tag.setLong("tick", ticks[i]);
            tag.setDouble("phase", 0d);
            if (!Double.isNaN(rates[i])) {
                tag.setDouble("rate", rates[i]);
            }
            list.appendTag(tag);
        }
        nbt.setTag("readings", list);
        nbt.setLong("dropped", 0L);
        DoseReadings readings = new DoseReadings();
        readings.readFromNBT(nbt);
        return readings;
    }

    private static String rowsOf(TerminalReadout readout) {
        StringBuilder out = new StringBuilder();
        for (TerminalReadout.Row row : readout.rows()) {
            if (out.length() > 0) {
                out.append(" | ");
            }
            out.append(row.tick).append(' ').append(row.kind.name()).append(' ');
            if (row.kind == TerminalReadout.Kind.DOSE_RATE) {
                out.append(row.gyPerS().isPresent() ? String.valueOf(row.gyPerS().getAsDouble()) : "absent");
            } else if (row.kind == TerminalReadout.Kind.PART_FAILED) {
                out.append("slot ").append(row.slot);
            } else {
                out.append(row.count);
            }
        }
        return out.toString();
    }

    /**
     * Pins INV-SAT-40: the readout holds each reading two ways, and only one of them slides. The raw
     * tail holds at most the capacity the contact stated — the rows past it are the OLDEST, dropped and
     * counted in {@code droppedRows}, and a capacity of zero holds no row at all, counting every row
     * dropped — while the per-region aggregates never slide: readings an early contact folded in still
     * shape their region's aggregate after a later contact pushed the tail past its bound many times
     * over. Swept over capacities on every side of the 36 rows two contacts bring: zero, less than the
     * first contact alone, less than the two together, exactly the two, ample for all. Each reading's
     * value is a multiple of 2⁻²⁰ and every fold a sum of such multiples well inside a double's
     * mantissa, so the tallies the aggregates hold are exact and the expected tally is the test's own
     * arithmetic, not a tolerance.
     */
    @Pins("INV-SAT-40")
    @Regions(of = "INV-SAT-40", value = {"zero capacity", "past the bound", "exactly the bound", "ample"})
    @RedWitness(verdict = "the tail's bound", member = "TerminalReadout#hold",
            at = "Math.max(tailCapacity, 1)", replacedBy = "Integer.MAX_VALUE",
            fails = "INV-SAT-40: the tail's bound", on = "2026-12-21")
    @RedWitness(verdict = "the oldest dropped", member = "TerminalReadout#hold",
            at = "rows.removeFirst();", replacedBy = "rows.removeLast();",
            fails = "INV-SAT-40: the tail holds the newest rows", on = "2026-12-21")
    @RedWitness(verdict = "aggregates never slide", member = "TerminalReadout#hold",
            at = "fold(row);", replacedBy = "",
            fails = "INV-SAT-40: the first contact's reading still folds its region's aggregate", on = "2026-12-21")
    @Test
    public void theTailIsBoundedAndTheAggregatesNeverSlide() {
        // Six places, each unambiguously inside its own region cell: a place at a whole multiple of the
        // cell's side in latitude sits on a cell centre (regionOf rounds to the nearest cell), and the
        // half-cell offset in longitude keeps it off the wrap at 180° west.
        Downlink.GroundPoint[] at = new Downlink.GroundPoint[6];
        for (int place = 0; place < at.length; place++) {
            at[place] = placeOf(place);
        }
        // Two contacts: the first brings one reading at each place, the second thirty more at the last.
        long[] ticks = new long[36];
        double[] rates = new double[36];
        for (int i = 0; i < ticks.length; i++) {
            ticks[i] = 100L + 10L * i;
            rates[i] = (i + 1) / 1048576.0d;
        }
        int zero = 0, overran = 0, exact = 0, ample = 0;
        for (int cap : new int[]{0, 1, 3, 10, 36, 100}) {
            TerminalReadout readout = new TerminalReadout();
            readout.take(1L, journalOf(0L, new long[0][]), readingsOf(Arrays.copyOf(ticks, 6),
                    Arrays.copyOf(rates, 6)), 0, 0, 0, 0, overPlaces(at), cap, null);
            readout.take(1L, journalOf(0L, new long[0][]), readingsOf(ticks, rates), 0, 0, 0, 0,
                    overPlaces(at), cap, null);
            String inCase = " — capacity " + cap;

            int held = Math.min(cap, ticks.length);
            List<TerminalReadout.Row> rows = readout.rows();
            assertEquals("INV-SAT-40: the tail's bound" + inCase, held, rows.size());
            for (int i = 0; i < held; i++) {
                assertEquals("INV-SAT-40: the tail holds the newest rows" + inCase,
                        ticks[ticks.length - held + i], rows.get(i).tick);
            }
            assertEquals("INV-SAT-40: rows past the bound are counted dropped" + inCase,
                    ticks.length - held, readout.droppedRows());

            HeldModel.Region firstPlace = HeldModel.regionOf(at[0]);
            HeldModel.Tally early = readout.aggregateOf(firstPlace, false, TerminalReadout.Mode.MEASUREMENT);
            assertEquals("INV-SAT-40: the first contact's reading still folds its region's aggregate" + inCase,
                    1, early.n);
            assertEquals("INV-SAT-40: the aggregate's sum never slides" + inCase, rates[0], early.sum, 0d);
            assertEquals("INV-SAT-40: the aggregate's squares never slide" + inCase,
                    rates[0] * rates[0], early.sumSq, 0d);
            HeldModel.Region lastPlace = HeldModel.regionOf(at[5]);
            HeldModel.Tally late = readout.aggregateOf(lastPlace, false, TerminalReadout.Mode.MEASUREMENT);
            double lateSum = 0d;
            double lateSquares = 0d;
            for (int i = 5; i < ticks.length; i++) {
                lateSum += rates[i];
                lateSquares += rates[i] * rates[i];
            }
            assertEquals("INV-SAT-40: a region revisited folds every reading both contacts brought"
                    + inCase, 31, late.n);
            assertEquals("INV-SAT-40: the revisited region's sum" + inCase, lateSum, late.sum, 0d);
            assertEquals("INV-SAT-40: the revisited region's squares" + inCase, lateSquares, late.sumSq, 0d);
            HeldModel.Tally field = readout.totalOf(false, TerminalReadout.Mode.MEASUREMENT);
            assertEquals("INV-SAT-40: the orbit-wide fold counts every reading" + inCase,
                    ticks.length, field.n);
            assertEquals("INV-SAT-40: the orbit-wide fold's sum" + inCase,
                    lateSum + rates[0] + rates[1] + rates[2] + rates[3] + rates[4], field.sum, 0d);

            if (cap == 0) {
                zero++;
            } else if (cap < ticks.length) {
                overran++;
            } else if (cap == ticks.length) {
                exact++;
            } else {
                ample++;
            }
        }
        assertTrue("the sweep must visit zero capacity: " + zero, zero >= 1);
        assertTrue("the sweep must visit capacities past the rows held: " + overran, overran >= 1);
        assertTrue("the sweep must visit the capacity exactly: " + exact, exact >= 1);
        assertTrue("the sweep must visit an ample capacity: " + ample, ample >= 1);
    }

    /** Places each tick of the two-contact sweep: readings 0..5 at their own place, the rest at the last. */
    private static TerminalReadout.GroundTrack overPlaces(Downlink.GroundPoint[] at) {
        return tick -> at[Math.min((int) ((tick - 100L) / 10L), at.length - 1)];
    }

    /**
     * The centre of region cell {@code place} of a row of six: a whole multiple of the cell's side in
     * latitude (regionOf rounds to the nearest cell, so this is mid-cell) and a half-cell offset in
     * longitude, off the wrap at 180° west.
     */
    private static Downlink.GroundPoint placeOf(int place) {
        return new Downlink.GroundPoint((place - 2d) * HeldModel.REGION_RAD,
                (place * 3d + 0.5d) * HeldModel.REGION_RAD);
    }

    private static String countsOf(TerminalReadout.Contact c) {
        return c.received + " " + c.lostAboard + " " + c.partsFailed + " " + c.readings + " " + c.missed;
    }

    /** Places swept for INV-SAT-41. */
    private static final int PLACE_CASES = 20_000;
    /**
     * Radians the round trip may miss by: the turn's angle at a tick a billion in on a fast body is ~6e6 rad,
     * whose ulp is ~1e-9, and both directions read it. 1e-6 is a hundred-thousandth of a region's side, so it
     * never moves a place across one by more than the cases skipped at a cell's edge.
     */
    private static final double PLACE_TOLERANCE_RAD = 1e-6d;
    /** Within this of a pole, east is not defined; such places are checked for north only. */
    private static final double NEAR_A_POLE_RAD = 1e-3d;

    /**
     * Pins INV-SAT-41: a satellite anywhere over a block's place — any altitude, any tick, a body turning fast,
     * slowly or not at all — is under that block's north (−z/R) and east (x/R), the place
     * {@link Downlink#surfacePoint} puts the block at, and in the region those give. Regions, counted:
     * north and south of the equator; east past the antimeridian (x beyond ±πR, which wraps); near a pole; a
     * body that does not turn.
     */
    @Pins("INV-SAT-41")
    @RedWitness(member = "Downlink#under", at = "Math.asin(-position.z() / position.length())",
            replacedBy = "Math.asin(position.z() / position.length())", fails = "INV-SAT-41: north",
            on = "2026-10-25")
    @RedWitness(member = "Downlink#under", at = "rotation.angleAt(tick) - Math.atan2(position.y(), position.x())",
            replacedBy = "Math.atan2(position.y(), position.x()) - rotation.angleAt(tick)", fails = "INV-SAT-41: east",
            on = "2026-10-25")
    @RedWitness(member = "HeldModel#regionOf", at = "(point.eastRad + Math.PI) / REGION_RAD",
            replacedBy = "(point.eastRad + Math.PI) / (2d * REGION_RAD)", fails = "INV-SAT-41: region",
            on = "2026-10-25")
    @Test
    public void aSatelliteOverABlocksPlaceIsUnderThatPlace() {
        SplittableRandom draw = new SplittableRandom(0x41L);
        int[] visits = new int[5];
        for (int i = 0; i < PLACE_CASES; i++) {
            double radius = 1e5d + draw.nextDouble() * 1e7d;
            boolean turning = i % 10 != 0;
            BodyRotation turn = BodyRotation.of(turning ? 1_000d + draw.nextDouble() * 1e7d : Double.POSITIVE_INFINITY, 0d);
            long tick = draw.nextLong(1_000_000_000L);
            double x = (draw.nextDouble() * 2d - 1d) * radius * (i % 7 == 0 ? 3d : 1d) * Math.PI;
            double z = (draw.nextDouble() * 2d - 1d) * radius * Math.PI / 2d;
            double altitude = draw.nextDouble() * 4d;
            Vector3d over = Downlink.surfacePoint(x, z, radius, turn, tick).mul(1d + altitude);
            String inCase = " — x " + x + ", z " + z + ", R " + radius + ", tick " + tick + ", turning " + turning;

            Downlink.GroundPoint under = Downlink.under(over, turn, tick);

            double north = -z / radius;
            double east = Math.IEEEremainder(x / radius, 2d * Math.PI);
            assertEquals("INV-SAT-41: north" + inCase, north, under.northRad, PLACE_TOLERANCE_RAD);
            boolean nearPole = Math.abs(north) > Math.PI / 2d - NEAR_A_POLE_RAD;
            if (!nearPole) {
                assertEquals("INV-SAT-41: east" + inCase, 0d,
                        Math.IEEEremainder(under.eastRad - east, 2d * Math.PI), PLACE_TOLERANCE_RAD);
                // Rows centred on the equator: row 16 spans half a cell either side of it.
                double cellNorth = north / HeldModel.REGION_RAD + 0.5d + SatelliteAccrual.SEGMENTS_PER_PERIOD / 4;
                double cellEast = (east + Math.PI) / HeldModel.REGION_RAD;
                boolean onAnEdge = distanceToInteger(cellNorth) * HeldModel.REGION_RAD < PLACE_TOLERANCE_RAD
                        || distanceToInteger(cellEast) * HeldModel.REGION_RAD < PLACE_TOLERANCE_RAD;
                if (!onAnEdge) {
                    HeldModel.Region region = HeldModel.regionOf(under);
                    assertEquals("INV-SAT-41: region, north cell" + inCase, (int) Math.floor(cellNorth), region.north);
                    assertEquals("INV-SAT-41: region, east cell" + inCase,
                            Math.floorMod((int) Math.floor(cellEast), SatelliteAccrual.SEGMENTS_PER_PERIOD), region.east);
                }
            }
            visits[north >= 0d ? 0 : 1]++;
            if (Math.abs(x / radius) > Math.PI) {
                visits[2]++;
            }
            if (Math.abs(north) > Math.PI / 2d - 0.05d) {
                visits[3]++;
            }
            if (!turning) {
                visits[4]++;
            }
        }
        String[] names = {"north", "south", "past the antimeridian", "near a pole", "not turning"};
        for (int r = 0; r < visits.length; r++) {
            assertTrue("arrangement: " + names[r] + " visited " + visits[r] + " times", visits[r] >= 200);
        }
    }

    private static double distanceToInteger(double v) {
        return Math.abs(v - Math.rint(v));
    }

    /** Tables swept for INV-SAT-42. */
    private static final int TABLE_CASES = 3_000;

    /**
     * Pins INV-SAT-42: in tables of readings over a handful of regions, with "absent here" readings and
     * failures among them, every reading's expectation is the mean of the OTHER readings of its region — or of
     * every other reading while its region holds none — with the standard error of that mean behind two or
     * more, and none when nothing else is held; a failure and an absent reading have none. The oracle is the
     * clause's arithmetic over the values the test put in — each basis's tally of count, sum and sum of
     * squares, folded in arrival order with the reading judged unfolded again from it, exactly as the store
     * holds it. Regions, counted at the reading judged: a region
     * holding two or more others; exactly one other; none (the whole orbit); nothing else held at all.
     */
    @Pins("INV-SAT-42")
    @RedWitness(member = "HeldModel#expect",
            at = "Optional<Expectation> here = meanOf(Basis.REGION, regionTally.minus(value));",
            replacedBy = "Optional<Expectation> here = meanOf(Basis.REGION, regionTally);",
            fails = "INV-SAT-42", on = "2026-10-25")
    @RedWitness(member = "HeldModel#expect",
            at = "return here.isPresent() ? here : meanOf(Basis.ORBIT, orbitTally.minus(value));",
            replacedBy = "return meanOf(Basis.ORBIT, orbitTally.minus(value));", fails = "INV-SAT-42", on = "2026-10-25")
    @RedWitness(member = "HeldModel#meanOf",
            at = "double error = of.n < 2 ? 0d : Math.sqrt(squares / (of.n - 1) / of.n);",
            replacedBy = "double error = of.n < 2 ? 0d : Math.sqrt(squares / of.n);", fails = "INV-SAT-42",
            on = "2026-10-25")
    @RedWitness(member = "TerminalReadout#expectationOf", at = "|| !row.gyPerS().isPresent()", replacedBy = "",
            fails = "No value present", on = "2026-10-25")
    @Test
    public void aReadingIsExpectedFromTheOtherReadingsOfItsRegion() {
        SplittableRandom draw = new SplittableRandom(0x42L);
        int[] visits = new int[4];
        for (int c = 0; c < TABLE_CASES; c++) {
            int size = 1 + draw.nextInt(30);
            int places = 1 + draw.nextInt(6);
            long[] ticks = new long[size];
            double[] rates = new double[size];
            Downlink.GroundPoint[] at = new Downlink.GroundPoint[size];
            for (int i = 0; i < size; i++) {
                ticks[i] = 100L + 10L * i;
                rates[i] = draw.nextInt(8) == 0 ? Double.NaN : draw.nextDouble() * 1e-3d;
                int place = draw.nextInt(places);
                // Each place in the middle of its own cell, so which region a reading is in is never in doubt here.
                at[i] = new Downlink.GroundPoint((place - 2d) * HeldModel.REGION_RAD,
                        (place * 3d + 0.5d) * HeldModel.REGION_RAD);
            }
            long[][] failure = {{105L, FailureJournal.Kind.PART_FAILED.ordinal(), 1, 3}};
            TerminalReadout readout = new TerminalReadout();
            readout.take(1L, journalOf(0L, failure), readingsOf(ticks, rates), 0, 0, 0, 0,
                    tick -> tick == 105L ? at[0] : at[(int) ((tick - 100L) / 10L)], 256, null);
            String inCase = " — case " + c + ", rates " + Arrays.toString(rates);

            for (TerminalReadout.Row row : readout.rows()) {
                Optional<HeldModel.Expectation> got = readout.expectationOf(row);
                if (row.kind != TerminalReadout.Kind.DOSE_RATE || !row.gyPerS().isPresent()) {
                    assertFalse("INV-SAT-42: a failure or an absent reading has no expectation" + inCase, got.isPresent());
                    continue;
                }
                int self = (int) ((row.tick - 100L) / 10L);
                HeldModel.Region region = HeldModel.regionOf(at[self]);
                // The clause's arithmetic as the store holds it: each basis's tally folds every present
                // reading in arrival order, and the reading judged is unfolded again from that tally before
                // its mean and error are taken — the terms are count, sum and sum of squares, nothing else.
                double regionSum = 0d;
                double regionSquares = 0d;
                int regionN = 0;
                double orbitSum = 0d;
                double orbitSquares = 0d;
                int orbitN = 0;
                for (int j = 0; j < size; j++) {
                    if (Double.isNaN(rates[j])) {
                        continue;
                    }
                    orbitSum += rates[j];
                    orbitSquares += rates[j] * rates[j];
                    orbitN++;
                    if (HeldModel.regionOf(at[j]).equals(region)) {
                        regionSum += rates[j];
                        regionSquares += rates[j] * rates[j];
                        regionN++;
                    }
                }
                double otherSum = regionSum - rates[self];
                double otherSquares = regionSquares - rates[self] * rates[self];
                int others = regionN - 1;
                HeldModel.Basis basis = HeldModel.Basis.REGION;
                if (others == 0) {
                    otherSum = orbitSum - rates[self];
                    otherSquares = orbitSquares - rates[self] * rates[self];
                    others = orbitN - 1;
                    basis = HeldModel.Basis.ORBIT;
                }
                visits[others == 0 ? 3 : basis == HeldModel.Basis.ORBIT ? 2 : others >= 2 ? 0 : 1]++;
                if (others == 0) {
                    assertFalse("INV-SAT-42: nothing else held, yet expected" + inCase, got.isPresent());
                    continue;
                }
                assertTrue("INV-SAT-42: other readings held, yet nothing expected" + inCase, got.isPresent());
                HeldModel.Expectation e = got.get();
                double mean = otherSum / others;
                assertEquals("INV-SAT-42: the basis" + inCase, basis, e.basis);
                assertEquals("INV-SAT-42: the readings behind it" + inCase, others, e.readings);
                assertEquals("INV-SAT-42: the expectation" + inCase, mean, e.gyPerS, 1e-12d * Math.max(mean, 1e-12d));
                assertEquals("INV-SAT-42: the residual" + inCase, row.gyPerS().getAsDouble() - mean,
                        e.residualOf(row.gyPerS().getAsDouble()), 1e-12d);
                if (others < 2) {
                    assertFalse("INV-SAT-42: a standard error behind one reading" + inCase, e.standardError().isPresent());
                } else {
                    double squares = Math.max(0d, otherSquares - otherSum * otherSum / others);
                    double error = Math.sqrt(squares / (others - 1) / others);
                    assertEquals("INV-SAT-42: the standard error" + inCase, error, e.standardError().getAsDouble(),
                            1e-9d * Math.max(error, 1e-12d));
                }
            }
        }
        String[] names = {"two or more in the region", "one in the region", "the whole orbit", "nothing else"};
        // "Nothing else" is mostly a one-reading table: a thirtieth of the tables, ~90 of them; the rest are common.
        int[] minimum = {200, 200, 200, 40};
        for (int r = 0; r < visits.length; r++) {
            assertTrue("arrangement: " + names[r] + " visited " + visits[r] + " times", visits[r] >= minimum[r]);
        }
    }

    /** The terminal must distinguish equal-total observations that imply different screen attenuation. */
    @Test
    @Pins("INV-SAT-43")
    @RedWitness(member = "TerminalReadout#placedReading", at = "reading.protonGyPerS().orElse(Double.NaN)",
            replacedBy = "0d", fails = "channels: the measured proton contribution", on = "2026-11-04")
    public void equalTotalsDoNotEraseTheMeasuredParticleChannels() {
        net.minecraft.nbt.NBTTagList incoming = new net.minecraft.nbt.NBTTagList();
        for (int i = 0; i < 4; i++) {
            NBTTagCompound sample = new NBTTagCompound();
            sample.setLong("tick", 10L + i);
            sample.setDouble("phase", i * 0.1d);
            if (i < 2) {
                sample.setDouble("protonRate", i == 0 ? 2d : 8d);
                sample.setDouble("electronRate", i == 0 ? 8d : 2d);
                sample.setDouble("rate", 999d);
            } else if (i == 3) {
                sample.setDouble("rate", 7d);
            }
            incoming.appendTag(sample);
        }
        NBTTagCompound instrumentRecord = new NBTTagCompound();
        instrumentRecord.setTag("readings", incoming);
        DoseReadings observations = new DoseReadings();
        observations.readFromNBT(instrumentRecord);
        TerminalReadout terminal = new TerminalReadout();
        terminal.take(5L, new FailureJournal(), observations, 0, 0, 0, 0,
                tick -> new Downlink.GroundPoint(0d, 0d), 256, null);
        List<TerminalReadout.Row> rows = terminal.rows();
        assertEquals("channels: all observations reached the terminal", 4, rows.size());
        for (int i = 0; i < 2; i++) {
            assertEquals("channels: the measured proton contribution", i == 0 ? 2d : 8d,
                    rows.get(i).protonGyPerS().getAsDouble(), 0d);
            assertEquals("channels: the measured electron contribution", i == 0 ? 8d : 2d,
                    rows.get(i).electronGyPerS().getAsDouble(), 0d);
            assertEquals("channels: the total is derived, not an independent cached answer", 10d,
                    rows.get(i).gyPerS().getAsDouble(), 0d);
            assertEquals("channels: the observation keeps its time", 10L + i, rows.get(i).tick);
        }
        assertFalse("channels: absent field is not a zero observation", rows.get(2).gyPerS().isPresent());
        assertEquals("channels: a total-only record keeps its total", 7d, rows.get(3).gyPerS().getAsDouble(), 0d);
        assertFalse("channels: a total alone does not imply a proton observation", rows.get(3).protonGyPerS().isPresent());
        assertFalse("channels: a total alone does not imply an electron observation", rows.get(3).electronGyPerS().isPresent());
        NBTTagCompound savedTerminal = new NBTTagCompound();
        terminal.writeToNBT(savedTerminal);
        TerminalReadout loadedTerminal = new TerminalReadout();
        loadedTerminal.readFromNBT(savedTerminal);
        for (int i = 0; i < 2; i++) {
            assertEquals("channels: the terminal format retains the proton observation", i == 0 ? 2d : 8d,
                    loadedTerminal.rows().get(i).protonGyPerS().getAsDouble(), 0d);
            assertEquals("channels: the terminal format retains the electron observation", i == 0 ? 8d : 2d,
                    loadedTerminal.rows().get(i).electronGyPerS().getAsDouble(), 0d);
        }
    }

    /**
     * Pins SEG-1: a contact folds into the aggregates the contacts before it built — the per-region fold
     * is the terminal's accumulation, not each contact's own — and the fold is exact whatever order the
     * readings arrived in, per region and over the orbit. Twelve readings over three regions, their
     * places interleaved in time (a region's readings are never contiguous), taken as one contact and as
     * two; the values are multiples of 2⁻²⁰ and every fold a sum of such multiples well inside a double's
     * mantissa, so the expected tally is the test's own arithmetic, not a tolerance. Regions, counted:
     * each region's readings held after one contact; the same after the split; the interleaving itself
     * (every region's readings non-contiguous in tick).
     */
    @Pins("SEG-1")
    @Regions(of = "SEG-1", value = {"one contact", "split over contacts", "regions interleaved in time"})
    @RedWitness(verdict = "contacts accumulate", member = "TerminalReadout#fold",
            at = "into.put(key, (tally == null ? HeldModel.Tally.EMPTY : tally).plus(row.gyPerS().getAsDouble()));",
            replacedBy = "into.put(key, HeldModel.Tally.EMPTY.plus(row.gyPerS().getAsDouble()));",
            fails = "SEG-1: one contact — count", on = "2026-12-21")
    @Test
    public void contactsAccumulateIntoTheSameAggregates() {
        long[] ticks = new long[12];
        double[] rates = new double[12];
        for (int i = 0; i < ticks.length; i++) {
            ticks[i] = 100L + 10L * i;
            rates[i] = (i + 1) / 1048576.0d;
        }
        // Reading i stands at place i % 3, so each region's readings alternate with the others' in time.
        TerminalReadout.GroundTrack track = tick -> placeOf((int) ((tick - 100L) / 10L) % 3);
        TerminalReadout oneContact = new TerminalReadout();
        oneContact.take(1L, journalOf(0L, new long[0][]), readingsOf(ticks, rates), 0, 0, 0, 0, track, 256, null);
        TerminalReadout twoContacts = new TerminalReadout();
        twoContacts.take(1L, journalOf(0L, new long[0][]),
                readingsOf(Arrays.copyOf(ticks, 6), Arrays.copyOf(rates, 6)), 0, 0, 0, 0, track, 256, null);
        twoContacts.take(1L, journalOf(0L, new long[0][]), readingsOf(ticks, rates), 0, 0, 0, 0, track, 256, null);

        int afterOne = 0, afterSplit = 0, interleaved = 0;
        for (int place = 0; place < 3; place++) {
            HeldModel.Region region = HeldModel.regionOf(placeOf(place));
            int n = 0;
            double sum = 0d;
            double squares = 0d;
            long firstTick = Long.MAX_VALUE;
            long lastTick = Long.MIN_VALUE;
            for (int i = place; i < ticks.length; i += 3) {
                n++;
                sum += rates[i];
                squares += rates[i] * rates[i];
                firstTick = Math.min(firstTick, ticks[i]);
                lastTick = Math.max(lastTick, ticks[i]);
            }
            // The interleaving is real: this region's readings span the whole sweep, not a stretch of it.
            if (lastTick - firstTick >= 6L * 10L) {
                interleaved++;
            }
            HeldModel.Tally fromOne = oneContact.aggregateOf(region, false, TerminalReadout.Mode.MEASUREMENT);
            HeldModel.Tally fromTwo = twoContacts.aggregateOf(region, false, TerminalReadout.Mode.MEASUREMENT);
            assertEquals("SEG-1: one contact — count, region " + place, n, fromOne.n);
            assertEquals("SEG-1: one contact — sum, region " + place, sum, fromOne.sum, 0d);
            assertEquals("SEG-1: one contact — squares, region " + place, squares, fromOne.sumSq, 0d);
            assertEquals("SEG-1: split over contacts — the second contact folds into the first's aggregate, region "
                    + place, fromOne.n, fromTwo.n);
            assertEquals("SEG-1: split over contacts — sum, region " + place, fromOne.sum, fromTwo.sum, 0d);
            assertEquals("SEG-1: split over contacts — squares, region " + place, fromOne.sumSq, fromTwo.sumSq, 0d);
            if (fromOne.n == n) {
                afterOne++;
            }
            if (fromTwo.n == fromOne.n && fromTwo.sum == fromOne.sum) {
                afterSplit++;
            }
        }
        double totalSum = 0d;
        for (double rate : rates) {
            totalSum += rate;
        }
        assertEquals("SEG-1: the orbit-wide fold — one contact", totalSum,
                oneContact.totalOf(false, TerminalReadout.Mode.MEASUREMENT).sum, 0d);
        assertEquals("SEG-1: the orbit-wide fold — split over contacts", totalSum,
                twoContacts.totalOf(false, TerminalReadout.Mode.MEASUREMENT).sum, 0d);
        assertTrue("the sweep must hold every region after one contact: " + afterOne, afterOne >= 3);
        assertTrue("the sweep must hold every region after the split: " + afterSplit, afterSplit >= 3);
        assertTrue("the sweep must interleave the regions in time: " + interleaved, interleaved >= 3);
    }

    /**
     * Pins SEG-2: a reading's mode is part of its aggregate's key — calibration and transfer readings
     * fold their own aggregates and are visible there — but only measurement readings enter an
     * expectation: a calibration reading is not expected, and a measurement reading is not expected from
     * calibration readings. No instrument states a mode other than measurement today, so the save format
     * — the schema every held row and aggregate round-trips through — is the seam a held calibration
     * reading reaches; the live fold's keying is SEG-1's and INV-SAT-42's, through measurement readings.
     */
    @Pins("SEG-2")
    @RedWitness(verdict = "a calibration reading is not expected", member = "TerminalReadout#expectationOf",
            at = "|| row.mode != Mode.MEASUREMENT", replacedBy = "",
            fails = "SEG-2: a calibration reading is not expected", on = "2026-12-21")
    @RedWitness(verdict = "a measurement reading is not expected from calibration readings",
            member = "TerminalReadout#readAggregates", at = "int key = tag.getInteger(\"region\") * modes + mode;",
            replacedBy = "int key = tag.getInteger(\"region\") * modes;",
            fails = "SEG-2: the calibration reading is visible in its own aggregate", on = "2026-12-21")
    @Test
    public void calibrationReadingsFoldTheirOwnAggregateAndNeverJudge() {
        HeldModel.Region region = HeldModel.regionOf(placeOf(0));
        // One measurement reading and one calibration reading at the same region, and one more
        // measurement reading the aggregates hold so the judged one has something to be expected from.
        double measured = 4d / 1048576.0d;
        double otherMeasured = 6d / 1048576.0d;
        double calibration = 8d / 1048576.0d;
        NBTTagCompound save = new NBTTagCompound();
        NBTTagList rows = new NBTTagList();
        rows.appendTag(rowOf(100L, TerminalReadout.Mode.MEASUREMENT, measured));
        rows.appendTag(rowOf(200L, TerminalReadout.Mode.CALIBRATION, calibration));
        save.setTag("rows", rows);
        save.setTag("aggregates", aggregatesOf(region,
                new Object[]{TerminalReadout.Mode.MEASUREMENT, 2, measured + otherMeasured,
                        measured * measured + otherMeasured * otherMeasured},
                new Object[]{TerminalReadout.Mode.CALIBRATION, 1, calibration, calibration * calibration}));
        TerminalReadout readout = new TerminalReadout();
        readout.readFromNBT(save);

        assertEquals("SEG-2: the calibration reading is visible in its own aggregate", 1,
                readout.aggregateOf(region, false, TerminalReadout.Mode.CALIBRATION).n);
        assertEquals("SEG-2: the calibration aggregate's sum", calibration,
                readout.aggregateOf(region, false, TerminalReadout.Mode.CALIBRATION).sum, 0d);
        assertEquals("SEG-2: the measurement aggregate keeps its own readings", 2,
                readout.aggregateOf(region, false, TerminalReadout.Mode.MEASUREMENT).n);

        TerminalReadout.Row judged = readout.rows().get(0);
        assertTrue("SEG-2: the judged row is the measurement reading",
                judged.mode == TerminalReadout.Mode.MEASUREMENT && judged.gyPerS().getAsDouble() == measured);
        Optional<HeldModel.Expectation> expected = readout.expectationOf(judged);
        assertTrue("SEG-2: a measurement reading is expected from the other measurement reading", expected.isPresent());
        assertEquals("SEG-2: the expectation is the other measurement reading alone, not the calibration reading",
                otherMeasured, expected.get().gyPerS, 0d);
        assertEquals("SEG-2: the basis is the region's own measurements", HeldModel.Basis.REGION, expected.get().basis);
        TerminalReadout.Row calibrationRow = readout.rows().get(1);
        assertFalse("SEG-2: a calibration reading is not expected", readout.expectationOf(calibrationRow).isPresent());
    }

    /** One saved row: a dose-rate reading of {@code rate} taken in {@code mode} at the tick given. */
    private static NBTTagCompound rowOf(long tick, TerminalReadout.Mode mode, double rate) {
        NBTTagCompound tag = new NBTTagCompound();
        tag.setLong("tick", tick);
        tag.setDouble("phase", 0d);
        tag.setByte("kind", (byte) TerminalReadout.Kind.DOSE_RATE.ordinal());
        tag.setByte("mode", (byte) mode.ordinal());
        tag.setInteger("count", 0);
        tag.setByte("slot", (byte) -1);
        tag.setDouble("rate", rate);
        tag.setDouble("north", placeOf(0).northRad);
        tag.setDouble("east", placeOf(0).eastRad);
        return tag;
    }

    /** Saved aggregate entries for {@code region}: each {mode, n, sum, squares} the caller states. */
    private static NBTTagList aggregatesOf(HeldModel.Region region, Object[]... entries) {
        NBTTagList list = new NBTTagList();
        for (Object[] entry : entries) {
            NBTTagCompound tag = new NBTTagCompound();
            tag.setInteger("region", region.index());
            tag.setByte("mode", (byte) ((TerminalReadout.Mode) entry[0]).ordinal());
            tag.setInteger("n", (Integer) entry[1]);
            tag.setDouble("sum", (Double) entry[2]);
            tag.setDouble("squares", (Double) entry[3]);
            list.appendTag(tag);
        }
        return list;
    }

    /**
     * Pins SEG-3: the terminal's save keeps both ways of holding — the tail's rows with their modes, the
     * aggregates, the orbit-wide folds, the dropped count and the last contact — exactly as they were;
     * and the series window's save drops the first probe's rows and aggregates, keeping the satellite's
     * own halves, so a saved window never carries another source's readings. The readout is taken live
     * (two contacts past a small tail, so rows were dropped); the probe's halves are loaded through the
     * save format, the only seam that writes them.
     */
    @Pins("SEG-3")
    @RedWitness(verdict = "the aggregates ride the save", member = "TerminalReadout#writeToNBT",
            at = "nbt.setTag(\"aggregates\", writeAggregates(satelliteAggregates));", replacedBy = "",
            fails = "SEG-3: the aggregates ride the save", on = "2026-12-21")
    @RedWitness(verdict = "the window keeps only the satellite's halves", member = "TerminalReadout#writeActiveToNBT",
            at = "nbt.removeTag(\"probeAggregates\");", replacedBy = "",
            fails = "SEG-3: the window's save drops the probe's aggregates", on = "2026-12-21")
    @Test
    public void theSaveKeepsBothHalvesAndTheWindowKeepsOnlyTheSatellites() {
        long[] ticks = {100L, 110L, 120L, 130L};
        double[] rates = {1d / 1048576.0d, 2d / 1048576.0d, 3d / 1048576.0d, 4d / 1048576.0d};
        TerminalReadout.GroundTrack track = tick -> placeOf((int) ((tick - 100L) / 10L) % 3);
        TerminalReadout live = new TerminalReadout();
        live.take(1L, journalOf(0L, new long[0][]),
                readingsOf(Arrays.copyOf(ticks, 2), Arrays.copyOf(rates, 2)), 0, 0, 0, 0, track, 3, null);
        live.take(1L, journalOf(0L, new long[0][]), readingsOf(ticks, rates), 7, 0, 0, 0, track, 3, null);

        NBTTagCompound saved = new NBTTagCompound();
        live.writeToNBT(saved);
        TerminalReadout loaded = new TerminalReadout();
        loaded.readFromNBT(saved);
        assertEquals("SEG-3: the tail's rows ride the save", 3, loaded.rows().size());
        assertEquals("SEG-3: the row past the tail is gone, the rest kept oldest first", 110L,
                loaded.rows().get(0).tick);
        assertEquals("SEG-3: the newest row is kept", 130L, loaded.rows().get(2).tick);
        assertEquals("SEG-3: the dropped count rides the save", 1L, loaded.droppedRows());
        for (int i = 0; i < loaded.rows().size(); i++) {
            assertEquals("SEG-3: a reading's mode rides the save", TerminalReadout.Mode.MEASUREMENT,
                    loaded.rows().get(i).mode);
        }
        HeldModel.Region region = HeldModel.regionOf(placeOf(1));
        HeldModel.Tally tally = live.aggregateOf(region, false, TerminalReadout.Mode.MEASUREMENT);
        assertEquals("SEG-3: the aggregates ride the save — count", tally.n,
                loaded.aggregateOf(region, false, TerminalReadout.Mode.MEASUREMENT).n);
        assertEquals("SEG-3: the aggregates ride the save — sum", tally.sum,
                loaded.aggregateOf(region, false, TerminalReadout.Mode.MEASUREMENT).sum, 0d);
        assertEquals("SEG-3: the orbit-wide fold rides the save", live.totalOf(false,
                TerminalReadout.Mode.MEASUREMENT).n, loaded.totalOf(false, TerminalReadout.Mode.MEASUREMENT).n);
        assertEquals("SEG-3: the last contact rides the save", 7, loaded.last().received);

        // The probe's halves, loaded through the same format: the window's save must drop them.
        NBTTagCompound withProbe = new NBTTagCompound();
        withProbe.setTag("rows", saved.getTagList("rows", 10));
        withProbe.setTag("aggregates", saved.getTagList("aggregates", 10));
        NBTTagList probeRows = new NBTTagList();
        probeRows.appendTag(rowOf(900L, TerminalReadout.Mode.MEASUREMENT, 5d / 1048576.0d));
        withProbe.setTag("probeRows", probeRows);
        withProbe.setTag("probeAggregates", aggregatesOf(region,
                new Object[]{TerminalReadout.Mode.MEASUREMENT, 1, 5d / 1048576.0d, 25d / 1048576.0d / 1048576.0d}));
        TerminalReadout bothSources = new TerminalReadout();
        bothSources.readFromNBT(withProbe);
        assertEquals("SEG-3: the loaded probe reading is held", 1,
                bothSources.aggregateOf(region, true, TerminalReadout.Mode.MEASUREMENT).n);
        NBTTagCompound window = new NBTTagCompound();
        bothSources.writeActiveToNBT(window);
        assertFalse("SEG-3: the window's save drops the probe's rows", window.hasKey("probeRows"));
        assertFalse("SEG-3: the window's save drops the probe's aggregates", window.hasKey("probeAggregates"));
        assertTrue("SEG-3: the window's save keeps the satellite's rows", window.hasKey("rows"));
        assertTrue("SEG-3: the window's save keeps the satellite's aggregates", window.hasKey("aggregates"));
        TerminalReadout windowReadout = new TerminalReadout();
        windowReadout.readFromNBT(window);
        assertEquals("SEG-3: a window loaded back holds no probe aggregates", 0,
                windowReadout.aggregateOf(region, true, TerminalReadout.Mode.MEASUREMENT).n);
        assertEquals("SEG-3: a window loaded back keeps the satellite's aggregates", tally.n,
                windowReadout.aggregateOf(region, false, TerminalReadout.Mode.MEASUREMENT).n);
    }


    /**
     * INV-SAT-51: within range an orbital differential payload records raw gradiometer readings per working segment
     * with finite residual, uncertainty, regressors and a RAW_READING record; an overrange reading records an entry
     * flagged overrange with no MeasurementRecord and latches the differential stream, while dose readings, segment
     * progress and part health continue unchanged with satelliteRadiationWear off; since(first) never mutates the stream.
     *
     * <p>What this does not see: item slot counting and config-derived rangeLimitS2 computation (pinned by
     * SatelliteOnItsOrbitGroupTest on orbit) and terminal row transport (pinned by SatelliteJointsTest).</p>
     */
    @Pins("INV-SAT-51")
    @RedWitness(member = "SatelliteAccrual#advance",
                verdict = "latch stops differential",
                note = "In SatelliteAccrual.advance, bypass the differential protective latch guard by replacing !state.differential.tripped() with (Boolean.TRUE).",
                fails = "overrange latch stops differential only",
                on = "2026-12-25")
    @RedWitness(member = "DifferentialReadings#record",
                verdict = "latch is set on overrange",
                note = "In DifferentialReadings.record, set this.tripped to false instead of true when an overrange entry is recorded.",
                fails = "overrange latch stops differential only",
                on = "2026-12-25")
    @RedWitness(member = "SatelliteAccrual#advance",
                verdict = "records in-range differential",
                note = "In SatelliteAccrual.advance, omit the RECORDED branch differential record call so an in-range interval appends no differential entry.",
                fails = "differential records raw valid readings within range",
                on = "2026-12-25")
    @Test
    public void differentialAccrualLatchesOnlyItsOwnStreamAndLeavesDoseAlone() {
        String failsRecord = "differential records raw valid readings within range";
        String failsLatch = "overrange latch stops differential only";
        SatelliteAccrual.Body body = w3DiffBody();
        long step = SatelliteAccrual.segmentTicks(body.orbit());
        long s1 = SatelliteAccrual.SEGMENTS_PER_PERIOD / 8L;
        long s2 = SatelliteAccrual.SEGMENTS_PER_PERIOD / 8L;
        double battery = 1.0e12d;
        double limitWide = 1.0e6d;
        double limitTiny = 1.0e-30d;
        java.util.List<SatelliteAccrual.Part> parts = java.util.Collections.singletonList(
                new SatelliteAccrual.Part(0, SatelliteAccrual.PartKind.ELECTRONICS, true, 0d, 0, 0d));
        SatelliteAccrual.Payload payload = new SatelliteAccrual.Payload(false, true, 0d,
                dev.stannismod.stellurgy.satellite.SatelliteDosimeter.DRAW_PER_TICK, true);
        SatelliteAccrual.Rules rules = new SatelliteAccrual.Rules(false, 1d);

        dev.stannismod.stellurgy.satellite.DifferentialReadings diff1 =
                new dev.stannismod.stellurgy.satellite.DifferentialReadings();
        SatelliteAccrual.State state1 = new SatelliteAccrual.State(0L, battery, battery, 0L, 0d,
                new FailureJournal(), new DoseReadings(), diff1, limitWide);
        SatelliteAccrual.advance(body, parts, payload, state1, rules, 101L, body.orbit().epochTick() + s1 * step);

        assertEquals(failsRecord, s1, diff1.recorded());
        assertEquals(failsRecord, s1, diff1.entries().size());
        assertEquals(failsRecord, s1, state1.segmentsDone());
        assertEquals(failsRecord, s1, state1.readings().recorded());
        assertTrue(failsRecord, !diff1.tripped());
        for (dev.stannismod.stellurgy.satellite.DifferentialReadings.Entry e : diff1.entries()) {
            assertTrue(failsRecord, !e.overrange);
            assertTrue(failsRecord, e.record != null);
            assertEquals(failsRecord, dev.stannismod.stellurgy.measurement.MeasurementRecord.Kind.RAW_READING,
                    e.record.kind());
            assertEquals(failsRecord, e.tick, e.record.observedTick());
            assertTrue(failsRecord, e.record.origin().equals("gradiometer"));
            assertTrue(failsRecord, e.control.equals("NOMINAL"));
            assertTrue(failsRecord, !Double.isNaN(e.residualS2) && !Double.isInfinite(e.residualS2));
            assertTrue(failsRecord, !Double.isNaN(e.uncertaintyS2) && !Double.isInfinite(e.uncertaintyS2));
            assertTrue(failsRecord, !Double.isNaN(e.xGS4PerM2) && !Double.isInfinite(e.xGS4PerM2));
            assertTrue(failsRecord, !Double.isNaN(e.xET2PerM2) && !Double.isInfinite(e.xET2PerM2));
            assertEquals(failsRecord, Double.doubleToLongBits(e.residualS2),
                    Double.doubleToLongBits(e.record.value()));
            assertEquals(failsRecord, Double.doubleToLongBits(limitWide),
                    Double.doubleToLongBits(e.rangeLimitS2));
        }
        java.util.List<dev.stannismod.stellurgy.satellite.DifferentialReadings.Entry> tail = diff1.since(2L);
        assertEquals(failsRecord, s1 - 2L, tail.size());
        assertEquals(failsRecord, diff1.entries().get(2).tick, tail.get(0).tick);
        assertEquals(failsRecord, s1, diff1.recorded());

        dev.stannismod.stellurgy.satellite.DifferentialReadings diff2 =
                new dev.stannismod.stellurgy.satellite.DifferentialReadings();
        SatelliteAccrual.State state2 = new SatelliteAccrual.State(0L, battery, battery, 0L, 0d,
                new FailureJournal(), new DoseReadings(), diff2, limitTiny);
        SatelliteAccrual.advance(body, parts, payload, state2, rules, 202L, body.orbit().epochTick() + step);
        long afterOne = diff2.recorded();
        boolean trippedAfterOne = diff2.tripped();

        long s2Before = state2.segmentsDone();
        long nowAfterWindow = body.orbit().epochTick() + (s2Before + s2) * step;
        SatelliteAccrual.advance(body, parts, payload, state2, rules, 202L, nowAfterWindow);

        assertEquals(failsLatch, 1L, afterOne);
        assertEquals(failsLatch, 1L, diff2.recorded());
        assertTrue(failsLatch, trippedAfterOne && diff2.tripped());
        assertEquals(failsLatch, 1L + s2, state2.segmentsDone());
        assertEquals(failsLatch, 1L + s2, state2.readings().recorded());
        assertEquals(failsLatch, 1L, diff2.entries().size());
        dev.stannismod.stellurgy.satellite.DifferentialReadings.Entry over = diff2.entries().get(0);
        assertTrue(failsLatch, over.overrange);
        assertTrue(failsLatch, over.record == null);
        assertTrue(failsLatch, Math.abs(over.residualS2) > over.rangeLimitS2);
        assertTrue(failsLatch, !Double.isNaN(over.residualS2) && !Double.isInfinite(over.residualS2));
        assertTrue(failsLatch, !Double.isNaN(over.xGS4PerM2) && !Double.isInfinite(over.xGS4PerM2));
        assertTrue(failsLatch, !Double.isNaN(over.xET2PerM2) && !Double.isInfinite(over.xET2PerM2));
        assertEquals(failsLatch, Double.doubleToLongBits(limitTiny), Double.doubleToLongBits(over.rangeLimitS2));
        long partFailedCount = 0L;
        for (FailureJournal.Entry fe : state2.journal().entries()) {
            if (fe.kind == FailureJournal.Kind.PART_FAILED) {
                partFailedCount++;
            }
        }
        assertEquals(failsLatch, 0L, partFailedCount);
    }

    /**
     * INV-SAT-51: clearProtectiveLatch clears only the protective latch. Pre-latch and overrange entries and their
     * values stay retained in order, and once range admits the residual again on a fresh State sharing the stream,
     * differential accrual resumes from the exact cursor without re-reading or losing retained entries.
     *
     * <p>What this does not see: physical slot swap calling clearProtectiveLatch (pinned by the client servicing
     * mechanics method on OrbitalPartsInventory.store) and NBT round trip of entries (pinned by ProbeLawsTest).</p>
     */
    @Pins("INV-SAT-51")
    @RedWitness(member = "DifferentialReadings#clearProtectiveLatch",
                note = "In DifferentialReadings.clearProtectiveLatch, set tripped to true instead of clearing it to false.",
                fails = "servicing clears latch only and differential resumes",
                on = "2026-12-25")
    @Test
    public void aLatchedDifferentialStreamResumesAfterResetWithoutLosingEntries() {
        String failsResume = "servicing clears latch only and differential resumes";
        SatelliteAccrual.Body body = w3DiffBody();
        long step = SatelliteAccrual.segmentTicks(body.orbit());
        long sLatch = 3L;
        long sResume = 6L;
        double battery = 1.0e12d;
        double limitTiny = 1.0e-30d;
        double limitWide = 1.0e6d;
        java.util.List<SatelliteAccrual.Part> parts = java.util.Collections.singletonList(
                new SatelliteAccrual.Part(0, SatelliteAccrual.PartKind.ELECTRONICS, true, 0d, 0, 0d));
        SatelliteAccrual.Payload payload = new SatelliteAccrual.Payload(false, true, 0d,
                dev.stannismod.stellurgy.satellite.SatelliteDosimeter.DRAW_PER_TICK, true);
        SatelliteAccrual.Rules rules = new SatelliteAccrual.Rules(false, 1d);

        dev.stannismod.stellurgy.satellite.DifferentialReadings diff =
                new dev.stannismod.stellurgy.satellite.DifferentialReadings();
        SatelliteAccrual.State state1 = new SatelliteAccrual.State(0L, battery, battery, 0L, 0d,
                new FailureJournal(), new DoseReadings(), diff, limitTiny);
        SatelliteAccrual.advance(body, parts, payload, state1, rules, 303L, body.orbit().epochTick() + sLatch * step);

        assertTrue(failsResume, diff.tripped());
        assertEquals(failsResume, 1L, diff.recorded());
        assertEquals(failsResume, sLatch, state1.readings().recorded());

        java.util.List<String> beforeTuples = new java.util.ArrayList<>();
        for (dev.stannismod.stellurgy.satellite.DifferentialReadings.Entry e : diff.entries()) {
            beforeTuples.add(e.tick + "|" + e.phaseRad + "|" + e.overrange + "|"
                    + Double.doubleToLongBits(e.residualS2) + "|" + Double.doubleToLongBits(e.rangeLimitS2)
                    + "|" + e.control);
        }
        long recBefore = diff.recorded();
        long segBeforeResume = state1.segmentsDone();

        diff.clearProtectiveLatch();
        assertTrue(failsResume, !diff.tripped());

        SatelliteAccrual.State state2 = new SatelliteAccrual.State(segBeforeResume, state1.energy(), battery,
                state1.data(), state1.collectionCarry(), state1.journal(), state1.readings(), diff, limitWide);
        long nowResume = body.orbit().epochTick() + (segBeforeResume + sResume) * step;
        SatelliteAccrual.advance(body, parts, payload, state2, rules, 303L, nowResume);

        assertEquals(failsResume, recBefore + sResume, diff.recorded());
        assertEquals(failsResume, 0L, diff.dropped());
        assertEquals(failsResume, segBeforeResume + sResume, state2.segmentsDone());
        assertEquals(failsResume, segBeforeResume + sResume, state2.readings().recorded());
        java.util.List<String> afterTuples = new java.util.ArrayList<>();
        for (dev.stannismod.stellurgy.satellite.DifferentialReadings.Entry e : diff.entries()) {
            afterTuples.add(e.tick + "|" + e.phaseRad + "|" + e.overrange + "|"
                    + Double.doubleToLongBits(e.residualS2) + "|" + Double.doubleToLongBits(e.rangeLimitS2)
                    + "|" + e.control);
        }
        assertEquals(failsResume, beforeTuples.size() + sResume, afterTuples.size());
        assertEquals(failsResume, beforeTuples, afterTuples.subList(0, beforeTuples.size()));
        assertTrue(failsResume, diff.entries().get(0).overrange);
        for (int i = beforeTuples.size(); i < diff.entries().size(); i++) {
            dev.stannismod.stellurgy.satellite.DifferentialReadings.Entry e = diff.entries().get(i);
            assertTrue(failsResume, !e.overrange);
            assertTrue(failsResume, e.record != null);
        }
    }

    /**
     * SEG-6: a differential row's valueText formats its own residual in scientific notation followed by the
     * gradient unit s^-2 (never Gy/s, never the range limit and never a bare unformatted number).
     *
     * <p>What this does not see: ModuleSatelliteReadout.valueOf branch selection and trimStringToWidth on screen
     * (the client wire-copy and recorder methods cover transport, and drawn text needs the draw observation option).</p>
     */
    @Pins("SEG-6")
    @RedWitness(member = "TerminalReadout.Row#valueText",
                note = "In TerminalReadout.Row.valueText, format only %.2e without appending the s^-2 unit.",
                fails = "diff row value carries residual and s^-2 unit",
                on = "2026-12-25")
    @Test
    public void aDifferentialRowFormatsItsResidualWithUnits() {
        String failsText = "diff row value carries residual and s^-2 unit";
        SatelliteAccrual.Body body = w3DiffBody();
        long step = SatelliteAccrual.segmentTicks(body.orbit());
        long k = SatelliteAccrual.SEGMENTS_PER_PERIOD / 16L;
        double battery = 1.0e12d;
        double limit = 1.0e6d;
        dev.stannismod.stellurgy.satellite.DifferentialReadings diff =
                new dev.stannismod.stellurgy.satellite.DifferentialReadings();
        SatelliteAccrual.State state = new SatelliteAccrual.State(0L, battery, battery, 0L, 0d,
                new FailureJournal(), new DoseReadings(), diff, limit);
        java.util.List<SatelliteAccrual.Part> parts = java.util.Collections.singletonList(
                new SatelliteAccrual.Part(0, SatelliteAccrual.PartKind.ELECTRONICS, true, 0d, 0, 0d));
        SatelliteAccrual.Payload payload = new SatelliteAccrual.Payload(false, true, 0d,
                dev.stannismod.stellurgy.satellite.SatelliteDosimeter.DRAW_PER_TICK, true);
        SatelliteAccrual.Rules rules = new SatelliteAccrual.Rules(false, 1d);
        SatelliteAccrual.advance(body, parts, payload, state, rules, 601L, body.orbit().epochTick() + k * step);

        TerminalReadout readout = new TerminalReadout();
        TerminalReadout.GroundTrack track =
                tick -> new dev.stannismod.stellurgy.satellite.Downlink.GroundPoint(0d, 0d);
        int tailCapacity = (int) (k * 4L) + 8;
        readout.take(601L, new FailureJournal(), null, 0, 0, 0, 0, track, tailCapacity, diff);

        TerminalReadout.Row chosen = null;
        for (TerminalReadout.Row candidate : readout.rows()) {
            if (candidate.kind == TerminalReadout.Kind.DIFFERENTIAL && chosen == null) {
                chosen = candidate;
            }
        }
        assertTrue(failsText, chosen != null);
        assertTrue(failsText, chosen.residualS2().isPresent());
        double r = chosen.residualS2().getAsDouble();
        double lim = chosen.rangeLimitS2().orElse(Double.NaN);
        String expected = String.format(java.util.Locale.ROOT, "%.2e", r) + " "
                + dev.stannismod.stellurgy.environment.ComparatorModel.UNIT_GRADIENT_S2;
        String text = chosen.valueText();
        assertEquals(failsText, expected, text);
        assertTrue(failsText, text.endsWith(dev.stannismod.stellurgy.environment.ComparatorModel.UNIT_GRADIENT_S2));
        assertTrue(failsText, !text.contains("Gy/s"));
        assertTrue(failsText, r != lim);
    }

   /**
    * LEO body for differential tests: 6.771e6 m, 51.6 deg orbit with BOTH central gravity (so tidalTensor samples
    * at pMinus, pAt, pPlus are present per ComparatorModel.java:252) and Earth's magnetic dipole present.
    * Choosing both gravity and dipole makes yPhi non-zero along the radial axis at every segment.
    */
   private static SatelliteAccrual.Body w3DiffBody() {
       SatelliteOrbit orbit = orbitAt(LOW_ORBIT_RADIUS_M, 51.6d);
       dev.stannismod.stellurgy.environment.GravityFamily gravity =
               dev.stannismod.stellurgy.environment.GravityFamily.of(SatelliteOrbit.EARTH_MU_M3_S2,
                       java.util.Collections.<dev.stannismod.stellurgy.environment.GravityCompanion>emptyList());
       PlanetEnvironment field = PlanetEnvironment.of(
               MagnetosphereDerivation.derive(1d, 1d, ROTATION_TICKS, false, true, 1d, FIELD_SEED),
               Optional.of(gravity), Optional.empty(), ROTATION_TICKS, 0d);
       return about(orbit, field);
   }
}
