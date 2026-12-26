package dev.stannismod.stellurgy.test.unit;

import dev.stannismod.stellurgy.api.StellurgyConfiguration;
import dev.stannismod.stellurgy.environment.ComparatorModel;
import dev.stannismod.stellurgy.environment.ControlConfiguration;
import dev.stannismod.stellurgy.environment.GravityCompanion;
import dev.stannismod.stellurgy.environment.GravityFamily;
import dev.stannismod.stellurgy.environment.MagnetosphereDerivation;
import dev.stannismod.stellurgy.environment.Magnetotail;
import dev.stannismod.stellurgy.environment.MagnetotailDerivation;
import dev.stannismod.stellurgy.environment.PlanetEnvironment;
import dev.stannismod.stellurgy.environment.PlanetaryDipole;
import dev.stannismod.stellurgy.environment.ResponseCoefficientReduction;
import dev.stannismod.stellurgy.environment.VacuumCalibration;
import dev.stannismod.stellurgy.hyperdrive.DriveEvidenceRequirement;
import dev.stannismod.stellurgy.measurement.HyperphysicsQuantities;
import dev.stannismod.stellurgy.measurement.MeasuredQuantity;
import dev.stannismod.stellurgy.measurement.MeasurementCondition;
import dev.stannismod.stellurgy.measurement.MeasurementLog;
import dev.stannismod.stellurgy.measurement.MeasurementRecord;
import dev.stannismod.stellurgy.test.MinecraftBootstrap;
import dev.stannismod.stellurgy.test.contract.Pins;
import dev.stannismod.stellurgy.test.contract.RedWitness;
import dev.stannismod.stellurgy.test.contract.Regions;
import dev.stannismod.stellurgy.util.AstronomicalBodyHelper;
import org.joml.Vector3d;
import org.junit.BeforeClass;
import org.junit.Test;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import java.util.Optional;
import java.util.Random;

import static org.junit.Assert.*;

/**
 * What the comparator chain's PROCESS stage promises: raw differential readings reduce into the
 * response law's two couplings by a weighted least squares whose weights key on the random
 * variance alone, whose nuisance span absorbs the systematic that walks with the classical tidal
 * background, and whose stated sigma is the propagated uncertainty of the estimate it actually
 * makes - checked here by perturbing one row at a time and reading the estimate's response, which
 * is the estimator's own weight vector measured rather than re-derived. Supplied couplings are
 * subtracted and their own uncertainty propagates through the fit's sensitivity. A campaign the
 * ruled instrument supports - placements around a derived magnetotail, windows of the controller's
 * own length, the PLAN control alternation - meets the first drive construction's fractional
 * requirement on every seed, and the records it reduces were produced by the production instrument
 * model under the universe's calibration, so the fit recovers that calibration's own constants.
 */
public class ResponseCoefficientReductionTest {

    /** The couplings a synthetic dataset was built from, in each coupling's own unit. */
    private static final double KNOWN_A_G = 2.5d;
    private static final double KNOWN_A_E = -1.75d;

    /** A value perturbation small enough to keep every verdict standing, large enough to resolve. */
    private static final double PERTURBATION = 0.125d;

    // The nine-row base design: regressors with independent variation, a tidal background that
    // changes sign (so the signed systematic varies), heteroscedastic random parts.
    private static final double[] ROW_X_G = {0.8d, 1.4d, 2.1d, 0.5d, 1.7d, 2.4d, 0.9d, 1.2d, 1.9d};
    private static final double[] ROW_X_E = {0.3d, -0.6d, 1.1d, -1.2d, 0.7d, -0.4d, 1.5d, -0.9d, 0.2d};
    private static final double[] ROW_T_AXIAL = {3.1d, -2.2d, 4.0d, -1.5d, 2.8d, -3.3d, 1.1d, -0.7d, 2.5d};
    private static final double[] ROW_RANDOM_SIGMA = {0.40d, 0.70d, 0.30d, 0.55d, 0.62d, 0.48d, 0.35d, 0.80d, 0.50d};

    // The six-row repetition design.
    private static final double[] REPS_X_G = {1.1d, 0.6d, 2.0d, 1.5d, 0.8d, 1.8d};
    private static final double[] REPS_X_E = {0.9d, -1.1d, 0.2d, 1.3d, -0.5d, 0.6d};
    private static final double[] REPS_T_AXIAL = {2.6d, -1.9d, 3.4d, -0.9d, 1.6d, -2.8d};
    private static final double[] REPS_RANDOM_SIGMA = {0.50d, 0.42d, 0.61d, 0.38d, 0.55d, 0.47d};

    // The eight-row held-coupling design.
    private static final double[] HELD_X_G = {1.2d, 0.7d, 2.2d, 1.6d, 0.9d, 1.9d, 1.1d, 2.4d};
    private static final double[] HELD_X_E = {0.8d, -0.9d, 1.4d, -0.3d, 1.7d, 0.1d, -1.2d, 0.5d};
    private static final double[] HELD_T_AXIAL = {2.9d, -1.4d, 3.7d, -2.6d, 1.2d, -0.8d, 2.1d, -3.1d};
    private static final double[] HELD_RANDOM_SIGMA = {0.44d, 0.58d, 0.33d, 0.66d, 0.49d, 0.52d, 0.41d, 0.37d};

    // The physical constants of the campaign's body system: an Earth-like body with its derived
    // magnetosphere and magnetotail, a moon on a seeded phase, and the star it all orbits.
    private static final double MU_BODY = 3.98600435507e14d;
    private static final double MU_MOON = 4.9028e12d;
    private static final double MU_STAR = 1.3271244e20d;
    private static final double MOON_SEPARATION_M = 3.844e8d;
    private static final double MOON_PERIOD_TICKS = 27.321661d * AstronomicalBodyHelper.TICKS_PER_DAY;
    private static final Vector3d STAR_POS = new Vector3d(-1.496e11d, 0d, 0d);

    @BeforeClass
    public static void boot() {
        MinecraftBootstrap.ensure();
    }

    // ── CMP-31: the fit ───────────────────────────────────────────────────────────

    @Test
    @Pins("CMP-31")
    @Regions(of = "CMP-31", value = {"recovery", "weights on the random variance", "the systematic span"})
    @RedWitness(member = "ResponseCoefficientReduction#reduce",
            note = "the reduction class did not exist",
            fails = "compileTestJava: cannot find symbol: class ResponseCoefficientReduction",
            on = "2026-12-26")
    public void weightedFitAbsorbsTheSystematicSpanAndPropagatesItsOwnSigma() {
        List<MeasurementRecord> rows = baseRows();
        ResponseCoefficientReduction.Result result = ResponseCoefficientReduction.reduce(rows);

        assertEquals("CMP31 status", ResponseCoefficientReduction.Status.ESTIMATED, result.status());
        assertEquals("CMP31 rows used", ROW_X_G.length, result.rowsUsed());
        assertEquals("CMP31 rows skipped", 0, result.rowsSkipped());
        assertTrue("CMP31 chi2/dof is round-off on expectation-valued rows",
                result.chiSquarePerDof() < 1e-9d);
        assertTrue("CMP31 correlation reported and inside (-1, 1)",
                !Double.isNaN(result.correlation()) && Math.abs(result.correlation()) < 1d);

        for (MeasuredQuantity quantity : Arrays.asList(HyperphysicsQuantities.RESPONSE_COUPLING_TIDAL,
                HyperphysicsQuantities.RESPONSE_COUPLING_ELECTROMAGNETIC)) {
            ResponseCoefficientReduction.Coupling coupling = couplingOf(result, quantity);
            assertEquals("CMP31 " + quantity.key() + " estimated",
                    ResponseCoefficientReduction.CouplingState.ESTIMATED, coupling.state());
            double known = quantity == HyperphysicsQuantities.RESPONSE_COUPLING_TIDAL ? KNOWN_A_G : KNOWN_A_E;
            assertEquals("CMP31 " + quantity.key() + " recovers the built-in coupling",
                    known, coupling.value(), Math.abs(known) * 1e-9d);

            // The stated sigma must be the propagated variance of the estimate this reduction
            // actually makes: perturb one row's value at a time, read the estimate's response -
            // that response is the estimator's own weight on the row - and require the stated
            // sigma to be the square root of sum(weight^2 * random variance).
            double expectedVariance = 0d;
            for (int i = 0; i < rows.size(); i++) {
                double weight = rowSensitivity(rows, quantity, i);
                expectedVariance += weight * weight * ROW_RANDOM_SIGMA[i] * ROW_RANDOM_SIGMA[i];
            }
            assertEquals("CMP31 " + quantity.key() + " sigma is the estimator's propagated uncertainty",
                    Math.sqrt(expectedVariance), coupling.sigma(), coupling.sigma() * 1e-8d);
        }

        List<MeasurementRecord> records = result.records();
        assertEquals("CMP31 one record per estimated coupling", 2, records.size());
        for (MeasurementRecord record : records) {
            assertEquals("CMP31 derived kind", MeasurementRecord.Kind.DERIVED_COEFFICIENT, record.kind());
            assertEquals("CMP31 reduction provenance", ResponseCoefficientReduction.ORIGIN_REDUCTION,
                    record.origin());
            assertTrue("CMP31 derived record carries no conditions", record.conditions().isEmpty());
        }
        long newestTick = 0L;
        for (MeasurementRecord row : rows) {
            newestTick = Math.max(newestTick, row.observedTick());
        }
        for (MeasurementRecord record : records) {
            assertEquals("CMP31 derived record dated at the newest observation it used",
                    newestTick, record.observedTick());
        }
    }

    @Test
    @Pins("CMP-31")
    @Regions(of = "CMP-31", value = {"repetition"})
    @RedWitness(member = "ResponseCoefficientReduction#reduce",
            note = "the reduction class did not exist",
            fails = "compileTestJava: cannot find symbol: class ResponseCoefficientReduction",
            on = "2026-12-26")
    public void repeatedWindowsAverageTheRandomPartAsOneOverSqrtWindows() {
        List<MeasurementRecord> once = repsRows(1);
        ResponseCoefficientReduction.Result single = ResponseCoefficientReduction.reduce(once);
        assertEquals("CMP31 reps status", ResponseCoefficientReduction.Status.ESTIMATED, single.status());

        for (int reps : new int[]{4, 9}) {
            ResponseCoefficientReduction.Result repeated = ResponseCoefficientReduction.reduce(repsRows(reps));
            assertEquals("CMP31 reps " + reps + " status",
                    ResponseCoefficientReduction.Status.ESTIMATED, repeated.status());
            assertEquals("CMP31 reps " + reps + " rows used", REPS_X_G.length * reps, repeated.rowsUsed());
            for (MeasuredQuantity quantity : Arrays.asList(HyperphysicsQuantities.RESPONSE_COUPLING_TIDAL,
                    HyperphysicsQuantities.RESPONSE_COUPLING_ELECTROMAGNETIC)) {
                ResponseCoefficientReduction.Coupling one = couplingOf(single, quantity);
                ResponseCoefficientReduction.Coupling many = couplingOf(repeated, quantity);
                assertEquals("CMP31 reps " + reps + " estimate unchanged by repetition for " + quantity.key(),
                        one.value(), many.value(), Math.abs(one.value()) * 1e-9d);
                assertEquals("CMP31 reps " + reps + " sigma falls as 1/sqrt(reps) for " + quantity.key(),
                        one.sigma() / Math.sqrt(reps), many.sigma(), many.sigma() * 1e-9d);
            }
        }
    }

    @Test
    @Pins("CMP-31")
    @Regions(of = "CMP-31", value = {"the first drive's requirement"})
    @RedWitness(member = "ResponseCoefficientReduction#reduce",
            note = "the reduction class did not exist",
            fails = "compileTestJava: cannot find symbol: class ResponseCoefficientReduction",
            on = "2026-12-26")
    @RedWitness(member = "ComparatorModel#read",
            note = "the systematicFloor condition was absent from the recorded rows, so the whole"
                    + " campaign was skipped as unusable evidence",
            fails = "CMP31 seed 0: status expected:<ESTIMATED> but was:<NO_USABLE_EVIDENCE>",
            on = "2026-12-26")
    public void aRuledTailCampaignMeetsTheFirstDriveRequirement() {
        double required = DriveEvidenceRequirement.requiredFractionalUncertainty();
        for (int si = 0; si < 32; si++) {
            long seed = 1000L + 7919L * si;
            PlanetEnvironment env = tailEnv(seed, 2d * Math.PI * si / 32d);
            List<MeasurementRecord> records = campaignRecords(env, 40000L + 99991L * si, si);

            assertTrue("CMP31 seed " + si + ": the campaign recorded " + records.size()
                    + " windows, too few to fit", records.size() >= 12);
            ResponseCoefficientReduction.Result result = ResponseCoefficientReduction.reduce(records);
            assertEquals("CMP31 seed " + si + ": status",
                    ResponseCoefficientReduction.Status.ESTIMATED, result.status());
            assertEquals("CMP31 seed " + si + ": every production record is born usable",
                    0, result.rowsSkipped());

            for (ResponseCoefficientReduction.Coupling coupling : result.couplings()) {
                assertEquals("CMP31 seed " + si + ": " + coupling.quantity().key() + " estimated",
                        ResponseCoefficientReduction.CouplingState.ESTIMATED, coupling.state());
                double universe = coupling.quantity() == HyperphysicsQuantities.RESPONSE_COUPLING_TIDAL
                        ? VacuumCalibration.UNIVERSE.aGM2S2()
                        : VacuumCalibration.UNIVERSE.aEM2S2T2();
                assertEquals("CMP31 seed " + si + ": the fit recovers the universe's "
                        + coupling.quantity().key(), universe, coupling.value(),
                        Math.abs(universe) * 1e-6d);
                assertTrue("CMP31 seed " + si + ": " + coupling.quantity().key() + " sigma/|A| = "
                        + (coupling.sigma() / Math.abs(universe)) + " exceeds the requirement " + required,
                        coupling.sigma() < required * Math.abs(universe));
            }
        }
    }

    // ── CMP-32: the verdict partition ────────────────────────────────────────────

    @Test
    @Pins("CMP-32")
    @Regions(of = "CMP-32", value = {"estimated with announced skips", "insufficient variation",
            "collinear regressors", "nothing to estimate", "no usable evidence"})
    @RedWitness(member = "ResponseCoefficientReduction#reduce",
            note = "the reduction class did not exist",
            fails = "compileTestJava: cannot find symbol: class ResponseCoefficientReduction",
            on = "2026-12-26")
    public void refusalsPartitionByCauseAndAnnounceUnusableRows() {
        // A single placement: both regressors constant, so neither survives the constant nuisance.
        List<MeasurementRecord> constant = new ArrayList<>();
        for (int i = 0; i < 5; i++) {
            constant.add(rawRow(KNOWN_A_G * 1.3d + KNOWN_A_E * 0.7d, 1.3d, 0.7d,
                    2.0d - 0.4d * i, 0.05d * Math.abs(2.0d - 0.4d * i), 0.5d, 100L + 10L * i));
        }
        ResponseCoefficientReduction.Result single = ResponseCoefficientReduction.reduce(constant);
        assertEquals("CMP32 constant regressors refuse as insufficient variation",
                ResponseCoefficientReduction.Status.UNRESOLVED_INSUFFICIENT_VARIATION, single.status());
        assertEquals("CMP32 constant regressors rows used", 5, single.rowsUsed());
        assertTrue("CMP32 constant refusal names the missing variation",
                single.skipReason().contains("no independent variation"));
        for (ResponseCoefficientReduction.Coupling coupling : single.couplings()) {
            assertEquals("CMP32 constant regressors leave " + coupling.quantity().key() + " not separated",
                    ResponseCoefficientReduction.CouplingState.NOT_SEPARATED, coupling.state());
        }
        assertTrue("CMP32 an unresolved ask writes nothing", single.records().isEmpty());

        // Two placements whose regressors vary together: the data cannot split the couplings.
        List<MeasurementRecord> collinear = new ArrayList<>();
        double[] shared = {1.0d, 1.6d, 0.7d, 2.1d, 1.3d, 1.9d};
        for (int i = 0; i < shared.length; i++) {
            double xG = shared[i];
            double xE = 2d * xG + 0.5d;
            collinear.add(rawRow(KNOWN_A_G * xG + KNOWN_A_E * xE, xG, xE,
                    1.5d - 0.5d * i, 0.05d * Math.abs(1.5d - 0.5d * i), 0.5d, 200L + 10L * i));
        }
        ResponseCoefficientReduction.Result together = ResponseCoefficientReduction.reduce(collinear);
        assertEquals("CMP32 collinear regressors refuse as insufficient variation",
                ResponseCoefficientReduction.Status.UNRESOLVED_INSUFFICIENT_VARIATION, together.status());
        assertTrue("CMP32 collinear refusal names the coupling of the regressors",
                together.skipReason().contains("vary together"));

        // Both couplings supplied held: there is nothing left to ask of this evidence.
        List<MeasurementRecord> supplied = baseRows(3);
        supplied.add(heldCoupling(HyperphysicsQuantities.RESPONSE_COUPLING_TIDAL, KNOWN_A_G, 0.4d, 500L));
        supplied.add(heldCoupling(HyperphysicsQuantities.RESPONSE_COUPLING_ELECTROMAGNETIC, KNOWN_A_E, 0.4d, 500L));
        ResponseCoefficientReduction.Result nothing = ResponseCoefficientReduction.reduce(supplied);
        assertEquals("CMP32 both held is nothing to estimate",
                ResponseCoefficientReduction.Status.NOTHING_TO_ESTIMATE, nothing.status());
        assertEquals("CMP32 nothing to estimate fit no rows", 0, nothing.rowsUsed());
        assertTrue("CMP32 nothing to estimate writes nothing", nothing.records().isEmpty());
        assertTrue("CMP32 nothing to estimate names what to do",
                nothing.skipReason().contains("both couplings were supplied held"));

        // No record can enter the fit at all, and each cause is announced with its count.
        List<MeasurementRecord> unusable = new ArrayList<>();
        unusable.add(rawRowMissingConditions(1.0d, 1.2d, 0.8d, 900L));
        unusable.add(new MeasurementRecord(HyperphysicsQuantities.GRAVITY_GRADIENT,
                MeasurementRecord.Kind.DERIVED_COEFFICIENT, 1.0d, 0.1d, 901L,
                ResponseCoefficientReduction.ORIGIN_REDUCTION,
                Collections.<MeasurementCondition>emptyList()));
        unusable.add(new MeasurementRecord(HyperphysicsQuantities.RESPONSE_COUPLING_TIDAL,
                MeasurementRecord.Kind.RAW_READING, 1.0d, 0.1d, 902L,
                ComparatorModel.ORIGIN_COMPARATOR, Collections.<MeasurementCondition>emptyList()));
        unusable.add(rawRow(KNOWN_A_G * 1.0d + KNOWN_A_E * 0.4d, 1.0d, 0.4d, 2.0d, 0.1d, 0.0d, 903L));
        ResponseCoefficientReduction.Result empty = ResponseCoefficientReduction.reduce(unusable);
        assertEquals("CMP32 unusable evidence refuses",
                ResponseCoefficientReduction.Status.NO_USABLE_EVIDENCE, empty.status());
        assertEquals("CMP32 unusable evidence used no rows", 0, empty.rowsUsed());
        assertEquals("CMP32 unusable evidence counted every skip", 4, empty.rowsSkipped());
        assertTrue("CMP32 missing conditions named",
                empty.skipReason().contains("missing the systematicFloor, classicalAxialTidal condition(s)"));
        assertTrue("CMP32 wrong kind named", empty.skipReason().contains("not a raw gradiometer reading"));
        assertTrue("CMP32 floor-eaten variance named",
                empty.skipReason().contains("no random variance below the systematic floor"));

        // A usable majority with one unusable row: the ask proceeds and the skip is announced.
        List<MeasurementRecord> mixed = baseRows(5);
        mixed.add(rawRowMissingConditions(1.0d, 1.2d, 0.8d, 950L));
        ResponseCoefficientReduction.Result announced = ResponseCoefficientReduction.reduce(mixed);
        assertEquals("CMP32 mixed evidence still estimates",
                ResponseCoefficientReduction.Status.ESTIMATED, announced.status());
        assertEquals("CMP32 mixed evidence used the usable rows", 5, announced.rowsUsed());
        assertEquals("CMP32 mixed evidence announced the unusable row", 1, announced.rowsSkipped());
        assertTrue("CMP32 mixed skip reason names the cause",
                announced.skipReason().contains("missing the systematicFloor"));
    }

    @Test
    @Pins("CMP-32")
    @Regions(of = "CMP-32", value = {"contradicted"})
    @RedWitness(member = "ResponseCoefficientReduction#reduce",
            note = "the reduction class did not exist",
            fails = "compileTestJava: cannot find symbol: class ResponseCoefficientReduction",
            on = "2026-12-26")
    public void contaminatedValuesContradictTheLawAndWriteNothing() {
        List<MeasurementRecord> rows = new ArrayList<>();
        for (int i = 0; i < ROW_X_G.length; i++) {
            double floor = 0.05d * Math.abs(ROW_T_AXIAL[i]);
            double uSigned = ROW_T_AXIAL[i] < 0d ? -floor : floor;
            // Contamination no translation of the build can absorb: not constant, not walking
            // with the tidal background, forty random sigmas tall.
            double contamination = 40d * ROW_RANDOM_SIGMA[i] * (i % 3 - 1);
            double y = KNOWN_A_G * ROW_X_G[i] + KNOWN_A_E * ROW_X_E[i] + 2.0d + uSigned + contamination;
            rows.add(rawRow(y, ROW_X_G[i], ROW_X_E[i], ROW_T_AXIAL[i], floor, ROW_RANDOM_SIGMA[i],
                    300L + 10L * i));
        }
        ResponseCoefficientReduction.Result result = ResponseCoefficientReduction.reduce(rows);

        assertEquals("CMP32 contamination contradicts the law",
                ResponseCoefficientReduction.Status.CONTRADICTED_MODEL, result.status());
        assertTrue("CMP32 contradiction writes nothing", result.records().isEmpty());
        for (ResponseCoefficientReduction.Coupling coupling : result.couplings()) {
            assertNotEquals("CMP32 no coupling claims a state it did not earn: " + coupling.quantity().key(),
                    ResponseCoefficientReduction.CouplingState.ESTIMATED, coupling.state());
        }
        assertTrue("CMP32 the chi-square that crossed the bound is reported",
                result.chiSquarePerDof() > ResponseCoefficientReduction.CONTRADICTION_CHI2_PER_DOF);
        assertEquals("CMP32 contradiction degrees of freedom", ROW_X_G.length - 4, result.degreesOfFreedom());
        assertTrue("CMP32 contradiction names the rejection",
                result.skipReason().contains("reject the two-coupling law"));
        assertFalse("CMP32 contradiction statements are non-empty",
                result.statements().isEmpty());
    }

    // ── CMP-33: supplied couplings ───────────────────────────────────────────────

    @Test
    @Pins("CMP-33")
    @RedWitness(member = "ResponseCoefficientReduction#reduce",
            note = "the reduction class did not exist",
            fails = "compileTestJava: cannot find symbol: class ResponseCoefficientReduction",
            on = "2026-12-26")
    public void heldCouplingsAreSubtractedAndTheirUncertaintyPropagates() {
        List<MeasurementRecord> rows = heldRows();
        List<MeasurementRecord> snapshot = new ArrayList<>(rows);

        MeasurementRecord heldTidal = heldCoupling(HyperphysicsQuantities.RESPONSE_COUPLING_TIDAL,
                KNOWN_A_G, 0.30d, 5000L);
        List<MeasurementRecord> withHeld = new ArrayList<>(rows);
        withHeld.add(heldTidal);
        ResponseCoefficientReduction.Result result = ResponseCoefficientReduction.reduce(withHeld);

        assertEquals("CMP33 status", ResponseCoefficientReduction.Status.ESTIMATED, result.status());
        ResponseCoefficientReduction.Coupling tidal = couplingOf(result,
                HyperphysicsQuantities.RESPONSE_COUPLING_TIDAL);
        assertEquals("CMP33 the supplied coupling is held, never re-derived",
                ResponseCoefficientReduction.CouplingState.HELD, tidal.state());
        assertEquals("CMP33 held value is the supplied one", KNOWN_A_G, tidal.value(), 0d);
        assertEquals("CMP33 held sigma is the supplied one", 0.30d, tidal.sigma(), 0d);
        assertNull("CMP33 a held coupling hands no record", tidal.record());

        ResponseCoefficientReduction.Coupling electromagnetic = couplingOf(result,
                HyperphysicsQuantities.RESPONSE_COUPLING_ELECTROMAGNETIC);
        assertEquals("CMP33 the other coupling is estimated",
                ResponseCoefficientReduction.CouplingState.ESTIMATED, electromagnetic.state());
        assertEquals("CMP33 a correct held coupling leaves the estimate exact",
                KNOWN_A_E, electromagnetic.value(), Math.abs(KNOWN_A_E) * 1e-9d);

        // The estimate's own random variance, measured by perturbing rows (the held fit's weights
        // differ from the joint fit's), and the sensitivity to the supplied value, measured by
        // perturbing it: sigma^2 must be the random part plus sensitivity^2 * sigma_held^2.
        double randomVariance = 0d;
        for (int i = 0; i < rows.size(); i++) {
            double weight = rowSensitivity(withHeld,
                    HyperphysicsQuantities.RESPONSE_COUPLING_ELECTROMAGNETIC, i);
            randomVariance += weight * weight * HELD_RANDOM_SIGMA[i] * HELD_RANDOM_SIGMA[i];
        }
        double sensitivity = heldValueSensitivity(rows, heldTidal,
                HyperphysicsQuantities.RESPONSE_COUPLING_ELECTROMAGNETIC);
        double expectedSigma = Math.sqrt(randomVariance
                + sensitivity * sensitivity * 0.30d * 0.30d);
        assertEquals("CMP33 held uncertainty propagates through the fit's sensitivity",
                expectedSigma, electromagnetic.sigma(), electromagnetic.sigma() * 1e-8d);

        // A supplied value wrong by a small step moves the estimate by exactly that sensitivity,
        // and a supplied value wrong by more than the data can absorb is a named contradiction,
        // never a silent wrong estimate.
        List<MeasurementRecord> slightlyWrong = new ArrayList<>(rows);
        slightlyWrong.add(withValue(heldTidal, KNOWN_A_G + 0.25d));
        ResponseCoefficientReduction.Result shifted = ResponseCoefficientReduction.reduce(slightlyWrong);
        assertEquals("CMP33 a small error in the held value still estimates",
                ResponseCoefficientReduction.Status.ESTIMATED, shifted.status());
        assertEquals("CMP33 the estimate moves by the sensitivity to what was subtracted",
                electromagnetic.value() + 0.25d * sensitivity,
                couplingOf(shifted, HyperphysicsQuantities.RESPONSE_COUPLING_ELECTROMAGNETIC).value(),
                Math.abs(KNOWN_A_E) * 1e-9d);

        List<MeasurementRecord> badlyWrong = new ArrayList<>(rows);
        badlyWrong.add(withValue(heldTidal, KNOWN_A_G + 5.0d));
        ResponseCoefficientReduction.Result contradicted = ResponseCoefficientReduction.reduce(badlyWrong);
        assertEquals("CMP33 a wrong held constant is a named contradiction",
                ResponseCoefficientReduction.Status.CONTRADICTED_MODEL, contradicted.status());
        assertTrue("CMP33 a contradicted held fit writes nothing", contradicted.records().isEmpty());

        // Two supplied records of one coupling: the better-precision one is the coupling held.
        List<MeasurementRecord> better = new ArrayList<>(rows);
        better.add(withValue(withSigma(heldTidal, 0.9d), KNOWN_A_G));
        better.add(heldTidal);
        ResponseCoefficientReduction.Result chosen = ResponseCoefficientReduction.reduce(better);
        assertEquals("CMP33 the best-precision held record is the one used", 0.30d,
                couplingOf(chosen, HyperphysicsQuantities.RESPONSE_COUPLING_TIDAL).sigma(), 0d);

        assertEquals("CMP33 reducing never consumes the evidence", snapshot, rows);
    }

    // ── HYPER-14: ordering is a property of information ──────────────────────────

    @Test
    @Pins("HYPER-14")
    @RedWitness(member = "ResponseCoefficientReduction#reduce",
            note = "the reduction class did not exist",
            fails = "compileTestJava: cannot find symbol: class ResponseCoefficientReduction",
            on = "2026-12-26")
    public void theSameStoredRecordsReduceAgainWhenEvidenceArrives() {
        // Out-of-order evidence: regressors that vary together, so the couplings cannot be
        // split - real, retained, and refused with the cause named.
        MeasurementLog log = new MeasurementLog();
        double[] shared = {1.0d, 1.6d, 0.7d, 2.1d, 1.3d, 1.9d};
        for (int i = 0; i < shared.length; i++) {
            double xG = shared[i];
            double xE = 2d * xG + 0.5d;
            double tAxial = 1.8d - 0.6d * i;
            double floor = 0.05d * Math.abs(tAxial);
            double uSigned = tAxial < 0d ? -floor : floor;
            double y = KNOWN_A_G * xG + KNOWN_A_E * xE + 1.2d + 0.8d * uSigned;
            assertEquals("HYPER14 each raw sample is new evidence to the holder",
                    MeasurementLog.Outcome.NEW, log.record(rawRow(y, xG, xE, tAxial, floor, 0.5d,
                            1000L + 200L * i)));
        }
        List<MeasurementRecord> rawSnapshot = log.samplesOf(HyperphysicsQuantities.GRAVITY_GRADIENT.key());

        ResponseCoefficientReduction.Result unresolved = ResponseCoefficientReduction.reduce(log.list());
        assertEquals("HYPER14 out-of-order evidence is unresolved, not refused silently",
                ResponseCoefficientReduction.Status.UNRESOLVED_INSUFFICIENT_VARIATION, unresolved.status());
        assertEquals("HYPER14 the unresolved raw records are untouched",
                rawSnapshot, log.samplesOf(HyperphysicsQuantities.GRAVITY_GRADIENT.key()));

        // The earlier experiment's constant arrives on the same holder: the SAME raw records now
        // yield the other coupling, with the supplied one's uncertainty propagated.
        MeasurementRecord heldTidal = heldCoupling(HyperphysicsQuantities.RESPONSE_COUPLING_TIDAL,
                KNOWN_A_G, 0.35d, 50000L);
        assertEquals("HYPER14 the held constant is new evidence to the holder",
                MeasurementLog.Outcome.NEW, log.record(heldTidal));
        ResponseCoefficientReduction.Result resolved = ResponseCoefficientReduction.reduce(log.list());
        assertEquals("HYPER14 the same stored records reduce once the missing constant arrives",
                ResponseCoefficientReduction.Status.ESTIMATED, resolved.status());
        assertEquals("HYPER14 the raw records are still untouched",
                rawSnapshot, log.samplesOf(HyperphysicsQuantities.GRAVITY_GRADIENT.key()));
        ResponseCoefficientReduction.Coupling electromagnetic = couplingOf(resolved,
                HyperphysicsQuantities.RESPONSE_COUPLING_ELECTROMAGNETIC);
        assertEquals("HYPER14 the freed coupling is recovered exactly",
                KNOWN_A_E, electromagnetic.value(), Math.abs(KNOWN_A_E) * 1e-9d);
        assertEquals("HYPER14 only the freed coupling is written", 1, resolved.records().size());

        // Writing the estimate onto the holder follows the holder's law: first NEW, a better
        // campaign IMPROVEs what is held, an equal one announces NO_IMPROVEMENT.
        MeasurementRecord firstEstimate = resolved.records().get(0);
        assertEquals("HYPER14 the first estimate is new to the holder",
                MeasurementLog.Outcome.NEW, log.record(firstEstimate));

        List<MeasurementRecord> repeatedEvidence = new ArrayList<>();
        for (int i = 0; i < shared.length; i++) {
            double xG = shared[i];
            double xE = 2d * xG + 0.5d;
            double tAxial = 1.8d - 0.6d * i;
            double floor = 0.05d * Math.abs(tAxial);
            double uSigned = tAxial < 0d ? -floor : floor;
            double y = KNOWN_A_G * xG + KNOWN_A_E * xE + 1.2d + 0.8d * uSigned;
            for (int copy = 0; copy < 4; copy++) {
                repeatedEvidence.add(rawRow(y, xG, xE, tAxial, floor, 0.5d,
                        1000L + 200L * i + 10000L * copy));
            }
        }
        repeatedEvidence.add(heldTidal);
        ResponseCoefficientReduction.Result improved = ResponseCoefficientReduction.reduce(repeatedEvidence);
        assertEquals("HYPER14 the repeated campaign estimates",
                ResponseCoefficientReduction.Status.ESTIMATED, improved.status());
        assertTrue("HYPER14 repetition improves the freed coupling's precision",
                couplingOf(improved, HyperphysicsQuantities.RESPONSE_COUPLING_ELECTROMAGNETIC).sigma()
                        < electromagnetic.sigma());
        assertEquals("HYPER14 a better estimate improves what the holder holds",
                MeasurementLog.Outcome.IMPROVED,
                log.record(couplingOf(improved, HyperphysicsQuantities.RESPONSE_COUPLING_ELECTROMAGNETIC)
                        .record()));

        ResponseCoefficientReduction.Result again = ResponseCoefficientReduction.reduce(repeatedEvidence);
        assertEquals("HYPER14 the same evidence reduced again is the same estimate",
                couplingOf(improved, HyperphysicsQuantities.RESPONSE_COUPLING_ELECTROMAGNETIC).value(),
                couplingOf(again, HyperphysicsQuantities.RESPONSE_COUPLING_ELECTROMAGNETIC).value(),
                Math.abs(KNOWN_A_E) * 1e-9d);
        assertEquals("HYPER14 an equal estimate announces no improvement",
                MeasurementLog.Outcome.NO_IMPROVEMENT,
                log.record(couplingOf(again, HyperphysicsQuantities.RESPONSE_COUPLING_ELECTROMAGNETIC)
                        .record()));
    }

    // ── the fixtures ─────────────────────────────────────────────────────────────

    /** The nine-row base design with a constant and a tidal-walking systematic folded into y. */
    private static List<MeasurementRecord> baseRows() {
        return baseRows(ROW_X_G.length);
    }

    private static List<MeasurementRecord> baseRows(int count) {
        List<MeasurementRecord> rows = new ArrayList<>();
        for (int i = 0; i < count; i++) {
            double floor = 0.05d * Math.abs(ROW_T_AXIAL[i]);
            double uSigned = ROW_T_AXIAL[i] < 0d ? -floor : floor;
            double y = KNOWN_A_G * ROW_X_G[i] + KNOWN_A_E * ROW_X_E[i] + 2.0d + uSigned;
            rows.add(rawRow(y, ROW_X_G[i], ROW_X_E[i], ROW_T_AXIAL[i], floor, ROW_RANDOM_SIGMA[i],
                    100L + 10L * i));
        }
        return rows;
    }

    private static List<MeasurementRecord> repsRows(int reps) {
        List<MeasurementRecord> rows = new ArrayList<>();
        for (int copy = 0; copy < reps; copy++) {
            for (int i = 0; i < REPS_X_G.length; i++) {
                double floor = 0.05d * Math.abs(REPS_T_AXIAL[i]);
                double uSigned = REPS_T_AXIAL[i] < 0d ? -floor : floor;
                double y = KNOWN_A_G * REPS_X_G[i] + KNOWN_A_E * REPS_X_E[i] + 1.5d + 0.9d * uSigned;
                rows.add(rawRow(y, REPS_X_G[i], REPS_X_E[i], REPS_T_AXIAL[i], floor,
                        REPS_RANDOM_SIGMA[i], 100L + 10L * i + 1000L * copy));
            }
        }
        return rows;
    }

    private static List<MeasurementRecord> heldRows() {
        List<MeasurementRecord> rows = new ArrayList<>();
        for (int i = 0; i < HELD_X_G.length; i++) {
            double floor = 0.05d * Math.abs(HELD_T_AXIAL[i]);
            double uSigned = HELD_T_AXIAL[i] < 0d ? -floor : floor;
            double y = KNOWN_A_G * HELD_X_G[i] + KNOWN_A_E * HELD_X_E[i] + 1.8d + 0.7d * uSigned;
            rows.add(rawRow(y, HELD_X_G[i], HELD_X_E[i], HELD_T_AXIAL[i], floor,
                    HELD_RANDOM_SIGMA[i], 400L + 10L * i));
        }
        return rows;
    }

    /**
     * One raw gradiometer reading of the reduction's row shape: the four conditions the fit reads,
     * a stated uncertainty combining the random sigma and the systematic floor in quadrature, and
     * the reading's value.
     */
    private static MeasurementRecord rawRow(double y, double xG, double xE, double tAxial,
                                            double floor, double randomSigma, long tick) {
        double uncertainty = Math.sqrt(randomSigma * randomSigma + floor * floor);
        return new MeasurementRecord(HyperphysicsQuantities.GRAVITY_GRADIENT,
                MeasurementRecord.Kind.RAW_READING, y, uncertainty, tick,
                ComparatorModel.ORIGIN_COMPARATOR, rowConditions(xG, xE, tAxial, floor));
    }

    /** A raw reading from a build that predates the systematic-floor condition: regressors only. */
    private static MeasurementRecord rawRowMissingConditions(double y, double xG, double xE, long tick) {
        return new MeasurementRecord(HyperphysicsQuantities.GRAVITY_GRADIENT,
                MeasurementRecord.Kind.RAW_READING, y, 0.1d, tick,
                ComparatorModel.ORIGIN_COMPARATOR, Arrays.asList(
                MeasurementCondition.unquantified(ComparatorModel.CONDITION_X_G,
                        ComparatorModel.UNIT_XG_S4_M2, xG),
                MeasurementCondition.unquantified(ComparatorModel.CONDITION_X_E,
                        ComparatorModel.UNIT_XE_T2_M2, xE)));
    }

    private static List<MeasurementCondition> rowConditions(double xG, double xE, double tAxial,
                                                            double floor) {
        return Arrays.asList(
                MeasurementCondition.unquantified(ComparatorModel.CONDITION_X_G,
                        ComparatorModel.UNIT_XG_S4_M2, xG),
                MeasurementCondition.unquantified(ComparatorModel.CONDITION_X_E,
                        ComparatorModel.UNIT_XE_T2_M2, xE),
                MeasurementCondition.unquantified(ComparatorModel.CONDITION_CLASSICAL_AXIAL,
                        ComparatorModel.UNIT_GRADIENT_S2, tAxial),
                MeasurementCondition.unquantified(ComparatorModel.CONDITION_SYSTEMATIC_FLOOR,
                        ComparatorModel.UNIT_GRADIENT_S2, floor));
    }

    private static MeasurementRecord heldCoupling(MeasuredQuantity quantity, double value,
                                                  double sigma, long tick) {
        return new MeasurementRecord(quantity, MeasurementRecord.Kind.DERIVED_COEFFICIENT,
                value, sigma, tick, ResponseCoefficientReduction.ORIGIN_REDUCTION,
                Collections.<MeasurementCondition>emptyList());
    }

    private static MeasurementRecord withValue(MeasurementRecord record, double value) {
        return new MeasurementRecord(record.quantity(), record.kind(), value, record.uncertainty(),
                record.observedTick(), record.origin(), record.conditions());
    }

    private static MeasurementRecord withSigma(MeasurementRecord record, double sigma) {
        return new MeasurementRecord(record.quantity(), record.kind(), record.value(), sigma,
                record.observedTick(), record.origin(), record.conditions());
    }

    private static ResponseCoefficientReduction.Coupling couplingOf(
            ResponseCoefficientReduction.Result result, MeasuredQuantity quantity) {
        for (ResponseCoefficientReduction.Coupling coupling : result.couplings()) {
            if (coupling.quantity().equals(quantity)) {
                return coupling;
            }
        }
        throw new AssertionError("the result carries no coupling for " + quantity.key());
    }

    /**
     * The estimate's weight on one row, measured: perturb that row's value alone and read how the
     * estimate responds. The estimator is linear in the data, so the response per unit
     * perturbation IS the weight the variance propagation must use.
     */
    private static double rowSensitivity(List<MeasurementRecord> rows, MeasuredQuantity quantity, int row) {
        double base = couplingOf(ResponseCoefficientReduction.reduce(rows), quantity).value();
        List<MeasurementRecord> perturbed = new ArrayList<>(rows);
        perturbed.set(row, withValue(rows.get(row), rows.get(row).value() + PERTURBATION));
        double moved = couplingOf(ResponseCoefficientReduction.reduce(perturbed), quantity).value();
        return (moved - base) / PERTURBATION;
    }

    /**
     * The estimate's sensitivity to a supplied held value, measured the same way: perturb the
     * held record's value and read the estimate's response per unit perturbation.
     */
    private static double heldValueSensitivity(List<MeasurementRecord> rows, MeasurementRecord held,
                                               MeasuredQuantity estimated) {
        List<MeasurementRecord> withHeld = new ArrayList<>(rows);
        withHeld.add(held);
        double base = couplingOf(ResponseCoefficientReduction.reduce(withHeld), estimated).value();
        List<MeasurementRecord> moved = new ArrayList<>(rows);
        moved.add(withValue(held, held.value() + PERTURBATION));
        double shifted = couplingOf(ResponseCoefficientReduction.reduce(moved), estimated).value();
        return (shifted - base) / PERTURBATION;
    }

    /** The Earth-like body system the campaign measures: derived field, seeded moon, real star. */
    private static PlanetEnvironment tailEnv(long seed, double moonPhase) {
        Optional<PlanetaryDipole> dipole = MagnetosphereDerivation.derive(1d, 1d,
                (long) AstronomicalBodyHelper.TICKS_PER_DAY, false, true, 1d, seed);
        assertTrue("the campaign body keeps a dynamo", dipole.isPresent());
        GravityCompanion moon = GravityCompanion.of(MU_MOON, tick -> {
            double angle = moonPhase + 2d * Math.PI * tick / MOON_PERIOD_TICKS;
            return new Vector3d(MOON_SEPARATION_M * Math.cos(angle),
                    MOON_SEPARATION_M * Math.sin(angle), 0d);
        });
        GravityCompanion star = GravityCompanion.fixed(MU_STAR, STAR_POS);
        Optional<Magnetotail> tail = MagnetotailDerivation.deriveForBody(dipole.get(),
                tick -> new Vector3d(STAR_POS), seed ^ 0x5DEECE66DL,
                AstronomicalBodyHelper.SECONDS_PER_TICK);
        assertTrue("the campaign body keeps a magnetotail", tail.isPresent());
        return PlanetEnvironment.of(dipole, Optional.of(GravityFamily.of(MU_BODY,
                Arrays.asList(moon, star))), tail, AstronomicalBodyHelper.TICKS_PER_DAY, 0d);
    }

    /**
     * One campaign over the ruled instrument's own placements: twelve positions - a centre in the
     * near tail and eleven shell points a 40,000-block hop away - each read through six arm
     * orientations, alternating the control as the controller's own plan alternates it, one
     * 100-tick integration window per placement with a 60-tick repositioning gap between windows.
     */
    private static List<MeasurementRecord> campaignRecords(PlanetEnvironment env, long t0, int seedIndex) {
        Magnetotail tail = env.magnetotailModel().get();
        Vector3d centre = new Vector3d(tail.noseM() + 0.07d * tail.lengthM(), 0d, 2.5e6d);
        List<Vector3d> positions = new ArrayList<>();
        positions.add(new Vector3d(centre));
        Random rng = new Random(31L + 97L * seedIndex);
        for (int k = 0; k < 11; k++) {
            Vector3d dir = new Vector3d(rng.nextGaussian(), rng.nextGaussian(), rng.nextGaussian())
                    .normalize();
            positions.add(new Vector3d(centre).fma(1e7d, dir));
        }
        List<Vector3d> axes = new ArrayList<>();
        axes.add(new Vector3d(1d, 0d, 0d));
        axes.add(new Vector3d(0d, 0d, 1d));
        axes.add(new Vector3d(0.5773502691896258d, 0.5773502691896258d, 0.5773502691896258d));
        axes.add(new Vector3d(0.6d, 0.8d, 0d).normalize());
        axes.add(new Vector3d(0d, 0.6d, 0.8d).normalize());
        axes.add(new Vector3d(-0.5d, 0.7d, 0.5d).normalize());

        double rangeLimit = ComparatorModel.rangeLimitS2(2d,
                StellurgyConfiguration.DEFAULT_COMPARATOR_BASE_RANGE_S2,
                StellurgyConfiguration.DEFAULT_COMPARATOR_RANGE_PER_MODULE_S2);
        List<MeasurementRecord> records = new ArrayList<>();
        int window = 0;
        for (Vector3d position : positions) {
            for (Vector3d axis : axes) {
                ControlConfiguration control = window % 2 == 0
                        ? ControlConfiguration.NOMINAL : ControlConfiguration.FIELD_OFF;
                long endTick = t0 + 160L * window + 100L;
                ComparatorModel.Outcome outcome = ComparatorModel.read(env::sample, position, axis,
                        endTick, 17d, 5d, 100L, AstronomicalBodyHelper.SECONDS_PER_TICK, control,
                        rangeLimit, StellurgyConfiguration.DEFAULT_COMPARATOR_LEAK_FRACTION,
                        StellurgyConfiguration.DEFAULT_COMPARATOR_ARM_MASS_KG,
                        ComparatorModel.ORIGIN_COMPARATOR);
                if (outcome.status() == ComparatorModel.Status.RECORDED) {
                    records.add(outcome.record());
                }
                window++;
            }
        }
        return records;
    }
}
