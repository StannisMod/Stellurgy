package dev.stannismod.stellurgy.environment;

import java.util.List;

/**
 * The identifiability law (C33's DIFF-8): what a record series can and cannot tell about the two
 * response coefficients, stated as a computed verdict, never as a refusal of evidence. One
 * numeric tuple supplies one equation; a series of records identifies both coefficients if and
 * only if its design matrix is full rank with the nuisance parameters included — and when it is
 * not, the verdict names the null direction, which is the "why" a reduction that reduces to
 * nothing must say.
 *
 * <p>The regression: y = A_g xG + A_e xE + b over the series, with a CONSTANT nuisance column b
 * — the minimal nuisance set (the unknown offset any real reduction carries; the regime-ratio
 * nuisances extend the design the same way when the caller's model includes them). The
 * correlation of the two coefficient estimates is formed from the 2×2 Schur complement of the
 * normal matrix over that nuisance — the information about (A_g, A_e) the series holds AFTER
 * the offset is marginalised. The verdicts:
 * <ul>
 * <li><b>IDENTIFIED</b> — the Schur complement is full rank: both coefficients with their
 * uncertainties and their correlation.</li>
 * <li><b>CORRELATED</b> ("mixed" done properly — a narrow correlated coefficient region, never
 * the word alone) — |ρ| ≥ 0.99: both estimates exist, but the coefficient region is a narrow
 * ridge; the conditional uncertainty of either coefficient given the other is its marginal
 * divided by the inflation factor 1/√(1−ρ²) (×7.09 at ρ = 0.99). More identical records do not
 * narrow the ridge; independent variation does.</li>
 * <li><b>DEGENERATE</b> — the regressors are collinear across the series (|ρ| at 1, or a
 * regressor with no variance): the series holds ONE equation in two unknowns. The null
 * direction — the coefficient-space move the series cannot see — is carried in the result, and
 * it is the whole answer: a dataset that reduces to nothing reduces to nothing BECAUSE moving
 * the coefficients along that direction leaves every record unchanged. The same dataset reduces
 * the moment one coefficient is supplied from elsewhere: {@link #identifyWithHeld} fits the
 * other against the held value on the same records.</li>
 * </ul></p>
 *
 * <p>Out-of-order evidence is real and unreducible, never refused: this class computes what a
 * series supports and says so; nothing here gates a record's existence.</p>
 */
public final class CoefficientIdentification {

    private CoefficientIdentification() {
    }

    /** One record: the two curvature projections and the reading, the channels a series carries. */
    public static final class Observation {
        private final double xGS4PerM2;
        private final double xET2PerM2;
        private final double yS2;

        private Observation(double xGS4PerM2, double xET2PerM2, double yS2) {
            this.xGS4PerM2 = xGS4PerM2;
            this.xET2PerM2 = xET2PerM2;
            this.yS2 = yS2;
        }

        /** One record from its channels. */
        public static Observation of(double xGS4PerM2, double xET2PerM2, double yS2) {
            return new Observation(xGS4PerM2, xET2PerM2, yS2);
        }

        /** The gravitational curvature projection, s⁻⁴ m⁻². */
        public double xGS4PerM2() {
            return xGS4PerM2;
        }

        /** The electromagnetic curvature projection, T² m⁻². */
        public double xET2PerM2() {
            return xET2PerM2;
        }

        /** The reading, s⁻². */
        public double yS2() {
            return yS2;
        }
    }

    /** What the series supports. */
    public enum Verdict {
        /** Full rank with the nuisance included: both coefficients identified. */
        IDENTIFIED,
        /** A narrow correlated region: both exist, the ridge is the answer's shape. */
        CORRELATED,
        /** One equation, two unknowns: the null direction is the why. */
        DEGENERATE
    }

    /** The verdict and everything that comes with it. Immutable. */
    public static final class Result {
        private final Verdict verdict;
        private final double aGM2S2;
        private final double aEM2S2T2;
        private final double sigmaAG;
        private final double sigmaAE;
        private final double correlation;
        private final double inflationFactor;
        private final double nullDirectionAG;
        private final double nullDirectionAE;

        private Result(Verdict verdict, double aGM2S2, double aEM2S2T2, double sigmaAG,
                       double sigmaAE, double correlation, double inflationFactor,
                       double nullDirectionAG, double nullDirectionAE) {
            this.verdict = verdict;
            this.aGM2S2 = aGM2S2;
            this.aEM2S2T2 = aEM2S2T2;
            this.sigmaAG = sigmaAG;
            this.sigmaAE = sigmaAE;
            this.correlation = correlation;
            this.inflationFactor = inflationFactor;
            this.nullDirectionAG = nullDirectionAG;
            this.nullDirectionAE = nullDirectionAE;
        }

        /** The verdict. */
        public Verdict verdict() {
            return verdict;
        }

        /** The A_g estimate, m² s²; NaN unless the series identifies or correlates it. */
        public double aGM2S2() {
            return aGM2S2;
        }

        /** The A_e estimate, m² s⁻² T⁻²; NaN unless the series identifies or correlates it. */
        public double aEM2S2T2() {
            return aEM2S2T2;
        }

        /** A_g's marginal uncertainty, m² s²; NaN when degenerate. */
        public double sigmaAG() {
            return sigmaAG;
        }

        /** A_e's marginal uncertainty, m² s⁻² T⁻²; NaN when degenerate. */
        public double sigmaAE() {
            return sigmaAE;
        }

        /** The estimates' correlation; NaN when degenerate. */
        public double correlation() {
            return correlation;
        }

        /** 1/√(1−ρ²): the marginal-to-conditional uncertainty inflation; NaN when degenerate. */
        public double inflationFactor() {
            return inflationFactor;
        }

        /**
         * The null direction's A_g component: with {@link #nullDirectionAE}, the coefficient-space
         * move this series cannot see. NaN unless degenerate.
         */
        public double nullDirectionAG() {
            return nullDirectionAG;
        }

        /** The null direction's A_e component. NaN unless degenerate. */
        public double nullDirectionAE() {
            return nullDirectionAE;
        }

        /**
         * The verdict in words, with its numbers — the statement a reduction that reduces to
         * nothing owes the record's holder.
         */
        public String statement() {
            switch (verdict) {
                case IDENTIFIED:
                    return String.format("identified: A_g = %.6g ± %.2g m^2 s^2, A_e = %.6g ± %.2g m^2 s^-2 T^-2"
                                    + " (correlation %.4f)",
                            aGM2S2, sigmaAG, aEM2S2T2, sigmaAE, correlation);
                case CORRELATED:
                    return String.format("correlated region: A_g = %.6g, A_e = %.6g, rho = %.4f;"
                                    + " the marginal uncertainty is %.3f times the conditional"
                                    + " — independent variation, not more records, narrows the ridge",
                            aGM2S2, aEM2S2T2, correlation, inflationFactor);
                default:
                    if (Double.isNaN(nullDirectionAG)) {
                        return "degenerate: the series holds no constraint on the coefficients;"
                                + " no reduction is possible";
                    }
                    return String.format("degenerate: the regressors are collinear (|rho| at 1);"
                            + " one equation, two unknowns. The series cannot see the coefficient move"
                            + " (%.6g, %.6g) — supply one coefficient and the same records reduce",
                            nullDirectionAG, nullDirectionAE);
            }
        }
    }

    /**
     * What {@code series} supports about (A_g, A_e), with the constant nuisance marginalised.
     *
     * @param series   the record series; at least one record
     * @param sigmaYS2 the uniform reading uncertainty, s⁻²; positive
     */
    public static Result identify(List<Observation> series, double sigmaYS2) {
        if (series == null || series.isEmpty() || !(sigmaYS2 > 0d)) {
            throw new IllegalArgumentException("identification needs a non-empty series and a positive sigma");
        }
        int n = series.size();
        if (n < 3) {
            return new Result(Verdict.DEGENERATE, Double.NaN, Double.NaN, Double.NaN, Double.NaN,
                    Double.NaN, Double.NaN, Double.NaN, Double.NaN);
        }
        double sGG = 0d;
        double sEE = 0d;
        double sGE = 0d;
        double sG1 = 0d;
        double sE1 = 0d;
        double sGy = 0d;
        double sEy = 0d;
        double s1y = 0d;
        double yBar = 0d;
        for (Observation o : series) {
            yBar += o.yS2 / n;
        }
        for (Observation o : series) {
            double g = o.xGS4PerM2;
            double e = o.xET2PerM2;
            double y = o.yS2 - yBar;
            sGG += g * g;
            sEE += e * e;
            sGE += g * e;
            sG1 += g;
            sE1 += e;
            sGy += g * y;
            sEy += e * y;
            s1y += y;
        }
        // The 2x2 Schur complement of [[sGG, sGE, sG1], [sGE, sEE, sE1], [sG1, sE1, n]] over the
        // constant nuisance column.
        double cGG = sGG - sG1 * sG1 / n;
        double cEE = sEE - sE1 * sE1 / n;
        double cGE = sGE - sG1 * sE1 / n;
        double cGy = sGy - sG1 * s1y / n;
        double cEy = sEy - sE1 * s1y / n;
        if (!(cGG > 0d) || !(cEE > 0d)) {
            return degenerateNullDirection(cGG, cEE, cGE);
        }
        double rho = cGE / Math.sqrt(cGG * cEE);
        if (!(Math.abs(rho) < 1d - 1e-9d)) {
            return degenerateNullDirection(cGG, cEE, cGE);
        }
        double det = cGG * cEE - cGE * cGE;
        double aG = (cEE * cGy - cGE * cEy) / det;
        double aE = (cGG * cEy - cGE * cGy) / det;
        double sigmaAG = sigmaYS2 * Math.sqrt(cEE / det);
        double sigmaAE = sigmaYS2 * Math.sqrt(cGG / det);
        if (Math.abs(rho) >= 0.99d) {
            return new Result(Verdict.CORRELATED, aG, aE, sigmaAG, sigmaAE, rho,
                    1d / Math.sqrt(1d - rho * rho), Double.NaN, Double.NaN);
        }
        return new Result(Verdict.IDENTIFIED, aG, aE, sigmaAG, sigmaAE, rho,
                1d / Math.sqrt(1d - rho * rho), Double.NaN, Double.NaN);
    }

    /**
     * What the SAME series supports once one coefficient is supplied from elsewhere — the second
     * arm of the two-unknowns problem: {@code heldAGM2S2} is taken as known (the saddle's, say),
     * and A_e is fit against it on the same records, with the constant nuisance still
     * marginalised. A series that reduced to nothing now reduces; that is the whole point.
     *
     * @param series     the record series; at least two records with varying xE
     * @param heldAGM2S2 the supplied A_g, m² s²
     * @param sigmaYS2   the uniform reading uncertainty, s⁻²; positive
     */
    public static Result identifyWithHeld(List<Observation> series, double heldAGM2S2,
                                          double sigmaYS2) {
        if (series == null || series.isEmpty() || !(sigmaYS2 > 0d)) {
            throw new IllegalArgumentException("identification needs a non-empty series and a positive sigma");
        }
        int n = series.size();
        if (n < 2) {
            return new Result(Verdict.DEGENERATE, heldAGM2S2, Double.NaN, Double.NaN, Double.NaN,
                    Double.NaN, Double.NaN, Double.NaN, Double.NaN);
        }
        double cEE = 0d;
        double cEy = 0d;
        double eBar = 0d;
        double yBar = 0d;
        for (Observation o : series) {
            eBar += o.xET2PerM2 / n;
            yBar += o.yS2 / n;
        }
        for (Observation o : series) {
            double e = o.xET2PerM2 - eBar;
            double y = o.yS2 - yBar - heldAGM2S2 * o.xGS4PerM2;
            cEE += e * e;
            cEy += e * y;
        }
        if (!(cEE > 0d)) {
            return new Result(Verdict.DEGENERATE, heldAGM2S2, Double.NaN, Double.NaN, Double.NaN,
                    Double.NaN, Double.NaN, Double.NaN, Double.NaN);
        }
        double aE = cEy / cEE;
        double sigmaAE = sigmaYS2 / Math.sqrt(cEE);
        return new Result(Verdict.IDENTIFIED, heldAGM2S2, aE, 0d, sigmaAE, 0d, 1d,
                Double.NaN, Double.NaN);
    }

    private static Result degenerateNullDirection(double cGG, double cEE, double cGE) {
        // The Schur complement's null eigenvector: (cEE, -cGE) up to scale — the coefficient move
        // the series cannot see. A regressor with no variance at all (its central sum and its
        // cross-sum are both necessarily zero then) is named directly: the OTHER coefficient is
        // what nothing constrains, and the eigenvector formula's norm would vanish on it.
        if (cEE == 0d && cGE == 0d) {
            return new Result(Verdict.DEGENERATE, Double.NaN, Double.NaN, Double.NaN, Double.NaN,
                    Double.NaN, Double.NaN, 0d, 1d);
        }
        if (cGG == 0d && cGE == 0d) {
            return new Result(Verdict.DEGENERATE, Double.NaN, Double.NaN, Double.NaN, Double.NaN,
                    Double.NaN, Double.NaN, 1d, 0d);
        }
        double norm = Math.sqrt(cEE * cEE + cGE * cGE);
        if (!(norm > 0d)) {
            norm = 1d;
        }
        return new Result(Verdict.DEGENERATE, Double.NaN, Double.NaN, Double.NaN, Double.NaN,
                Double.NaN, Double.NaN, cEE / norm, -cGE / norm);
    }
}
