package dev.stannismod.stellurgy.satellite;

import dev.stannismod.stellurgy.measurement.MeasurementRecord;
import net.minecraft.nbt.NBTTagCompound;
import net.minecraft.nbt.NBTTagList;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Deque;
import java.util.List;

/**
 * A satellite dosimeter's differential (gradiometer) channel: one entry per evaluated segment, with
 * its residual, uncertainty, range limit, regressors, control configuration and the retained raw
 * measurement record when the interval stayed inside range. On an overrange interval the saturated
 * residual and regressors are kept for inspection while {@link MeasurementRecord#writeToNBT} is never
 * asked to store a clipped measurement (record is null on overrange entries).
 *
 * <p>Bounded: past {@link #CAPACITY} entries the oldest are dropped and counted. An overrange entry
 * latches {@code tripped} at the moment it is recorded; the latch never clears on reading or on leaving
 * range, and only physical parts servicing through {@link #clearProtectiveLatch()} clears it without
 * erasing retained entries, the dropped count or the all-time recorded count.</p>
 */
public final class DifferentialReadings {

    /** Entries kept. A bound on storage, not a physical quantity; sized to retain as many segments as the sibling dose log keeps, declared separately because the two bounds are independent. */
    public static final int CAPACITY = 1024;

    /** One differential reading. Immutable. */
    public static final class Entry {
        public final long tick;
        /** Angle from the ascending node at {@link #tick}, radians. */
        public final double phaseRad;
        public final boolean overrange;
        /** Residual gradient yPhi, s^-2 (finite on both RECORDED and OVER_RANGE entries). */
        public final double residualS2;
        /** Stated uncertainty over the window, s^-2. */
        public final double uncertaintyS2;
        /** Installed differential range limit that was compared against, s^-2. */
        public final double rangeLimitS2;
        /** Measured axial gravity-tidal regressor, s^-4 m^-2. */
        public final double xGS4PerM2;
        /** Measured axial Maxwell regressor, T^2 m^-2. */
        public final double xET2PerM2;
        /** Raw measurement record on a RECORDED entry; null on an OVER_RANGE entry. */
        public final MeasurementRecord record;
        /** Control configuration name this interval was read under (never null). */
        public final String control;

        Entry(long tick, double phaseRad, boolean overrange, double residualS2, double uncertaintyS2,
              double rangeLimitS2, double xGS4PerM2, double xET2PerM2, MeasurementRecord record, String control) {
            this.tick = tick;
            this.phaseRad = phaseRad;
            this.overrange = overrange;
            this.residualS2 = residualS2;
            this.uncertaintyS2 = uncertaintyS2;
            this.rangeLimitS2 = rangeLimitS2;
            this.xGS4PerM2 = xGS4PerM2;
            this.xET2PerM2 = xET2PerM2;
            this.record = record;
            this.control = control;
        }
    }

    private final Deque<Entry> entries = new ArrayDeque<>();
    private long dropped;
    private boolean tripped;

    /**
     * Append one segment's differential result and set the protective latch atomically when the
     * interval overran range. Package-private: only the satellite's accrual law records into it.
     * {@code record} may be null (an overrange interval carries no measurement record).
     */
    void record(long tick, double phaseRad, boolean overrange, double residualS2, double uncertaintyS2,
                double rangeLimitS2, double xGS4PerM2, double xET2PerM2, MeasurementRecord record, String control) {
        if (entries.size() == CAPACITY) {
            entries.removeFirst();
            dropped++;
        }
        entries.addLast(new Entry(tick, phaseRad, overrange, residualS2, uncertaintyS2, rangeLimitS2, xGS4PerM2, xET2PerM2, record, control));
        if (overrange) this.tripped = true;
    }

    /** Whether the protective latch is set (overrange stopped this stream until physical servicing). */
    public boolean tripped() {
        return tripped;
    }

    /**
     * Clear only the protective latch after physical parts servicing. Retained entries, the dropped
     * count and the all-time recorded count are deliberately left untouched.
     */
    public void clearProtectiveLatch() {
        tripped = false;
    }

    /** Retained entries, oldest first, as an unmodifiable copy. */
    public List<Entry> entries() {
        return Collections.unmodifiableList(new ArrayList<>(entries));
    }

    /** How many entries were evicted past {@link #CAPACITY} over this stream's lifetime. */
    public long dropped() {
        return dropped;
    }

    /** All-time number of entries recorded into this stream (retained plus dropped). */
    public long recorded() {
        return dropped + entries.size();
    }

    /** Retained entries whose all-time index (from 0 at first record) is {@code >= first}, non-mutating. */
    public List<Entry> since(long first) {
        List<Entry> held = new ArrayList<>(entries);
        int skip = (int) Math.max(0L, Math.min(held.size(), first - dropped));
        return Collections.unmodifiableList(new ArrayList<>(held.subList(skip, held.size())));
    }

    public void writeToNBT(NBTTagCompound nbt) {
        NBTTagList list = new NBTTagList();
        for (Entry e : entries) {
            NBTTagCompound tag = new NBTTagCompound();
            tag.setLong("tick", e.tick);
            tag.setDouble("phase", e.phaseRad);
            tag.setBoolean("overrange", e.overrange);
            tag.setDouble("residual", e.residualS2);
            tag.setDouble("uncertainty", e.uncertaintyS2);
            tag.setDouble("rangeLimit", e.rangeLimitS2);
            tag.setDouble("xG", e.xGS4PerM2);
            tag.setDouble("xE", e.xET2PerM2);
            tag.setString("control", e.control);
            if (e.record != null) {
                NBTTagCompound rt = new NBTTagCompound();
                e.record.writeToNBT(rt);
                tag.setTag("record", rt);
            }
            list.appendTag(tag);
        }
        nbt.setTag("entries", list);
        nbt.setLong("dropped", dropped);
        nbt.setBoolean("tripped", tripped);
    }

    /**
     * Replace this stream's state from {@code nbt}: clears the retained list first and appends stored
     * entries directly (never through {@link #record}, so evictions, the dropped count and the latch are
     * not recomputed on load). Absent keys read as an empty untripped stream.
     */
    public void readFromNBT(NBTTagCompound nbt) {
        entries.clear();
        dropped = nbt.getLong("dropped");
        tripped = nbt.hasKey("tripped") && nbt.getBoolean("tripped");
        NBTTagList list = nbt.getTagList("entries", 10);
        for (int i = 0; i < list.tagCount(); i++) {
            NBTTagCompound t = list.getCompoundTagAt(i);
            MeasurementRecord rec = t.hasKey("record") ? MeasurementRecord.readFromNBT(t.getCompoundTag("record")) : null;
            entries.addLast(new Entry(t.getLong("tick"), t.getDouble("phase"), t.getBoolean("overrange"),
                    t.getDouble("residual"), t.getDouble("uncertainty"), t.getDouble("rangeLimit"),
                    t.getDouble("xG"), t.getDouble("xE"), rec, t.getString("control")));
        }
    }
}
