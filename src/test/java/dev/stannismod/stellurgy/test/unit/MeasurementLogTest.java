package dev.stannismod.stellurgy.test.unit;

import dev.stannismod.stellurgy.measurement.HyperphysicsQuantities;
import dev.stannismod.stellurgy.measurement.MeasuredQuantity;
import dev.stannismod.stellurgy.measurement.MeasurementCondition;
import dev.stannismod.stellurgy.measurement.MeasurementLog;
import dev.stannismod.stellurgy.measurement.MeasurementRecord;
import dev.stannismod.stellurgy.measurement.HyperphysicsQuantities;
import dev.stannismod.stellurgy.measurement.MeasurementCondition;
import dev.stannismod.stellurgy.measurement.MeasurementRecord;
import dev.stannismod.stellurgy.test.contract.Pins;
import dev.stannismod.stellurgy.test.contract.RedWitness;
import dev.stannismod.stellurgy.test.contract.Regions;
import net.minecraft.nbt.NBTTagCompound;
import net.minecraft.nbt.NBTTagList;
import org.junit.Test;

import java.util.Arrays;
import java.util.Collections;
import java.util.List;

import static org.junit.Assert.*;

/**
 * What a measurement holder promises whoever carries it. A constant is held once at its best
 * precision and a worse re-reading — however much newer — neither replaces it nor passes silently;
 * a state's samples are evidence per moment and per conditions, never deduplicated into one
 * timeless number; reading and copying never consume; the trip through item NBT preserves every
 * distinction the record can carry; and one quantity key is never held under two definitions.
 */
public class MeasurementLogTest {

    /** A constant-quantity fixture: a body's bulk mass, in kg — a property the world does not change. */
    private static final MeasuredQuantity BULK_MASS =
            MeasuredQuantity.of("bulkMass", "kg", MeasuredQuantity.Staleness.GEOMETRIC);

    /** A balance reading of {@link #BULK_MASS}. */
    private static MeasurementRecord mass(double value, double uncertainty, long observedTick) {
        return new MeasurementRecord(BULK_MASS, MeasurementRecord.Kind.RAW_READING,
                value, uncertainty, observedTick, "balance", Collections.<MeasurementCondition>emptyList());
    }

    /** A gradiometer reading of the declared gravity-gradient quantity. */
    private static MeasurementRecord gradient(double value, long observedTick,
                                              List<MeasurementCondition> conditions) {
        return new MeasurementRecord(HyperphysicsQuantities.GRAVITY_GRADIENT,
                MeasurementRecord.Kind.RAW_READING, value, 1.0e-10, observedTick, "gradiometer", conditions);
    }

    /** The held sample at {@code tick} taken under {@code conditionCount} conditions. */
    private static MeasurementRecord sample(List<MeasurementRecord> samples, long tick, int conditionCount) {
        for (MeasurementRecord record : samples) {
            if (record.observedTick() == tick && record.conditions().size() == conditionCount) {
                return record;
            }
        }
        throw new AssertionError("no held sample at tick " + tick + " under " + conditionCount + " conditions");
    }

    /** The condition named {@code key} among a record's conditions. */
    private static MeasurementCondition condition(MeasurementRecord record, String key) {
        for (MeasurementCondition condition : record.conditions()) {
            if (condition.key().equals(key)) {
                return condition;
            }
        }
        throw new AssertionError("no condition " + key + " among the record's conditions");
    }

    /**
     * INV-MSR-01, all four regions. A constant is held once, at its best precision: the first
     * reading is NEW, a better-precision one IMPROVES what is held, and a same-or-worse one —
     * however much newer its observation — changes nothing AND ANNOUNCES that. A duplicate that
     * passed silently would read as a broken instrument; a newer-worse one that replaced the held
     * record would be the navigation merge, which measurements must not follow, because building a
     * better instrument must not be pointless the moment anyone re-measures.
     */
    @Pins("INV-MSR-01")
    @Regions(of = "INV-MSR-01", value = {"first", "better", "same", "worse-but-newer"})
    @RedWitness(member = "MeasurementLog#record", at = "if (record.uncertainty() < held.uncertainty()) {",
            replacedBy = "if (record.observedTick() >= held.observedTick()) {",
            fails = "a worse reading, however much newer, changes nothing", on = "2026-12-20")
    @RedWitness(member = "MeasurementLog#record", at = "return Outcome.NO_IMPROVEMENT;",
            replacedBy = "return Outcome.NEW;",
            fails = "a worse reading, however much newer, changes nothing", on = "2026-12-20")
    @Test
    public void constantsDedupeByPrecisionAndAnnounce() {
        MeasurementLog log = new MeasurementLog();

        assertEquals("the first reading of a constant is new evidence",
                MeasurementLog.Outcome.NEW, log.record(mass(5.90e24, 1e22, 100L)));
        assertEquals("a better-precision reading of the same constant improves what is held",
                MeasurementLog.Outcome.IMPROVED, log.record(mass(5.97e24, 1e21, 200L)));
        assertEquals("a worse reading, however much newer, changes nothing",
                MeasurementLog.Outcome.NO_IMPROVEMENT, log.record(mass(6.50e24, 1e23, 300L)));
        assertEquals("a reading at the held precision changes nothing either",
                MeasurementLog.Outcome.NO_IMPROVEMENT, log.record(mass(5.97e24, 1e21, 400L)));

        assertEquals("one constant, one record", 1, log.size());
        MeasurementRecord held = log.samplesOf("bulkMass").get(0);
        assertEquals("the better constant survives the newer worse reading", 5.97e24, held.value(), 0D);
        assertEquals("and survives at its better precision", 1e21, held.uncertainty(), 0D);
    }

    /**
     * INV-MSR-02, all four regions. A state's record means the quantity AT one moment under one set
     * of conditions: a sample of another moment is different evidence and both are retained — an
     * old sample gives the rate, never the current state — and so is a sample of the same moment
     * under other conditions. The same meaning already held follows the precision contest. The
     * conditions are a set: the same conditions in another order are the same meaning.
     */
    @Pins("INV-MSR-02")
    @Regions(of = "INV-MSR-02", value = {"another moment", "same moment other conditions",
            "same meaning better precision", "conditions reordered"})
    @RedWitness(member = "MeasurementLog#meaningOf",
            at = "return key + \"|t:\" + record.observedTick() + \"|c:\" + conditionsKey(record.conditions());",
            replacedBy = "return key;",
            fails = "a sample of another moment is different evidence", on = "2026-12-20")
    @RedWitness(member = "MeasurementLog#conditionsKey", at = "sorted.sort((a, b) -> a.key().compareTo(b.key()));",
            replacedBy = "sorted.sort((a, b) -> 0);",
            fails = "the same conditions in another order are the same meaning", on = "2026-12-20")
    @Test
    public void stateSamplesAreRetainedPerMeaning() {
        MeasurementLog log = new MeasurementLog();
        List<MeasurementCondition> none = Collections.emptyList();
        List<MeasurementCondition> onBaseline = Collections.singletonList(
                MeasurementCondition.exact("baseline", "m", 10D));

        assertEquals(MeasurementLog.Outcome.NEW, log.record(gradient(1.0e-9, 100L, none)));
        assertEquals("a sample of another moment is different evidence, and both are retained",
                MeasurementLog.Outcome.NEW, log.record(gradient(1.1e-9, 500L, none)));
        assertEquals(2, log.samplesOf("gravityGradient").size());

        assertEquals("a sample of the same moment under other conditions is different evidence too",
                MeasurementLog.Outcome.NEW, log.record(gradient(9.9e-10, 100L, onBaseline)));
        assertEquals(3, log.samplesOf("gravityGradient").size());

        MeasurementRecord betterSameMeaning = new MeasurementRecord(
                HyperphysicsQuantities.GRAVITY_GRADIENT, MeasurementRecord.Kind.RAW_READING,
                1.0e-9, 9.0e-11, 100L, "gradiometer", none);
        assertEquals("the same meaning already held follows the precision contest",
                MeasurementLog.Outcome.IMPROVED, log.record(betterSameMeaning));
        assertEquals("the improvement replaces in place; the series does not grow",
                3, log.samplesOf("gravityGradient").size());
        assertEquals(9.0e-11, sample(log.samplesOf("gravityGradient"), 100L, 0).uncertainty(), 0D);

        MeasurementCondition orientation = MeasurementCondition.exact("orientation", "rad", 0.5D);
        MeasurementCondition altitude = MeasurementCondition.measured("altitude", "m", 250e3, 10e3);
        assertEquals(MeasurementLog.Outcome.NEW, log.record(new MeasurementRecord(
                HyperphysicsQuantities.GRAVITY_GRADIENT, MeasurementRecord.Kind.RAW_READING,
                8.0e-10, 4.0e-11, 700L, "gradiometer", Arrays.asList(orientation, altitude))));
        assertEquals("the same conditions in another order are the same meaning, improved rather than doubled",
                MeasurementLog.Outcome.IMPROVED, log.record(new MeasurementRecord(
                        HyperphysicsQuantities.GRAVITY_GRADIENT, MeasurementRecord.Kind.RAW_READING,
                        8.0e-10, 3.0e-11, 700L, "gradiometer", Arrays.asList(altitude, orientation))));
        assertEquals(4, log.size());
    }

    /**
     * INV-MSR-03, all four regions. Evidence is a permanent key, not a consumable: a read returns
     * the records unchanged and is not a handle to mutate the store; a copy is add-only — the
     * target keeps everything it knew, gains what it did not, keeps the better record where both
     * held the same meaning — and the SOURCE is untouched. A copy that gains nothing says so with
     * a count of zero.
     */
    @Pins("INV-MSR-03")
    @Regions(of = "INV-MSR-03", value = {"read", "copy adds", "copy improves", "copy changes nothing"})
    @RedWitness(member = "MeasurementLog#copyFrom", at = "if (outcome != Outcome.NO_IMPROVEMENT) {",
            replacedBy = "if (outcome == Outcome.NEW) {",
            fails = "one record added, one improved: both count as changed", on = "2026-12-20")
    @Test
    public void evidenceIsNeverConsumedByReadingOrCopying() {
        MeasurementLog source = new MeasurementLog();
        source.record(mass(5.97e24, 1e21, 100L));
        source.record(gradient(1.0e-9, 900L, Collections.<MeasurementCondition>emptyList()));

        MeasurementLog target = new MeasurementLog();
        target.record(mass(5.90e24, 1e22, 50L)); // the same constant, held worse than the source holds it

        assertEquals("one record added, one improved: both count as changed", 2, target.copyFrom(source));
        assertEquals("the target keeps what it knew and gains what it did not", 2, target.size());
        assertEquals("the copy improved the constant the target held worse",
                1e21, target.samplesOf("bulkMass").get(0).uncertainty(), 0D);
        assertEquals("the source still holds everything it held", 2, source.size());
        assertEquals("being copied from changed nothing in the source",
                1e21, source.samplesOf("bulkMass").get(0).uncertainty(), 0D);

        assertEquals("copying again gains nothing: already held at least as well", 0, target.copyFrom(source));

        List<MeasurementRecord> before = source.list();
        target.copyFrom(source);
        assertEquals("reading and being copied from never consume", before, source.list());

        try {
            source.list().add(mass(1.0e22, 1e20, 1L));
            fail("a read is not a handle to mutate the store");
        } catch (UnsupportedOperationException expected) {
            assertEquals("and the failed mutation reached nothing", before, source.list());
        }
    }

    /**
     * INV-MSR-04, all five regions. The record's trip through item NBT returns it equal in every
     * field, and the two absences a condition can carry survive as absences: a quantity with none
     * here reads back as none-here — a fact about the site, never a stand-in zero — and an
     * unstated uncertainty reads back as unstated — unknown, never zero. A holder with no
     * compartment key is empty, which is what a freshly crafted carrier carries.
     */
    @Pins("INV-MSR-04")
    @Regions(of = "INV-MSR-04", value = {"value absent", "uncertainty unstated", "measured", "exact",
            "empty holder"})
    @RedWitness(member = "MeasurementCondition#readFromNBT",
            at = "tag.hasKey(\"value\"), tag.hasKey(\"value\") ? tag.getDouble(\"value\") : Double.NaN,",
            replacedBy = "true, tag.hasKey(\"value\") ? tag.getDouble(\"value\") : 0.0D,",
            fails = "every field of the record survives the wire", on = "2026-12-20")
    @RedWitness(member = "MeasurementCondition#readFromNBT",
            at = "tag.hasKey(\"uncertainty\"), tag.hasKey(\"uncertainty\") ? tag.getDouble(\"uncertainty\") : Double.NaN);",
            replacedBy = "true, tag.hasKey(\"uncertainty\") ? tag.getDouble(\"uncertainty\") : 0.0D);",
            fails = "every field of the record survives the wire", on = "2026-12-20")
    @Test
    public void theWirePreservesEveryDistinction() {
        MeasurementRecord record = new MeasurementRecord(HyperphysicsQuantities.GRAVITY_GRADIENT,
                MeasurementRecord.Kind.RAW_READING, 3.1e-9, 2.0e-10, 12345L, "gradiometer",
                Arrays.asList(
                        MeasurementCondition.measured("tidalGradient", "s^-2", 2e-6, 5e-7),
                        MeasurementCondition.unquantified("plasmaDensity", "m^-3", 1e12),
                        MeasurementCondition.absentHere("dustFlux", "kg/(m^2 s)"),
                        MeasurementCondition.exact("baseline", "m", 10D)));
        NBTTagCompound tag = new NBTTagCompound();
        record.writeToNBT(tag);
        MeasurementRecord back = MeasurementRecord.readFromNBT(tag);
        assertEquals("every field of the record survives the wire", record, back);

        assertFalse("a condition that found none here is a fact, not a zero",
                condition(back, "dustFlux").value().isPresent());
        assertFalse("and it states no uncertainty it does not have",
                condition(back, "dustFlux").uncertainty().isPresent());
        assertFalse("an unstated uncertainty is unknown, never zero",
                condition(back, "plasmaDensity").uncertainty().isPresent());

        MeasurementLog log = new MeasurementLog();
        log.record(record);
        log.record(mass(5.97e24, 1e21, 100L));
        NBTTagCompound root = new NBTTagCompound();
        log.writeToNBT(root);
        assertEquals("the holder's trip through item NBT keeps every record",
                log.list(), MeasurementLog.readFromNBT(root).list());

        assertTrue("a carrier with no compartment key holds nothing",
                MeasurementLog.readFromNBT(new NBTTagCompound()).isEmpty());
    }

    /**
     * INV-MSR-05, both regions. The live holder refuses to hold one quantity key under two
     * definitions — a different unit or a different staleness class — because merging the two
     * would silently compare numbers in different units; that refusal is what keeps production
     * from ever writing a conflict into stored NBT, and stored NBT that carries one anyway
     * (hand-edited, or a cross-build redefinition) keeps the first definition and skips the rest.
     */
    @Pins("INV-MSR-05")
    @Regions(of = "INV-MSR-05", value = {"live conflict", "stored conflict"})
    @RedWitness(member = "MeasurementLog#refuseVocabularyConflict",
            at = "&& !held.quantity().equals(record.quantity())) {",
            replacedBy = "&& held.quantity().equals(record.quantity())) {",
            fails = "one quantity key under two units must be refused", on = "2026-12-20")
    @Test
    public void oneKeyOneDefinition() {
        MeasurementLog log = new MeasurementLog();
        assertEquals(MeasurementLog.Outcome.NEW,
                log.record(gradient(1.0e-9, 100L, Collections.<MeasurementCondition>emptyList())));

        MeasurementRecord otherUnit = new MeasurementRecord(
                MeasuredQuantity.of("gravityGradient", "m/s^2", MeasuredQuantity.Staleness.STOCHASTIC),
                MeasurementRecord.Kind.RAW_READING, 9.81, 0.01, 200L, "altimeter",
                Collections.<MeasurementCondition>emptyList());
        try {
            log.record(otherUnit);
            fail("one quantity key under two units must be refused, not merged");
        } catch (IllegalArgumentException expected) {
            assertEquals("and the refusal kept the holder as it was", 1, log.size());
        }

        MeasurementRecord otherStaleness = new MeasurementRecord(
                MeasuredQuantity.of("gravityGradient", "s^-2", MeasuredQuantity.Staleness.GEOMETRIC),
                MeasurementRecord.Kind.RAW_READING, 3e-9, 1e-10, 300L, "gradiometer",
                Collections.<MeasurementCondition>emptyList());
        try {
            log.record(otherStaleness);
            fail("one quantity key under two staleness classes must be refused too");
        } catch (IllegalArgumentException expected) {
            assertEquals(1, log.size());
        }

        NBTTagCompound root = new NBTTagCompound();
        NBTTagList stored = new NBTTagList();
        NBTTagCompound first = new NBTTagCompound();
        log.list().get(0).writeToNBT(first);
        stored.appendTag(first);
        NBTTagCompound second = new NBTTagCompound();
        otherUnit.writeToNBT(second);
        stored.appendTag(second);
        root.setTag(MeasurementLog.NBT_KEY, stored);
        assertEquals("a stored conflict keeps the first definition and skips the rest",
                1, MeasurementLog.readFromNBT(root).size());
    }
}
