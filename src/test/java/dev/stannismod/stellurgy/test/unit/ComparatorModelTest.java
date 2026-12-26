package dev.stannismod.stellurgy.test.unit;

import dev.stannismod.stellurgy.environment.ComparatorModel;
import dev.stannismod.stellurgy.environment.ControlConfiguration;
import dev.stannismod.stellurgy.environment.EnvironmentSampler;
import dev.stannismod.stellurgy.environment.EventTriggerLaw;
import dev.stannismod.stellurgy.environment.GravityCompanion;
import dev.stannismod.stellurgy.environment.GravityFamily;
import dev.stannismod.stellurgy.environment.LocalEnvironment;
import dev.stannismod.stellurgy.environment.LocalGravity;
import dev.stannismod.stellurgy.environment.LocalMagnetotail;
import dev.stannismod.stellurgy.environment.PlanetaryDipole;
import dev.stannismod.stellurgy.environment.PlanetEnvironment;
import dev.stannismod.stellurgy.environment.TrappedDose;
import dev.stannismod.stellurgy.measurement.MeasurementCondition;
import dev.stannismod.stellurgy.measurement.MeasurementRecord;
import dev.stannismod.stellurgy.measurement.MeasuredQuantity;
import dev.stannismod.stellurgy.test.MinecraftBootstrap;
import dev.stannismod.stellurgy.test.contract.Pins;
import dev.stannismod.stellurgy.test.contract.RedWitness;
import org.joml.Matrix3d;
import org.joml.Matrix3dc;
import org.joml.Vector3d;
import org.joml.Vector3dc;
import org.junit.BeforeClass;
import org.junit.Test;

import java.lang.reflect.Method;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import java.util.Optional;
import java.util.OptionalLong;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertTrue;
import static org.junit.Assert.fail;

/**
 * Pins C37's pure measurement model (`CMP-13`..`CMP-23`, `CMP-28`..`CMP-29`). The analytic oracle computes the tidal
 * tensor from `mu/r^3 (3 d_i d_j / r^2 - delta_ij)` summed over stated point masses, contracts `K = T:T`
 * as an explicit nine-term Frobenius sum, takes central second differences over a stated 10 km step,
 * computes `B` from the point dipole field `B = 1e-7 m (3(m^r_hat) r_hat - m_hat) / |r|^3` and combines
 * `y = A_g X_g + A_e X_e` with C33 DIFF-4's stated amplitudes `7.4e20` and `1.9e17` — never calling
 * `DifferentialResponse`, `GravityFamily` or `GradiometerNoise` to compute an expected number.
 *
 * <p>Tolerance for `value` vs analytic `y`: the central second difference subtracts three nearly equal
 * `K` (or `I`) values whose leading difference is of order `(s/r)^2` of `K` (at our fixture separations
 * `s/r` is around 1e-3 to 1e-4, so cancellation amplification is ~1e4 to 1e5 times double round-off
 * ~2.2e-16, i.e. below ~1e-11 relative). A relative tolerance of 1e-6 sits five orders of magnitude
 * above round-off and far below any physical or systematic term it could hide.</p>
 */
public class ComparatorModelTest {

    /** A constant: C33 DIFF-4 stated gravitational response amplitude, m² s². */
    private static final double A_G = 7.4e20d;
    /** A constant: C33 DIFF-4 stated electromagnetic response amplitude, m² s⁻² T⁻². */
    private static final double A_E = 1.9e17d;
    /** A constant: C33 DIFF-1 discretisation step, metres (10 km), stated independently. */
    private static final double STEP_M = 10000d;
    /** A constant: C33 DIFF-4 environment tick length in seconds. */
    private static final double SECONDS_PER_TICK = 3.6d;
    /** A constant: benchmark gradient ASD in s⁻² per √Hz (20 mE/√Hz), stated independently. */
    private static final double REF_ASD = 2e-11d;
    /** A constant: reference baseline of the benchmark ASD in metres, stated independently. */
    private static final double REF_BASELINE_M = 0.5d;
    /** A constant: vacuum permeability over 4π in SI, tesla m² per A. */
    private static final double MU0_OVER_4PI = 1e-7d;
    /** A constant: gravitational constant in SI, m³ kg⁻¹ s⁻². */
    private static final double G_SI = 6.674e-11d;

    @BeforeClass
    public static void bootstrapVanilla() {
        MinecraftBootstrap.ensure();
    }

    /** First-principles fixture of point masses and one tilted offset dipole, sampled at tick 0. */
    private static final class OracleFixture {
        final double ownMu;
        final double[] compMus;
        final double[][] compPositions;
        final double moment;
        final double[] dipAxis;
        final double[] dipOffset;
        final double bodyRadiusM;
        final PlanetEnvironment environment;

        OracleFixture(double ownMu, double[] compMus, double[][] compPositions,
                      double moment, double[] rawDipAxis, double[] dipOffset, double bodyRadiusM) {
            this.ownMu = ownMu;
            this.compMus = compMus;
            this.compPositions = compPositions;
            this.moment = moment;
            this.dipAxis = unit(rawDipAxis);
            this.dipOffset = dipOffset.clone();
            this.bodyRadiusM = bodyRadiusM;
            List<GravityCompanion> companions = new ArrayList<>();
            for (int i = 0; i < compMus.length; i++) {
                companions.add(GravityCompanion.fixed(compMus[i],
                        new Vector3d(compPositions[i][0], compPositions[i][1], compPositions[i][2])));
            }
            PlanetaryDipole dipole = PlanetaryDipole.of(moment, new Vector3d(rawDipAxis), new Vector3d(dipOffset),
                    bodyRadiusM, 1e5d, 5e-9d);
            this.environment = PlanetEnvironment.of(Optional.of(dipole),
                    Optional.of(GravityFamily.of(ownMu, companions)),
                    Optional.empty(), 24000d, 0d);
        }

        EnvironmentSampler sampler() {
            return environment::sample;
        }

        /** Tidal tensor T_ij = Σ mu/r³ (3 d_i d_j / r² − δ_ij) from every point mass. */
        double[][] tidalAt(double px, double py, double pz) {
            double[][] t = new double[3][3];
            double[] pxArr = {px, py, pz};
            accumulateTidal(t, pxArr, 0d, 0d, 0d, ownMu);
            for (int k = 0; k < compMus.length; k++) {
                accumulateTidal(t, pxArr, compPositions[k][0], compPositions[k][1], compPositions[k][2], compMus[k]);
            }
            return t;
        }

        double kAt(double px, double py, double pz) {
            double[][] t = tidalAt(px, py, pz);
            double sum = 0d;
            for (int i = 0; i < 3; i++) {
                for (int j = 0; j < 3; j++) {
                    sum += t[i][j] * t[i][j];
                }
            }
            return sum;
        }

        double axialTidalAt(double px, double py, double pz, double[] unitAxis) {
            double[][] t = tidalAt(px, py, pz);
            double sum = 0d;
            for (int i = 0; i < 3; i++) {
                for (int j = 0; j < 3; j++) {
                    sum += unitAxis[i] * unitAxis[j] * t[i][j];
                }
            }
            return sum;
        }

        double maxwellIAt(double px, double py, double pz, boolean fieldOff) {
            if (fieldOff) {
                return 0d;
            }
            double rx = px - dipOffset[0];
            double ry = py - dipOffset[1];
            double rz = pz - dipOffset[2];
            double d = Math.sqrt(rx * rx + ry * ry + rz * rz);
            double mDotR = (dipAxis[0] * rx + dipAxis[1] * ry + dipAxis[2] * rz) / d;
            double k = MU0_OVER_4PI * moment / (d * d * d);
            double bx = k * (3d * mDotR * (rx / d) - dipAxis[0]);
            double by = k * (3d * mDotR * (ry / d) - dipAxis[1]);
            double bz = k * (3d * mDotR * (rz / d) - dipAxis[2]);
            return bx * bx + by * by + bz * bz;
        }

        /** Returns {X_g, X_e, tAxial, yPhi} along `axis` around `(px,py,pz)` at 10 km step. */
        double[] responseAt(double px, double py, double pz, double[] axis, boolean fieldOff) {
            double[] n = unit(axis);
            double xm = px - STEP_M * n[0], ym = py - STEP_M * n[1], zm = pz - STEP_M * n[2];
            double xp = px + STEP_M * n[0], yp = py + STEP_M * n[1], zp = pz + STEP_M * n[2];
            double xg = -(kAt(xp, yp, zp) - 2d * kAt(px, py, pz) + kAt(xm, ym, zm)) / (STEP_M * STEP_M);
            double xe = -(maxwellIAt(xp, yp, zp, fieldOff) - 2d * maxwellIAt(px, py, pz, fieldOff)
                    + maxwellIAt(xm, ym, zm, fieldOff)) / (STEP_M * STEP_M);
            double tAxial = axialTidalAt(px, py, pz, n);
            return new double[]{xg, xe, tAxial, A_G * xg + A_E * xe};
        }
    }

    private static void accumulateTidal(double[][] t, double[] p,
                                        double mx, double my, double mz, double mu) {
        double dx = p[0] - mx, dy = p[1] - my, dz = p[2] - mz;
        double r2 = dx * dx + dy * dy + dz * dz;
        double r = Math.sqrt(r2);
        double muOverR3 = mu / (r2 * r);
        double[] d = {dx, dy, dz};
        for (int i = 0; i < 3; i++) {
            for (int j = 0; j < 3; j++) {
                t[i][j] += muOverR3 * (3d * d[i] * d[j] / r2 - (i == j ? 1d : 0d));
            }
        }
    }

    private static double[] unit(double[] v) {
        double len = Math.sqrt(v[0] * v[0] + v[1] * v[1] + v[2] * v[2]);
        return new double[]{v[0] / len, v[1] / len, v[2] / len};
    }

    private static OracleFixture standardFixture() {
        return new OracleFixture(
                3.986e14d,
                new double[]{4.9e12d, 1.2e11d},
                new double[][]{{-3.0e8d, 5.0e7d, 2.0e7d}, {1.0e7d, -8.0e6d, 4.0e7d}},
                8.0e22d,
                new double[]{0.25d, -0.4d, 0.88d},
                new double[]{1.2e5d, -8.0e4d, 5.0e4d},
                6.4e6d);
    }

    private static MeasurementCondition conditionOf(MeasurementRecord record, String key) {
        MeasurementCondition found = null;
        for (MeasurementCondition c : record.conditions()) {
            if (c.key().equals(key) && found == null) {
                found = c;
            }
        }
        return found;
    }

    private static LocalEnvironment uniformSample(Vector3dc field, Matrix3dc tidal) {
        try {
            Method gravityOf = LocalGravity.class.getDeclaredMethod("of", Vector3dc.class, Matrix3dc.class);
            gravityOf.setAccessible(true);
            LocalGravity gravity = (LocalGravity) gravityOf.invoke(null, new Vector3d(0.01d, 0d, 0d), tidal);
            Method envOf = LocalEnvironment.class.getDeclaredMethod("of", Vector3dc.class, TrappedDose.class,
                    LocalGravity.class, LocalMagnetotail.class);
            envOf.setAccessible(true);
            return (LocalEnvironment) envOf.invoke(null, field, null, gravity, null);
        } catch (ReflectiveOperationException e) {
            throw new AssertionError("cannot construct a stated LocalEnvironment fixture", e);
        }
    }

    private static double analyticUncertainty(double baselineM, long windowTicks, double iso,
                                              double tAxial, double leak) {
        double windowS = windowTicks * SECONDS_PER_TICK;
        double asd = REF_ASD * (REF_BASELINE_M / baselineM);
        double random = asd / Math.sqrt(windowS);
        double floor = (leak / (1d + iso)) * Math.abs(tAxial);
        return Math.sqrt(random * random + floor * floor);
    }

    // ── CMP-13 ────────────────────────────────────────────────────────────────────

    @Test
    @Pins("CMP-13")
    @RedWitness(member = "ComparatorModel#gradientAsdS2PerSqrtHz",
            at = "GradiometerNoise.ASD_S2_PER_SQRT_HZ * (REFERENCE_BASELINE_M / baselineM)",
            replacedBy = "GradiometerNoise.ASD_S2_PER_SQRT_HZ",
            fails = "CMP13 gradient ASD halves when baseline doubles",
            on = "2026-12-22")
    public void gradientAsdScalesInverselyWithBaseline() {
        assertEquals("CMP13 gradient ASD at reference baseline", REF_ASD,
                ComparatorModel.gradientAsdS2PerSqrtHz(0.5d), 1e-30d);
        assertEquals("CMP13 gradient ASD halves when baseline doubles", 1e-11d,
                ComparatorModel.gradientAsdS2PerSqrtHz(1.0d), 1e-26d);
        assertEquals("CMP13 gradient ASD scales with arbitrary baseline", REF_ASD * (0.5d / 7.3d),
                ComparatorModel.gradientAsdS2PerSqrtHz(7.3d), 1e-26d);
        try {
            ComparatorModel.gradientAsdS2PerSqrtHz(0d);
            fail("zero baseline must throw IllegalArgumentException");
        } catch (IllegalArgumentException expected) {
            assertTrue("zero baseline refusal names baseline", expected.getMessage().contains("baseline"));
        }
    }

    // ── CMP-14 ────────────────────────────────────────────────────────────────────

    @Test
    @Pins("CMP-14")
    @RedWitness(member = "ComparatorModel#randomFloorS2",
            at = "gradientAsdS2PerSqrtHz(baselineM) / Math.sqrt(windowS)",
            replacedBy = "gradientAsdS2PerSqrtHz(baselineM) / windowS",
            fails = "CMP14 random floor at window seconds",
            on = "2026-12-22")
    public void randomFloorFallsAsInverseSquareRootOfWindow() {
        double baseline = 2.0d;
        double windowS = 16.0d;
        double asd = REF_ASD * (REF_BASELINE_M / baseline);
        assertEquals("CMP14 random floor at window seconds", asd / Math.sqrt(windowS),
                ComparatorModel.randomFloorS2(baseline, windowS), 1e-27d);
        assertEquals("CMP14 four times window halves random floor",
                ComparatorModel.randomFloorS2(baseline, windowS) * 0.5d,
                ComparatorModel.randomFloorS2(baseline, windowS * 4d), 1e-27d);
        try {
            ComparatorModel.randomFloorS2(baseline, 0d);
            fail("zero window must throw IllegalArgumentException");
        } catch (IllegalArgumentException expected) {
            assertTrue("zero window refusal names window", expected.getMessage().contains("window"));
        }
    }

    // ── CMP-15 ────────────────────────────────────────────────────────────────────

    @Test
    @Pins("CMP-15")
    @RedWitness(member = "ComparatorModel#systematicFloorS2",
            at = "(leakFraction / (1d + isolationUnits)) * Math.abs(classicalAxialTidalS2)",
            replacedBy = "leakFraction * Math.abs(classicalAxialTidalS2)",
            fails = "CMP15 systematic floor suppressed by isolation",
            on = "2026-12-22")
    public void systematicFloorScalesWithIsolationAndCombinesInQuadrature() {
        double leak = 0.02d;
        double tAxial = -3.5e-7d;
        double floorIso4 = (leak / (1d + 4d)) * Math.abs(tAxial);
        assertEquals("CMP15 systematic floor suppressed by isolation", floorIso4,
                ComparatorModel.systematicFloorS2(4d, tAxial, leak), 1e-24d);
        assertEquals("CMP15 systematic floor takes axial magnitude", floorIso4,
                ComparatorModel.systematicFloorS2(4d, -tAxial, leak), 1e-24d);
        assertEquals("CMP15 zero isolation leaves base leakage", leak * Math.abs(tAxial),
                ComparatorModel.systematicFloorS2(0d, tAxial, leak), 1e-22d);

        double baseline = 5d;
        long ticks = 30L;
        double windowS = ticks * SECONDS_PER_TICK;
        double random = (REF_ASD * (REF_BASELINE_M / baseline)) / Math.sqrt(windowS);
        double quad = Math.sqrt(random * random + floorIso4 * floorIso4);
        assertEquals("CMP15 uncertainty combines in quadrature", quad,
                ComparatorModel.uncertaintyS2(baseline, windowS, 4d, tAxial, leak), 1e-24d);
        assertTrue("CMP15 quadrature below linear sum", quad < random + floorIso4);
    }

    // ── CMP-16 ────────────────────────────────────────────────────────────────────

    @Test
    @Pins("CMP-16")
    @RedWitness(member = "ComparatorModel#windowTicksForTargetUncertainty",
            at = "if (targetUncertaintyS2 <= floor) {",
            replacedBy = "if (Boolean.FALSE) {",
            fails = "CMP16 below-floor target refused",
            on = "2026-12-22")
    public void targetWindowSolverFindsShortestWindowAndRefusesBelowFloor() {
        double baseline = 4d;
        double iso = 3d;
        double tAxial = 4e-8d;
        double leak = 0.04d;
        double floor = (leak / (1d + iso)) * Math.abs(tAxial);
        assertTrue("fixture systematic floor positive", floor > 0d);

        OptionalLong below = ComparatorModel.windowTicksForTargetUncertainty(0.5d * floor, baseline, iso,
                tAxial, leak, SECONDS_PER_TICK);
        assertFalse("CMP16 below-floor target refused", below.isPresent());
        OptionalLong atFloor = ComparatorModel.windowTicksForTargetUncertainty(floor, baseline, iso,
                tAxial, leak, SECONDS_PER_TICK);
        assertFalse("CMP16 exact-floor target refused", atFloor.isPresent());
        assertFalse("CMP16 zero target refused", ComparatorModel.windowTicksForTargetUncertainty(0d,
                baseline, iso, tAxial, leak, SECONDS_PER_TICK).isPresent());
        assertFalse("CMP16 NaN target refused", ComparatorModel.windowTicksForTargetUncertainty(Double.NaN,
                baseline, iso, tAxial, leak, SECONDS_PER_TICK).isPresent());

        double target = floor * 1.5d + REF_ASD;
        OptionalLong found = ComparatorModel.windowTicksForTargetUncertainty(target, baseline, iso,
                tAxial, leak, SECONDS_PER_TICK);
        assertTrue("CMP16 reachable target returns a window", found.isPresent());
        long n = found.getAsLong();
        assertTrue("CMP16 window length at least one tick", n >= 1L);
        double uAtN = analyticUncertainty(baseline, n, iso, tAxial, leak);
        assertTrue("CMP16 window at N reaches target: uN=" + uAtN + " target=" + target,
                uAtN <= target * (1d + 1e-12d));
        if (n > 1L) {
            double uAtPrev = analyticUncertainty(baseline, n - 1L, iso, tAxial, leak);
            assertTrue("CMP16 window is shortest whole-tick window: uPrev=" + uAtPrev + " target=" + target,
                    uAtPrev > target * (1d - 1e-12d));
        }
    }

    // ── CMP-17 ────────────────────────────────────────────────────────────────────

    @Test
    @Pins("CMP-17")
    @RedWitness(member = "ComparatorModel#rangeLimitS2",
            at = "baseRangeS2 + perModuleRangeS2 * rangeModules",
            replacedBy = "baseRangeS2 + perModuleRangeS2",
            fails = "CMP17 range limit at three modules",
            on = "2026-12-22")
    public void rangeLimitScalesLinearlyWithModules() {
        double base = 1e-11d;
        double perModule = 1e-8d;
        assertEquals("CMP17 range limit at three modules", base + 3d * perModule,
                ComparatorModel.rangeLimitS2(3d, base, perModule), 1e-21d);
        assertEquals("CMP17 range limit at zero modules", base,
                ComparatorModel.rangeLimitS2(0d, base, perModule), 1e-24d);
        assertEquals("CMP17 each added module adds exactly perModule",
                ComparatorModel.rangeLimitS2(2d, base, perModule) + perModule,
                ComparatorModel.rangeLimitS2(3d, base, perModule), 1e-21d);
        try {
            ComparatorModel.rangeLimitS2(-1d, base, perModule);
            fail("negative module count must throw");
        } catch (IllegalArgumentException expected) {
            assertTrue("negative modules message non-empty", expected.getMessage() != null);
        }
    }

    // ── CMP-18 ────────────────────────────────────────────────────────────────────

    @Test
    @Pins("CMP-18")
    @RedWitness(member = "ComparatorModel#read",
            at = "if (Math.abs(yPhi) > rangeLimitS2) {",
            replacedBy = "if (Boolean.FALSE) {",
            fails = "CMP18 over range status refused",
            on = "2026-12-22")
    public void overRangeRefusalProducesNoRecordAndKeepsResidual() {
        OracleFixture fx = standardFixture();
        double px = 1.4e7d, py = 2.2e6d, pz = -3.1e6d;
        double[] axis = {0.4d, 1.0d, -0.3d};
        double[] oracle = fx.responseAt(px, py, pz, axis, false);
        double yExpected = oracle[3];
        assertTrue("fixture expected y nonzero", Math.abs(yExpected) > 0d);

        ComparatorModel.Outcome refused = ComparatorModel.read(fx.sampler(), new Vector3d(px, py, pz),
                new Vector3d(axis[0], axis[1], axis[2]), 0L, 4d, 3d, 40L, SECONDS_PER_TICK,
                ControlConfiguration.NOMINAL, Math.abs(yExpected) * 0.5d, 0.01d, 1d, "comparator");
        assertEquals("CMP18 over range status refused", ComparatorModel.Status.OVER_RANGE, refused.status());
        assertEquals("CMP18 over range produces no record", null, refused.record());
        assertFalse("CMP18 refused outcome never resolved", refused.resolved());
        assertEquals("CMP18 refused outcome signal NO_READING", ComparatorModel.SignalState.NO_READING,
                refused.signalState());
        assertEquals("CMP18 over range reports residual for readout", yExpected, refused.residualS2(),
                Math.abs(yExpected) * 1e-6d);

        ComparatorModel.Outcome inside = ComparatorModel.read(fx.sampler(), new Vector3d(px, py, pz),
                new Vector3d(axis[0], axis[1], axis[2]), 0L, 4d, 3d, 40L, SECONDS_PER_TICK,
                ControlConfiguration.NOMINAL, Math.abs(yExpected) * 1.01d, 0.01d, 1d, "comparator");
        assertEquals("CMP18 within range records", ComparatorModel.Status.RECORDED, inside.status());
        assertNotNull("CMP18 within range record present", inside.record());
        assertEquals("CMP18 value is not clamped to range", yExpected, inside.record().value(),
                Math.abs(yExpected) * 1e-6d);
    }

    // ── CMP-19 ────────────────────────────────────────────────────────────────────

    @Test
    @Pins("CMP-19")
    @RedWitness(member = "ComparatorModel#read",
            at = "double yPhi = reading.yPhiS2();",
            replacedBy = "double yPhi = reading.yPhiS2() + reading.matterSystematicS2();",
            fails = "CMP19 record value equals analytic yPhi",
            on = "2026-12-22")
    public void readingMatchesAnalyticLawAndOmitsMatterFromValue() {
        OracleFixture fx = standardFixture();
        double px = 1.4e7d, py = 2.2e6d, pz = -3.1e6d;
        double[] axis = {0.4d, 1.0d, -0.3d};
        double baseline = 4d;
        long windowTicks = 40L;
        double[] oracle = fx.responseAt(px, py, pz, axis, false);
        double expectedY = oracle[3];
        double tolY = Math.abs(expectedY) * 1e-6d + 1e-18d;

        // Two point masses m at ±n̂·(L/2) along the reading axis contribute Σ G m (3·1 − 1)/(L/2)³ = 32 G m / L³.
        double effectiveMatter = Math.max(1e-10d, 1e-3d * Math.abs(expectedY));
        double chosenMass = effectiveMatter * (baseline * baseline * baseline) / (32d * G_SI);
        double expectedMatter = 32d * G_SI * chosenMass / (baseline * baseline * baseline);
        assertTrue("fixture matter systematic well above tolerance",
                Math.abs(expectedMatter) > 100d * tolY);

        Vector3d p = new Vector3d(px, py, pz);
        Vector3d nAxis = new Vector3d(axis[0], axis[1], axis[2]);
        ComparatorModel.Outcome nominal = ComparatorModel.read(fx.sampler(), p, nAxis, 0L, baseline, 3d,
                windowTicks, SECONDS_PER_TICK, ControlConfiguration.NOMINAL, 1d, 0.01d, chosenMass, null);
        assertEquals("CMP19 nominal recorded status", ComparatorModel.Status.RECORDED, nominal.status());
        MeasurementRecord rec = nominal.record();
        assertNotNull("CMP19 record produced", rec);
        assertEquals("CMP19 record value equals analytic yPhi", expectedY, rec.value(), tolY);
        MeasurementCondition matterCond = conditionOf(rec, "matterSystematic");
        assertNotNull("CMP19 matter condition present", matterCond);
        assertEquals("CMP19 matter budget condition value", expectedMatter,
                matterCond.value().getAsDouble(), expectedMatter * 1e-12d);
        assertTrue("CMP19 matter systematic is not added into value",
                Math.abs(rec.value() - (expectedY + expectedMatter)) > 50d * tolY);

        MeasuredQuantity q = rec.quantity();
        assertEquals("CMP19 quantity key", "gravityGradient", q.key());
        assertEquals("CMP19 quantity unit", "s^-2", q.unit());
        assertEquals("CMP19 quantity staleness", MeasuredQuantity.Staleness.STOCHASTIC, q.staleness());
        assertEquals("CMP19 record kind", MeasurementRecord.Kind.RAW_READING, rec.kind());
        assertEquals("CMP19 observation tick", 0L, rec.observedTick());
        assertEquals("CMP19 default origin comparator", "comparator", rec.origin());
        assertEquals("CMP19 uncertainty oracle", analyticUncertainty(baseline, windowTicks, 3d, oracle[2], 0.01d),
                rec.uncertainty(), rec.uncertainty() * 1e-9d);

        ComparatorModel.Outcome fieldOff = ComparatorModel.read(fx.sampler(), p, nAxis, 0L, baseline, 3d,
                windowTicks, SECONDS_PER_TICK, ControlConfiguration.FIELD_OFF, 1d, 0.01d, chosenMass,
                "station-comparator");
        assertEquals("CMP19 field off recorded", ComparatorModel.Status.RECORDED, fieldOff.status());
        assertEquals("CMP19 field off value is A_g X_g alone", A_G * oracle[0], fieldOff.record().value(),
                Math.max(Math.abs(A_G * oracle[0]) * 1e-6d, 1e-20d));
        assertEquals("CMP19 explicit origin kept", "station-comparator", fieldOff.record().origin());
        MeasurementCondition xeOff = conditionOf(fieldOff.record(), "X_e");
        assertNotNull("CMP19 X_e condition present", xeOff);
        assertEquals("CMP19 FIELD_OFF X_e is zero", 0d, xeOff.value().getAsDouble(), 0d);
        assertTrue("CMP19 NOMINAL and FIELD_OFF values differ at magnetised site",
                Math.abs(nominal.record().value() - fieldOff.record().value()) > 1e-12d);
    }

    // ── CMP-20 ────────────────────────────────────────────────────────────────────

    @Test
    @Pins("CMP-20")
    @RedWitness(member = "ComparatorModel#read",
            at = "MeasurementCondition.exact(CONDITION_BASELINE, UNIT_LENGTH_M, baselineM)",
            replacedBy = "MeasurementCondition.unquantified(CONDITION_BASELINE, UNIT_LENGTH_M, baselineM)",
            fails = "CMP20 exact baseline states zero uncertainty",
            on = "2026-12-22")
    @RedWitness(member = "ComparatorModel#read",
            note = "the systematicFloor condition was not recorded beside classicalAxialTidal",
            fails = "CMP20 seven conditions recorded expected:<7> but was:<6>",
            on = "2026-12-26")
    public void recordConditionsCarryExactAndUnquantifiedSemantics() {
        OracleFixture fx = standardFixture();
        double px = 1.4e7d, py = 2.2e6d, pz = -3.1e6d;
        double[] axis = {0.4d, 1.0d, -0.3d};
        double baseline = 4d;
        long windowTicks = 40L;
        double[] oracle = fx.responseAt(px, py, pz, axis, false);
        ComparatorModel.Outcome out = ComparatorModel.read(fx.sampler(), new Vector3d(px, py, pz),
                new Vector3d(axis[0], axis[1], axis[2]), 0L, baseline, 3d, windowTicks, SECONDS_PER_TICK,
                ControlConfiguration.NOMINAL, 1d, 0.01d, 2d, null);
        assertEquals("CMP20 recorded", ComparatorModel.Status.RECORDED, out.status());
        MeasurementRecord rec = out.record();
        assertEquals("CMP20 seven conditions recorded", 7, rec.conditions().size());

        MeasurementCondition baselineC = conditionOf(rec, "baseline");
        assertNotNull("CMP20 baseline condition present", baselineC);
        assertTrue("CMP20 exact baseline states zero uncertainty",
                baselineC.uncertainty().isPresent() && baselineC.uncertainty().getAsDouble() == 0d);
        assertEquals("CMP20 baseline unit", "m", baselineC.unit());
        assertEquals("CMP20 baseline value", baseline, baselineC.value().getAsDouble(), 1e-15d);

        MeasurementCondition dwellC = conditionOf(rec, "dwell");
        assertNotNull("CMP20 dwell condition present", dwellC);
        assertEquals("CMP20 dwell unit", "s", dwellC.unit());
        assertTrue("CMP20 exact dwell states zero uncertainty",
                dwellC.uncertainty().isPresent() && dwellC.uncertainty().getAsDouble() == 0d);
        assertEquals("CMP20 dwell value in seconds", windowTicks * SECONDS_PER_TICK,
                dwellC.value().getAsDouble(), 1e-12d);

        double kScale = fx.kAt(px, py, pz);
        double iScale = fx.maxwellIAt(px, py, pz, false);
        double roundFloorXg = 1e-13d * kScale / (STEP_M * STEP_M);
        double roundFloorXe = 1e-13d * iScale / (STEP_M * STEP_M);
        assertUnquantifiedCondition(rec, "X_g", "s^-4 m^-2", oracle[0],
                Math.abs(oracle[0]) * 1e-6d + roundFloorXg);
        assertUnquantifiedCondition(rec, "X_e", "T^2 m^-2", oracle[1],
                Math.abs(oracle[1]) * 1e-6d + roundFloorXe);
        assertUnquantifiedCondition(rec, "classicalAxialTidal", "s^-2", oracle[2],
                Math.max(1e-20d, Math.abs(oracle[2]) * 1e-9d));
        double expectedFloor = ComparatorModel.systematicFloorS2(3d, oracle[2], 0.01d);
        assertUnquantifiedCondition(rec, "systematicFloor", "s^-2", expectedFloor,
                Math.max(1e-20d, Math.abs(expectedFloor) * 1e-9d));
        MeasurementCondition matterC = conditionOf(rec, "matterSystematic");
        assertNotNull("CMP20 matter condition present", matterC);
        assertEquals("CMP20 matter unit", "s^-2", matterC.unit());
        assertFalse("CMP20 matter uncertainty unstated", matterC.uncertainty().isPresent());
    }

    private static void assertUnquantifiedCondition(MeasurementRecord rec, String key, String unit,
                                                    double expected, double tol) {
        MeasurementCondition c = conditionOf(rec, key);
        assertNotNull("condition present: " + key, c);
        assertEquals("condition unit for " + key, unit, c.unit());
        assertTrue("condition value present for " + key, c.value().isPresent());
        assertEquals("condition value for " + key, expected, c.value().getAsDouble(), tol);
        assertFalse("CMP20 unquantified condition uncertainty absent for " + key, c.uncertainty().isPresent());
    }

    // ── CMP-21 ────────────────────────────────────────────────────────────────────

    @Test
    @Pins("CMP-21")
    @RedWitness(member = "ComparatorModel#read",
            at = "Outcome.refused(Status.UNSUPPORTED_CONTROL,",
            replacedBy = "Outcome.refused(Status.NO_ENVIRONMENT,",
            fails = "CMP21 unsupported control status",
            on = "2026-12-22")
    public void unsupportedControlRefusesBeforeAnySample() {
        OracleFixture fx = standardFixture();
        for (ControlConfiguration control : new ControlConfiguration[]{
                ControlConfiguration.REVERSED_CURRENT, ControlConfiguration.DUMMY_LOAD}) {
            final int[] calls = {0};
            EnvironmentSampler counting = (pos, tick) -> {
                calls[0]++;
                return fx.sampler().sample(pos, tick);
            };
            ComparatorModel.Outcome out = ComparatorModel.read(counting, new Vector3d(1.4e7d, 2.2e6d, -3.1e6d),
                    new Vector3d(1d, 0.2d, 0d), 10L, 4d, 1d, 5L, SECONDS_PER_TICK, control,
                    1d, 0.01d, 1d, null);
            assertEquals("CMP21 unsupported control status", ComparatorModel.Status.UNSUPPORTED_CONTROL,
                    out.status());
            assertEquals("CMP21 refusal happens before any sample", 0, calls[0]);
            assertEquals("CMP21 refusal carries no record", null, out.record());
            assertTrue("CMP21 refusal names reason", out.reason() != null && !out.reason().isEmpty());
            assertEquals("CMP21 refusal signal state", ComparatorModel.SignalState.NO_READING,
                    out.signalState());
        }
    }

    // ── CMP-22 ────────────────────────────────────────────────────────────────────

    @Test
    @Pins("CMP-22")
    @RedWitness(member = "ComparatorModel#read",
            at = "Outcome.refused(Status.NO_ENVIRONMENT,",
            replacedBy = "Outcome.refused(Status.OVER_RANGE,",
            fails = "CMP22 missing gravity status",
            on = "2026-12-22")
    public void missingGravityOrNullSampleRefusesNoEnvironment() {
        PlanetaryDipole dipole = PlanetaryDipole.of(8e22d, new Vector3d(0d, 0d, 1d), new Vector3d(),
                6.4e6d, 1e5d, 5e-9d);
        PlanetEnvironment noGravity = PlanetEnvironment.of(Optional.of(dipole),
                Optional.<GravityFamily>empty(), Optional.empty(), 24000d, 0d);
        ComparatorModel.Outcome missing = ComparatorModel.read(noGravity::sample,
                new Vector3d(1.4e7d, 2.2e6d, -3.1e6d), new Vector3d(1d, 0.2d, 0d), 0L, 4d, 1d, 5L,
                SECONDS_PER_TICK, ControlConfiguration.NOMINAL, 1d, 0.01d, 1d, null);
        assertEquals("CMP22 missing gravity status", ComparatorModel.Status.NO_ENVIRONMENT, missing.status());
        assertEquals("CMP22 missing gravity produces no record", null, missing.record());
        assertEquals("CMP22 missing gravity signal state", ComparatorModel.SignalState.NO_READING,
                missing.signalState());
        assertTrue("CMP22 missing gravity reason stated", missing.reason() != null && !missing.reason().isEmpty());
        assertTrue("CMP22 missing gravity residual is NaN", Double.isNaN(missing.residualS2()));

        OracleFixture full = standardFixture();
        Vector3d centre = new Vector3d(1.4e7d, 2.2e6d, -3.1e6d);
        Vector3d nHat = new Vector3d(1d, 0d, 0d);
        Vector3d plusPoint = new Vector3d(centre).fma(STEP_M, nHat);
        EnvironmentSampler nullAtPlus = (pos, tick) -> {
            if (Math.abs(pos.x() - plusPoint.x()) < 1e-6d && Math.abs(pos.y() - plusPoint.y()) < 1e-6d
                    && Math.abs(pos.z() - plusPoint.z()) < 1e-6d) {
                return null;
            }
            return full.sampler().sample(pos, tick);
        };
        ComparatorModel.Outcome nullSample = ComparatorModel.read(nullAtPlus, centre, nHat, 0L, 4d, 1d, 5L,
                SECONDS_PER_TICK, ControlConfiguration.NOMINAL, 1d, 0.01d, 1d, null);
        assertEquals("CMP22 null sample status", ComparatorModel.Status.NO_ENVIRONMENT, nullSample.status());
        assertEquals("CMP22 null sample produces no record", null, nullSample.record());
    }

    // ── CMP-23 ────────────────────────────────────────────────────────────────────

    @Test
    @Pins("CMP-23")
    @RedWitness(member = "ComparatorModel.Outcome#signalState",
            at = "if (xG == 0d && xE == 0d) {",
            replacedBy = "if (Boolean.TRUE) {",
            fails = "CMP23 measured value signal state",
            on = "2026-12-22")
    public void signalStateDistinguishesMeasuredUnresolvedNullAndNoReading() {
        OracleFixture fx = standardFixture();
        Vector3d p = new Vector3d(1.4e7d, 2.2e6d, -3.1e6d);
        Vector3d axis = new Vector3d(0.4d, 1.0d, -0.3d);
        double[] o = fx.responseAt(p.x(), p.y(), p.z(), new double[]{0.4d, 1.0d, -0.3d}, false);

        ComparatorModel.Outcome measured = ComparatorModel.read(fx.sampler(), p, axis, 0L, 4d,
                1e6d, 200000L, SECONDS_PER_TICK, ControlConfiguration.NOMINAL, 1d, 0.01d, 0d, null);
        double uMeasured = analyticUncertainty(4d, 200000L, 1e6d, o[2], 0.01d);
        assertTrue("fixture measured site resolves signal: |y|=" + Math.abs(o[3]) + " u=" + uMeasured,
                Math.abs(o[3]) > 100d * uMeasured);
        assertEquals("CMP23 measured status RECORDED", ComparatorModel.Status.RECORDED, measured.status());
        assertTrue("CMP23 measured resolved flag", measured.resolved());
        assertEquals("CMP23 measured value signal state", ComparatorModel.SignalState.MEASURED_VALUE,
                measured.signalState());

        ComparatorModel.Outcome unresolved = ComparatorModel.read(fx.sampler(), p, axis, 0L, 4d,
                0d, 1L, SECONDS_PER_TICK, ControlConfiguration.NOMINAL, 1d, 1e6d, 0d, null);
        double uUnresolved = analyticUncertainty(4d, 1L, 0d, o[2], 1e6d);
        assertTrue("fixture unresolved site has uncertainty above signal: |y|=" + Math.abs(o[3])
                + " u=" + uUnresolved, uUnresolved > 10d * Math.abs(o[3]));
        assertTrue("fixture unresolved regressor nonzero", o[0] != 0d || o[1] != 0d);
        assertEquals("CMP23 unresolved still records", ComparatorModel.Status.RECORDED, unresolved.status());
        assertEquals("CMP23 unresolved still produces record", true, unresolved.record() != null);
        assertFalse("CMP23 unresolved not resolved", unresolved.resolved());
        assertEquals("CMP23 beyond resolution signal state",
                ComparatorModel.SignalState.BEYOND_INSTRUMENT_RESOLUTION, unresolved.signalState());

        Matrix3d uniformTidal = new Matrix3d().zero();
        uniformTidal.m00 = 2e-6d;
        uniformTidal.m11 = -1e-6d;
        uniformTidal.m22 = -1e-6d;
        LocalEnvironment uniform = uniformSample(new Vector3d(3e-5d, -1e-5d, 2e-5d), uniformTidal);
        EnvironmentSampler uniformSampler = (pos, tick) -> uniform;
        ComparatorModel.Outcome nullSignal = ComparatorModel.read(uniformSampler, p, axis, 0L, 4d,
                2d, 10L, SECONDS_PER_TICK, ControlConfiguration.NOMINAL, 1d, 0.01d, 0d, null);
        assertEquals("CMP23 null-signal still records", ComparatorModel.Status.RECORDED, nullSignal.status());
        assertEquals("CMP23 null-signal record held", true, nullSignal.record() != null);
        assertTrue("CMP23 null-signal uncertainty positive", nullSignal.uncertaintyS2() > 0d);
        assertFalse("CMP23 null-signal not resolved", nullSignal.resolved());
        assertEquals("CMP23 null signal state", ComparatorModel.SignalState.NO_APPLICABLE_SIGNAL,
                nullSignal.signalState());

        ComparatorModel.Outcome refused = ComparatorModel.read(fx.sampler(), p, axis, 0L, 4d,
                2d, 10L, SECONDS_PER_TICK, ControlConfiguration.REVERSED_CURRENT, 1d, 0.01d, 0d, null);
        assertFalse("CMP23 refusal never resolved", refused.resolved());
        assertEquals("CMP23 refusal signal NO_READING", ComparatorModel.SignalState.NO_READING,
                refused.signalState());
    }

    // ── CMP-28 ────────────────────────────────────────────────────────────────────

    /**
     * CMP-28: the trigger law is a Schmitt trigger over the instrument's own samples with a
     * refractory. Power-of-two arithmetic — a baseline mean of 64, fractions 0.25 and 0.125 — keeps
     * every boundary comparison exact in doubles, so the inclusive {@code >=} on trigger and the
     * strict {@code <} on release are pinned at their exact edges (a fall triggers as surely as a
     * rise; release holds at exactly the release threshold), and every invalid input is refused by
     * name rather than substituted.
     */
    @Test
    @Pins("CMP-28")
    @RedWitness(member = "EventTriggerLaw#shouldTrigger",
            at = "return Math.abs(currentB - mean) / mean >= relativeThreshold;",
            replacedBy = "return Math.abs(currentB - mean) / mean > relativeThreshold;",
            fails = "CMP28 the trigger fires at the exact threshold boundary",
            on = "2026-12-23")
    public void eventTriggerLawFollowsSchmittAndRefractoryBoundaries() {
        assertEquals("CMP28 the release fraction is half the trigger fraction", 0.5d,
                EventTriggerLaw.RELEASE_FRACTION, 0d);
        assertEquals("CMP28 the release threshold is half the trigger threshold", 0.125d,
                EventTriggerLaw.releaseThresholdFor(0.25d), 0d);
        assertEquals("CMP28 a zero trigger fraction releases at zero", 0d,
                EventTriggerLaw.releaseThresholdFor(0d), 0d);
        for (double bad : new double[]{Double.NaN, Double.POSITIVE_INFINITY, -0.25d}) {
            try {
                EventTriggerLaw.releaseThresholdFor(bad);
                fail("CMP28 an invalid trigger fraction must throw: " + bad);
            } catch (IllegalArgumentException expected) {
                assertTrue("CMP28 the refusal names the threshold",
                        expected.getMessage().contains("threshold"));
            }
        }

        assertEquals("CMP28 the baseline mean is the arithmetic mean", 4d,
                EventTriggerLaw.referenceMean(Arrays.asList(2d, 4d, 6d)), 0d);
        for (List<Double> bad : Arrays.asList(null, Collections.<Double>emptyList())) {
            try {
                EventTriggerLaw.referenceMean(bad);
                fail("CMP28 a null or empty baseline must throw");
            } catch (IllegalArgumentException expected) {
                assertTrue("CMP28 the refusal names the baseline",
                        expected.getMessage().contains("baseline")
                                || expected.getMessage().contains("sample"));
            }
        }
        for (double bad : new double[]{Double.NaN, Double.POSITIVE_INFINITY, -1d}) {
            try {
                EventTriggerLaw.referenceMean(Arrays.asList(1d, bad));
                fail("CMP28 an invalid baseline sample must throw: " + bad);
            } catch (IllegalArgumentException expected) {
                assertTrue("CMP28 the refusal names the samples",
                        expected.getMessage().contains("sample"));
            }
        }

        List<Double> baseline = Arrays.asList(64d, 64d, 64d, 64d);
        assertTrue("CMP28 the trigger fires at the exact threshold boundary (a rise of exactly the"
                + " fraction)", EventTriggerLaw.shouldTrigger(baseline, 4, 80d, 0.25d));
        assertFalse("CMP28 a rise under the fraction never triggers",
                EventTriggerLaw.shouldTrigger(baseline, 4, 79.9d, 0.25d));
        assertTrue("CMP28 a fall triggers as surely as a rise",
                EventTriggerLaw.shouldTrigger(baseline, 4, 48d, 0.25d));
        assertFalse("CMP28 a fall under the fraction never triggers",
                EventTriggerLaw.shouldTrigger(baseline, 4, 48.1d, 0.25d));
        assertFalse("CMP28 a short buffer never arms",
                EventTriggerLaw.shouldTrigger(Arrays.asList(64d, 64d, 64d), 4, 80d, 0.25d));
        assertFalse("CMP28 a null buffer never arms",
                EventTriggerLaw.shouldTrigger(null, 4, 80d, 0.25d));
        assertFalse("CMP28 a zero-mean baseline never arms",
                EventTriggerLaw.shouldTrigger(Arrays.asList(0d, 0d, 0d, 0d), 4, 80d, 0.25d));
        try {
            EventTriggerLaw.shouldTrigger(baseline, 0, 80d, 0.25d);
            fail("CMP28 a zero minimum sample count must throw");
        } catch (IllegalArgumentException expected) {
            assertTrue("CMP28 the refusal names the sample count",
                    expected.getMessage().contains("minSamples"));
        }
        for (double bad : new double[]{Double.NaN, Double.POSITIVE_INFINITY, -1d}) {
            try {
                EventTriggerLaw.shouldTrigger(baseline, 4, bad, 0.25d);
                fail("CMP28 an invalid current magnitude must throw: " + bad);
            } catch (IllegalArgumentException expected) {
                assertTrue("CMP28 the refusal names the current",
                        expected.getMessage().contains("current"));
            }
        }
        for (double bad : new double[]{Double.NaN, Double.POSITIVE_INFINITY, -0.25d}) {
            try {
                EventTriggerLaw.shouldTrigger(baseline, 4, 80d, bad);
                fail("CMP28 an invalid trigger fraction must throw: " + bad);
            } catch (IllegalArgumentException expected) {
                assertTrue("CMP28 the refusal names the threshold",
                        expected.getMessage().contains("threshold"));
            }
        }

        assertFalse("CMP28 release holds at the exact release boundary (strict less-than)",
                EventTriggerLaw.released(72d, 64d, 0.125d));
        assertTrue("CMP28 release fires just inside the boundary",
                EventTriggerLaw.released(71.9d, 64d, 0.125d));
        assertFalse("CMP28 release holds at the exact fall-side boundary",
                EventTriggerLaw.released(56d, 64d, 0.125d));
        assertTrue("CMP28 release fires just inside the fall-side boundary",
                EventTriggerLaw.released(56.1d, 64d, 0.125d));
        for (double bad : new double[]{Double.NaN, Double.POSITIVE_INFINITY, -1d}) {
            try {
                EventTriggerLaw.released(bad, 64d, 0.125d);
                fail("CMP28 an invalid current magnitude must throw on release: " + bad);
            } catch (IllegalArgumentException expected) {
                assertTrue("CMP28 the refusal names the current",
                        expected.getMessage().contains("current"));
            }
        }
        for (double bad : new double[]{0d, -64d, Double.NaN, Double.POSITIVE_INFINITY}) {
            try {
                EventTriggerLaw.released(72d, bad, 0.125d);
                fail("CMP28 a non-positive reference must throw: " + bad);
            } catch (IllegalArgumentException expected) {
                assertTrue("CMP28 the refusal names the reference",
                        expected.getMessage().contains("reference"));
            }
        }
        for (double bad : new double[]{Double.NaN, Double.POSITIVE_INFINITY, -0.125d}) {
            try {
                EventTriggerLaw.released(72d, 64d, bad);
                fail("CMP28 an invalid release threshold must throw: " + bad);
            } catch (IllegalArgumentException expected) {
                assertTrue("CMP28 the refusal names the threshold",
                        expected.getMessage().contains("threshold"));
            }
        }

        assertTrue("CMP28 the refractory is elapsed when no window has closed",
                EventTriggerLaw.refractoryElapsed(0L, -1L, 100L));
        assertFalse("CMP28 the refractory holds while now is before the close",
                EventTriggerLaw.refractoryElapsed(50L, 100L, 10L));
        assertTrue("CMP28 the refractory elapses at exactly the gap",
                EventTriggerLaw.refractoryElapsed(110L, 100L, 10L));
        assertFalse("CMP28 the refractory holds one tick before the gap",
                EventTriggerLaw.refractoryElapsed(109L, 100L, 10L));
        try {
            EventTriggerLaw.refractoryElapsed(0L, -1L, -1L);
            fail("CMP28 a negative refractory must throw");
        } catch (IllegalArgumentException expected) {
            assertTrue("CMP28 the refusal names the refractory",
                    expected.getMessage().contains("refractory"));
        }
    }

    // ── CMP-29 ────────────────────────────────────────────────────────────────────

    /**
     * CMP-29: a record's dwell is its whole-tick window length (a zero-tick window dwells one
     * tick), its observation tick is the end tick passed in, and its stated uncertainty is the
     * quadrature CMP-14's and CMP-15's floors compose — falling toward the dwell-independent
     * systematic floor as the window grows and never below it, and falling as the inverse square
     * root of the window when isolation crushes the systematic floor. An {@code OVER_RANGE}
     * refusal through {@code read} keeps the residual for diagnosis and writes no record.
     */
    @Test
    @Pins("CMP-29")
    @RedWitness(member = "ComparatorModel#windowSeconds",
            at = "return Math.max(1L, windowTicks) * secondsPerTick;",
            replacedBy = "return Math.max(2L, windowTicks) * secondsPerTick;",
            fails = "CMP29 a zero-tick window still dwells one tick",
            on = "2026-12-23")
    public void windowDwellAndUncertaintyFollowSquareRootRelation() {
        assertEquals("CMP29 four ticks of window are four ticks of dwell", 14.4d,
                ComparatorModel.windowSeconds(4L, SECONDS_PER_TICK), 1e-12d);
        assertEquals("CMP29 a zero-tick window still dwells one tick", SECONDS_PER_TICK,
                ComparatorModel.windowSeconds(0L, SECONDS_PER_TICK), 0d);

        OracleFixture fx = standardFixture();
        double px = 1.4e7d, py = 2.2e6d, pz = -3.1e6d;
        double[] axis = {0.4d, 1.0d, -0.3d};
        double[] oracle = fx.responseAt(px, py, pz, axis, false);
        double tAxial = oracle[2];
        double yExpected = oracle[3];
        assertTrue("arrangement: the fixture's reading is nonzero", Math.abs(yExpected) > 0d);
        Vector3d p = new Vector3d(px, py, pz);
        Vector3d nAxis = new Vector3d(axis[0], axis[1], axis[2]);
        // The oracle's dipole is evaluated unrotated, so the reading must sit at rotation phase
        // zero: the fixture's environment turns the dipole with the body, and any other tick
        // reads a field the oracle never modelled.
        long tick = 0L;
        double baseline = 4d;
        double iso = 3d;
        double leak = 0.02d;
        double floor = (leak / (1d + iso)) * Math.abs(tAxial);
        assertTrue("arrangement: the systematic floor is positive", floor > 0d);

        double previous = Double.POSITIVE_INFINITY;
        for (long w : new long[]{0L, 1L, 4L, 16L, 64L}) {
            long effective = Math.max(1L, w);
            ComparatorModel.Outcome out = ComparatorModel.read(fx.sampler(), p, nAxis, tick, baseline,
                    iso, w, SECONDS_PER_TICK, ControlConfiguration.NOMINAL, 1d, leak, 0d, null);
            assertEquals("CMP29 the window records (w=" + w + ")", ComparatorModel.Status.RECORDED,
                    out.status());
            MeasurementRecord rec = out.record();
            assertNotNull("CMP29 the record is held (w=" + w + ")", rec);
            assertEquals("CMP29 the observation tick is the end tick", tick, rec.observedTick());
            MeasurementCondition dwell = conditionOf(rec, "dwell");
            assertNotNull("CMP29 the dwell condition is present", dwell);
            assertEquals("CMP29 a zero-tick window still dwells one tick (dwell, w=" + w + ")",
                    effective * SECONDS_PER_TICK, dwell.value().getAsDouble(), 1e-12d);
            assertEquals("CMP29 the stated uncertainty is the floors' quadrature (w=" + w + ")",
                    analyticUncertainty(baseline, effective, iso, tAxial, leak), rec.uncertainty(),
                    Math.max(rec.uncertainty() * 1e-9d, 1e-30d));
            assertTrue("CMP29 the uncertainty never falls below the systematic floor (w=" + w + ")",
                    rec.uncertainty() >= floor);
            assertTrue("CMP29 the uncertainty falls as the window grows (w=" + w + ")",
                    w == 0L || rec.uncertainty() < previous);
            if (w > 0L) {
                previous = rec.uncertainty();
            }
        }

        ComparatorModel.Outcome oneIsolated = ComparatorModel.read(fx.sampler(), p, nAxis, tick,
                baseline, 1e9d, 1L, SECONDS_PER_TICK, ControlConfiguration.NOMINAL, 1d, leak, 0d, null);
        ComparatorModel.Outcome sixtyFourIsolated = ComparatorModel.read(fx.sampler(), p, nAxis, tick,
                baseline, 1e9d, 64L, SECONDS_PER_TICK, ControlConfiguration.NOMINAL, 1d, leak, 0d, null);
        assertEquals("CMP29 with the systematic floor crushed, one tick against sixty-four differ"
                + " by the square root of sixty-four", 8d,
                oneIsolated.record().uncertainty() / sixtyFourIsolated.record().uncertainty(),
                8d * 1e-5d);

        ComparatorModel.Outcome overRange = ComparatorModel.read(fx.sampler(), p, nAxis, tick, baseline,
                iso, 40L, SECONDS_PER_TICK, ControlConfiguration.NOMINAL,
                Math.abs(yExpected) * 0.5d, leak, 0d, null);
        assertEquals("CMP29 an over-range refusal is refused", ComparatorModel.Status.OVER_RANGE,
                overRange.status());
        assertEquals("CMP29 an over-range refusal writes no record", null, overRange.record());
        assertEquals("CMP29 an over-range refusal keeps the residual for diagnosis", yExpected,
                overRange.residualS2(), Math.abs(yExpected) * 1e-6d);
    }


    /**
     * CMP-30: Outcome.xGS4PerM2() and xET2PerM2() expose the measured regressors on RECORDED (matching the
     * record's X_g and X_e conditions bit-for-bit) and the same measured values on OVER_RANGE (alongside kept
     * residual and null record), and NaN on a pure refusal that took no reading.
     *
     * <p>What this does not see: satellite accrual entry storage (pinned by INV-SAT-51 method) and readout
     * display of these regressors.</p>
     */
    @Pins("CMP-30")
    @RedWitness(member = "ComparatorModel#read",
                note = "In ComparatorModel.read on OVER_RANGE, pass Double.NaN, Double.NaN for the last two regressor arguments of refusedWithReading instead of the measured xGS4PerM2 and xET2PerM2.",
                fails = "outcome getters carry regressors on overrange too",
                on = "2026-12-25")
    @Test
    public void outcomeExposesRegressorsOnRecordedAndOverRangeButNotRefusal() {
        String failsGet = "outcome getters carry regressors on overrange too";
        String failsRef = "pure refusal has NaN regressors";
        double radiusM = 6.771e6d;
        long siderealTicks = 24000L;
        dev.stannismod.stellurgy.environment.GravityFamily gravity =
                dev.stannismod.stellurgy.environment.GravityFamily.of(
                        dev.stannismod.stellurgy.api.satellite.SatelliteOrbit.EARTH_MU_M3_S2,
                        java.util.Collections.<dev.stannismod.stellurgy.environment.GravityCompanion>emptyList());
        PlanetEnvironment env = PlanetEnvironment.of(
                dev.stannismod.stellurgy.environment.MagnetosphereDerivation.derive(
                        1d, 1d, siderealTicks, false, true, 1d, 31L),
                Optional.of(gravity), Optional.empty(), siderealTicks, 0d);
        EnvironmentSampler sampler = (p, t) -> env.sample(p, t);
        PlanetEnvironment noGravEnv = PlanetEnvironment.of(
                Optional.<dev.stannismod.stellurgy.environment.PlanetaryDipole>empty(),
                Optional.<dev.stannismod.stellurgy.environment.GravityFamily>empty(),
                Optional.<dev.stannismod.stellurgy.environment.Magnetotail>empty(), siderealTicks, 0d);
        EnvironmentSampler noGravSampler = (p, t) -> noGravEnv.sample(p, t);

        Vector3d pos = new Vector3d(radiusM, 0d, 0d);
        Vector3dc axis = new Vector3d(0.4d, 1.0d, -0.3d);
        long tick = 5000L;
        double baselineM = 10.0d;
        long windowTicks = 200L;
        double secondsPerTick = 3.6d; // 86400 s per day / 24000 ticks per day (AstronomicalBodyHelper.SECONDS_PER_TICK value)

        ComparatorModel.Outcome recorded = ComparatorModel.read(sampler, pos, axis, tick, baselineM, 0d,
                windowTicks, secondsPerTick, ControlConfiguration.NOMINAL, 1.0e6d, 0.01d, 0d, "gradiometer");
        ComparatorModel.Outcome over = ComparatorModel.read(sampler, pos, axis, tick, baselineM, 0d,
                windowTicks, secondsPerTick, ControlConfiguration.NOMINAL, Double.MIN_VALUE, 0.01d, 0d, "gradiometer");
        ComparatorModel.Outcome refused = ComparatorModel.read(noGravSampler, pos, axis, tick, baselineM, 0d,
                windowTicks, secondsPerTick, ControlConfiguration.NOMINAL, 1.0e6d, 0.01d, 0d, "gradiometer");

        assertEquals(failsGet, ComparatorModel.Status.RECORDED, recorded.status());
        assertTrue(failsGet, recorded.record() != null);
        assertFalse(failsGet, Double.isNaN(recorded.xGS4PerM2()));
        assertFalse(failsGet, Double.isNaN(recorded.xET2PerM2()));
        boolean foundXg = false;
        boolean foundXE = false;
        double condXg = Double.NaN;
        double condXE = Double.NaN;
        for (MeasurementCondition c : recorded.record().conditions()) {
            if (c.key().equals(ComparatorModel.CONDITION_X_G)) {
                foundXg = c.value().isPresent();
                condXg = c.value().orElse(Double.NaN);
            }
            if (c.key().equals(ComparatorModel.CONDITION_X_E)) {
                foundXE = c.value().isPresent();
                condXE = c.value().orElse(Double.NaN);
            }
        }
        assertTrue(failsGet, foundXg && foundXE);
        assertEquals(failsGet, Double.doubleToLongBits(condXg), Double.doubleToLongBits(recorded.xGS4PerM2()));
        assertEquals(failsGet, Double.doubleToLongBits(condXE), Double.doubleToLongBits(recorded.xET2PerM2()));

        assertEquals(failsGet, ComparatorModel.Status.OVER_RANGE, over.status());
        assertTrue(failsGet, over.record() == null);
        assertEquals(failsGet, ComparatorModel.SignalState.NO_READING, over.signalState());
        assertFalse(failsGet, Double.isNaN(over.xGS4PerM2()));
        assertFalse(failsGet, Double.isNaN(over.xET2PerM2()));
        assertEquals(failsGet, Double.doubleToLongBits(recorded.xGS4PerM2()),
                Double.doubleToLongBits(over.xGS4PerM2()));
        assertEquals(failsGet, Double.doubleToLongBits(recorded.xET2PerM2()),
                Double.doubleToLongBits(over.xET2PerM2()));

        assertEquals(failsRef, ComparatorModel.Status.NO_ENVIRONMENT, refused.status());
        assertTrue(failsRef, Double.isNaN(refused.xGS4PerM2()));
        assertTrue(failsRef, Double.isNaN(refused.xET2PerM2()));
    }
}
