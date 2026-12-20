package dev.stannismod.stellurgy.measurement;

import net.minecraft.nbt.NBTTagCompound;
import net.minecraft.nbt.NBTTagList;

import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;

/**
 * The measurements one holder carries — the held evidence a gate asks about and a reduction reads.
 *
 * <p><b>What a record means decides how it is held.</b> A record of a <b>constant</b> quantity
 * ({@link MeasuredQuantity.Staleness#GEOMETRIC}) means the constant, so the holder keeps the
 * best-precision record of it: a better reading improves what is held, and an equal or worse one
 * changes nothing — but <b>says so</b>, because a duplicate that passed silently would read as a
 * broken instrument. A record of a <b>state</b> quantity ({@code CYCLIC}, {@code STOCHASTIC}) means
 * <i>the quantity at one moment under one set of conditions</i>, so samples of different moments — or
 * of the same moment under different conditions — are different evidence and are all retained; they
 * are never deduplicated into one timeless constant.</p>
 *
 * <p><b>This is not the navigation merge.</b> Navigation knowledge merges by freshness — the newer
 * observation of a body wins outright. Held measurements must not: a newer, worse measurement of a
 * constant never displaces a better one already held, or building a better instrument would be
 * pointless the moment anyone re-measured.</p>
 *
 * <p><b>Reading and copying never consume.</b> Every read returns the records unchanged, and
 * {@link #copyFrom} is add-only for the target and touches nothing in the source — evidence is a
 * permanent key, not a consumable.</p>
 *
 * <p>Capacity is unlimited by design, like a navigation crystal's addresses: the holder is not a
 * flash drive, and the platform's item-NBT wire limit is the only ceiling. Insertion order is
 * preserved so a readout lists measurements in the order they were learned.</p>
 */
public final class MeasurementLog {

    /** The item-NBT key the whole record list lives under. Same-version wire/save contract. */
    public static final String NBT_KEY = "heldMeasurements";

    /** What recording one measurement did to the holder. The three are distinguishable by design. */
    public enum Outcome {
        /** The holder did not know this measurement: it is now held. */
        NEW,
        /** The holder knew this measurement's meaning, and the new record measures it better: the better record is now held. */
        IMPROVED,
        /** The holder already knows this measurement at least as well: nothing changed, and this outcome is the announcement of that. */
        NO_IMPROVEMENT
    }

    private final Map<String, MeasurementRecord> records = new LinkedHashMap<>();

    /** An empty holder — a blank, never a broken one. */
    public MeasurementLog() {
    }

    /**
     * Record {@code record} into this holder.
     *
     * <p>For a constant quantity: the first record is {@link Outcome#NEW}; a record with a smaller
     * uncertainty than the one held is {@link Outcome#IMPROVED} and replaces it; an equal or larger
     * uncertainty is {@link Outcome#NO_IMPROVEMENT} and changes nothing — whatever its observation
     * tick, so a newer worse reading never displaces a better one. For a state quantity: a record of
     * a meaning not yet held (different moment, or different conditions) is {@code NEW} and is
     * retained; the same meaning already held follows the constant rule — better precision improves,
     * equal or worse announces no improvement.</p>
     *
     * <p>Throws when the holder already holds this quantity's key under a different unit or staleness
     * class: that is not a merge decision but a vocabulary conflict — two definitions of one quantity
     * — and merging them would silently compare numbers in different units.</p>
     */
    public Outcome record(MeasurementRecord record) {
        Objects.requireNonNull(record, "the record being held");
        refuseVocabularyConflict(record);
        String meaning = meaningOf(record);
        MeasurementRecord held = records.get(meaning);
        if (held == null) {
            records.put(meaning, record);
            return Outcome.NEW;
        }
        if (record.uncertainty() < held.uncertainty()) {
            records.put(meaning, record);
            return Outcome.IMPROVED;
        }
        return Outcome.NO_IMPROVEMENT;
    }

    /**
     * Copy every measurement of {@code source} into this holder — ADD-ONLY: this holder keeps
     * everything it already knew, gains what it did not, and keeps the better record wherever both
     * held the same meaning. {@code source} is never modified. Returns the number of measurements
     * this holder changed (0 = already held everything at least as well).
     */
    public int copyFrom(MeasurementLog source) {
        if (source == null || source == this) {
            return 0;
        }
        int changed = 0;
        for (MeasurementRecord record : source.records.values()) {
            Outcome outcome = record(record);
            if (outcome != Outcome.NO_IMPROVEMENT) {
                changed++;
            }
        }
        return changed;
    }

    /** Every measurement held, in the order it was learned. Unmodifiable. */
    public List<MeasurementRecord> list() {
        return Collections.unmodifiableList(new ArrayList<>(records.values()));
    }

    /** The records held of the quantity {@code key}, in learned order; empty when none is held. */
    public List<MeasurementRecord> samplesOf(String key) {
        List<MeasurementRecord> out = new ArrayList<>();
        for (MeasurementRecord record : records.values()) {
            if (record.quantity().key().equals(key)) {
                out.add(record);
            }
        }
        return Collections.unmodifiableList(out);
    }

    public int size() {
        return records.size();
    }

    public boolean isEmpty() {
        return records.isEmpty();
    }

    /** Write the record list into {@code nbt} under {@link #NBT_KEY}. */
    public void writeToNBT(NBTTagCompound nbt) {
        NBTTagList list = new NBTTagList();
        for (MeasurementRecord record : records.values()) {
            NBTTagCompound tag = new NBTTagCompound();
            record.writeToNBT(tag);
            list.appendTag(tag);
        }
        nbt.setTag(NBT_KEY, list);
    }

    /**
     * Read a holder written by {@link #writeToNBT}. A missing key reads as an empty holder (a freshly
     * crafted one carries no NBT at all), an entry that cannot be read is skipped rather than failing
     * the whole holder, and entries re-enter through {@link #record}, so duplicate meanings in stored
     * NBT merge on load. A stored vocabulary conflict — the same key under two units, which only
     * hand-edited or cross-build NBT can carry — keeps the first record and skips the rest for that
     * key; the live {@link #record} refuses such a record loudly, so production never writes one.
     */
    public static MeasurementLog readFromNBT(NBTTagCompound nbt) {
        MeasurementLog log = new MeasurementLog();
        if (nbt == null || !nbt.hasKey(NBT_KEY)) {
            return log;
        }
        NBTTagList list = nbt.getTagList(NBT_KEY, 10);
        for (int i = 0; i < list.tagCount(); i++) {
            MeasurementRecord record = MeasurementRecord.readFromNBT(list.getCompoundTagAt(i));
            if (record != null) {
                log.recordLeniently(record);
            }
        }
        return log;
    }

    /**
     * What two records must agree on to be records of the SAME measurement: for a constant, the
     * quantity — there is one true value, and conditions are only how a reading got it; for a state,
     * the quantity, the moment, and the conditions under which that moment was read.
     */
    private static String meaningOf(MeasurementRecord record) {
        String key = "q:" + record.quantity().key();
        switch (record.quantity().staleness()) {
            case GEOMETRIC:
                return key;
            default:
                return key + "|t:" + record.observedTick() + "|c:" + conditionsKey(record.conditions());
        }
    }

    /** The conditions as a set: equal in any order, unequal on any value, unit, stated uncertainty, or none-here fact. */
    private static String conditionsKey(List<MeasurementCondition> conditions) {
        if (conditions.isEmpty()) {
            return "";
        }
        List<MeasurementCondition> sorted = new ArrayList<>(conditions);
        sorted.sort((a, b) -> a.key().compareTo(b.key()));
        StringBuilder sb = new StringBuilder();
        for (MeasurementCondition condition : sorted) {
            sb.append('[').append(condition.key()).append('/').append(condition.unit());
            if (condition.value().isPresent()) {
                sb.append('=').append(condition.value().getAsDouble());
            } else {
                sb.append("=none-here");
            }
            if (condition.uncertainty().isPresent()) {
                sb.append('~').append(condition.uncertainty().getAsDouble());
            }
            sb.append(']');
        }
        return sb.toString();
    }

    private void refuseVocabularyConflict(MeasurementRecord record) {
        for (MeasurementRecord held : records.values()) {
            if (held.quantity().key().equals(record.quantity().key())
                    && !held.quantity().equals(record.quantity())) {
                throw new IllegalArgumentException("refusing to hold one quantity key under two definitions: "
                        + record.quantity() + " vs held " + held.quantity());
            }
        }
    }

    /** The load path's recovery insert: keep-first on a stored vocabulary conflict, never a silent merge of meanings. */
    private void recordLeniently(MeasurementRecord record) {
        for (MeasurementRecord held : records.values()) {
            if (held.quantity().key().equals(record.quantity().key())
                    && !held.quantity().equals(record.quantity())) {
                return;
            }
        }
        String meaning = meaningOf(record);
        MeasurementRecord held = records.get(meaning);
        if (held == null || record.uncertainty() < held.uncertainty()) {
            records.put(meaning, record);
        }
    }
}
