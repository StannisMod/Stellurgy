package dev.stannismod.stellurgy.hyperdrive;

import dev.stannismod.stellurgy.measurement.HyperphysicsQuantities;
import dev.stannismod.stellurgy.measurement.MeasurementLog;
import dev.stannismod.stellurgy.measurement.MeasurementRecord;
import dev.stannismod.stellurgy.measurement.MeasurementRequirement;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;

/**
 * The first hyperdrive construction's evidence requirement — the measurements a player's held
 * evidence must carry before the drive family's making is admitted. This is the consumer
 * calculation the certification runs: the finished device states its own operating tolerances, and
 * the precision it requires of the coefficients is DERIVED from them, never asserted as a
 * research percentage.
 *
 * <p><b>The derivation.</b> The generator commands the vacuum's drive through the response law's
 * couplings, so a fractional error in either coefficient is a fractional error in the commanded
 * drive. The first generation is rated to hold its window solution with
 * {@link DriveTuning#FOLD_MARGIN_FRACTION} of the commanded drive between its operating point and
 * losing that solution, and the certification holds the solution at
 * {@link DriveTuning#CERTIFICATION_CONFIDENCE_SIGMA} standard deviations of the propagated
 * coefficient uncertainty — a one-sided acceptance choice stated as a device rating, not silently
 * made. The requirement each coefficient must therefore meet is
 * σ/|A| ≤ FOLD_MARGIN_FRACTION / CERTIFICATION_CONFIDENCE_SIGMA, computed here from those two
 * ratings and existing nowhere else as a constant.</p>
 *
 * <p><b>Both couplings, symmetrically.</b> The construction is certified on the response law as a
 * whole — the gravitational and the electromagnetic coupling together — and the universe's
 * calibration anchors both channels at three times the one-hour instrument floor at their
 * archetype sites, so one requirement demands the same dwell of both: a chain that recovers one
 * coupling well has no measurement-side reason to hold the other coarse.</p>
 *
 * <p><b>Achievability, checked rather than assumed.</b> At the anchored archetype sites one
 * integration hour of the benchmark instrument's envelope leaves each coefficient at roughly a
 * third fractional uncertainty; the required precision is reached at on the order of a few tens of
 * integration hours per channel — the expedition-scale dwell the requirement is designed to cost,
 * reachable with the ruled instrument and placements, and out of reach of any single short
 * reading.</p>
 *
 * <p><b>The records priced are DERIVED_COEFFICIENT ones.</b> No instrument reads a coupling
 * directly; it is recovered by reducing a record series, so the requirement asks for the derived
 * coefficient. A holder carrying only raw readings is refused with the cause named — the
 * reduction is the missing step, and the raw evidence stays available for it.</p>
 */
public final class DriveEvidenceRequirement {

    /**
     * The requirement every recipe of the first hyperdrive construction prices. A static reference
     * to a genuinely immutable object, written once at class initialisation and only read.
     */
    public static final DriveEvidenceRequirement FIRST_DRIVE = new DriveEvidenceRequirement();

    /**
     * The class of instrument the required coefficients are read through — the ruled
     * gravity-mapping gradiometer's differential channel, the same instrument whose raw series a
     * reduction reduces into the coefficients this requirement prices. Stated for the readout a
     * refusal owes: the holder is told which instrument class the missing measurement belongs to.
     */
    public static final String READING_INSTRUMENT_CLASS = "gradiometer";

    private final List<MeasurementRequirement.Row> rows;

    private DriveEvidenceRequirement() {
        double requiredFractional = requiredFractionalUncertainty();
        this.rows = Arrays.asList(
                new MeasurementRequirement.Row(HyperphysicsQuantities.RESPONSE_COUPLING_TIDAL,
                        MeasurementRecord.Kind.DERIVED_COEFFICIENT, requiredFractional),
                new MeasurementRequirement.Row(HyperphysicsQuantities.RESPONSE_COUPLING_ELECTROMAGNETIC,
                        MeasurementRecord.Kind.DERIVED_COEFFICIENT, requiredFractional));
    }

    /**
     * The fractional standard uncertainty each coefficient must be held to:
     * {@code FOLD_MARGIN_FRACTION / CERTIFICATION_CONFIDENCE_SIGMA}, computed from the device's
     * ratings on every call so the requirement can never drift from them.
     */
    public static double requiredFractionalUncertainty() {
        return DriveTuning.FOLD_MARGIN_FRACTION / DriveTuning.CERTIFICATION_CONFIDENCE_SIGMA;
    }

    /** The requirement's rows: both response couplings, derived-coefficient kind. */
    public List<MeasurementRequirement.Row> rows() {
        return Collections.unmodifiableList(rows);
    }

    /**
     * What this requirement asks, as lines a recipe view can print beside the recipe it gates —
     * one line per row: the kind, the quantity with its unit, the required fractional precision,
     * and the instrument class the measurement is read through. These are the PREDICATE, stated
     * before any holder is asked; the verdicts are what a holder's union earns against them.
     */
    public List<String> requirementStatements() {
        List<String> out = new ArrayList<>();
        for (MeasurementRequirement.Row row : rows) {
            out.add(String.format("%s %s [%s] within %.2g fractional, read through a %s",
                    row.kind(), row.quantity().key(), row.quantity().unit(),
                    row.requiredFractionalUncertainty(), READING_INSTRUMENT_CLASS));
        }
        return out;
    }

    /**
     * Check this requirement against the union of every log in {@code union} — the pocket
     * carriers and the site databases a making gate resolved together. The verdict is computed
     * fresh each ask, so evidence appearing or disappearing between two asks is answered by the
     * second ask, never by a cached decision.
     */
    public MeasurementRequirement.Verdict check(List<MeasurementLog> union) {
        return MeasurementRequirement.check(rows, union);
    }
}
