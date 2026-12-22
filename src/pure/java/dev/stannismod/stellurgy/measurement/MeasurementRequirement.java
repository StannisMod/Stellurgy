package dev.stannismod.stellurgy.measurement;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

/**
 * One measurement a consumer requires, and the verdict a holder's union earns against it — the
 * requirement object a making gate prices and a reduction's sufficiency report answers through,
 * one shape for both so they can never disagree about what was needed.
 *
 * <p><b>The requirement is a predicate, never a place or a stored unlock.</b> A row states WHAT
 * must be measured (the quantity, with its unit), WHICH KIND of record carries it (a raw reading
 * or a derived coefficient), and HOW WELL (the required fractional standard uncertainty
 * σ/|value|). Nothing here names a body, a coordinate or a research stage: the holder learns the
 * requirement by being refused against it, and the refusal names the predicate.</p>
 *
 * <p><b>The verdict is computed over a UNION of holders</b> — pocket carriers and site databases
 * together — because reachability is a union, never a choice. The best record wins: among the
 * records that match the row's quantity and kind, the one with the smallest fractional
 * uncertainty is the answer, so a pocket crystal and a site database holding the same coefficient
 * at different precision never double-count and never hide the better one.</p>
 *
 * <p><b>Precision is fractional, and a zero estimate cannot certify one.</b> The tolerance is
 * stated as a fraction of the held value, so it never leaks the true magnitude: a requirement
 * carrying an absolute tolerance would tell a holder what the answer is. A held value of zero
 * fails any fractional requirement — a relative precision is meaningless against a magnitude the
 * holder claims is absent, and the verdict says TOO_COARSE rather than inventing a special
 * refusal.</p>
 *
 * <p>Immutable; verdicts carry no state and are computed fresh each ask.</p>
 */
public final class MeasurementRequirement {

    private MeasurementRequirement() {
    }

    /** What one row's check found. Each is a distinct, readable cause. */
    public enum Outcome {
        /** A matching record is held within the required precision. */
        SATISFIED,
        /** A matching record is held, but its fractional uncertainty exceeds the requirement. */
        TOO_COARSE,
        /** Records of the quantity are held, but only of the wrong kind — the required kind is what is missing. */
        WRONG_KIND,
        /** No record of the quantity is held at all. */
        MISSING
    }

    /**
     * One required measurement: the quantity (with its unit), the kind of record that carries it,
     * and the required fractional standard uncertainty σ/|value| — smaller is better.
     */
    public static final class Row {

        private final MeasuredQuantity quantity;
        private final MeasurementRecord.Kind kind;
        private final double requiredFractionalUncertainty;

        /**
         * @param quantity                     what must be measured, with its unit
         * @param kind                         raw reading or derived coefficient — which kind of record carries it
         * @param requiredFractionalUncertainty the required σ/|value|, in (0, 1]; the consumer's
         *                                      tolerance, derived from its own operating margins
         */
        public Row(MeasuredQuantity quantity, MeasurementRecord.Kind kind,
                   double requiredFractionalUncertainty) {
            if (quantity == null || kind == null) {
                throw new IllegalArgumentException("a requirement row needs a quantity and a kind");
            }
            if (!(requiredFractionalUncertainty > 0d) || !(requiredFractionalUncertainty <= 1d)) {
                throw new IllegalArgumentException(
                        "a required fractional uncertainty is in (0, 1]: " + quantity);
            }
            this.quantity = quantity;
            this.kind = kind;
            this.requiredFractionalUncertainty = requiredFractionalUncertainty;
        }

        /** What must be measured, with its unit. */
        public MeasuredQuantity quantity() {
            return quantity;
        }

        /** Which kind of record carries the requirement. */
        public MeasurementRecord.Kind kind() {
            return kind;
        }

        /** The required σ/|value|; a held record must be at least this precise. */
        public double requiredFractionalUncertainty() {
            return requiredFractionalUncertainty;
        }

        @Override
        public String toString() {
            return kind + " " + quantity.key() + " [" + quantity.unit() + "] within "
                    + requiredFractionalUncertainty;
        }
    }

    /** One row's verdict against a union of holders. Immutable. */
    public static final class RowVerdict {

        private final Row row;
        private final Outcome outcome;
        private final MeasurementRecord best;

        private RowVerdict(Row row, Outcome outcome, MeasurementRecord best) {
            this.row = row;
            this.outcome = outcome;
            this.best = best;
        }

        /** The row this verdict answers. */
        public Row row() {
            return row;
        }

        /** What the union earned for this row. */
        public Outcome outcome() {
            return outcome;
        }

        /**
         * The best matching record the union holds — the one with the smallest fractional
         * uncertainty among the quantity-and-kind matches — or null when none is held. Never the
         * record the verdict was computed from for a WRONG_KIND or MISSING outcome, because there
         * is none that matches.
         */
        public MeasurementRecord best() {
            return best;
        }

        /**
         * The verdict in words, with its numbers — the statement a refusal or a sufficiency report
         * owes the holder. Names the quantity, its unit, the required precision and what is held.
         */
        public String statement() {
            switch (outcome) {
                case SATISFIED:
                    return String.format("%s: held %.6g ± %.2g %s, within the required %.2g fractional",
                            row.quantity.key(), best.value(), best.uncertainty(), row.quantity.unit(),
                            row.requiredFractionalUncertainty);
                case TOO_COARSE:
                    return String.format("%s: held %.6g ± %.2g %s, %.2g fractional against the required %.2g",
                            row.quantity.key(), best.value(), best.uncertainty(), row.quantity.unit(),
                            fractionalOf(best), row.requiredFractionalUncertainty);
                case WRONG_KIND:
                    return String.format("%s: only records of another kind are held; the required %s is missing",
                            row.quantity.key(), row.kind);
                default:
                    return String.format("%s [%s]: not held", row.quantity.key(), row.quantity.unit());
            }
        }

        /**
         * The verdict squeezed to a machine panel's width: the quantity with its unit where it
         * fits, and the two numbers a holder weighs the requirement by — what precision is
         * required, and what is held. The full {@link #statement()} is for readouts and recipe
         * views with room; this is for the one line a machine's own screen owes while it stands
         * refused.
         */
        public String compactStatement() {
            switch (outcome) {
                case SATISFIED:
                    return String.format("%s: within %.2g", row.quantity.key(), row.requiredFractionalUncertainty);
                case TOO_COARSE:
                    return String.format("%s: %.2g held, %.2g needed", row.quantity.key(),
                            fractionalOf(best), row.requiredFractionalUncertainty);
                case WRONG_KIND:
                    return String.format("%s: %s missing", row.quantity.key(), row.kind);
                default:
                    return String.format("%s [%s]: not held", row.quantity.key(), row.quantity.unit());
            }
        }
    }

    /** A requirement's verdict: every row's outcome, and whether the whole requirement is met. */
    public static final class Verdict {

        private final List<RowVerdict> rows;

        private Verdict(List<RowVerdict> rows) {
            this.rows = Collections.unmodifiableList(rows);
        }

        /** Every row's verdict, in the requirement's order. */
        public List<RowVerdict> rows() {
            return rows;
        }

        /** Whether every row is SATISFIED — the union carries the whole requirement. */
        public boolean satisfied() {
            for (RowVerdict row : rows) {
                if (row.outcome() != Outcome.SATISFIED) {
                    return false;
                }
            }
            return true;
        }

        /** Each unsatisfied row's statement, in the requirement's order; empty when satisfied. */
        public List<String> missingStatements() {
            List<String> out = new ArrayList<>();
            for (RowVerdict row : rows) {
                if (row.outcome() != Outcome.SATISFIED) {
                    out.add(row.statement());
                }
            }
            return out;
        }

        /** The same, in the compact form a machine panel has width for; empty when satisfied. */
        public List<String> missingCompactStatements() {
            List<String> out = new ArrayList<>();
            for (RowVerdict row : rows) {
                if (row.outcome() != Outcome.SATISFIED) {
                    out.add(row.compactStatement());
                }
            }
            return out;
        }

        @Override
        public String toString() {
            return satisfied() ? "satisfied" : "refused: " + missingStatements();
        }
    }

    /**
     * Check {@code rows} against the union of every log in {@code union} — pocket carriers and site
     * databases together, an empty list a legitimate empty union. A null log inside the list is
     * skipped: an absent holder is not an error in the evidence, it is the evidence being absent.
     */
    public static Verdict check(List<Row> rows, List<MeasurementLog> union) {
        List<RowVerdict> verdicts = new ArrayList<>();
        for (Row row : rows) {
            verdicts.add(checkRow(row, union));
        }
        return new Verdict(verdicts);
    }

    private static RowVerdict checkRow(Row row, List<MeasurementLog> union) {
        MeasurementRecord best = null;
        boolean anyOfQuantity = false;
        for (MeasurementLog log : union) {
            if (log == null) {
                continue;
            }
            for (MeasurementRecord record : log.samplesOf(row.quantity().key())) {
                if (!record.quantity().equals(row.quantity())) {
                    continue;
                }
                anyOfQuantity = true;
                if (record.kind() != row.kind()) {
                    continue;
                }
                if (best == null || fractionalOf(record) < fractionalOf(best)) {
                    best = record;
                }
            }
        }
        if (best == null) {
            return new RowVerdict(row, anyOfQuantity ? Outcome.WRONG_KIND : Outcome.MISSING, null);
        }
        if (fractionalOf(best) <= row.requiredFractionalUncertainty()) {
            return new RowVerdict(row, Outcome.SATISFIED, best);
        }
        return new RowVerdict(row, Outcome.TOO_COARSE, best);
    }

    /**
     * The record's fractional uncertainty σ/|value|. Infinite for a zero value: a relative
     * precision is meaningless against a magnitude the record claims is absent, so a zero estimate
     * can never satisfy a fractional requirement.
     */
    private static double fractionalOf(MeasurementRecord record) {
        double magnitude = Math.abs(record.value());
        if (!(magnitude > 0d)) {
            return Double.POSITIVE_INFINITY;
        }
        return record.uncertainty() / magnitude;
    }
}
