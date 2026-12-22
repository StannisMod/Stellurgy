package dev.stannismod.stellurgy.test.unit;

import dev.stannismod.stellurgy.hyperdrive.DriveEvidenceRequirement;
import dev.stannismod.stellurgy.hyperdrive.DriveTuning;
import dev.stannismod.stellurgy.measurement.HyperphysicsQuantities;
import dev.stannismod.stellurgy.measurement.MeasurementCondition;
import dev.stannismod.stellurgy.measurement.MeasurementLog;
import dev.stannismod.stellurgy.measurement.MeasurementRecord;
import dev.stannismod.stellurgy.measurement.MeasurementRequirement;
import dev.stannismod.stellurgy.test.contract.Pins;
import dev.stannismod.stellurgy.test.contract.RedWitness;
import dev.stannismod.stellurgy.test.contract.Regions;
import org.junit.Test;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;

import static org.junit.Assert.*;

/**
 * What the evidence requirement promises whoever it refuses. The required precision is derived
 * from the device's own ratings, never asserted; the verdict reads the best matching record the
 * union holds — pocket carriers and site databases together, the better record never hidden by
 * the worse; the kinds are distinguished, because a raw reading is not a coefficient and the
 * reduction is a real step; and a verdict is computed fresh each ask, so evidence that disappears
 * between two asks is answered by the second ask.
 */
public class MeasurementRequirementTest {

    /** A derived coefficient record of the tidal response coupling, held at a stated precision. */
    private static MeasurementRecord tidal(double value, double uncertainty, long observedTick) {
        return new MeasurementRecord(HyperphysicsQuantities.RESPONSE_COUPLING_TIDAL,
                MeasurementRecord.Kind.DERIVED_COEFFICIENT, value, uncertainty, observedTick,
                "reduction", Collections.<MeasurementCondition>emptyList());
    }

    /** A derived coefficient record of the electromagnetic response coupling. */
    private static MeasurementRecord electromagnetic(double value, double uncertainty, long observedTick) {
        return new MeasurementRecord(HyperphysicsQuantities.RESPONSE_COUPLING_ELECTROMAGNETIC,
                MeasurementRecord.Kind.DERIVED_COEFFICIENT, value, uncertainty, observedTick,
                "reduction", Collections.<MeasurementCondition>emptyList());
    }

    /** A raw gradiometer reading of the tidal coupling's quantity — evidence, but not a coefficient. */
    private static MeasurementRecord rawTidal(double value, double uncertainty, long observedTick) {
        return new MeasurementRecord(HyperphysicsQuantities.RESPONSE_COUPLING_TIDAL,
                MeasurementRecord.Kind.RAW_READING, value, uncertainty, observedTick,
                "gradiometer", Collections.<MeasurementCondition>emptyList());
    }

    /** A holder carrying both couplings within the required precision — the satisfied fixture. */
    private static MeasurementLog satisfyingHolder() {
        MeasurementLog log = new MeasurementLog();
        double required = DriveEvidenceRequirement.requiredFractionalUncertainty();
        log.record(tidal(7.4e20, 7.4e20 * required, 100L));
        log.record(electromagnetic(1.9e17, 1.9e17 * required, 100L));
        return log;
    }

    /**
     * EVID-4, the derivation region. The precision the gate demands of each coupling is the
     * device's rated operating margin divided by its stated acceptance confidence — computed from
     * the ratings, existing nowhere as a constant of its own. A gate that asserted a research
     * percentage, or kept a number the ratings no longer produce, breaks this.
     */
    @Pins("EVID-4")
    @Regions(of = "EVID-4", value = {"derivation"})
    @RedWitness(member = "DriveEvidenceRequirement#requiredFractionalUncertainty",
            at = "return DriveTuning.FOLD_MARGIN_FRACTION / DriveTuning.CERTIFICATION_CONFIDENCE_SIGMA;",
            replacedBy = "return 0.05D;",
            fails = "the required precision is the rated margin over the acceptance confidence", on = "2026-12-22")
    @Test
    public void requiredPrecisionIsDerivedFromTheDeviceRatings() {
        assertEquals("the required precision is the rated margin over the acceptance confidence",
                DriveTuning.FOLD_MARGIN_FRACTION / DriveTuning.CERTIFICATION_CONFIDENCE_SIGMA,
                DriveEvidenceRequirement.requiredFractionalUncertainty(), 0d);
    }

    /**
     * EVID-5, the boundary region. A record held exactly at the required precision satisfies:
     * the tolerance is inclusive, because the derivation asks that the margin survive at the
     * stated confidence, and a record at exactly that precision does.
     */
    @Pins("EVID-5")
    @Regions(of = "EVID-5", value = {"boundary"})
    @RedWitness(member = "MeasurementRequirement#checkRow",
            at = "if (fractionalOf(best) <= row.requiredFractionalUncertainty()) {",
            replacedBy = "if (fractionalOf(best) < row.requiredFractionalUncertainty()) {",
            fails = "both couplings within the requirement admit the making", on = "2026-12-22")
    @Test
    public void heldExactlyAtTheRequirementSatisfies() {
        MeasurementRequirement.Verdict verdict =
                DriveEvidenceRequirement.FIRST_DRIVE.check(Collections.singletonList(satisfyingHolder()));
        assertTrue("both couplings within the requirement admit the making", verdict.satisfied());
    }

    /**
     * EVID-5, the coarseness region. A record held coarser than the requirement refuses the
     * making, and the refusal names both numbers — what precision is held and what is required —
     * because that pair is what the holder weighs next.
     */
    @Pins("EVID-5")
    @Regions(of = "EVID-5", value = {"coarseness"})
    @RedWitness(member = "MeasurementRequirement#checkRow",
            at = "if (fractionalOf(best) <= row.requiredFractionalUncertainty()) {",
            replacedBy = "if (Boolean.TRUE) {",
            fails = "a coarse coupling refuses the whole requirement", on = "2026-12-22")
    @Test
    public void coarselyHeldCouplingRefusesAndNamesTheNumbers() {
        MeasurementLog log = new MeasurementLog();
        double required = DriveEvidenceRequirement.requiredFractionalUncertainty();
        log.record(tidal(7.4e20, 7.4e20 * required * 4, 100L));
        log.record(electromagnetic(1.9e17, 1.9e17 * required, 100L));

        MeasurementRequirement.Verdict verdict =
                DriveEvidenceRequirement.FIRST_DRIVE.check(Collections.singletonList(log));

        assertFalse("a coarse coupling refuses the whole requirement", verdict.satisfied());
        List<String> missing = verdict.missingStatements();
        assertEquals("exactly one row refused", 1, missing.size());
        assertTrue("the refusal names the quantity",
                missing.get(0).contains(HyperphysicsQuantities.RESPONSE_COUPLING_TIDAL.key()));
        assertTrue("the refusal names the required precision",
                missing.get(0).contains(String.format("%.2g", required)));
        assertTrue("the refusal names what is held",
                missing.get(0).contains(String.format("%.2g", required * 4)));
    }

    /**
     * EVID-2 and EVID-5, the missing region. An empty union is a legitimate empty union, and the
     * refusal says what is not held — the quantity with its unit — never a place, a stage or a
     * permission.
     */
    @Pins({"EVID-2", "EVID-5"})
    @Regions(of = "EVID-2", value = {"missing"})
    @Test
    public void emptyUnionRefusesNamingTheQuantities() {
        MeasurementRequirement.Verdict verdict =
                DriveEvidenceRequirement.FIRST_DRIVE.check(new ArrayList<MeasurementLog>());

        assertFalse("nothing held, nothing admitted", verdict.satisfied());
        List<String> missing = verdict.missingStatements();
        assertEquals("both couplings are named as not held", 2, missing.size());
        for (MeasurementRequirement.RowVerdict row : verdict.rows()) {
            assertEquals(MeasurementRequirement.Outcome.MISSING, row.outcome());
        }
        for (String line : missing) {
            assertTrue("the quantity's own unit travels with the refusal", line.contains("["));
        }
    }

    /**
     * EVID-5, the kind region. A raw reading — however precise — is not a derived coefficient:
     * the reduction is a real step, and the refusal names the kind that is missing rather than
     * passing the raw evidence off as the coefficient.
     */
    @Pins("EVID-5")
    @Regions(of = "EVID-5", value = {"kind"})
    @RedWitness(member = "MeasurementRequirement#checkRow",
            at = "if (record.kind() != row.kind()) {\n                    continue;\n                }",
            replacedBy = "",
            fails = "raw evidence does not admit the making", on = "2026-12-22")
    @Test
    public void rawReadingsDoNotCertifyCoefficients() {
        MeasurementLog log = new MeasurementLog();
        // Precise raw readings of both couplings' quantity, taken by the instrument itself.
        log.record(rawTidal(7.4e20, 1d, 100L));
        log.record(new MeasurementRecord(HyperphysicsQuantities.RESPONSE_COUPLING_ELECTROMAGNETIC,
                MeasurementRecord.Kind.RAW_READING, 1.9e17, 1d, 100L,
                "gradiometer", Collections.<MeasurementCondition>emptyList()));

        MeasurementRequirement.Verdict verdict =
                DriveEvidenceRequirement.FIRST_DRIVE.check(Collections.singletonList(log));

        assertFalse("raw evidence does not admit the making", verdict.satisfied());
        for (MeasurementRequirement.RowVerdict row : verdict.rows()) {
            assertEquals("the kind is what is missing", MeasurementRequirement.Outcome.WRONG_KIND,
                    row.outcome());
        }
    }

    /**
     * EVID-3, the union region. A pocket carrier and a site database holding the same coupling at
     * different precision are one union, and the better record answers — never the nearer one,
     * never both counted. Whichever side holds the better record, the craft is admitted by it.
     */
    @Pins("EVID-3")
    @Regions(of = "EVID-3", value = {"best-record-wins"})
    @RedWitness(member = "MeasurementRequirement#checkRow",
            at = "if (best == null || fractionalOf(record) < fractionalOf(best)) {",
            replacedBy = "if (best == null) {",
            fails = "the site's better records admit what the pocket alone could not", on = "2026-12-22")
    @Test
    public void theBetterRecordInTheUnionAnswers() {
        double required = DriveEvidenceRequirement.requiredFractionalUncertainty();
        MeasurementLog pocket = new MeasurementLog();
        pocket.record(tidal(7.4e20, 7.4e20 * required * 10, 500L));
        pocket.record(electromagnetic(1.9e17, 1.9e17 * required * 10, 500L));
        MeasurementLog site = satisfyingHolder();

        MeasurementRequirement.Verdict bySite = DriveEvidenceRequirement.FIRST_DRIVE.check(
                Arrays.asList(pocket, site));
        assertTrue("the site's better records admit what the pocket alone could not", bySite.satisfied());

        MeasurementRequirement.Verdict byPocket = DriveEvidenceRequirement.FIRST_DRIVE.check(
                Arrays.asList(satisfyingHolder(), coarseHolder()));
        assertTrue("the pocket's better records admit what the site alone could not", byPocket.satisfied());
    }

    /** A holder carrying both couplings four times too coarse — the refused fixture. */
    private static MeasurementLog coarseHolder() {
        MeasurementLog log = new MeasurementLog();
        double required = DriveEvidenceRequirement.requiredFractionalUncertainty();
        log.record(tidal(7.4e20, 7.4e20 * required * 4, 100L));
        log.record(electromagnetic(1.9e17, 1.9e17 * required * 4, 100L));
        return log;
    }

    /**
     * EVID-5, the zero region. A held value of zero cannot satisfy a fractional requirement: a
     * relative precision is meaningless against a magnitude the holder claims is absent, and the
     * verdict says too coarse rather than inventing a special refusal for it.
     */
    @Pins("EVID-5")
    @Regions(of = "EVID-5", value = {"zero"})
    @RedWitness(member = "MeasurementRequirement#fractionalOf",
            at = "return Double.POSITIVE_INFINITY;",
            replacedBy = "return 0d;",
            fails = "a zero estimate refuses", on = "2026-12-22")
    @Test
    public void aZeroEstimateCannotCertify() {
        MeasurementLog log = new MeasurementLog();
        log.record(tidal(0d, 0d, 100L));
        log.record(electromagnetic(1.9e17, 1.9e17 * DriveEvidenceRequirement.requiredFractionalUncertainty(), 100L));

        MeasurementRequirement.Verdict verdict =
                DriveEvidenceRequirement.FIRST_DRIVE.check(Collections.singletonList(log));

        assertFalse("a zero estimate refuses", verdict.satisfied());
        assertEquals(MeasurementRequirement.Outcome.TOO_COARSE, verdict.rows().get(0).outcome());
    }

    /**
     * EVID-5, the freshness region. The verdict is computed over the union as it stands at each
     * ask: a holder whose evidence satisfied the first ask and is gone by the second earns a
     * refusal at the second — never a cached admission.
     */
    @Pins("EVID-5")
    @Regions(of = "EVID-5", value = {"fresh-each-ask"})
    @Test
    public void disappearingEvidenceRefusesTheNextAsk() {
        MeasurementLog satisfying = satisfyingHolder();
        List<MeasurementLog> union = new ArrayList<>();
        union.add(satisfying);
        assertTrue("with the holder present, the making is admitted",
                DriveEvidenceRequirement.FIRST_DRIVE.check(union).satisfied());

        union.remove(satisfying);
        MeasurementRequirement.Verdict after = DriveEvidenceRequirement.FIRST_DRIVE.check(union);
        assertFalse("with the holder gone, the next ask refuses", after.satisfied());
        for (MeasurementRequirement.RowVerdict row : after.rows()) {
            assertEquals(MeasurementRequirement.Outcome.MISSING, row.outcome());
        }
    }

    /**
     * EVID-6, the rows region. The requirement demands BOTH couplings as DERIVED_COEFFICIENT
     * records — the construction is certified on the response law as a whole, and no instrument
     * reads a coupling directly.
     */
    @Pins("EVID-6")
    @Regions(of = "EVID-6", value = {"rows"})
    @Test
    public void theRequirementDemandsBothCouplingsAsDerivedCoefficients() {
        List<MeasurementRequirement.Row> rows = DriveEvidenceRequirement.FIRST_DRIVE.rows();
        assertEquals("both response couplings, one row each", 2, rows.size());
        for (MeasurementRequirement.Row row : rows) {
            assertEquals("the records priced are derived coefficients",
                    MeasurementRecord.Kind.DERIVED_COEFFICIENT, row.kind());
            assertEquals("the precision demanded is the derived one",
                    DriveEvidenceRequirement.requiredFractionalUncertainty(),
                    row.requiredFractionalUncertainty(), 0d);
        }
        assertEquals("the tidal coupling is a row",
                HyperphysicsQuantities.RESPONSE_COUPLING_TIDAL.key(), rows.get(0).quantity().key());
        assertEquals("the electromagnetic coupling is a row",
                HyperphysicsQuantities.RESPONSE_COUPLING_ELECTROMAGNETIC.key(), rows.get(1).quantity().key());
    }

    /**
     * EVID-7, the predicate-statement region. The requirement can state itself without any holder
     * being asked — the lines a recipe view prints beside a gated recipe — and those lines carry
     * the kind, the quantity with its unit, the required precision and the instrument class.
     */
    @Pins("EVID-7")
    @Regions(of = "EVID-7", value = {"predicate-statement"})
    @Test
    public void theRequirementStatesItselfForTheRecipeView() {
        List<String> lines = DriveEvidenceRequirement.FIRST_DRIVE.requirementStatements();
        assertEquals("one line per row", 2, lines.size());
        for (String line : lines) {
            assertTrue("the kind is stated", line.contains("DERIVED_COEFFICIENT"));
            assertTrue("the required precision is stated",
                    line.contains(String.format("%.2g", DriveEvidenceRequirement.requiredFractionalUncertainty())));
            assertTrue("the instrument class is stated", line.contains(DriveEvidenceRequirement.READING_INSTRUMENT_CLASS));
        }
    }
}
