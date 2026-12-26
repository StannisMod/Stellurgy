package dev.stannismod.stellurgy.environment;

import dev.stannismod.stellurgy.measurement.HyperphysicsQuantities;
import dev.stannismod.stellurgy.measurement.MeasuredQuantity;
import dev.stannismod.stellurgy.measurement.MeasurementCondition;
import dev.stannismod.stellurgy.measurement.MeasurementRecord;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;

/**
 * The comparator chain's PROCESS stage: reduce a holder's raw differential readings into the two
 * response couplings of the law {@code y = A_g X_g + A_e X_e} (C33's DIFF-1), or refuse with the
 * cause named. Pure - the evidence enters as the records the carriers hold, nothing here ticks,
 * stores or reads a block, and reading the evidence never consumes it: the same stored records
 * reduce again after the missing evidence arrives, which is the chain's ordering property (C25
 * HYPER-14).
 *
 * <p><b>The fit.</b> Weighted least squares over the records that carry the comparator's full
 * condition set, one row per record. Each row's weight is keyed on its RANDOM variance alone -
 * {@code rVar = uncertainty^2 - systematicFloor^2}, the part of the stated uncertainty that
 * independent windows average down - because the systematic part is not noise to beat down with
 * patience but a floor to absorb structurally: the unknown offset a build's calibration leaves
 * enters as a NUISANCE SPAN {constant, the signed systematic floor}, projected out of the
 * regressors and of the data before any coefficient is fitted. A systematic that walks with the
 * classical tidal background therefore never masquerades as a coupling, and dwell that bought
 * only the random term down never buys a coupling it cannot see through the floor.</p>
 *
 * <p><b>Held couplings are subtracted, never re-derived.</b> A DERIVED_COEFFICIENT record of
 * either coupling in the evidence is a coupling the player SUPPLIES: its value is subtracted from
 * the data before the fit, and its own stated uncertainty propagates into the fitted coupling
 * through the fit's sensitivity to what was subtracted. Supplying a coupling is how a dataset
 * that cannot separate the two (a single signal, or two regressors that vary together) still
 * yields the other coupling - the constant the earlier experiment taught, subtracted here.</p>
 *
 * <p><b>Verdicts are computed, never stored.</b> ESTIMATED when at least one coupling was
 * estimated with its propagated uncertainty (per-coupling: estimated, not separated by this
 * evidence, or supplied held - each readable, each with its actionable cause); the data refusing
 * to separate what was asked is UNRESOLVED_INSUFFICIENT_VARIATION naming the variation that is
 * missing; residuals that reject the law over this evidence are CONTRADICTED_MODEL and write
 * nothing; both couplings supplied is NOTHING_TO_ESTIMATE; and records that cannot enter the fit
 * at all leave NO_USABLE_EVIDENCE with per-cause counts. A contradiction is not fixed by lowering
 * noise or adding copies, and no nonzero sample becomes perfect knowledge: precision travels as
 * the propagated uncertainty on the records this reduction hands to a carrier.</p>
 *
 * <p><b>What the records this fits look like.</b> A raw reading of the gradiometer's quantity
 * whose conditions state both regressors, the classical axial tidal background and the
 * systematic floor (CMP-19/CMP-20's condition set). A record missing one of those is skipped and
 * the refusal names the keys it lacked - an uncalibrated or clipped record is evidence paused,
 * not evidence silently dropped. Values are the window's expectation (CMP-19): the true-model
 * residuals of this fit are round-off, and the contradiction verdict exists for the instrument
 * whose values carry contamination the span cannot absorb - today only hand-built evidence
 * reaches it, which is why its threshold is stated here and not tuned in config.</p>
 */
public final class ResponseCoefficientReduction {

    /** Provenance identifier the DERIVED_COEFFICIENT records this reduction produces carry. */
    public static final String ORIGIN_REDUCTION = "reduction";

    /**
     * A regressor counts as varying only if its nuisance-projected, scale-normalised weighted RMS
     * exceeds this. A regressor with real variation sits near 1 (it is scaled by its own max);
     * one constant or collinear with the span collapses to round-off (~1e-16). The 1e-7 line
     * leaves nine orders of margin on either side.
     */
    private static final double IDENTIFIABILITY_RMS = 1e-7d;

    /** Two columns count as collinear only within round-off of perfect proportionality. */
    private static final double COLLINEAR_SLACK = 1e-9d;

    /**
     * The chi-square per degree of freedom above which the residuals reject the law over this
     * evidence. A calibrated fit sits near 1; 4 is a clear excess (a p below 1e-3 for any
     * moderate dof), chosen as a diagnostic bound - nothing gameplay-priced rides on it, and
     * expectation-valued records (CMP-19) sit at round-off, not near 1. Public because the
     * readout states it and the pinning test asserts against the same number, not a copy of it.
     */
    public static final double CONTRADICTION_CHI2_PER_DOF = 4.0d;

    /** The two couplings, in the requirement's row order. */
    private static final List<MeasuredQuantity> COUPLINGS = Collections.unmodifiableList(Arrays.asList(
            HyperphysicsQuantities.RESPONSE_COUPLING_TIDAL,
            HyperphysicsQuantities.RESPONSE_COUPLING_ELECTROMAGNETIC));

    private ResponseCoefficientReduction() {
    }

    /** What the whole ask ended as. Each state is a distinct, readable cause. */
    public enum Status {
        /** At least one coupling was estimated with its propagated uncertainty. */
        ESTIMATED,
        /** The evidence cannot separate the couplings that were not supplied held. */
        UNRESOLVED_INSUFFICIENT_VARIATION,
        /** The residuals reject the two-coupling law over this evidence; nothing is written. */
        CONTRADICTED_MODEL,
        /** Both couplings were supplied held; there was nothing left to estimate. */
        NOTHING_TO_ESTIMATE,
        /** No record in the evidence can enter the fit; the skip reasons name what each lacks. */
        NO_USABLE_EVIDENCE
    }

    /** One coupling's outcome. */
    public enum CouplingState {
        /** Estimated from this evidence, with its propagated uncertainty. */
        ESTIMATED,
        /** This evidence cannot separate it, and none was supplied held. */
        NOT_SEPARATED,
        /** Supplied as a held DERIVED_COEFFICIENT record: subtracted, never re-derived. */
        HELD
    }

    /** One coupling's outcome. Immutable. */
    public static final class Coupling {
        private final MeasuredQuantity quantity;
        private final CouplingState state;
        private final double value;
        private final double sigma;
        private final MeasurementRecord record;

        private Coupling(MeasuredQuantity quantity, CouplingState state, double value, double sigma,
                         MeasurementRecord record) {
            this.quantity = quantity;
            this.state = state;
            this.value = value;
            this.sigma = sigma;
            this.record = record;
        }

        /** Which coupling this is. */
        public MeasuredQuantity quantity() {
            return quantity;
        }

        /** What this evidence did with it. */
        public CouplingState state() {
            return state;
        }

        /**
         * The estimate in the coupling's own unit - NaN when not separated; the supplied value
         * when held.
         */
        public double value() {
            return value;
        }

        /** The propagated standard uncertainty of the estimate; NaN unless estimated. */
        public double sigma() {
            return sigma;
        }

        /** The DERIVED_COEFFICIENT record to hand to a carrier; null on every refusal. */
        public MeasurementRecord record() {
            return record;
        }
    }

    /** One reduction ask's outcome. Immutable; verdicts carry no state and are computed fresh. */
    public static final class Result {
        private final Status status;
        private final List<Coupling> couplings;
        private final int rowsUsed;
        private final int rowsSkipped;
        private final String skipReason;
        private final double chiSquarePerDof;
        private final int degreesOfFreedom;
        private final double correlation;

        private Result(Status status, List<Coupling> couplings, int rowsUsed, int rowsSkipped,
                       String skipReason, double chiSquarePerDof, int degreesOfFreedom,
                       double correlation) {
            this.status = status;
            this.couplings = couplings;
            this.rowsUsed = rowsUsed;
            this.rowsSkipped = rowsSkipped;
            this.skipReason = skipReason;
            this.chiSquarePerDof = chiSquarePerDof;
            this.degreesOfFreedom = degreesOfFreedom;
            this.correlation = correlation;
        }

        /** What the whole ask ended as. */
        public Status status() {
            return status;
        }

        /** Both couplings' outcomes, tidal first. */
        public List<Coupling> couplings() {
            return couplings;
        }

        /** How many records entered the fit. */
        public int rowsUsed() {
            return rowsUsed;
        }

        /** How many records in the evidence could not enter the fit. */
        public int rowsSkipped() {
            return rowsSkipped;
        }

        /** Why records were skipped, with per-cause counts; empty when none were. */
        public String skipReason() {
            return skipReason;
        }

        /**
         * The fit's chi-square per degree of freedom; NaN when no residual contradiction could be
         * tested (no estimate, or a just-determined fit with nothing left over).
         */
        public double chiSquarePerDof() {
            return chiSquarePerDof;
        }

        /** The fit's degrees of freedom; 0 when nothing was fitted. */
        public int degreesOfFreedom() {
            return degreesOfFreedom;
        }

        /** The weighted correlation between the two estimates; NaN unless both were estimated. */
        public double correlation() {
            return correlation;
        }

        /** The records to hand to a carrier, in coupling order; empty on every refusal. */
        public List<MeasurementRecord> records() {
            List<MeasurementRecord> out = new ArrayList<>();
            for (Coupling coupling : couplings) {
                if (coupling.record() != null) {
                    out.add(coupling.record());
                }
            }
            return out;
        }

        /** The outcome in words, one line per coupling plus the ask's own facts. */
        public List<String> statements() {
            List<String> out = new ArrayList<>();
            out.add("reduction: " + status + " - " + rowsUsed + " usable record(s)"
                    + (rowsSkipped > 0 ? ", " + rowsSkipped + " skipped" : "")
                    + (skipReason.isEmpty() ? "" : ": " + skipReason));
            for (Coupling coupling : couplings) {
                switch (coupling.state()) {
                    case ESTIMATED:
                        out.add(String.format(Locale.ROOT, "%s = %.6g +/- %.2g %s (fractional %.3g)",
                                coupling.quantity().key(), coupling.value(), coupling.sigma(),
                                coupling.quantity().unit(),
                                Math.abs(coupling.value()) > 0d
                                        ? coupling.sigma() / Math.abs(coupling.value())
                                        : Double.POSITIVE_INFINITY));
                        break;
                    case NOT_SEPARATED:
                        out.add(coupling.quantity().key() + ": not separated by this evidence - its"
                                + " regressor shows no independent variation after the systematic"
                                + " span is removed; supply it held, or bring evidence where it varies");
                        break;
                    default:
                        out.add(String.format(Locale.ROOT, "%s supplied held: %.6g +/- %.2g %s (subtracted, not re-derived)",
                                coupling.quantity().key(), coupling.value(), coupling.sigma(),
                                coupling.quantity().unit()));
                        break;
                }
            }
            if (status == Status.ESTIMATED || status == Status.CONTRADICTED_MODEL) {
                if (Double.isNaN(chiSquarePerDof)) {
                    out.add("residual contradiction untestable: the fit is just-determined, nothing is left over");
                } else {
                    out.add(String.format(Locale.ROOT, "residual chi2/dof = %.3g against the bound %.3g",
                            chiSquarePerDof, CONTRADICTION_CHI2_PER_DOF));
                }
            }
            if (status == Status.CONTRADICTED_MODEL) {
                out.add("a contradiction is not fixed by lower noise or more copies - the values"
                        + " carry contamination the systematic span cannot absorb");
            }
            return out;
        }
    }

    /**
     * Reduce {@code evidence} - the records a holder's union carries - into the response law's
     * couplings. Raw gradiometer readings with the comparator's condition set enter the fit;
     * DERIVED_COEFFICIENT records of either coupling are held couplings, subtracted and never
     * re-derived; everything else is skipped and the refusal names why, per cause.
     *
     * @param evidence the records a holder's union carries, in any order; never null
     */
    public static Result reduce(List<MeasurementRecord> evidence) {
        Objects.requireNonNull(evidence, "the evidence being reduced");
        Map<String, Integer> skipCauses = new LinkedHashMap<>();
        List<double[]> rows = new ArrayList<>();
        long latestTick = Long.MIN_VALUE;
        MeasurementRecord heldTidal = null;
        MeasurementRecord heldElectromagnetic = null;

        for (MeasurementRecord record : evidence) {
            if (record == null) {
                count(skipCauses, "a null record");
                continue;
            }
            MeasuredQuantity quantity = record.quantity();
            if (quantity.equals(HyperphysicsQuantities.RESPONSE_COUPLING_TIDAL)
                    && record.kind() == MeasurementRecord.Kind.DERIVED_COEFFICIENT) {
                if (heldTidal == null || record.uncertainty() < heldTidal.uncertainty()) {
                    heldTidal = record;
                }
                continue;
            }
            if (quantity.equals(HyperphysicsQuantities.RESPONSE_COUPLING_ELECTROMAGNETIC)
                    && record.kind() == MeasurementRecord.Kind.DERIVED_COEFFICIENT) {
                if (heldElectromagnetic == null || record.uncertainty() < heldElectromagnetic.uncertainty()) {
                    heldElectromagnetic = record;
                }
                continue;
            }
            if (!quantity.equals(HyperphysicsQuantities.GRAVITY_GRADIENT)
                    || record.kind() != MeasurementRecord.Kind.RAW_READING) {
                count(skipCauses, "not a raw gradiometer reading");
                continue;
            }
            Double xG = conditionValue(record, ComparatorModel.CONDITION_X_G);
            Double xE = conditionValue(record, ComparatorModel.CONDITION_X_E);
            Double floor = conditionValue(record, ComparatorModel.CONDITION_SYSTEMATIC_FLOOR);
            Double tAxial = conditionValue(record, ComparatorModel.CONDITION_CLASSICAL_AXIAL);
            List<String> missing = new ArrayList<>();
            if (xG == null) {
                missing.add(ComparatorModel.CONDITION_X_G);
            }
            if (xE == null) {
                missing.add(ComparatorModel.CONDITION_X_E);
            }
            if (floor == null) {
                missing.add(ComparatorModel.CONDITION_SYSTEMATIC_FLOOR);
            }
            if (tAxial == null) {
                missing.add(ComparatorModel.CONDITION_CLASSICAL_AXIAL);
            }
            if (!missing.isEmpty()) {
                count(skipCauses, "missing the " + String.join(", ", missing) + " condition(s)");
                continue;
            }
            double rVar = record.uncertainty() * record.uncertainty() - floor * floor;
            if (!(rVar > 0d)) {
                count(skipCauses, floor > record.uncertainty()
                        ? "an uncertainty below its systematic floor"
                        : "no random variance below the systematic floor");
                continue;
            }
            double uSigned = tAxial < 0d ? -floor : floor;
            rows.add(new double[]{record.value(), xG, xE, uSigned, rVar});
            latestTick = Math.max(latestTick, record.observedTick());
        }

        boolean holdTidal = heldTidal != null;
        boolean holdElectromagnetic = heldElectromagnetic != null;
        if (holdTidal && holdElectromagnetic) {
            return refused(Status.NOTHING_TO_ESTIMATE, skipCauses, 0,
                    carriedCouplings(true, heldTidal, true, heldElectromagnetic),
                    "both couplings were supplied held: remove one from the input to re-derive it,"
                            + " or bring evidence the holder does not already carry");
        }
        if (rows.isEmpty()) {
            return refused(Status.NO_USABLE_EVIDENCE, skipCauses, 0,
                    carriedCouplings(holdTidal, heldTidal, holdElectromagnetic, heldElectromagnetic),
                    "no record in this evidence can enter the fit");
        }

        int n = rows.size();
        double[] y = new double[n];
        double[] xG = new double[n];
        double[] xE = new double[n];
        double[] uS = new double[n];
        double[] rVar = new double[n];
        for (int i = 0; i < n; i++) {
            double[] row = rows.get(i);
            y[i] = row[0];
            xG[i] = row[1];
            xE[i] = row[2];
            uS[i] = row[3];
            rVar[i] = row[4];
        }

        // Weights on the random variance alone, normalised so the basis arithmetic is scaled.
        double[] w = new double[n];
        double sumW = 0d;
        for (int i = 0; i < n; i++) {
            w[i] = 1d / rVar[i];
            sumW += w[i];
        }
        double[] wn = new double[n];
        for (int i = 0; i < n; i++) {
            wn[i] = w[i] / sumW;
        }

        // The nuisance span: a constant offset, and the signed systematic walking with the
        // classical tidal background (Gram-Schmidt under the weighted inner product).
        List<double[]> nuisance = new ArrayList<>();
        double[] e0 = new double[n];
        for (int i = 0; i < n; i++) {
            e0[i] = 1d;
        }
        nuisance.add(e0);
        double meanU = 0d;
        double maxU = 0d;
        for (int i = 0; i < n; i++) {
            meanU += wn[i] * uS[i];
            maxU = Math.max(maxU, Math.abs(uS[i]));
        }
        if (maxU > 0d) {
            double[] e1 = new double[n];
            double varU = 0d;
            for (int i = 0; i < n; i++) {
                e1[i] = uS[i] - meanU;
                varU += wn[i] * e1[i] * e1[i];
            }
            if (Math.sqrt(varU) > 1e-9d * maxU) {
                orthogonalize(e1, nuisance, wn);
                nuisance.add(e1);
            }
        }

        // The data with the held couplings subtracted, and the regressors, all freed of the span.
        double[] yEff = new double[n];
        double[] u = new double[n];
        double[] v = new double[n];
        double scG = 0d;
        double scE = 0d;
        for (int i = 0; i < n; i++) {
            yEff[i] = y[i] - (holdTidal ? heldTidal.value() * xG[i] : 0d)
                    - (holdElectromagnetic ? heldElectromagnetic.value() * xE[i] : 0d);
            scG = Math.max(scG, Math.abs(xG[i]));
            scE = Math.max(scE, Math.abs(xE[i]));
        }
        if (!(scG > 0d)) {
            scG = 1d;
        }
        if (!(scE > 0d)) {
            scE = 1d;
        }
        for (int i = 0; i < n; i++) {
            u[i] = xG[i] / scG;
            v[i] = xE[i] / scE;
        }
        projectOut(u, nuisance, wn);
        projectOut(v, nuisance, wn);
        projectOut(yEff, nuisance, wn);
        double normU = weightedRms(u, wn);
        double normV = weightedRms(v, wn);

        boolean fitTidal = !holdTidal;
        boolean fitElectromagnetic = !holdElectromagnetic;
        boolean okTidal = fitTidal && normU > IDENTIFIABILITY_RMS;
        boolean okElectromagnetic = fitElectromagnetic && normV > IDENTIFIABILITY_RMS;

        List<double[]> columns = new ArrayList<>();
        if (okTidal) {
            double[] c = new double[n];
            for (int i = 0; i < n; i++) {
                c[i] = u[i] / normU;
            }
            columns.add(c);
        }
        if (okElectromagnetic) {
            double[] c = new double[n];
            for (int i = 0; i < n; i++) {
                c[i] = v[i] / normV;
            }
            columns.add(c);
        }
        double correlation = Double.NaN;
        if (columns.size() == 2) {
            correlation = 0d;
            for (int i = 0; i < n; i++) {
                correlation += wn[i] * columns.get(0)[i] * columns.get(1)[i];
            }
            if (Math.abs(correlation) >= 1d - COLLINEAR_SLACK) {
                return refused(Status.UNRESOLVED_INSUFFICIENT_VARIATION, skipCauses, n,
                        carriedCouplings(holdTidal, heldTidal, holdElectromagnetic, heldElectromagnetic),
                        "the two regressors vary together across this evidence - the data cannot"
                                + " separate the couplings; supply one held, or bring evidence where"
                                + " they vary independently");
            }
        }
        if (columns.isEmpty()) {
            StringBuilder missing = new StringBuilder();
            if (fitTidal) {
                missing.append("the tidal regressor X_g");
            }
            if (fitElectromagnetic) {
                if (missing.length() > 0) {
                    missing.append(" and ");
                }
                missing.append("the electromagnetic regressor X_e");
            }
            return refused(Status.UNRESOLVED_INSUFFICIENT_VARIATION, skipCauses, n,
                    carriedCouplings(holdTidal, heldTidal, holdElectromagnetic, heldElectromagnetic),
                    missing + " show(s) no independent variation after the systematic span is"
                            + " removed - a single placement cannot separate what it does not vary");
        }

        int k = columns.size();
        int dof = n - nuisance.size() - k;
        double[][] minv = inverseOf(columns, wn);
        double[] rightHandSide = new double[k];
        for (int b = 0; b < k; b++) {
            double s = 0d;
            for (int i = 0; i < n; i++) {
                s += wn[i] * columns.get(b)[i] * yEff[i];
            }
            rightHandSide[b] = s;
        }

        // Estimator weights: coupling = sum_i b_i (y_i - held parts), so the variance of the
        // estimate is sum b_i^2 rVar_i plus the held couplings' own variances through the
        // sensitivity of the estimate to what was subtracted.
        double[] bTidal = null;
        double[] bElectromagnetic = null;
        if (okTidal) {
            bTidal = new double[n];
            for (int i = 0; i < n; i++) {
                double s = 0d;
                for (int a = 0; a < k; a++) {
                    s += minv[0][a] * wn[i] * columns.get(a)[i];
                }
                bTidal[i] = s / (scG * normU);
            }
        }
        if (okElectromagnetic) {
            bElectromagnetic = new double[n];
            int row = okTidal ? 1 : 0;
            for (int i = 0; i < n; i++) {
                double s = 0d;
                for (int a = 0; a < k; a++) {
                    s += minv[row][a] * wn[i] * columns.get(a)[i];
                }
                bElectromagnetic[i] = s / (scE * normV);
            }
        }

        Coupling tidal = estimate(COUPLINGS.get(0), okTidal, heldTidal, bTidal, yEff, rVar, latestTick,
                xE, heldElectromagnetic);
        Coupling electromagnetic = estimate(COUPLINGS.get(1), okElectromagnetic, heldElectromagnetic,
                bElectromagnetic, yEff, rVar, latestTick, xG, heldTidal);

        double[] alpha = new double[k];
        for (int a = 0; a < k; a++) {
            for (int b = 0; b < k; b++) {
                alpha[a] += minv[a][b] * rightHandSide[b];
            }
        }
        double chi2 = 0d;
        for (int i = 0; i < n; i++) {
            double fitted = 0d;
            for (int a = 0; a < k; a++) {
                fitted += alpha[a] * columns.get(a)[i];
            }
            double residual = yEff[i] - fitted;
            chi2 += w[i] * residual * residual;
        }
        double chi2PerDof = dof >= 1 ? chi2 / dof : Double.NaN;
        if (chi2PerDof > CONTRADICTION_CHI2_PER_DOF) {
            // The estimates this fit produced are not estimates: the law was rejected over this
            // evidence, so nothing is written and no coupling claims a state it did not earn. The
            // chi-square that crossed the bound is reported - it is the diagnosis.
            return refused(Status.CONTRADICTED_MODEL, skipCauses, n,
                    carriedCouplings(holdTidal, heldTidal, holdElectromagnetic, heldElectromagnetic),
                    String.format(Locale.ROOT,
                            "the residuals reject the two-coupling law over this evidence: chi2/dof"
                                    + " = %.3g against the bound %.3g; nothing was written",
                            chi2PerDof, CONTRADICTION_CHI2_PER_DOF),
                    chi2PerDof, dof);
        }
        return new Result(Status.ESTIMATED, Arrays.asList(tidal, electromagnetic), n,
                totalSkipped(skipCauses), reasonOf(skipCauses), chi2PerDof, dof, correlation);
    }

    /**
     * One coupling's outcome from the fit. The propagated variance is the random part
     * {@code sum b_i^2 rVar_i} plus, when the OTHER coupling was supplied held, the held record's
     * own variance through this estimate's sensitivity to what was subtracted
     * {@code (sum b_i x_other,i)^2 sigma_held^2} - the fit's estimate reads
     * {@code sum b_i (y_i - held x_other,i)}, so an error in the held value moves the estimate by
     * exactly that sensitivity.
     *
     * @param quantity          which coupling
     * @param estimable         whether this coupling's regressor is identifiable in this evidence
     * @param ownHeld           this coupling's supplied held record, null when none was supplied
     * @param b                 this estimate's weights over the rows; null unless estimable
     * @param yEff              the span-projected data with held couplings subtracted
     * @param rVar              per-row random variances
     * @param tick              the newest observation tick among the rows used
     * @param otherRegressor    the other coupling's regressor, unprojected
     * @param otherHeld         the other coupling's supplied held record, null when none
     */
    private static Coupling estimate(MeasuredQuantity quantity, boolean estimable,
                                     MeasurementRecord ownHeld, double[] b,
                                     double[] yEff, double[] rVar, long tick, double[] otherRegressor,
                                     MeasurementRecord otherHeld) {
        if (!estimable) {
            if (ownHeld != null) {
                return new Coupling(quantity, CouplingState.HELD, ownHeld.value(),
                        ownHeld.uncertainty(), null);
            }
            return new Coupling(quantity, CouplingState.NOT_SEPARATED, Double.NaN, Double.NaN, null);
        }
        double value = 0d;
        double variance = 0d;
        for (int i = 0; i < b.length; i++) {
            value += b[i] * yEff[i];
            variance += b[i] * b[i] * rVar[i];
        }
        if (otherHeld != null) {
            double sensitivity = 0d;
            for (int i = 0; i < b.length; i++) {
                sensitivity += b[i] * otherRegressor[i];
            }
            variance += sensitivity * sensitivity * otherHeld.uncertainty() * otherHeld.uncertainty();
        }
        MeasurementRecord record = new MeasurementRecord(quantity,
                MeasurementRecord.Kind.DERIVED_COEFFICIENT, value, Math.sqrt(variance), tick,
                ORIGIN_REDUCTION, Collections.<MeasurementCondition>emptyList());
        return new Coupling(quantity, CouplingState.ESTIMATED, value, Math.sqrt(variance), record);
    }

    private static double[][] inverseOf(List<double[]> columns, double[] wn) {
        int k = columns.size();
        double[][] m = new double[k][k];
        for (int a = 0; a < k; a++) {
            for (int b = 0; b < k; b++) {
                double s = 0d;
                for (int i = 0; i < wn.length; i++) {
                    s += wn[i] * columns.get(a)[i] * columns.get(b)[i];
                }
                m[a][b] = s;
            }
        }
        double[][] minv = new double[k][k];
        if (k == 1) {
            minv[0][0] = 1d / m[0][0];
            return minv;
        }
        double det = m[0][0] * m[1][1] - m[0][1] * m[1][0];
        minv[0][0] = m[1][1] / det;
        minv[0][1] = -m[0][1] / det;
        minv[1][0] = -m[1][0] / det;
        minv[1][1] = m[0][0] / det;
        return minv;
    }

    /** Removes from {@code vector} its weighted projection onto every basis vector before it. */
    private static void projectOut(double[] vector, List<double[]> basis, double[] wn) {
        for (double[] b : basis) {
            double d = 0d;
            for (int i = 0; i < vector.length; i++) {
                d += wn[i] * vector[i] * b[i];
            }
            for (int i = 0; i < vector.length; i++) {
                vector[i] -= d * b[i];
            }
        }
    }

    /** Re-orthogonalizes {@code vector} against the basis and renormalizes it to weighted RMS 1. */
    private static void orthogonalize(double[] vector, List<double[]> basis, double[] wn) {
        projectOut(vector, basis, wn);
        double norm = weightedRms(vector, wn);
        if (norm > 0d) {
            for (int i = 0; i < vector.length; i++) {
                vector[i] /= norm;
            }
        }
    }

    private static double weightedRms(double[] vector, double[] wn) {
        double s = 0d;
        for (int i = 0; i < vector.length; i++) {
            s += wn[i] * vector[i] * vector[i];
        }
        return Math.sqrt(s);
    }

    private static Double conditionValue(MeasurementRecord record, String key) {
        for (MeasurementCondition condition : record.conditions()) {
            if (condition.key().equals(key) && condition.value().isPresent()) {
                return condition.value().getAsDouble();
            }
        }
        return null;
    }

    private static void count(Map<String, Integer> causes, String cause) {
        Integer held = causes.get(cause);
        causes.put(cause, held == null ? 1 : held + 1);
    }

    private static int totalSkipped(Map<String, Integer> causes) {
        int total = 0;
        for (int c : causes.values()) {
            total += c;
        }
        return total;
    }

    private static String reasonOf(Map<String, Integer> causes) {
        if (causes.isEmpty()) {
            return "";
        }
        StringBuilder sb = new StringBuilder();
        for (Map.Entry<String, Integer> entry : causes.entrySet()) {
            if (sb.length() > 0) {
                sb.append("; ");
            }
            sb.append(entry.getValue()).append(" record(s): ").append(entry.getKey());
        }
        return sb.toString();
    }

    private static List<Coupling> carriedCouplings(boolean holdTidal, MeasurementRecord heldTidal,
                                                   boolean holdElectromagnetic,
                                                   MeasurementRecord heldElectromagnetic) {
        return Arrays.asList(
                new Coupling(COUPLINGS.get(0), holdTidal ? CouplingState.HELD : CouplingState.NOT_SEPARATED,
                        holdTidal ? heldTidal.value() : Double.NaN,
                        holdTidal ? heldTidal.uncertainty() : Double.NaN, null),
                new Coupling(COUPLINGS.get(1),
                        holdElectromagnetic ? CouplingState.HELD : CouplingState.NOT_SEPARATED,
                        holdElectromagnetic ? heldElectromagnetic.value() : Double.NaN,
                        holdElectromagnetic ? heldElectromagnetic.uncertainty() : Double.NaN, null));
    }

    private static Result refused(Status status, Map<String, Integer> skipCauses, int rowsUsed,
                                  List<Coupling> couplings, String extraReason) {
        return refused(status, skipCauses, rowsUsed, couplings, extraReason, Double.NaN, 0);
    }

    private static Result refused(Status status, Map<String, Integer> skipCauses, int rowsUsed,
                                  List<Coupling> couplings, String extraReason,
                                  double chiSquarePerDof, int degreesOfFreedom) {
        String reason = reasonOf(skipCauses);
        if (!extraReason.isEmpty()) {
            reason = reason.isEmpty() ? extraReason : reason + "; " + extraReason;
        }
        // A refusal hands no record to any carrier, whatever the fit produced before refusing.
        List<Coupling> stripped = new ArrayList<>();
        for (Coupling coupling : couplings) {
            stripped.add(new Coupling(coupling.quantity(), coupling.state(), coupling.value(),
                    coupling.sigma(), null));
        }
        return new Result(status, stripped, rowsUsed, totalSkipped(skipCauses), reason,
                chiSquarePerDof, degreesOfFreedom, Double.NaN);
    }
}
