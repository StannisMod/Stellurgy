package dev.stannismod.stellurgy.test.unit;

import dev.stannismod.stellurgy.api.dimension.solar.StellarBody;
import dev.stannismod.stellurgy.dimension.DimensionProperties;
import dev.stannismod.stellurgy.environment.BodyRotation;
import dev.stannismod.stellurgy.environment.CompanionPosition;
import dev.stannismod.stellurgy.environment.GravityCompanion;
import dev.stannismod.stellurgy.environment.GravityFamily;
import dev.stannismod.stellurgy.environment.LocalEnvironment;
import dev.stannismod.stellurgy.environment.LocalGravity;
import dev.stannismod.stellurgy.environment.LocalMagnetotail;
import dev.stannismod.stellurgy.environment.MagnetosphereDerivation;
import dev.stannismod.stellurgy.environment.Magnetotail;
import dev.stannismod.stellurgy.environment.MagnetotailDerivation;
import dev.stannismod.stellurgy.environment.MagnetotailPredicate;
import dev.stannismod.stellurgy.environment.PlanetEnvironment;
import dev.stannismod.stellurgy.environment.PlanetaryDipole;
import dev.stannismod.stellurgy.environment.SaddlePredicate;
import dev.stannismod.stellurgy.environment.SolarDay;
import dev.stannismod.stellurgy.environment.TailEventModel;
import dev.stannismod.stellurgy.environment.Trajectory;
import dev.stannismod.stellurgy.environment.TwoBodySaddle;
import dev.stannismod.stellurgy.api.satellite.SatelliteOrbit;
import dev.stannismod.stellurgy.satellite.SatelliteLife;
import dev.stannismod.stellurgy.space.AbsolutePos;
import dev.stannismod.stellurgy.space.BlockDelta;
import dev.stannismod.stellurgy.space.GalacticCoord;
import dev.stannismod.stellurgy.test.MinecraftBootstrap;
import dev.stannismod.stellurgy.test.contract.Pins;
import dev.stannismod.stellurgy.test.contract.RedWitness;
import dev.stannismod.stellurgy.test.contract.Regions;
import dev.stannismod.stellurgy.universe.BodyEphemeris;
import dev.stannismod.stellurgy.universe.ClusteredGalaxyGenerator;
import dev.stannismod.stellurgy.universe.GalaxyGenConfig;
import dev.stannismod.stellurgy.universe.ReportOnce;
import dev.stannismod.stellurgy.universe.SystemBody;
import dev.stannismod.stellurgy.universe.SystemBodyKind;
import dev.stannismod.stellurgy.universe.UniverseRegistry;
import dev.stannismod.stellurgy.util.AstronomicalBodyHelper;
import org.joml.Matrix3dc;
import org.joml.Vector3d;
import org.joml.Vector3dc;
import org.junit.Test;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.TreeMap;

import static dev.stannismod.stellurgy.test.ArrangementFailure.requireArranged;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;
import static org.junit.Assert.fail;

/**
 * The laws of the environment query (`environment`): INV-ENV-01..08, and of a body's turn and day:
 * MECH-ENV-06..07, its gravity family and saddle MECH-ENV-08..09, its magnetotail MECH-ENV-10..11
 * and its stochastic tail events BODY-20..22, and the chain its wiring names MECH-ENV-12.
 *
 * <p>Where the law is about the sample's own arithmetic, every body is built by this test from
 * physical inputs it states — Earth's real eccentric dipole where the law is about Earth, bodies
 * derived through {@link MagnetosphereDerivation} where it is about derivation, and the DE440
 * Earth–Moon pair where it is about the saddle. Orbits are circular, positioned by the test's own
 * Kepler arithmetic. Where it is about the WIRING (MECH-ENV-12), the bodies are production's own,
 * through the generator and registry the game binds.</p>
 */
public class PlanetEnvironmentLawsTest {

    /** Earth's gravitational parameter, m³/s² — an input of the experiment. */
    private static final double EARTH_GM = 3.986e14d;
    /** Earth's mean radius, m. */
    private static final double EARTH_RADIUS_M = 6.371e6d;
    /** Seconds per tick, one game day standing for one Earth day — MECH-ENV-04's convention. */
    private static final double SECONDS_PER_TICK = 3.6d;
    /** One game day, ticks — the length of a day-long hold. */
    private static final long DAY_TICKS = 24_000L;
    /** Gy/day per Gy/s. */
    private static final double DAY_SECONDS = 86_400d;
    /** One krad(Si) per year, in Gy/day: 10 Gy over 365.25 days. */
    private static final double KRAD_PER_YEAR_IN_GY_PER_DAY = 10d / 365.25d;

    /**
     * Earth's eccentric dipole, 2020 — the inputs INV-ENV-05 states: the moment points to the geomagnetic
     * SOUTH pole, the centre sits 570 km toward 22°N 141°E; absorbing atmosphere 100 km; solar wind 2 nPa.
     */
    private static PlanetEnvironment earth() {
        return PlanetEnvironment.of(Optional.of(PlanetaryDipole.of(7.72e22d, direction(-80.7d, 107.3d),
                direction(22d, 141d).mul(570e3d), EARTH_RADIUS_M, 100e3d, 2e-9d)),
                Optional.empty(), Optional.empty(), DAY_TICKS, 0d);
    }

    private static Vector3d direction(double latDeg, double lonDeg) {
        double lat = Math.toRadians(latDeg);
        double lon = Math.toRadians(lonDeg);
        return new Vector3d(Math.cos(lat) * Math.cos(lon), Math.cos(lat) * Math.sin(lon), Math.sin(lat));
    }

    /** A circular orbit of radius {@code radiusM} and inclination {@code inclinationDeg} about a body of {@code gm}. */
    private static Trajectory circular(double radiusM, double inclinationDeg, double gm) {
        double inclination = Math.toRadians(inclinationDeg);
        long period = Math.round(2d * Math.PI * Math.sqrt(radiusM * radiusM * radiusM / gm) / SECONDS_PER_TICK);
        return new Trajectory() {
            @Override
            public Vector3dc positionAt(long tick) {
                double u = 2d * Math.PI * tick / period;
                return new Vector3d(Math.cos(u), Math.sin(u) * Math.cos(inclination),
                        Math.sin(u) * Math.sin(inclination)).mul(radiusM);
            }

            @Override
            public long periodTicks() {
                return period;
            }
        };
    }

    private static double rate(PlanetEnvironment env, Vector3dc at, long tick) {
        LocalEnvironment here = env.sample(at, tick);
        if (!here.trappedDoseRate().isPresent()) {
            fail("a field-bearing body reported no trapped dose at " + at);
        }
        return here.trappedDoseRate().getAsDouble();
    }

    /** Mean dose rate along {@code path} over {@code days}, Gy/day. */
    private static double meanGyPerDay(PlanetEnvironment env, Trajectory path, long days) {
        long span = days * DAY_TICKS;
        return env.accruedDose(path, 0L, span) / (span * SECONDS_PER_TICK) * DAY_SECONDS;
    }

    /**
     * The tick-by-tick body-fixed position of the highest dose rate along {@code path} over a day, and the
     * ratio of that rate to the median: {@code [x, y, z, ratio]}.
     */
    private static double[] peakOverADay(PlanetEnvironment env, Trajectory path) {
        double[] rates = new double[(int) DAY_TICKS];
        double best = -1d;
        Vector3d where = new Vector3d();
        for (int t = 0; t < DAY_TICKS; t++) {
            Vector3dc p = path.positionAt(t);
            rates[t] = rate(env, p, t);
            if (rates[t] > best) {
                best = rates[t];
                // Body-fixed: undo the body's turn, which is clockwise (MECH-ENV-06) — its angle is −2πt/day.
                where.set(p).rotateZ(2d * Math.PI * t / DAY_TICKS);
            }
        }
        java.util.Arrays.sort(rates);
        double median = rates[rates.length / 2];
        return new double[]{where.x, where.y, where.z, median > 0d ? best / median : Double.POSITIVE_INFINITY};
    }

    /**
     * INV-ENV-01: along a 400 km, 51.6° orbit about Earth's eccentric dipole the dose rate spans at least
     * two orders of magnitude over a day, and its peak lies on the side of the body away from the dipole's
     * offset (offset toward 22°N 141°E; the peak's body-fixed direction must point against it).
     *
     * <p>Fails if production stops measuring a point's field shell from the dipole's own, offset centre —
     * the term that puts the high-dose segment on the weak-field side.</p>
     */
    @Pins("INV-ENV-01")
    @RedWitness(member = "PlanetaryDipole#trappedDoseRate", at = "new Vector3d(bodyFixed).sub(offset)",
            replacedBy = "new Vector3d(bodyFixed).add(offset)", fails = "INV-ENV-01", on = "2026-10-20")
    @Test
    public void aLowOrbitHasItsHighDoseSegmentOnTheWeakFieldSide() {
        double[] peak = peakOverADay(earth(), circular(EARTH_RADIUS_M + 400e3d, 51.6d, EARTH_GM));

        assertTrue("INV-ENV-01: the dose rate along one low orbit spans orders of magnitude; peak/median = "
                + peak[3], peak[3] >= 100d);
        double side = new Vector3d(peak[0], peak[1], peak[2]).normalize().dot(direction(22d, 141d));
        assertTrue("INV-ENV-01: the high-dose segment lies away from the dipole's offset; cos = " + side,
                side < 0d);
    }

    /**
     * INV-ENV-02: equal derivation inputs give equal samples everywhere, and seeds that differ put the
     * high-dose segment of the same low orbit in different places — for a rocky body and for a giant.
     */
    @Pins("INV-ENV-02")
    @Regions(of = "INV-ENV-02", value = {"rocky", "giant"})
    @RedWitness(verdict = "different seeds", member = "MagnetosphereDerivation#derive",
            at = "new SplittableRandom(seed)", replacedBy = "new SplittableRandom(0L)",
            fails = "INV-ENV-02: different seeds", on = "2026-10-20")
    @RedWitness(verdict = "equal seeds", member = "MagnetosphereDerivation#derive",
            at = "new SplittableRandom(seed)", replacedBy = "new SplittableRandom()",
            fails = "INV-ENV-02: equal seeds", on = "2026-10-20")
    @Test
    public void aSeedDecidesWhereAndTheSameSeedDecidesTheSame() {
        int rocky = 0;
        int giant = 0;
        // Rocky: Earth's bulk, spin and distance. Giant: Jupiter's (318 M, 11.2 R, a 0.41-day turn, 5.2 AU).
        for (boolean isGiant : new boolean[]{false, true}) {
            double mass = isGiant ? 318d : 1d;
            double radius = isGiant ? 11.2d : 1d;
            long spin = isGiant ? Math.round(0.41d * DAY_TICKS) : DAY_TICKS;
            double au = isGiant ? 5.2d : 1d;
            double radiusM = radius * EARTH_RADIUS_M;
            Trajectory low = circular(radiusM * 1.15d, 51.6d, EARTH_GM * mass);

            Vector3d previous = null;
            for (long seed = 1L; seed <= SEEDS_PER_KIND; seed++) {
                PlanetEnvironment a = PlanetEnvironment.of(
                        MagnetosphereDerivation.derive(mass, radius, spin, isGiant, true, au, seed),
                        Optional.empty(), Optional.empty(), spin, 0d);
                PlanetEnvironment b = PlanetEnvironment.of(
                        MagnetosphereDerivation.derive(mass, radius, spin, isGiant, true, au, seed),
                        Optional.empty(), Optional.empty(), spin, 0d);
                for (int t = 0; t < DAY_TICKS; t += 600) {
                    Vector3dc p = low.positionAt(t);
                    assertEquals("INV-ENV-02: equal seeds give equal samples (seed " + seed + ", tick " + t + ")",
                            rate(a, p, t), rate(b, p, t), 0d);
                }
                double[] peak = peakOverADay(a, low);
                Vector3d at = new Vector3d(peak[0], peak[1], peak[2]).normalize();
                if (previous != null) {
                    assertTrue("INV-ENV-02: different seeds put the high-dose segment in different places "
                            + "(seed " + seed + ", giant " + isGiant + ")", at.angle(previous) > Math.toRadians(5d));
                }
                previous = at;
                if (isGiant) {
                    giant++;
                } else {
                    rocky++;
                }
            }
        }
        assertTrue("arrangement: both regions visited (rocky " + rocky + ", giant " + giant + ")",
                rocky >= SEEDS_PER_KIND && giant >= SEEDS_PER_KIND);
    }

    /**
     * Seeds swept per kind. Two consecutive seeds' offsets land within 5° of each other with probability
     * (1 − cos 5°)/2 ≈ 0.002 when drawn uniformly, so over seven comparisons a correct derivation goes red
     * by chance about once in seventy runs of a DIFFERENT seed set — and the set is fixed, so never here.
     */
    private static final int SEEDS_PER_KIND = 8;

    /**
     * INV-ENV-03: a body whose stand-off is under one body radius reports its field and a trapped dose of
     * zero everywhere. The test's oracle is the Chapman–Ferraro stand-off of the dipole it builds: a moment
     * of 1e18 A·m² on a 6000 km body under 2 nPa of wind stands off at 0.23 radii. Liveness twin: Earth's
     * dipole at the same points traps something.
     */
    @Pins("INV-ENV-03")
    @RedWitness(member = "PlanetaryDipole#of",
            at = "Math.pow(2d * surfaceField * surfaceField / (MU0 * windPressurePa), 1d / 6d)",
            replacedBy = "8d", fails = "INV-ENV-03", on = "2026-10-20")
    @Test
    public void noMagnetosphereAboveTheSurfaceTrapsNothing() {
        double radiusM = 6.0e6d;
        PlanetEnvironment weak = PlanetEnvironment.of(Optional.of(PlanetaryDipole.of(1e18d,
                new Vector3d(0d, 0d, 1d), new Vector3d(), radiusM, 0d, 2e-9d)),
                Optional.empty(), Optional.empty(), DAY_TICKS, 0d);
        PlanetEnvironment strong = earth();
        double strongest = 0d;
        for (double altitude = 200e3d; altitude <= 20_000e3d; altitude *= 1.5d) {
            for (int lat = -60; lat <= 60; lat += 15) {
                for (int lon = 0; lon < 360; lon += 30) {
                    Vector3d p = direction(lat, lon).mul(radiusM + altitude);
                    LocalEnvironment here = weak.sample(p, 0L);
                    assertTrue("INV-ENV-03: a body without a magnetosphere still reports its field at " + p,
                            here.magneticField().isPresent() && here.magneticField().get().length() > 0d);
                    assertEquals("INV-ENV-03: no magnetosphere above the surface, no trapped dose at " + p,
                            0d, rate(weak, p, 0L), 0d);
                    strongest = Math.max(strongest, rate(strong, direction(lat, lon).mul(EARTH_RADIUS_M + altitude), 0L));
                }
            }
        }
        assertTrue("INV-ENV-03 liveness: Earth's magnetosphere traps something at the same points",
                strongest > 0d);
    }

    /**
     * INV-ENV-06: a rocky body keeps a dynamo only with a large metallic core, read from its bulk density,
     * and a giant always does. The bodies are the measured ones the clause names, by their real mass and
     * radius in Earth units: Mars (0.107, 0.532) and the Moon (0.0123, 0.273) derive no field and report
     * nothing; Mercury (0.055, 0.383), Earth and Saturn (95.2, 9.45 — the least dense planet) keep one.
     */
    @Pins("INV-ENV-06")
    @RedWitness(verdict = "rocky", member = "MagnetosphereDerivation#derive",
            at = "density < DYNAMO_DENSITY_G_CM3", replacedBy = "density < 0d",
            fails = "INV-ENV-06: a rocky body whose core is too small", on = "2026-10-21")
    @RedWitness(verdict = "giant", member = "MagnetosphereDerivation#derive",
            at = "!giant && density", replacedBy = "density",
            fails = "INV-ENV-06: a body that keeps a dynamo", on = "2026-10-21")
    @Test
    public void onlyACoreLargeEnoughKeepsADynamo() {
        Vector3d above = new Vector3d(1.3d, 0d, 0.2d);
        for (double[] dead : new double[][]{{0.107d, 0.532d}, {0.0123d, 0.273d}}) {
            Optional<PlanetaryDipole> dipole = MagnetosphereDerivation.derive(dead[0], dead[1], DAY_TICKS, false,
                    false, 1d, 7L);
            assertTrue("INV-ENV-06: a rocky body whose core is too small keeps no dynamo (" + dead[0] + " M, "
                    + dead[1] + " R)", !dipole.isPresent());
            PlanetEnvironment env = PlanetEnvironment.of(dipole, Optional.empty(), Optional.empty(),
                    DAY_TICKS, 0d);
            LocalEnvironment here = env.sample(new Vector3d(above).mul(dead[1] * EARTH_RADIUS_M), 0L);
            assertTrue("INV-ENV-06: a body without a field reports neither a field nor a trapped dose",
                    !here.magneticField().isPresent() && !here.trappedDoseRate().isPresent());
            assertEquals("INV-ENV-06: nothing is accrued about a body without a field", 0d,
                    env.accruedDose(circular(dead[1] * EARTH_RADIUS_M * 1.3d, 30d, EARTH_GM * dead[0]),
                            0L, DAY_TICKS), 0d);
        }
        for (double[] live : new double[][]{{0.055d, 0.383d, 0d}, {1d, 1d, 0d}, {95.2d, 9.45d, 1d}}) {
            assertTrue("INV-ENV-06: a body that keeps a dynamo derives a field (" + live[0] + " M, " + live[1]
                    + " R)", MagnetosphereDerivation.derive(live[0], live[1], DAY_TICKS, live[2] > 0d, true, 1d,
                    7L).isPresent());
        }
    }

    /**
     * INV-ENV-04: over a day the accrued dose along a low orbit agrees with the dose integrated tick by
     * tick from the sample within 5 % — a fifth of INV-ENV-05's own tolerance, so integration error never
     * decides a calibration verdict — and so does any split of the day into two consecutive intervals.
     */
    @Pins("INV-ENV-04")
    @RedWitness(member = "PlanetEnvironment#accruedDose", at = "* span * AstronomicalBodyHelper.SECONDS_PER_TICK",
            replacedBy = "* span", fails = "INV-ENV-04", on = "2026-10-21")
    @Test
    public void accrualAgreesWithTheSample() {
        PlanetEnvironment env = earth();
        Trajectory low = circular(EARTH_RADIUS_M + 400e3d, 51.6d, EARTH_GM);
        double reference = 0d;
        for (long t = 0L; t < DAY_TICKS; t++) {
            reference += rate(env, low.positionAt(t), t) * SECONDS_PER_TICK;
        }
        assertTrue("arrangement: the day's dose is not zero", reference > 0d);

        double whole = env.accruedDose(low, 0L, DAY_TICKS);
        assertEquals("INV-ENV-04: accrued over a day agrees with the sample", 1d, whole / reference, 0.05d);
        for (long split : new long[]{1L, 777L, 12_345L, DAY_TICKS - 1L}) {
            double parts = env.accruedDose(low, 0L, split) + env.accruedDose(low, split, DAY_TICKS);
            assertEquals("INV-ENV-04: a day split at tick " + split + " accrues what the day does",
                    1d, parts / reference, 0.05d);
        }
    }

    /**
     * INV-ENV-05, the anchor: a 400 km, 51.6° orbit about Earth averages R3DE's 426 µGy/day within a quarter
     * (Dachev et al. 2012, behind under 0.4 g/cm²). Thirty days average over the beat of orbit and spin.
     */
    @Pins("INV-ENV-05")
    @RedWitness(member = "RadiationBelts#LOSS_CONE_EXPONENT", at = "3.7d", replacedBy = "0.5d",
            fails = "INV-ENV-05", on = "2026-10-20")
    @Test
    public void theLowOrbitReproducesItsMeasuredDose() {
        double perDay = meanGyPerDay(earth(), circular(EARTH_RADIUS_M + 400e3d, 51.6d, EARTH_GM), 30L);
        assertEquals("INV-ENV-05: the 400 km, 51.6° orbit averages 426 µGy/day; got " + perDay * 1e6,
                1d, perDay / 426e-6d, 0.25d);
    }

    /** INV-ENV-05, unfitted: geostationary orbit lands in the published 5–10 krad(Si)/yr. */
    @Pins("INV-ENV-05")
    @RedWitness(member = "RadiationBelts#OUTER_PEAK_GY_PER_S", at = "1.62d", replacedBy = "16.2d",
            fails = "INV-ENV-05", on = "2026-10-20")
    @Test
    public void geostationaryOrbitLandsInItsPublishedRange() {
        double perDay = meanGyPerDay(earth(), circular(EARTH_RADIUS_M + 35_786e3d, 0d, EARTH_GM), 30L);
        double kradPerYear = perDay / KRAD_PER_YEAR_IN_GY_PER_DAY;
        assertTrue("INV-ENV-05: geostationary orbit takes 5-10 krad/yr; got " + kradPerYear,
                kradPerYear >= 5d && kradPerYear <= 10d);
    }

    /** INV-ENV-05, unfitted: the 20 200 km, 55° navigation orbit lands in the published 20–50 krad(Si)/yr. */
    @Pins("INV-ENV-05")
    @RedWitness(member = "RadiationBelts#OUTER_PEAK_L", at = "4.5d", replacedBy = "3.0d",
            fails = "INV-ENV-05", on = "2026-10-20")
    @Test
    public void theNavigationOrbitLandsInItsPublishedRange() {
        double perDay = meanGyPerDay(earth(), circular(EARTH_RADIUS_M + 20_200e3d, 55d, EARTH_GM), 30L);
        double kradPerYear = perDay / KRAD_PER_YEAR_IN_GY_PER_DAY;
        assertTrue("INV-ENV-05: the navigation orbit takes 20-50 krad/yr; got " + kradPerYear,
                kradPerYear >= 20d && kradPerYear <= 50d);
    }

    /**
     * MECH-ENV-06: a body turns the way its orbit runs in the body frame. A prograde orbit is taken from the
     * production ephemeris and carried into the body frame by the stated axes (x stays x, the cell's Z is −y);
     * over a quarter of the turn, meridian 0 moves the same way round as that orbit, a negative period the
     * other way, and an infinite one not at all.
     */
    @Pins("MECH-ENV-06")
    @RedWitness(member = "BodyRotation#angleAt", at = "return phaseRad - Math.signum(siderealTicks) * 2d * Math.PI * turn;",
            replacedBy = "return phaseRad + Math.signum(siderealTicks) * 2d * Math.PI * turn;",
            fails = "MECH-ENV-06", on = "2026-10-24")
    @Test
    public void aBodyTurnsTheWayItsOrbitRuns() {
        double period = 24_000d;
        long quarter = 6_000L;
        BodyEphemeris orbit = BodyEphemeris.orbit(1_000d, 0.4d, 0d, false, 4 * period, 1_000L);
        double orbitSweep = signedSweep(bodyFrameAngle(orbit.offsetAt(0L)), bodyFrameAngle(orbit.offsetAt(quarter)));
        requireArranged("the orbit must move over the quarter: " + orbitSweep, Math.abs(orbitSweep) > 0.1d);

        BodyRotation with = BodyRotation.of(period, 0.7d);
        double turnSweep = signedSweep(with.angleAt(0L), with.angleAt(quarter));
        assertEquals("MECH-ENV-06: a positive period turns a quarter turn the way the orbit runs; orbit swept "
                + orbitSweep + ", meridian " + turnSweep, Math.signum(orbitSweep) * Math.PI / 2d, turnSweep, 1e-9d);

        BodyRotation against = BodyRotation.of(-period, 0.7d);
        assertEquals("MECH-ENV-06: a negative period turns the other way",
                -Math.signum(orbitSweep) * Math.PI / 2d, signedSweep(against.angleAt(0L), against.angleAt(quarter)), 1e-9d);

        BodyRotation still = BodyRotation.of(Double.POSITIVE_INFINITY, 0.7d);
        assertEquals("MECH-ENV-06: an infinite period does not turn", 0.7d, still.angleAt(quarter), 0d);
    }

    /**
     * MECH-ENV-07: a body's day. Swept over solar days, star orbits (none, a year, a fast one; prograde and
     * retrograde), orbit angles at tick zero, longitudes and a lock to the star: the sidereal turn is the solar
     * rate plus the orbit's; at every sampled tick the time of day is where the star stands — the hour angle
     * between the place's meridian (the body's own turn, east lowering the angle) and the star's azimuth π − θ,
     * reversed and written as world time with noon at a quarter of the day; a turning body's time of day
     * advances one per tick, a locked one's not at all; and a moon facing its planet, given the solar day
     * MECH-ENV-07 states for it, turns once per its orbit.
     */
    @Pins("MECH-ENV-07")
    @RedWitness(verdict = "sidereal", member = "SolarDay#rotation", at = "double sidereal = solarRadPerTick() + starOrbitRadPerTick;",
            replacedBy = "double sidereal = solarRadPerTick() - starOrbitRadPerTick;", fails = "MECH-ENV-07: sidereal",
            on = "2026-10-24")
    @RedWitness(verdict = "where the star stands", member = "SolarDay#timeOfDayAt",
            at = "double solarTimeAtZero = longitudeRad + Math.PI - starThetaAtZero;",
            replacedBy = "double solarTimeAtZero = longitudeRad - starThetaAtZero;",
            fails = "MECH-ENV-07: where the star stands", on = "2026-10-24")
    @RedWitness(verdict = "locked", member = "SolarDay#timeOfDayAt",
            at = "return lockedToStar ? Math.round(offset) : tick + Math.round(offset);",
            replacedBy = "return tick + Math.round(offset);", fails = "MECH-ENV-07: locked", on = "2026-10-24")
    @Test
    public void aBodysDayIsItsTurnAgainstItsStar() {
        double[] solarDays = {24_000d, 6_000d, 1_517_760d};
        double[] starOrbits = {Double.POSITIVE_INFINITY, 48d * 24_000d, 90_000d};
        double[] thetasAtZero = {0d, 1.3d, -2.9d};
        double[] longitudes = {0d, 0.5d, -2.2d};
        long[] ticks = {0L, 17L, 123_457L, 9_876_543_211L};
        int cases = 0;
        int locked = 0;
        int retrograde = 0;
        for (double day : solarDays) {
            for (double orbitTicks : starOrbits) {
                for (boolean retro : new boolean[]{false, true}) {
                    for (boolean lock : new boolean[]{false, true}) {
                        for (double theta0 : thetasAtZero) {
                            SolarDay solar = SolarDay.of(day, lock, orbitTicks, retro, theta0);
                            double orbitRate = Double.isInfinite(orbitTicks) ? 0d
                                    : (retro ? -1d : 1d) * 2d * Math.PI / orbitTicks;
                            double solarRate = lock ? 0d : 2d * Math.PI / day;
                            BodyRotation turn = solar.rotation();
                            String what = "day " + day + ", star orbit " + orbitTicks + (retro ? " retrograde" : "")
                                    + (lock ? ", locked" : "") + ", θ0 " + theta0;
                            double expectedRate = solarRate + orbitRate;
                            assertEquals("MECH-ENV-07: sidereal — " + what, expectedRate,
                                    Double.isInfinite(turn.siderealTicks()) ? 0d : 2d * Math.PI / turn.siderealTicks(),
                                    1e-12d);
                            for (double longitude : longitudes) {
                                for (long tick : ticks) {
                                    double theta = theta0 + orbitRate * tick;
                                    double hourAngle = turn.angleAt(tick) - longitude - (Math.PI - theta);
                                    double expected = day * (-hourAngle / (2d * Math.PI) + 0.25d);
                                    double got = solar.timeOfDayAt(tick, longitude);
                                    double apart = Math.abs(((got - expected) % day + day) % day);
                                    assertTrue("MECH-ENV-07: where the star stands — " + what + ", λ " + longitude
                                                    + ", tick " + tick + ": time of day " + got + ", the star puts it at "
                                                    + expected + " (mod " + day + ")",
                                            Math.min(apart, day - apart) <= 2d);
                                    long later = solar.timeOfDayAt(tick + 1_000L, longitude);
                                    assertEquals("MECH-ENV-07: " + (lock ? "locked" : "one per tick") + " — " + what,
                                            lock ? 0L : 1_000L, later - solar.timeOfDayAt(tick, longitude));
                                    cases++;
                                }
                            }
                            if (lock) {
                                locked++;
                            }
                            if (retro && !Double.isInfinite(orbitTicks)) {
                                retrograde++;
                            }
                        }
                    }
                }
            }
        }
        requireArranged("the sweep must reach locked and retrograde bodies: " + cases + " cases, " + locked
                + " locked, " + retrograde + " retrograde", cases > 1_000 && locked > 0 && retrograde > 0);

        double moonOrbit = 655_680d;
        double planetOrbit = 48d * 24_000d;
        double moonDay = SolarDay.solarDayOfAMoonFacingItsPlanet(moonOrbit, planetOrbit);
        assertEquals("MECH-ENV-07: a moon facing its planet turns once per its orbit",
                moonOrbit, SolarDay.of(moonDay, false, planetOrbit, false, 0d).rotation().siderealTicks(), 1e-6d);
    }

    /** The angle of a cell-frame offset in the body frame: x stays x, the cell's Z is −y. */
    private static double bodyFrameAngle(BlockDelta offset) {
        return Math.atan2(-offset.dz(), offset.dx());
    }

    /** The angle swept from {@code from} to {@code to}, in (−π, π]. */
    private static double signedSweep(double from, double to) {
        double d = (to - from) % (2d * Math.PI);
        if (d > Math.PI) {
            d -= 2d * Math.PI;
        } else if (d <= -Math.PI) {
            d += 2d * Math.PI;
        }
        return d;
    }

    // ---- MECH-ENV-08..09, INV-ENV-07: the gravity family and the saddle it is pinned against ------

    /**
     * DE440: Earth's and Luna's gravitational parameters, m³/s², and their mean separation, m — the
     * configuration the environment subsystem's saddle anchor (MECH-ENV-09) states its numbers
     * on. Distinct from
     * {@link #EARTH_GM} (the orbit subsystem's IERS value) on purpose: a pin quotes its own source.
     */
    private static final double MU_EARTH_DE440 = 398600.435507e9d;
    private static final double MU_LUNA_DE440 = 4902.800118e9d;
    private static final double EARTH_LUNA_SEPARATION_M = 384400e3d;

    /** The checkpoint's numbers, quoted from outside this codebase. */
    private static final double SADDLE_X_M = 346024.0217733759e3d;
    private static final double SADDLE_T_XX = 1.9274047983097447e-10d;
    private static final double SADDLE_DIFF_OVER_0_5_M = 9.637023991548724e-11d;
    private static final double SADDLE_K_SECOND = 1.3569254378887188e-33d;
    /** A 250 km low orbit (6378 + 250 km) and its tidal numbers — the saddle's comparison. */
    private static final double LEO_RADIUS_M = 6628e3d;
    private static final double LEO_T_XX = 2.737916917664731e-6d;
    private static final double LEO_DIFF_OVER_0_5_M = 1.3689584588323655e-6d;

    /** The Earth–Luna chain the checkpoint states: Earth at the origin, Luna fixed on +x. */
    private static GravityFamily earthLunaFamily() {
        return GravityFamily.of(MU_EARTH_DE440, Collections.singletonList(GravityCompanion.fixed(
                MU_LUNA_DE440, new Vector3d(EARTH_LUNA_SEPARATION_M, 0d, 0d))));
    }

    /** The sampled pull's x component at {@code x} on the chain's axis, m/s². */
    private static double gx(GravityFamily chain, double x) {
        return chain.at(new Vector3d(x, 0d, 0d), 0L).acceleration().x();
    }

    /**
     * MECH-ENV-09: the closed forms reproduce the checkpoint's numbers on the DE440 Earth–Moon pair —
     * the force-zero distance, the axial tidal component there, the 0.5 m differential, the curvature
     * of the field-magnitude curve, and the 250 km low-orbit numbers the saddle sits four orders
     * under. Quoted from outside this codebase, so a formula that drifted would miss them however
     * self-consistent it stayed.
     */
    @Pins("MECH-ENV-09")
    @RedWitness(member = "TwoBodySaddle#axialTidalPerS2",
            at = "return 2d * (mu1 / Math.abs(cube(xM)) + mu2 / Math.abs(cube(separationM - xM)));",
            replacedBy = "return mu1 / Math.abs(cube(xM)) + mu2 / Math.abs(cube(separationM - xM));",
            fails = "MECH-ENV-09: the axial tidal component at the saddle", on = "2026-12-20")
    @Test
    public void theSaddlesClosedFormsReproduceTheCheckpoint() {
        assertEquals("MECH-ENV-09: the force-zero distance from Earth", SADDLE_X_M,
                TwoBodySaddle.forceZeroDistanceM(MU_EARTH_DE440, MU_LUNA_DE440, EARTH_LUNA_SEPARATION_M),
                SADDLE_X_M * 1e-9d);
        double tXx = TwoBodySaddle.axialTidalPerS2(MU_EARTH_DE440, MU_LUNA_DE440,
                EARTH_LUNA_SEPARATION_M, SADDLE_X_M);
        assertEquals("MECH-ENV-09: the axial tidal component at the saddle", SADDLE_T_XX, tXx,
                SADDLE_T_XX * 1e-9d);
        assertEquals("MECH-ENV-09: the differential over 0.5 m", SADDLE_DIFF_OVER_0_5_M, tXx * 0.5d,
                SADDLE_DIFF_OVER_0_5_M * 1e-9d);
        assertEquals("MECH-ENV-09: the curvature of the field-magnitude curve at the saddle",
                SADDLE_K_SECOND, TwoBodySaddle.axialKSecondDerivativePerS4M2(MU_EARTH_DE440,
                        MU_LUNA_DE440, EARTH_LUNA_SEPARATION_M), SADDLE_K_SECOND * 1e-9d);
        assertEquals("MECH-ENV-09: a 250 km low orbit's axial tidal component", LEO_T_XX,
                TwoBodySaddle.oneBodyAxialTidalPerS2(MU_EARTH_DE440, LEO_RADIUS_M), LEO_T_XX * 1e-9d);
        assertEquals("MECH-ENV-09: the low orbit's differential over 0.5 m", LEO_DIFF_OVER_0_5_M,
                TwoBodySaddle.oneBodyAxialTidalPerS2(MU_EARTH_DE440, LEO_RADIUS_M) * 0.5d,
                LEO_DIFF_OVER_0_5_M * 1e-9d);
        assertTrue("MECH-ENV-09: the saddle's differential is four orders under a low orbit's — a"
                + " low-force point alone does not identify the site", LEO_T_XX / SADDLE_T_XX > 1000d);
    }

    /**
     * MECH-ENV-08, INV-ENV-07: the sample on the checkpoint's Earth–Luna chain IS the closed form.
     * The force-zero found by bisecting the sampled pull's sign change; the axial tidal component and
     * its transverse twins; the tensor's symmetry and zero trace; the 0.5 m differential read as the
     * difference of two samples and as the tensor's own row; and the same sample on the one-body
     * chain reproducing the low-orbit numbers.
     */
    @Pins({"MECH-ENV-08", "INV-ENV-07"})
    @RedWitness(verdict = "the chain's own body", member = "GravityFamily#at",
            at = "accumulate(ownMuM3S2, position, acceleration, tidal);", replacedBy = "",
            fails = "MECH-ENV-08: the axial tidal component the sample reads", on = "2026-12-20")
    @RedWitness(verdict = "the tidal terms", member = "GravityFamily#accumulate",
            at = "tidal.m00 += 3d * overR5 * x * x - overR3;",
            replacedBy = "tidal.m00 += 2d * overR5 * x * x - overR3;",
            fails = "MECH-ENV-08: the axial tidal component the sample reads", on = "2026-12-20")
    @Test
    public void theSampleAgreesWithTheSaddleItIsPinnedAgainst() {
        GravityFamily chain = earthLunaFamily();
        Vector3d saddle = new Vector3d(SADDLE_X_M, 0d, 0d);

        LocalGravity here = chain.at(saddle, 0L);
        Matrix3dc t = here.tidalTensor();
        assertEquals("MECH-ENV-08: the axial tidal component the sample reads", SADDLE_T_XX, t.m00(),
                SADDLE_T_XX * 1e-9d);
        assertEquals("MECH-ENV-08: the transverse twins", -SADDLE_T_XX / 2d, t.m11(),
                SADDLE_T_XX / 2d * 1e-9d);
        assertEquals("MECH-ENV-08: the transverse twins", -SADDLE_T_XX / 2d, t.m22(),
                SADDLE_T_XX / 2d * 1e-9d);
        assertEquals("INV-ENV-07: the tidal tensor's trace is zero", 0d, t.m00() + t.m11() + t.m22(),
                SADDLE_T_XX * 1e-9d);
        assertEquals("INV-ENV-07: the tidal tensor is symmetric", t.m01(), t.m10(), 0d);
        assertEquals("INV-ENV-07: the tidal tensor is symmetric", t.m02(), t.m20(), 0d);
        assertEquals("INV-ENV-07: the tidal tensor is symmetric", t.m12(), t.m21(), 0d);

        // The 0.5 m differential as an instrument reads it: two samples, subtracted — and the
        // tensor's own row, which is what the two must agree through. A finite baseline reads
        // T·h plus half the gradient's slope across it, measured at 1.4e-8 of the value; 1e-6
        // leaves seventy times that, while the exact product T_xx·0.5 is pinned to the
        // checkpoint at 1e-9 above and in the closed-form test.
        Vector3d differential = new Vector3d(
                chain.at(new Vector3d(saddle).add(new Vector3d(0.5d, 0d, 0d)), 0L).acceleration())
                .sub(here.acceleration());
        assertEquals("MECH-ENV-08: the 0.5 m differential the sample reads", SADDLE_DIFF_OVER_0_5_M,
                differential.x(), SADDLE_DIFF_OVER_0_5_M * 1e-6d);
        assertEquals("MECH-ENV-08: the tensor's row is that differential", t.m00() * 0.5d,
                differential.x(), Math.abs(t.m00() * 0.5d) * 1e-6d);

        // The low orbit on the one-body chain, from the sample.
        LocalGravity low = GravityFamily.of(MU_EARTH_DE440,
                Collections.<GravityCompanion>emptyList()).at(new Vector3d(LEO_RADIUS_M, 0d, 0d), 0L);
        assertEquals("MECH-ENV-08: the low orbit's axial tidal component from the sample", LEO_T_XX,
                low.tidalTensor().m00(), LEO_T_XX * 1e-9d);
        assertEquals("MECH-ENV-08: the low orbit's 0.5 m differential from the sample",
                LEO_DIFF_OVER_0_5_M, low.tidalTensor().m00() * 0.5d, LEO_DIFF_OVER_0_5_M * 1e-9d);

        // The force-zero, found where the sampled pull along the axis changes sign. The assertions
        // above come first: this one needs a bracket to bisect in.
        double lo = EARTH_LUNA_SEPARATION_M / 2d;
        double hi = EARTH_LUNA_SEPARATION_M * 0.99d;
        assertTrue("arrangement: the pull changes sign between the bracket's ends",
                gx(chain, lo) < 0d && gx(chain, hi) > 0d);
        for (int i = 0; i < 100; i++) {
            double mid = 0.5d * (lo + hi);
            if (gx(chain, mid) < 0d) {
                lo = mid;
            } else {
                hi = mid;
            }
        }
        assertEquals("MECH-ENV-08: the sampled force-zero is the closed form's", SADDLE_X_M,
                0.5d * (lo + hi), 1e-3d);
    }

    /**
     * MECH-ENV-09: the curvature the checkpoint states is the curvature the SAMPLE reads — the
     * central second difference of the tidal-magnitude curve K = ‖T‖² about the force-zero, at the
     * checkpoint's own 10 km step (whose discretisation error is 4e-7 of the value, measured).
     */
    @Pins("MECH-ENV-09")
    @RedWitness(member = "LocalGravity#tidalGradientMagnitude",
            at = "return Math.sqrt(tidal.m00 * tidal.m00 + tidal.m11 * tidal.m11 + tidal.m22 * tidal.m22"
                    + "\n                + 2d * (tidal.m01 * tidal.m01 + tidal.m02 * tidal.m02 + tidal.m12 * tidal.m12));",
            replacedBy = "return Math.abs(tidal.m00);",
            fails = "MECH-ENV-09: the curvature of K at the saddle, read as its second difference",
            on = "2026-12-20")
    @Test
    public void theSaddlesCurvatureIsTheSecondDifferenceTheSampleReads() {
        GravityFamily chain = earthLunaFamily();
        double h = 10e3d;
        double kBelow = kOf(chain, SADDLE_X_M - h);
        double kAt = kOf(chain, SADDLE_X_M);
        double kAbove = kOf(chain, SADDLE_X_M + h);
        assertEquals("MECH-ENV-09: the curvature of K at the saddle, read as its second difference",
                SADDLE_K_SECOND, (kBelow - 2d * kAt + kAbove) / (h * h), SADDLE_K_SECOND * 1e-5d);
    }

    /** K = ‖T‖², the tidal-magnitude curve, at {@code x} on the chain's axis. */
    private static double kOf(GravityFamily chain, double x) {
        double gradient = chain.at(new Vector3d(x, 0d, 0d), 0L).tidalGradientMagnitude();
        return gradient * gradient;
    }

    // ---- MECH-ENV-10..11, INV-ENV-08: the magnetotail ---------------------------------------------

    /** A star fixed one AU out along +x — the tail runs anti-sunward down −x. */
    private static CompanionPosition starOneAuAlongX() {
        Vector3d where = new Vector3d(1.496e11d, 0d, 0d);
        return tick -> new Vector3d(where);
    }

    /** The tail's member at {@code distance} m down its axis; the arrangement keeps that inside it. */
    private static LocalMagnetotail tailMember(Magnetotail tail, double distance) {
        Optional<LocalMagnetotail> here = tail.at(new Vector3d(-distance, 0d, 0d), 0L,
                new Vector3d(0d, 0d, 1d));
        assertTrue("arrangement: the point " + distance + " m down the tail's axis is in the tail",
                here.isPresent());
        return here.get();
    }

    /**
     * Where the tail begins along its axis, bisected black-box between a distance in no tail and one
     * in it — the region's own edge, read without asking the tail's parameters.
     */
    private static double tailStart(Magnetotail tail, double inNoTail, double inTail) {
        assertTrue("arrangement: the bracket's near end is in no tail", !tail
                .at(new Vector3d(-inNoTail, 0d, 0d), 0L, new Vector3d(0d, 0d, 1d)).isPresent());
        assertTrue("arrangement: the bracket's far end is in the tail", tail
                .at(new Vector3d(-inTail, 0d, 0d), 0L, new Vector3d(0d, 0d, 1d)).isPresent());
        double lo = inNoTail;
        double hi = inTail;
        for (int i = 0; i < 100; i++) {
            double mid = 0.5d * (lo + hi);
            if (tail.at(new Vector3d(-mid, 0d, 0d), 0L, new Vector3d(0d, 0d, 1d)).isPresent()) {
                hi = mid;
            } else {
                lo = mid;
            }
        }
        return 0.5d * (lo + hi);
    }

    /**
     * MECH-ENV-10: the tail's reach is the two-anchored fit, read through the production derivation.
     * An Earth-like bulk (one Earth mass and radius, a day's spin, rocky, with air, at 1 AU) stands
     * its nose at 9.443 R⊕ and derives a 100 R⊕ tail with hour events; a Jupiter-like one (318 M⊕,
     * 11.2 R⊕, a 9 840-tick turn, a giant, at 5.2 AU) stands it at 39.31 of its own radii and derives
     * a 9000-radius tail with three-day events. The anchors are the ratified design's own, so a fit
     * constant that drifted from them would miss however self-consistent it stayed.
     */
    @Pins("MECH-ENV-10")
    @RedWitness(member = "MagnetotailDerivation#lengthMOfNose",
            at = "return LENGTH_SCALE_M * Math.pow(noseM, LENGTH_EXPONENT);",
            replacedBy = "return 2d * noseM;",
            fails = "MECH-ENV-10: the Earth-like tail's reach", on = "2026-12-23")
    @Test
    public void theTailsReachIsTheTwoAnchoredFit() {
        Optional<PlanetaryDipole> earthlike = MagnetosphereDerivation.derive(1d, 1d, DAY_TICKS,
                false, true, 1d, 1L);
        assertTrue("arrangement: the Earth-like bulk derives a dipole", earthlike.isPresent());
        Optional<Magnetotail> tail = MagnetotailDerivation.derive(earthlike.get(), starOneAuAlongX(), 1L, 0d, 3.6d);
        assertTrue("arrangement: the Earth-like dipole rises above its surface", tail.isPresent());
        double nose = tailStart(tail.get(), EARTH_RADIUS_M, 20d * EARTH_RADIUS_M);
        assertEquals("MECH-ENV-10: the Earth-like nose, where the tail begins",
                9.44343186116869d * EARTH_RADIUS_M, nose, 9.44343186116869d * EARTH_RADIUS_M * 1e-9d);
        LocalMagnetotail here = tailMember(tail.get(), 20d * EARTH_RADIUS_M);
        assertEquals("MECH-ENV-10: the Earth-like tail's reach", 100d * EARTH_RADIUS_M,
                here.coherentRegionScaleM(), 100d * EARTH_RADIUS_M * 1e-9d);
        assertEquals("MECH-ENV-10: the Earth-like tail's event duration", 3600d, here.eventDurationS(),
                3600d * 1e-9d);

        double jupiterRadiusM = 11.2d * EARTH_RADIUS_M;
        Optional<PlanetaryDipole> jupiterlike = MagnetosphereDerivation.derive(318d, 11.2d, 9_840L,
                true, true, 5.2d, 1L);
        assertTrue("arrangement: the Jupiter-like bulk derives a dipole", jupiterlike.isPresent());
        Optional<Magnetotail> giant = MagnetotailDerivation.derive(jupiterlike.get(), starOneAuAlongX(), 1L, 0d, 3.6d);
        assertTrue("arrangement: the Jupiter-like dipole rises above its surface", giant.isPresent());
        assertEquals("MECH-ENV-10: the Jupiter-like nose, where the tail begins",
                39.30933329436018d * jupiterRadiusM,
                tailStart(giant.get(), jupiterRadiusM, 100d * jupiterRadiusM),
                39.30933329436018d * jupiterRadiusM * 1e-9d);
        LocalMagnetotail deep = tailMember(giant.get(), 100d * jupiterRadiusM);
        assertEquals("MECH-ENV-10: the Jupiter-like tail's reach", 9000d * jupiterRadiusM,
                deep.coherentRegionScaleM(), 9000d * jupiterRadiusM * 1e-9d);
        assertEquals("MECH-ENV-10: the Jupiter-like tail's event duration", 259200d,
                deep.eventDurationS(), 259200d * 1e-9d);
    }

    /**
     * MECH-ENV-10: the tail's field and plasma are the sheet it drags. On a hand-built Earth dipole
     * (axis up, no offset) with the star on +x: the lobe field is 0.22 of the compressed nose field —
     * Earth's lobes read 10–20 nT against a ~70 nT nose, and this one lands in that band — constant
     * along the tail; the field reverses through the sheet, sunward on the dipole's north side; the
     * plasma blends between the sheet's and the lobes' values as sech², and the flow and the
     * variability follow the same profile.
     */
    @Pins("MECH-ENV-10")
    @RedWitness(member = "Magnetotail#at",
            at = "double tanh = Math.tanh(sheetCoordinate / effectiveHalfThicknessM);",
            replacedBy = "double tanh = Math.tanh(sheetCoordinate / effectiveHalfThicknessM / 4d);",
            fails = "MECH-ENV-10: the lobe field's magnitude four half-thicknesses from the sheet",
            on = "2026-12-20")
    @Test
    public void theTailsFieldAndPlasmaAreTheSheetItDrags() {
        PlanetaryDipole dipole = PlanetaryDipole.of(7.72e22d, new Vector3d(0d, 0d, 1d), new Vector3d(),
                EARTH_RADIUS_M, 0d, 2e-9d);
        Optional<Magnetotail> tail = MagnetotailDerivation.derive(dipole, starOneAuAlongX(), 1L, 0d, 3.6d);
        assertTrue("arrangement: the dipole rises above its surface", tail.isPresent());
        double nose = tailStart(tail.get(), EARTH_RADIUS_M, 20d * EARTH_RADIUS_M);

        // The compressed nose field doubles the dipole's own at that distance; the lobes carry 0.22
        // of it — the derivation's law, and Earth's measured band under it.
        double lobeField = 0.22d * 2d * 1e-7d * 7.72e22d / (nose * nose * nose);
        assertTrue("MECH-ENV-10: Earth's lobes read 10-20 nT; this model's lobe field lands in that"
                + " band (" + lobeField * 1e9d + " nT)", lobeField * 1e9d >= 10d && lobeField * 1e9d <= 20d);

        double sheetHalfThickness = 0.16d * nose;
        double tanh4 = Math.tanh(4d);
        double sechSquared4 = 1d - tanh4 * tanh4;
        Vector3dc axis = new Vector3d(0d, 0d, 1d);
        Optional<LocalMagnetotail> north = tail.get().at(
                new Vector3d(-20d * EARTH_RADIUS_M, 0d, 4d * sheetHalfThickness), 0L, axis);
        Optional<LocalMagnetotail> south = tail.get().at(
                new Vector3d(-20d * EARTH_RADIUS_M, 0d, -4d * sheetHalfThickness), 0L, axis);
        assertTrue("arrangement: four half-thicknesses up is in the tail", north.isPresent());
        assertTrue("arrangement: four half-thicknesses down is in the tail", south.isPresent());
        assertEquals("MECH-ENV-10: the lobe field's magnitude four half-thicknesses from the sheet",
                lobeField * tanh4, north.get().field().length(), lobeField * tanh4 * 1e-9d);
        assertTrue("MECH-ENV-10: sunward field on the dipole's north side",
                north.get().field().x() > 0d);
        assertEquals("MECH-ENV-10: the field reverses through the sheet", north.get().field().x(),
                -south.get().field().x(), Math.abs(north.get().field().x()) * 1e-9d);

        LocalMagnetotail centre = tailMember(tail.get(), 20d * EARTH_RADIUS_M);
        assertEquals("MECH-ENV-10: the sheet's own density at its centre", 0.5d,
                centre.plasmaDensityPerCm3(), 1e-12d);
        assertEquals("MECH-ENV-10: the sheet's own flow at its centre", 300d,
                centre.plasmaFlowKmPerS(), 1e-9d);
        assertEquals("MECH-ENV-10: the plasma blends to the lobes across the sheet",
                0.05d + 0.45d * sechSquared4, north.get().plasmaDensityPerCm3(), 0.05d * 1e-9d);
        assertEquals("MECH-ENV-10: the flow follows the same profile", 300d * sechSquared4,
                north.get().plasmaFlowKmPerS(), 300d * sechSquared4 * 1e-9d);
        assertEquals("MECH-ENV-10: the variability is the measured 4 nT front jump over the lobe"
                + " field", 4e-9d / lobeField, north.get().fieldVariability(),
                4e-9d / lobeField * 1e-9d);
    }

    /**
     * INV-ENV-08: a member is empty where the place has none of it, never a stand-in zero. The tail
     * answers nothing before its nose, past its reach, or wider than its radius; where the star's
     * position law answers nothing; and on a pole-on body whose dipole axis leaves the sheet no
     * direction to face. And a body whose chain named no mass reports a field and no gravity.
     */
    @Pins("INV-ENV-08")
    @RedWitness(member = "Magnetotail#at",
            at = "if (along < noseM || along > noseM + lengthM) {",
            replacedBy = "if (along < noseM / 2d || along > noseM + lengthM) {",
            fails = "INV-ENV-08: before the nose, no tail", on = "2026-12-20")
    @Test
    public void theTailIsAbsentOutsideItsReachAndWhereNoStarLightsIt() {
        PlanetaryDipole dipole = PlanetaryDipole.of(7.72e22d, new Vector3d(0d, 0d, 1d), new Vector3d(),
                EARTH_RADIUS_M, 0d, 2e-9d);
        Optional<Magnetotail> tail = MagnetotailDerivation.derive(dipole, starOneAuAlongX(), 1L, 0d, 3.6d);
        assertTrue("arrangement: the dipole rises above its surface", tail.isPresent());
        double nose = 9.44343186116869d * EARTH_RADIUS_M;
        Vector3dc axis = new Vector3d(0d, 0d, 1d);
        double reach = tailMember(tail.get(), 20d * EARTH_RADIUS_M).coherentRegionScaleM();
        assertTrue("INV-ENV-08: before the nose, no tail", !tail
                .get().at(new Vector3d(-nose / 2d, 0d, 0d), 0L, axis).isPresent());
        assertTrue("INV-ENV-08: past the reach, no tail", !tail
                .get().at(new Vector3d(-(nose + reach) * 1.01d, 0d, 0d), 0L, axis).isPresent());
        assertTrue("INV-ENV-08: wider than the tail's radius, no tail", !tail
                .get().at(new Vector3d(-20d * EARTH_RADIUS_M, 0d, 3d * nose), 0L, axis).isPresent());

        Optional<Magnetotail> unlit = MagnetotailDerivation.derive(dipole, tick -> new Vector3d(), 1L, 0d, 3.6d);
        assertTrue("arrangement: a starless tail is still derived — its axis is what is missing",
                unlit.isPresent());
        assertTrue("INV-ENV-08: no star to drag the tail, no tail", !unlit
                .get().at(new Vector3d(-20d * EARTH_RADIUS_M, 0d, 0d), 0L, axis).isPresent());

        PlanetaryDipole poleOn = PlanetaryDipole.of(7.72e22d, new Vector3d(1d, 0d, 0d), new Vector3d(),
                EARTH_RADIUS_M, 0d, 2e-9d);
        Optional<Magnetotail> axial = MagnetotailDerivation.derive(poleOn, starOneAuAlongX(), 1L, 0d, 3.6d);
        assertTrue("arrangement: the pole-on dipole rises above its surface", axial.isPresent());
        assertTrue("INV-ENV-08: a pole-on body's tail has no sheet to face", !axial
                .get().at(new Vector3d(-20d * EARTH_RADIUS_M, 0d, 0d), 0L, new Vector3d(1d, 0d, 0d))
                .isPresent());

        PlanetEnvironment magnetOnly = PlanetEnvironment.of(Optional.of(dipole), Optional.empty(),
                Optional.empty(), DAY_TICKS, 0d);
        LocalEnvironment here = magnetOnly.sample(new Vector3d(2d * EARTH_RADIUS_M, 0d, 0d), 0L);
        assertTrue("INV-ENV-08: a body with a field reports it", here.magneticField().isPresent());
        assertTrue("INV-ENV-08: a body whose chain named no mass reports no gravity",
                !here.gravity().isPresent());
    }

    /**
     * MECH-ENV-11: the sample's field is the TOTAL — the dipole's and the tail's together at a point
     * in the tail, with the tail's own contribution reported beside it as its own member; and in the
     * tail's reach the tail's field is the stronger contributor.
     */
    @Pins("MECH-ENV-11")
    @RedWitness(member = "PlanetEnvironment#sample", at = "field.add(tail.field());", replacedBy = "",
            fails = "MECH-ENV-11: the field is the dipole's and the tail's together", on = "2026-12-20")
    @Test
    public void theSamplesFieldIsTheDipoleAndTheTailTogether() {
        PlanetaryDipole dipole = PlanetaryDipole.of(7.72e22d, new Vector3d(0d, 0d, 1d), new Vector3d(),
                EARTH_RADIUS_M, 0d, 2e-9d);
        Optional<Magnetotail> tail = MagnetotailDerivation.derive(dipole, starOneAuAlongX(), 1L, 0d, 3.6d);
        assertTrue("arrangement: the dipole rises above its surface", tail.isPresent());
        PlanetEnvironment magnetOnly = PlanetEnvironment.of(Optional.of(dipole), Optional.empty(),
                Optional.empty(), DAY_TICKS, 0d);
        PlanetEnvironment withTail = PlanetEnvironment.of(Optional.of(dipole), Optional.empty(),
                Optional.of(tail.get()), DAY_TICKS, 0d);

        // Four sheet half-thicknesses up the dipole's north side, well down the tail.
        Vector3d p = new Vector3d(-20d * EARTH_RADIUS_M, 0d, 0.64d * 9.44343186116869d * EARTH_RADIUS_M);
        LocalEnvironment total = withTail.sample(p, 0L);
        LocalEnvironment bare = magnetOnly.sample(p, 0L);
        assertTrue("arrangement: the point is in the tail", total.magnetotail().isPresent());
        Vector3dc tailField = total.magnetotail().get().field();
        Vector3d expected = new Vector3d(bare.magneticField().get()).add(tailField);
        assertEquals("MECH-ENV-11: the field is the dipole's and the tail's together", expected.x(),
                total.magneticField().get().x(), Math.abs(expected.x()) * 1e-12d);
        assertEquals("MECH-ENV-11: the field is the dipole's and the tail's together", expected.y(),
                total.magneticField().get().y(), Math.abs(expected.y()) * 1e-12d + 1e-24d);
        assertEquals("MECH-ENV-11: the field is the dipole's and the tail's together", expected.z(),
                total.magneticField().get().z(), Math.abs(expected.z()) * 1e-12d + 1e-24d);
        assertTrue("MECH-ENV-11: in the tail's reach the tail's field is the stronger contributor",
                tailField.length() > bare.magneticField().get().length());
    }

    // ---- MECH-ENV-12: the chain a body's environment names, on production's own universe ---------

    /** The galaxy seed the wiring fixture draws under: fixed, so a red reproduces. */
    private static final long WIRING_GALAXY_SEED = 1L;
    /** The tick the wiring is asked at: past zero, so the moons have moved off their release. */
    private static final long WIRING_TICK = 123_457L;

    /** One planet of a generated system, one of its moons, and the registry naming them. */
    private static final class WiredPair {
        final UniverseRegistry reg;
        final SystemBody planet;
        final SystemBody moon;

        WiredPair(UniverseRegistry reg, SystemBody planet, SystemBody moon) {
            this.reg = reg;
            this.planet = planet;
            this.moon = moon;
        }
    }

    /**
     * The first planet with a moon and a star the production generator places around the seed's home
     * galaxy, taken in cell-key order so the choice is the same on every run — the registry bound the
     * way the game binds it.
     */
    private static WiredPair generatedPair() {
        MinecraftBootstrap.ensure();
        ReportOnce reports = new ReportOnce();
        ClusteredGalaxyGenerator generator = new ClusteredGalaxyGenerator(reports, GalaxyGenConfig.defaults());
        UniverseRegistry reg = new UniverseRegistry();
        reg.bindReports(reports);
        reg.attachGenerator(generator);
        reg.bindWorldSeed(WIRING_GALAXY_SEED);
        GalacticCoord centre = generator.galaxies().home(WIRING_GALAXY_SEED).centre();
        long h = 3_000_000L;
        TreeMap<String, GalacticCoord> anchors = new TreeMap<>();
        for (GalacticCoord a : generator.systemsInRegion(WIRING_GALAXY_SEED,
                GalacticCoord.ofSectorLocal(centre.sectorX() - h, centre.sectorY() - h, centre.sectorZ() - h, 0, 0, 0),
                GalacticCoord.ofSectorLocal(centre.sectorX() + h, centre.sectorY() + h, centre.sectorZ() + h, 0, 0, 0))
                .keySet()) {
            anchors.put(a.cellKey(), a);
        }
        for (GalacticCoord anchor : anchors.values()) {
            List<SystemBody> all = reg.systemBodiesAt(anchor);
            for (SystemBody planet : all) {
                if (planet == null || planet.name().zone() != null || !planet.definesFrame()
                        || !(planet.massEarths() > 0d)) {
                    continue;
                }
                boolean hasStar = false;
                SystemBody moon = null;
                for (SystemBody b : all) {
                    if (b == null) {
                        continue;
                    }
                    if (b.kind() == SystemBodyKind.STAR && b.massEarths() > 0d) {
                        hasStar = true;
                    }
                    if (b.kind() == SystemBodyKind.MOON && b.massEarths() > 0d
                            && planet.name().cellKey().equals(b.name().zone())) {
                        moon = b;
                    }
                }
                if (moon != null && hasStar) {
                    return new WiredPair(reg, planet, moon);
                }
            }
        }
        fail("arrangement: the generator gave no planet with a moon and a star under seed "
                + WIRING_GALAXY_SEED);
        return null;
    }

    /**
     * MECH-ENV-12: the chain a body's environment names. The environment about a generated planet is
     * built through {@code SatelliteLife.bodyEnvironment} and sampled halfway to its moon; the answer
     * must be the point-mass sum of exactly the body, its moons and its system's dominant star, each
     * read through the chart-to-frame conversion the wiring states (x stays x, the cell's Y is the
     * spin axis, its Z is −y, 250 m a chart block) at the asked tick — written here as the test's own
     * arithmetic, so a wiring that changed masses, frame or scale would miss it.
     */
    @Pins("MECH-ENV-12")
    @RedWitness(verdict = "the star", member = "SatelliteLife#gravityOf",
            at = "companions.add(GravityCompanion.of(SatelliteOrbit.EARTH_MU_M3_S2 * dominantStar.massEarths(),"
                    + "\n                    tick -> companionPositionM(body, dominantStar, tick)));",
            replacedBy = ";", fails = "MECH-ENV-12: the sampled pull is the chain's own sum", on = "2026-12-20")
    @RedWitness(verdict = "the moons", member = "SatelliteLife#gravityOf",
            at = "companions.add(GravityCompanion.of(SatelliteOrbit.EARTH_MU_M3_S2 * other.massEarths(),"
                    + "\n                    tick -> companionPositionM(body, other, tick)));",
            replacedBy = ";", fails = "MECH-ENV-12: the sampled pull is the chain's own sum", on = "2026-12-20")
    @RedWitness(verdict = "the frame", member = "SatelliteLife#companionPositionM",
            at = "return new Vector3d(apart.dx(), -apart.dz(), apart.dy())",
            replacedBy = "return new Vector3d(apart.dx(), apart.dz(), apart.dy())",
            fails = "MECH-ENV-12: the sampled pull is the chain's own sum", on = "2026-12-20")
    @Test
    public void theEnvironmentAboutABodyNamesItsMoonsAndItsDominantStar() {
        WiredPair pair = generatedPair();
        DimensionProperties props = wiringPropsAbout();
        Optional<PlanetEnvironment> environment = SatelliteLife.bodyEnvironment(props, pair.planet,
                pair.reg);
        assertTrue("arrangement: the body's environment derives", environment.isPresent());

        Vector3dc p = new Vector3d(chartToFrame(pair.planet, pair.moon, WIRING_TICK)).mul(0.5d);
        LocalEnvironment sample = environment.get().sample(p, WIRING_TICK);
        assertTrue("MECH-ENV-12: a body with bulk has a gravity family", sample.gravity().isPresent());

        // The mirror: the body at its own origin, then every moon of its cell, then the dominant
        // star — the chain MECH-ENV-12 states, summed in the wiring's own order.
        Vector3d expected = new Vector3d();
        double mu = SatelliteOrbit.EARTH_MU_M3_S2;
        pull(expected, mu * pair.planet.massEarths(), new Vector3d(), p);
        SystemBody dominant = null;
        for (SystemBody b : pair.reg.systemBodiesAt(pair.planet.name())) {
            if (b == null || b.kind() != SystemBodyKind.MOON || !(b.massEarths() > 0d)
                    || !Objects.equals(b.name().zone(), pair.planet.name().cellKey())) {
                continue;
            }
            pull(expected, mu * b.massEarths(), chartToFrame(pair.planet, b, WIRING_TICK), p);
        }
        for (SystemBody b : pair.reg.systemBodiesAt(pair.planet.name())) {
            if (b == null || b.kind() != SystemBodyKind.STAR || !(b.massEarths() > 0d)) {
                continue;
            }
            if (dominant == null || b.massEarths() > dominant.massEarths()) {
                dominant = b;
            }
        }
        if (dominant != null) {
            pull(expected, mu * dominant.massEarths(), chartToFrame(pair.planet, dominant, WIRING_TICK), p);
        }

        Vector3dc got = sample.gravity().get().acceleration();
        double scale = Math.max(1e-30d, expected.length() * 1e-9d);
        assertEquals("MECH-ENV-12: the sampled pull is the chain's own sum", expected.x(), got.x(),
                scale);
        assertEquals("MECH-ENV-12: the sampled pull is the chain's own sum", expected.y(), got.y(),
                scale);
        assertEquals("MECH-ENV-12: the sampled pull is the chain's own sum", expected.z(), got.z(),
                scale);
    }

    /**
     * The world props of a body like the fixture's planet: a day's turn, rocky, airless (an
     * atmosphere only bounds the belts, which no assertion here reads — and announcing one opens
     * the network channel a fast tier must not), at 1 AU of its star.
     */
    private static DimensionProperties wiringPropsAbout() {
        DimensionProperties props = new DimensionProperties(6810);
        StellarBody host = new StellarBody();
        host.setMass(1f);
        props.setStar(host);
        props.setRotationalPeriod(24_000);
        props.setGasGiant(false);
        props.setParentOrbitalDistance(AstronomicalBodyHelper.DISTANCE_UNITS_PER_AU);
        return props;
    }

    /**
     * Where {@code companion} stands relative to {@code planet} at {@code tick}, metres from its
     * centre in the frame a sample is asked in — the conversion MECH-ENV-12 states, as this test's
     * own copy: x stays x, the cell's Y is the spin axis, its Z is −y, 250 m a chart block.
     */
    private static Vector3dc chartToFrame(SystemBody planet, SystemBody companion, long tick) {
        BlockDelta apart = companion.absoluteAt(tick).minus(planet.absoluteAt(tick));
        return new Vector3d(apart.dx(), -apart.dz(), apart.dy()).mul(250d);
    }

    /** One point mass's pull on {@code p}, added into {@code sum} — the mirror of the family's sum. */
    private static void pull(Vector3d sum, double mu, Vector3dc where, Vector3dc p) {
        Vector3d d = new Vector3d(p).sub(where);
        double r2 = d.lengthSquared();
        double r = Math.sqrt(r2);
        sum.fma(-mu / (r2 * r), d);
    }

    // ---- MECH-ENV-13..14, BODY-15..16: the site predicates -----------------------------------------

    /** The environment of a family with no field and no tail: gravity is all it reports. */
    private static PlanetEnvironment gravityOnly(GravityFamily family) {
        return PlanetEnvironment.of(Optional.empty(), Optional.of(family), Optional.empty(),
                DAY_TICKS, 0d);
    }

    /**
     * MECH-ENV-13, BODY-15: the saddle predicate qualifies the checkpoint's Earth–Luna force-zero
     * and refuses what is beside it. Ten kilometres off the zero the net pull is a million times
     * the differential across a 0.5 m baseline — low common-mode force is a REGION, not a point —
     * and a wide faint pair's own force-zero, whose tidal structure stands UNDER the one-hour
     * floor, is refused by the structure leg: a force-zero alone is not a saddle site.
     *
     * <p>Fails if production stops reading the gradient against the reference-window floor — the
     * leg that separates tidal structure from empty space.</p>
     */
    @Pins({"MECH-ENV-13", "BODY-15"})
    @Regions(of = "MECH-ENV-13", value = {"the checkpoint saddle"})
    @RedWitness(member = "GradiometerNoise#floorOverS2",
            at = "return ASD_S2_PER_SQRT_HZ / Math.sqrt(windowS);", replacedBy = "return 1d;",
            fails = "MECH-ENV-13: the checkpoint saddle qualifies", on = "2026-12-21")
    @Test
    public void theSaddlePredicateQualifiesTheCheckpointSaddleAndRefusesWhatIsBesideIt() {
        PlanetEnvironment env = gravityOnly(earthLunaFamily());
        Vector3d saddle = new Vector3d(SADDLE_X_M, 0d, 0d);
        LocalEnvironment here = env.sample(saddle, 0L);
        double floor = 20e-12d / Math.sqrt(3600d);
        assertTrue("arrangement: the saddle's tidal gradient stands far above the one-hour floor",
                here.gravity().get().tidalGradientMagnitude() > 100d * floor);
        assertTrue("MECH-ENV-13: the checkpoint saddle qualifies", SaddlePredicate.qualifies(here, 0.5d));

        LocalEnvironment beside = env.sample(new Vector3d(saddle).add(new Vector3d(10e3d, 0d, 0d)), 0L);
        assertTrue("arrangement: ten kilometres off the zero the tidal gradient is still visible",
                beside.gravity().get().tidalGradientMagnitude() > floor);
        assertTrue("arrangement: ten kilometres off the zero the net pull dwarfs the differential"
                        + " across a baseline (" + beside.gravity().get().accelerationMagnitude() + " m/s²)",
                beside.gravity().get().accelerationMagnitude()
                        > beside.gravity().get().tidalGradientMagnitude() * 0.5d);
        assertTrue("MECH-ENV-13: beside the zero, no saddle site",
                !SaddlePredicate.qualifies(beside, 0.5d));

        // A wide faint pair: equal masses of mu = 5e6 m³/s² one 1e7 m apart. Its force-zero sits
        // midway; its tidal structure is under the floor, so the structure leg refuses it.
        GravityFamily faint = GravityFamily.of(5e6d, Collections.singletonList(
                GravityCompanion.fixed(5e6d, new Vector3d(1e7d, 0d, 0d))));
        LocalEnvironment faintZero = gravityOnly(faint).sample(new Vector3d(5e6d, 0d, 0d), 0L);
        assertTrue("arrangement: the faint pair's force-zero is a force-zero",
                faintZero.gravity().get().accelerationMagnitude() < 1e-9d);
        assertTrue("arrangement: the faint pair's tidal structure is under the one-hour floor",
                faintZero.gravity().get().tidalGradientMagnitude() < floor);
        assertTrue("MECH-ENV-13: a force-zero without visible tidal structure is no saddle site",
                !SaddlePredicate.qualifies(faintZero, 0.5d));
    }

    /**
     * MECH-ENV-13, BODY-15: any two masses, anywhere. Two pairs nobody authored — a balanced
     * binary (mu 2e14 and 6e13, 5e8 m apart) and a lopsided one (mu 2e14 and 2e10) — put their
     * force-zeros where this test's own arithmetic says, and the same three legs qualify both.
     *
     * <p>Fails if the family stops summing the companion — the second mass is what makes the pair
     * a pair, and without it there is no force-zero to find.</p>
     */
    @Pins({"MECH-ENV-13", "BODY-15"})
    @Regions(of = "MECH-ENV-13", value = {"an unauthored pair"})
    @RedWitness(member = "GravityFamily#at",
            at = "accumulate(companion.mu(), new Vector3d(position).sub(companion.positionAt(tick)),"
                    + "\n                    acceleration, tidal);",
            replacedBy = ";", fails = "arrangement: the pair's force-zero is a force-zero", on = "2026-12-21")
    @Test
    public void anUnauthoredBinaryPairIsASaddleSiteByTheSameLegs() {
        for (double[] pair : new double[][]{{2e14d, 6e13d}, {2e14d, 2e10d}}) {
            double separation = 5e8d;
            // The force-zero of two point masses, this test's own arithmetic.
            double zero = separation / (1d + Math.sqrt(pair[1] / pair[0]));
            GravityFamily family = GravityFamily.of(pair[0], Collections.singletonList(
                    GravityCompanion.fixed(pair[1], new Vector3d(separation, 0d, 0d))));
            LocalEnvironment here = gravityOnly(family).sample(new Vector3d(zero, 0d, 0d), 0L);
            assertTrue("arrangement: the pair's force-zero is a force-zero (mu " + pair[0] + ", "
                    + pair[1] + ")", here.gravity().get().accelerationMagnitude() < 1e-9d);
            assertTrue("MECH-ENV-13: an unauthored pair's saddle qualifies (mu " + pair[0] + ", "
                    + pair[1] + ")", SaddlePredicate.qualifies(here, 0.5d));
        }
    }

    /**
     * MECH-ENV-13, BODY-15: the qualifying region moves with the masses — nothing stores where it
     * was. Luna receding at 500 m/s carries the force-zero about 1.6 km per tick; the fixed point
     * that qualified at tick zero is 1.6 km from the zero one tick later, its net pull a million
     * times the differential across the baseline, and the same predicate refuses it. The tidal
     * gradient still stands above the floor there, so it is the force-zero leg that moved.
     *
     * <p>Fails if production stops holding the sample's net pull against the differential across
     * the baseline — the leg that ties the region to where the masses have put the zero this
     * tick.</p>
     */
    @Pins({"MECH-ENV-13", "BODY-15"})
    @Regions(of = "MECH-ENV-13", value = {"a moving pair"})
    @RedWitness(member = "SaddlePredicate#qualifies",
            at = "if (!(g.accelerationMagnitude() <= g.tidalGradientMagnitude() * baselineM)) {",
            replacedBy = "if (Boolean.FALSE) {",
            fails = "MECH-ENV-13: the saddle region moves with its masses", on = "2026-12-21")
    @Test
    public void theSaddleRegionMovesWithItsMassesAndNothingStoresIt() {
        GravityFamily receding = GravityFamily.of(MU_EARTH_DE440, Collections.singletonList(
                GravityCompanion.of(MU_LUNA_DE440, tick -> new Vector3d(
                        EARTH_LUNA_SEPARATION_M + 500d * SECONDS_PER_TICK * tick, 0d, 0d))));
        PlanetEnvironment env = gravityOnly(receding);
        Vector3d point = new Vector3d(SADDLE_X_M, 0d, 0d);
        assertTrue("MECH-ENV-13: the saddle qualifies at tick zero",
                SaddlePredicate.qualifies(env.sample(point, 0L), 0.5d));

        LocalEnvironment later = env.sample(point, 1L);
        assertTrue("arrangement: one tick on, the tidal gradient at the fixed point is still"
                + " visible", later.gravity().get().tidalGradientMagnitude()
                > 20e-12d / Math.sqrt(3600d));
        assertTrue("arrangement: one tick on, the zero has moved away from the fixed point"
                + " (" + later.gravity().get().accelerationMagnitude() + " m/s² of net pull)",
                later.gravity().get().accelerationMagnitude()
                        > later.gravity().get().tidalGradientMagnitude() * 0.5d);
        assertTrue("MECH-ENV-13: the saddle region moves with its masses — the fixed point that"
                        + " qualified at tick zero does not qualify one tick later",
                !SaddlePredicate.qualifies(later, 0.5d));
    }

    /**
     * BODY-16, INV-ENV-09, MECH-ENV-13: one predicate, two inputs. A mirror arrangement — Luna
     * reflected to the anti-sunward side, so the force-zero sits 54 Earth radii down the tail, at
     * the sheet's centre — is handed to the predicate twice: as the truth environment (the tail
     * present) and as a knowledge model that reports no tail member there. The legs of gravity
     * pass at that point on both sides; the predicate refuses the truth side and qualifies the
     * knowledge side, each by the members that side reports. There are not two predicate sets,
     * and no verdict is computed anywhere but from the sample.
     *
     * <p>Fails if production stops refusing a saddle inside a tail the sampler reports — the leg
     * that keeps the electromagnetic term of the law suppressible at this arm.</p>
     */
    @Pins({"BODY-16", "INV-ENV-09", "MECH-ENV-13"})
    @Regions(of = "MECH-ENV-13", value = {"inside a tail"})
    @RedWitness(member = "SaddlePredicate#qualifies",
            at = "return !environment.magnetotail().isPresent();", replacedBy = "return true;",
            fails = "BODY-16: the truth side, carrying a tail member, is refused", on = "2026-12-21")
    @Test
    public void onePredicateAnswersBothSidesItIsGiven() {
        PlanetaryDipole dipole = PlanetaryDipole.of(7.72e22d, new Vector3d(0d, 0d, 1d), new Vector3d(),
                EARTH_RADIUS_M, 0d, 2e-9d);
        Optional<Magnetotail> tail = MagnetotailDerivation.derive(dipole, starOneAuAlongX(), 1L, 0d, 3.6d);
        assertTrue("arrangement: the dipole rises above its surface", tail.isPresent());
        GravityFamily mirrored = GravityFamily.of(MU_EARTH_DE440, Collections.singletonList(
                GravityCompanion.fixed(MU_LUNA_DE440, new Vector3d(-EARTH_LUNA_SEPARATION_M, 0d, 0d))));
        Vector3d mirrorSaddle = new Vector3d(-SADDLE_X_M, 0d, 0d);

        PlanetEnvironment truth = PlanetEnvironment.of(Optional.of(dipole), Optional.of(mirrored),
                Optional.of(tail.get()), DAY_TICKS, 0d);
        LocalEnvironment asItIs = truth.sample(mirrorSaddle, 0L);
        assertTrue("arrangement: the mirror force-zero is inside the tail",
                asItIs.magnetotail().isPresent());
        assertTrue("arrangement: the mirror force-zero passes the gravity legs",
                asItIs.gravity().get().accelerationMagnitude()
                        < asItIs.gravity().get().tidalGradientMagnitude() * 0.5d
                        && asItIs.gravity().get().tidalGradientMagnitude() > 20e-12d / Math.sqrt(3600d));
        assertTrue("BODY-16: the truth side, carrying a tail member, is refused",
                !SaddlePredicate.qualifies(asItIs, 0.5d));

        PlanetEnvironment knowledge = PlanetEnvironment.of(Optional.of(dipole), Optional.of(mirrored),
                Optional.empty(), DAY_TICKS, 0d);
        assertTrue("BODY-16: the knowledge side, reporting no tail member there, qualifies by the"
                        + " same legs",
                SaddlePredicate.qualifies(knowledge.sample(mirrorSaddle, 0L), 0.5d));
    }

    /**
     * MECH-ENV-14, BODY-15: the tail predicate takes the sheet's neighbourhood, not the lobes. The
     * sheet column twenty Earth radii down the home tail qualifies — its derived event duration is
     * exactly the reference window, ON the inclusive boundary the ruling states, which is the
     * arrangement this pin exists to hold; four half-thicknesses up, in the lobes, every leg but
     * the density leg passes and the density leg refuses: 0.051 cm⁻³ against the profile's
     * halfway 0.275.
     *
     * <p>Fails if production rounds the home tail's event duration off the qualifying side — the
     * boundary the inclusive comparison exists to hold.</p>
     */
    @Pins({"MECH-ENV-14", "BODY-15"})
    @Regions(of = "MECH-ENV-14", value = {"the home sheet column", "the home lobes"})
    @RedWitness(member = "MagnetotailPredicate#qualifies",
            at = "if (!(tail.eventDurationS() >= GradiometerNoise.REFERENCE_WINDOW_S)) {",
            replacedBy = "if (!(tail.eventDurationS() > GradiometerNoise.REFERENCE_WINDOW_S)) {",
            fails = "MECH-ENV-14: the home sheet column qualifies", on = "2026-12-21")
    @Test
    public void theTailPredicateTakesTheSheetsNeighbourhoodNotTheLobes() {
        PlanetaryDipole dipole = PlanetaryDipole.of(7.72e22d, new Vector3d(0d, 0d, 1d), new Vector3d(),
                EARTH_RADIUS_M, 0d, 2e-9d);
        Optional<Magnetotail> tail = MagnetotailDerivation.derive(dipole, starOneAuAlongX(), 1L, 0d, 3.6d);
        assertTrue("arrangement: the dipole rises above its surface", tail.isPresent());
        PlanetEnvironment env = PlanetEnvironment.of(Optional.of(dipole), Optional.empty(),
                Optional.of(tail.get()), DAY_TICKS, 0d);

        LocalMagnetotail column = tailMember(tail.get(), 20d * EARTH_RADIUS_M);
        assertEquals("arrangement: the home tail's event duration sits exactly on the reference"
                + " window", 3600d, column.eventDurationS(), 1e-9d);
        assertTrue("MECH-ENV-14: the home sheet column qualifies",
                MagnetotailPredicate.qualifies(env.sample(new Vector3d(-20d * EARTH_RADIUS_M, 0d, 0d), 0L), 0.5d));

        double nose = 9.44343186116869d * EARTH_RADIUS_M;
        double halfThickness = 0.16d * nose;
        LocalEnvironment lobe = env.sample(
                new Vector3d(-20d * EARTH_RADIUS_M, 0d, 4d * halfThickness), 0L);
        assertTrue("arrangement: the lobe point is in the tail", lobe.magnetotail().isPresent());
        assertTrue("arrangement: the lobes pass the scale and event legs",
                lobe.magnetotail().get().coherentRegionScaleM() >= 0.5d
                        && lobe.magnetotail().get().eventDurationS() >= 3600d
                        && lobe.magnetotail().get().fieldVariability() > 0d);
        assertTrue("arrangement: the lobe density is under the profile's halfway point",
                lobe.magnetotail().get().plasmaDensityPerCm3() < 0.275d);
        assertTrue("MECH-ENV-14: the lobes do not qualify",
                !MagnetotailPredicate.qualifies(lobe, 0.5d));
    }

    /**
     * MECH-ENV-14, BODY-15: the sheet moves with the body's turn. A dipole tilted 45° from the
     * spin axis, on a body turning once a day: a point one sheet half-thickness above the tail
     * axis is a full half-thickness from the sheet's centre at tick zero (density 0.239 cm⁻³,
     * under the halfway point — refused) and 0.71 half-thicknesses from it a quarter turn later
     * (density 0.287 cm⁻³ — qualified). The same fixed point, the same legs, the body's own turn
     * carrying the site past it; nothing stores where the sheet was.
     *
     * <p>Fails if production stops reading the density against the profile's halfway point — the
     * leg that separates the sheet's neighbourhood from the lobes it blends into.</p>
     */
    @Pins({"MECH-ENV-14", "BODY-15"})
    @Regions(of = "MECH-ENV-14", value = {"a flapping sheet"})
    @RedWitness(member = "MagnetotailPredicate#qualifies",
            at = "return tail.plasmaDensityPerCm3() >= SHEET_NEIGHBOURHOOD_DENSITY_PER_CM3;",
            replacedBy = "return true;",
            fails = "MECH-ENV-14: the point above the sheet at tick zero is refused", on = "2026-12-21")
    @Test
    public void theTailSiteMovesWithTheBodysTurn() {
        PlanetaryDipole tilted = PlanetaryDipole.of(7.72e22d, direction(45d, 0d), new Vector3d(),
                EARTH_RADIUS_M, 0d, 2e-9d);
        Optional<Magnetotail> tail = MagnetotailDerivation.derive(tilted, starOneAuAlongX(), 1L, 0d, 3.6d);
        assertTrue("arrangement: the tilted dipole rises above its surface", tail.isPresent());
        PlanetEnvironment env = PlanetEnvironment.of(Optional.of(tilted), Optional.empty(),
                Optional.of(tail.get()), DAY_TICKS, 0d);

        double nose = 9.44343186116869d * EARTH_RADIUS_M;
        double halfThickness = 0.16d * nose;
        Vector3d point = new Vector3d(-20d * EARTH_RADIUS_M, 0d, halfThickness);
        LocalEnvironment atZero = env.sample(point, 0L);
        assertTrue("arrangement: the point is in the tail at tick zero", atZero.magnetotail().isPresent());
        // One half-thickness from the centre: sech²(1) = 0.420, density 0.05 + 0.45·0.420 = 0.239.
        assertEquals("arrangement: the point's density at tick zero, this test's own Harris"
                + " arithmetic", 0.05d + 0.45d * (1d - Math.pow(Math.tanh(1d), 2d)),
                atZero.magnetotail().get().plasmaDensityPerCm3(), 1e-9d);
        assertTrue("MECH-ENV-14: the point above the sheet at tick zero is refused",
                !MagnetotailPredicate.qualifies(atZero, 0.5d));

        LocalEnvironment atQuarter = env.sample(point, DAY_TICKS / 4L);
        assertTrue("arrangement: the point is still in the tail a quarter turn later",
                atQuarter.magnetotail().isPresent());
        // The sheet normal has turned with the dipole: the point is now cos(45°) half-thicknesses
        // from the centre — sech²(0.707) = 0.528, density 0.287, past the halfway point.
        assertTrue("MECH-ENV-14: the same point, a quarter turn later, is in the sheet's"
                + " neighbourhood and qualifies",
                MagnetotailPredicate.qualifies(atQuarter, 0.5d));
    }

    /**
     * MECH-ENV-14, BODY-15: a giant's sheet column qualifies by the same legs — the ranking the
     * ruled thresholds produce, never a body type. The Jupiter-like anchor's tail carries
     * three-day events, seventy-two reference windows, and its sheet column qualifies with the
     * margin home does not have.
     *
     * <p>Fails against a threshold no ruled body may impose — a hundred reference windows would
     * refuse the giant the same legs accept.</p>
     */
    @Pins({"MECH-ENV-14", "BODY-15"})
    @Regions(of = "MECH-ENV-14", value = {"a giant's sheet column"})
    @RedWitness(member = "MagnetotailPredicate#qualifies",
            at = "if (!(tail.eventDurationS() >= GradiometerNoise.REFERENCE_WINDOW_S)) {",
            replacedBy = "if (!(tail.eventDurationS() >= 100d * GradiometerNoise.REFERENCE_WINDOW_S)) {",
            fails = "MECH-ENV-14: a giant's sheet column qualifies", on = "2026-12-21")
    @Test
    public void aGiantTailQualifiesByTheSameLegs() {
        Optional<PlanetaryDipole> jupiterlike = MagnetosphereDerivation.derive(318d, 11.2d, 9_840L,
                true, true, 5.2d, 1L);
        assertTrue("arrangement: the Jupiter-like bulk derives a dipole", jupiterlike.isPresent());
        Optional<Magnetotail> tail = MagnetotailDerivation.derive(jupiterlike.get(), starOneAuAlongX(), 1L, 0d, 3.6d);
        assertTrue("arrangement: the Jupiter-like dipole rises above its surface", tail.isPresent());
        double jupiterRadiusM = 11.2d * EARTH_RADIUS_M;
        PlanetEnvironment env = PlanetEnvironment.of(Optional.of(jupiterlike.get()), Optional.empty(),
                Optional.of(tail.get()), DAY_TICKS, 0d);

        LocalMagnetotail column = tailMember(tail.get(), 100d * jupiterRadiusM);
        assertEquals("arrangement: the giant's events are seventy-two reference windows",
                259200d, column.eventDurationS(), 259200d * 1e-9d);
        assertTrue("MECH-ENV-14: a giant's sheet column qualifies",
                MagnetotailPredicate.qualifies(env.sample(
                        new Vector3d(-100d * jupiterRadiusM, 0d, 0d), 0L), 0.5d));
    }

    // ---- BODY-20..22: the tail's stochastic events ---------------------------------------------

    /**
     * BODY-20: the event rate is the two-anchored power law of the tail's length, read through the
     * production derivation. Earth's {@code L = 100 R⊕} carries 4.8 events a day, the Jupiter-like
     * {@code L = 9000 · 11.2 R⊕} one event per three days, and a longer tail substorms less often;
     * a body's derived tail takes its rate from its own {@code L} through {@code deriveForBody} —
     * one source, never a second law — and a non-positive or non-finite length is refused.
     */
    @Pins("BODY-20")
    @RedWitness(member = "MagnetotailDerivation#eventRatePerSecond",
            at = "return RATE_SCALE_PER_S * Math.pow(lengthM, RATE_EXPONENT);",
            replacedBy = "return 2d * RATE_SCALE_PER_S * Math.pow(lengthM, RATE_EXPONENT);",
            fails = "BODY-20: the Earth anchor's rate", on = "2026-12-23")
    @Test
    public void tailEventRateFollowsTheTwoLengthAnchors() {
        double earthL = 100d * EARTH_RADIUS_M;
        double giantL = 9000d * 11.2d * EARTH_RADIUS_M;
        assertEquals("BODY-20: the Earth anchor's rate (4.8 events a day at L = 100 R⊕)",
                4.8d / DAY_SECONDS, MagnetotailDerivation.eventRatePerSecond(earthL),
                4.8d / DAY_SECONDS * 1e-9d);
        assertEquals("BODY-20: the Jupiter-like anchor's rate (one event per three days)",
                1d / 3d / DAY_SECONDS, MagnetotailDerivation.eventRatePerSecond(giantL),
                1d / 3d / DAY_SECONDS * 1e-9d);
        assertTrue("BODY-20: a longer tail substorms less often",
                MagnetotailDerivation.eventRatePerSecond(giantL)
                        < MagnetotailDerivation.eventRatePerSecond(earthL));

        Optional<PlanetaryDipole> earthlike = MagnetosphereDerivation.derive(1d, 1d, DAY_TICKS,
                false, true, 1d, 1L);
        assertTrue("arrangement: the Earth-like bulk derives a dipole", earthlike.isPresent());
        Optional<Magnetotail> tail = MagnetotailDerivation.deriveForBody(earthlike.get(),
                starOneAuAlongX(), 5L, 3.6d);
        assertTrue("arrangement: the Earth-like dipole rises above its surface", tail.isPresent());
        double derivedL = tailMember(tail.get(), 20d * EARTH_RADIUS_M).coherentRegionScaleM();
        assertEquals("BODY-20: a body's tail takes its rate from its own L",
                MagnetotailDerivation.eventRatePerSecond(derivedL),
                tail.get().events().ratePerSecond(), 0d);
        assertEquals("BODY-20: the Earth-like body's derived rate is the anchor's",
                4.8d / DAY_SECONDS, tail.get().events().ratePerSecond(),
                4.8d / DAY_SECONDS * 1e-8d);

        Optional<PlanetaryDipole> jupiterlike = MagnetosphereDerivation.derive(318d, 11.2d, 9_840L,
                true, true, 5.2d, 1L);
        assertTrue("arrangement: the Jupiter-like bulk derives a dipole", jupiterlike.isPresent());
        Optional<Magnetotail> giant = MagnetotailDerivation.deriveForBody(jupiterlike.get(),
                starOneAuAlongX(), 5L, 3.6d);
        assertTrue("arrangement: the Jupiter-like dipole rises above its surface", giant.isPresent());
        double giantDerivedL = tailMember(giant.get(), 100d * 11.2d * EARTH_RADIUS_M)
                .coherentRegionScaleM();
        assertEquals("BODY-20: the giant's tail takes its rate from its own L",
                MagnetotailDerivation.eventRatePerSecond(giantDerivedL),
                giant.get().events().ratePerSecond(), 0d);

        for (double bad : new double[]{0d, -100d * EARTH_RADIUS_M, Double.NaN,
                Double.POSITIVE_INFINITY}) {
            try {
                MagnetotailDerivation.eventRatePerSecond(bad);
                fail("BODY-20: a non-positive or non-finite length must throw: " + bad);
            } catch (IllegalArgumentException expected) {
                assertTrue("BODY-20: the refusal names the length",
                        expected.getMessage().contains("length"));
            }
        }
    }

    /**
     * BODY-21: the schedule partitions exactly and survives reload. The same construction inputs
     * built twice answer identically (a reload evaluates the same function, never a reroll); for
     * every slicing — boundary-aligned cuts, interior cuts, the window's own ends, and the starts
     * of real events — the starts in {@code [a, b)} and {@code [b, c)} are exactly the starts in
     * {@code [a, c)}, including negative ticks; a zero-rate tail has no events, no liveness and no
     * envelope anywhere; and a degenerate interval is empty.
     */
    @Pins("BODY-21")
    @RedWitness(member = "TailEventModel#eventStartsBetween",
            at = "if (s >= fromInclusive && s < toExclusive) {",
            replacedBy = "if (s >= fromInclusive && s <= toExclusive) {",
            fails = "BODY-21: the schedule partitions exactly", on = "2026-12-23")
    @Test
    public void tailEventSchedulePartitionsExactlyAndSurvivesReload() {
        long q = 1000L;
        double rate = 0.5d / (q * 3.6d);
        TailEventModel model = TailEventModel.of(7L, rate, 3600d, 3.6d);
        assertEquals("arrangement: the quantum is one thousand ticks", q, model.durationTicks());

        TailEventModel reloaded = TailEventModel.of(7L, rate, 3600d, 3.6d);
        for (long[] span : new long[][]{{-3L * q, 12L * q}, {0L, 5L * q}, {-12_345L, -1L},
                {q - 5L, 2L * q + 7L}}) {
            assertEquals("BODY-21: a reload evaluates the identical function on [" + span[0]
                            + ", " + span[1] + ")", model.eventStartsBetween(span[0], span[1]),
                    reloaded.eventStartsBetween(span[0], span[1]));
        }

        long lo = -3L * q;
        long hi = 12L * q;
        List<Long> whole = model.eventStartsBetween(lo, hi);
        requireArranged("the span holds events to cut at (found " + whole.size() + ")",
                !whole.isEmpty());
        List<Long> cuts = new ArrayList<>();
        for (long k = -3L; k <= 12L; k++) {
            cuts.add(k * q);
        }
        cuts.add(lo + 1L);
        cuts.add(lo + q / 2L);
        cuts.add(0L);
        cuts.add(hi - 1L);
        cuts.addAll(whole);
        for (Long cut : cuts) {
            long b = cut;
            List<Long> left = model.eventStartsBetween(lo, b);
            List<Long> right = model.eventStartsBetween(b, hi);
            List<Long> merged = new ArrayList<>(left);
            merged.addAll(right);
            Collections.sort(merged);
            assertEquals("BODY-21: the schedule partitions exactly at cut " + b + " ("
                    + left.size() + "+" + right.size() + " against " + whole.size() + ")",
                    whole, merged);
        }
        // three consecutive slices of the same window
        long c1 = lo + q / 2L;
        long c2 = lo + q + 137L;
        List<Long> triple = new ArrayList<>(model.eventStartsBetween(lo, c1));
        triple.addAll(model.eventStartsBetween(c1, c2));
        triple.addAll(model.eventStartsBetween(c2, hi));
        Collections.sort(triple);
        assertEquals("BODY-21: three consecutive slices partition the same window", whole, triple);
        assertTrue("BODY-21: a degenerate interval is empty",
                model.eventStartsBetween(c1, c1).isEmpty() && model.eventStartsBetween(c2, c1).isEmpty());

        TailEventModel quiet = TailEventModel.of(7L, 0d, 3600d, 3.6d);
        assertTrue("BODY-21: a zero-rate tail has no events anywhere",
                quiet.eventStartsBetween(-10L * q, 10L * q).isEmpty());
        assertTrue("BODY-21: a zero-rate tail is live nowhere",
                !quiet.eventLiveAt(0L) && !quiet.eventLiveAt(-4_321L));
        assertEquals("BODY-21: a zero-rate tail carries no envelope", 0d, quiet.envelopeAt(123L), 0d);
    }

    /**
     * BODY-21: per-quantum counts follow the Poisson mean and variance in both draw paths. With
     * one tick per quantum the starts themselves are the per-quantum counts; the small-mean leg
     * (mu = 0.2, twenty thousand quanta) walks the Knuth product path and the large-mean leg
     * (mu = 25, five thousand quanta) the transformed-rejection path, each held inside ten
     * standard errors of its mean and variance.
     */
    @Pins("BODY-21")
    @RedWitness(member = "TailEventModel#drawPoisson",
            at = "double limit = Math.exp(-muPerQuantum);",
            replacedBy = "double limit = Math.exp(-2d * muPerQuantum);",
            fails = "BODY-21: the small-mu (Knuth) counts' mean is the quantum mean", on = "2026-12-23")
    @Test
    public void tailEventCountsFollowPoissonMeanAndVariance() {
        int nSmall = 20_000;
        double muSmall = 0.2d;
        TailEventModel small = TailEventModel.of(11L, muSmall / 3.6d, 3.6d, 3.6d);
        assertEquals("arrangement: the small-mean model's quantum is one tick", 1L,
                small.durationTicks());
        int[] countsSmall = new int[nSmall];
        for (Long start : small.eventStartsBetween(0L, nSmall)) {
            countsSmall[start.intValue()]++;
        }
        assertPoissonMeanAndVariance("small-mu (Knuth)", countsSmall, nSmall, muSmall);

        int nLarge = 5_000;
        double muLarge = 25d;
        TailEventModel large = TailEventModel.of(13L, muLarge / 3.6d, 3.6d, 3.6d);
        assertEquals("arrangement: the large-mean model's quantum is one tick", 1L,
                large.durationTicks());
        int[] countsLarge = new int[nLarge];
        for (Long start : large.eventStartsBetween(0L, nLarge)) {
            countsLarge[start.intValue()]++;
        }
        assertPoissonMeanAndVariance("large-mu (PTRS)", countsLarge, nLarge, muLarge);
    }

    /** Ten-standard-error bounds on a per-quantum count array's mean and sample variance. */
    private static void assertPoissonMeanAndVariance(String label, int[] counts, int n, double mu) {
        double sum = 0d;
        for (int count : counts) {
            sum += count;
        }
        double mean = sum / n;
        double variance = 0d;
        for (int count : counts) {
            variance += (count - mean) * (count - mean);
        }
        variance /= (n - 1);
        assertTrue("BODY-21: the " + label + " counts' mean is the quantum mean: mean " + mean
                + " against mu " + mu, Math.abs(mean - mu) <= 10d * Math.sqrt(mu / n));
        assertTrue("BODY-21: the " + label + " counts' variance is the quantum mean: variance "
                + variance + " against mu " + mu,
                Math.abs(variance - mu) <= 10d * Math.sqrt(2d * mu * mu / (n - 1)));
    }

    /**
     * BODY-22: an event modulates the local profile without moving the structure. One hand-built
     * Earth dipole, one quiet tail (rate 0) and one evented tail of the same geometry; an isolated
     * event's start tick is live with a zero envelope, the envelope peaks at unity mid-event, and
     * at that peak the sheet thins to half its quiet width, the lobe amplitude rises by the
     * variability and the flow triples — each through the same sech² profile, against this test's
     * own Harris arithmetic — while every structural scale the member reports is what the tail IS,
     * a quiet tick of the evented tail is bit-identical to the zero-rate tail, and the sheet
     * neighbourhood keeps qualifying through the event.
     */
    @Pins("BODY-22")
    @RedWitness(verdict = "the sheet thins", member = "Magnetotail#at",
            at = "double effectiveHalfThicknessM = sheetHalfThicknessM * (1d - 0.5d * envelope);",
            replacedBy = "double effectiveHalfThicknessM = sheetHalfThicknessM;",
            fails = "BODY-22: the sheet thins at envelope peak", on = "2026-12-23")
    @RedWitness(verdict = "the lobe rises", member = "Magnetotail#at",
            at = "double effectiveLobeFieldT = lobeFieldT * (1d + fieldVariability * envelope);",
            replacedBy = "double effectiveLobeFieldT = lobeFieldT;",
            fails = "BODY-22: the lobe amplitude rises with the envelope", on = "2026-12-23")
    @RedWitness(verdict = "the flow quickens", member = "Magnetotail#at",
            at = "double flowKmPerS = sheetFlowKmPerS * (1d + 2d * envelope) * sechSquared;",
            replacedBy = "double flowKmPerS = sheetFlowKmPerS * (1d + envelope) * sechSquared;",
            fails = "BODY-22: the sheet flow quickens with the envelope", on = "2026-12-23")
    @Test
    public void tailEnvelopeModulatesLocalProfileWithoutMovingStructuralScales() {
        PlanetaryDipole dipole = PlanetaryDipole.of(7.72e22d, new Vector3d(0d, 0d, 1d), new Vector3d(),
                EARTH_RADIUS_M, 0d, 2e-9d);
        Optional<Magnetotail> quietTail = MagnetotailDerivation.derive(dipole, starOneAuAlongX(),
                1L, 0d, 3.6d);
        assertTrue("arrangement: the dipole rises above its surface", quietTail.isPresent());
        double nose = tailStart(quietTail.get(), EARTH_RADIUS_M, 20d * EARTH_RADIUS_M);
        double lobeField = 0.22d * 2d * 1e-7d * 7.72e22d / (nose * nose * nose);

        long q = 1000L;
        Optional<Magnetotail> evented = MagnetotailDerivation.derive(dipole, starOneAuAlongX(), 1L,
                0.5d / (q * 3.6d), 3.6d);
        assertTrue("arrangement: the evented tail derives", evented.isPresent());
        assertEquals("arrangement: the event duration is one hour", 3600d,
                evented.get().events().durationS(), 1e-9d);
        assertEquals("arrangement: the quantum is one thousand ticks", q,
                evented.get().events().durationTicks());

        List<Long> starts = evented.get().events().eventStartsBetween(0L, 400L * q);
        List<Long> isolated = new ArrayList<>();
        for (Long start : starts) {
            if (evented.get().events().eventStartsBetween(start - 2L * q, start + 3L * q).size() == 1) {
                isolated.add(start);
            }
        }
        requireArranged("the seeded schedule holds an isolated event (of " + starts.size()
                + " starts)", !isolated.isEmpty());
        long start = isolated.get(0);
        long peak = start + q / 2L;
        List<Long> quietTicks = new ArrayList<>();
        for (long candidate = start - 2L * q;
             candidate > start - 40L * q && quietTicks.size() < 5;
             candidate -= q / 4L) {
            if (!evented.get().events().eventLiveAt(candidate)) {
                quietTicks.add(candidate);
            }
        }
        requireArranged("a quiet tick stands clear of every event (checked from " + (start - 2L * q)
                + " back)", !quietTicks.isEmpty());
        long quietTick = quietTicks.get(0);

        assertTrue("BODY-22: an event is live at its start tick",
                evented.get().events().eventLiveAt(start));
        assertEquals("BODY-22: an event's envelope at its start tick is zero", 0d,
                evented.get().events().envelopeAt(start), 0d);
        assertEquals("BODY-22: the envelope peaks at unity mid-event", 1d,
                evented.get().events().envelopeAt(peak), 1e-12d);

        double delta = tailMember(quietTail.get(), 20d * EARTH_RADIUS_M).sheetHalfThicknessM();
        double variability = 4e-9d / lobeField;
        double z = 0.3d * delta;
        Vector3d point = new Vector3d(-20d * EARTH_RADIUS_M, 0d, z);
        Vector3dc axis = new Vector3d(0d, 0d, 1d);
        Optional<LocalMagnetotail> quietHere = quietTail.get().at(point, quietTick, axis);
        Optional<LocalMagnetotail> eventedQuiet = evented.get().at(point, quietTick, axis);
        Optional<LocalMagnetotail> eventedPeak = evented.get().at(point, peak, axis);
        assertTrue("arrangement: the point is in the tail on all three reads",
                quietHere.isPresent() && eventedQuiet.isPresent() && eventedPeak.isPresent());

        assertEquals("BODY-22: a quiet tick of the evented tail is the zero-rate tail (field x)",
                quietHere.get().field().x(), eventedQuiet.get().field().x(), 0d);
        assertEquals("BODY-22: a quiet tick of the evented tail is the zero-rate tail (field y)",
                quietHere.get().field().y(), eventedQuiet.get().field().y(), 0d);
        assertEquals("BODY-22: a quiet tick of the evented tail is the zero-rate tail (field z)",
                quietHere.get().field().z(), eventedQuiet.get().field().z(), 0d);
        assertEquals("BODY-22: a quiet tick of the evented tail is the zero-rate tail (density)",
                quietHere.get().plasmaDensityPerCm3(), eventedQuiet.get().plasmaDensityPerCm3(), 0d);
        assertEquals("BODY-22: a quiet tick of the evented tail is the zero-rate tail (flow)",
                quietHere.get().plasmaFlowKmPerS(), eventedQuiet.get().plasmaFlowKmPerS(), 0d);

        double halfEff = delta * 0.5d;
        double tanhPeak = Math.tanh(z / halfEff);
        double sechSquaredPeak = 1d - tanhPeak * tanhPeak;
        double lobeEff = lobeField * (1d + variability);
        assertEquals("BODY-22: the sheet thins at envelope peak (the density blends across the"
                        + " narrowed sheet)", 0.05d + 0.45d * sechSquaredPeak,
                eventedPeak.get().plasmaDensityPerCm3(), 1e-9d);
        assertEquals("BODY-22: the lobe amplitude rises with the envelope (the local field)",
                lobeEff * tanhPeak, eventedPeak.get().field().x(), lobeEff * tanhPeak * 1e-9d);
        assertEquals("BODY-22: the sheet flow quickens with the envelope",
                300d * 3d * sechSquaredPeak, eventedPeak.get().plasmaFlowKmPerS(),
                300d * 3d * sechSquaredPeak * 1e-9d);
        assertTrue("BODY-22: the peak field stands well away from the quiet one (the event"
                        + " actually modulates)",
                Math.abs(eventedPeak.get().field().x() - eventedQuiet.get().field().x())
                        > 0.2d * lobeField);

        assertEquals("BODY-22: L is what the tail IS", eventedQuiet.get().coherentRegionScaleM(),
                eventedPeak.get().coherentRegionScaleM(), 0d);
        assertEquals("BODY-22: tau is what the tail IS", eventedQuiet.get().eventDurationS(),
                eventedPeak.get().eventDurationS(), 0d);
        assertEquals("BODY-22: delta is what the tail IS", eventedQuiet.get().sheetHalfThicknessM(),
                eventedPeak.get().sheetHalfThicknessM(), 0d);
        assertEquals("BODY-22: the variability is what the tail IS",
                eventedQuiet.get().fieldVariability(), eventedPeak.get().fieldVariability(), 0d);
        assertEquals("BODY-22: the structure matches the zero-rate tail's",
                quietHere.get().coherentRegionScaleM(),
                eventedPeak.get().coherentRegionScaleM(), 0d);

        PlanetEnvironment env = PlanetEnvironment.of(Optional.of(dipole), Optional.empty(),
                Optional.of(evented.get()), DAY_TICKS, 0d);
        assertTrue("BODY-22: the sheet neighbourhood qualifies on the quiet tick",
                MagnetotailPredicate.qualifies(env.sample(point, quietTick), 0.5d));
        assertTrue("BODY-22: the sheet neighbourhood still qualifies at envelope peak",
                MagnetotailPredicate.qualifies(env.sample(point, peak), 0.5d));
    }
}
