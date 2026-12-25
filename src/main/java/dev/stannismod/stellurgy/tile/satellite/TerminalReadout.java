package dev.stannismod.stellurgy.tile.satellite;

import dev.stannismod.stellurgy.api.satellite.SatelliteOrbit;
import dev.stannismod.stellurgy.environment.BodyRotation;
import dev.stannismod.stellurgy.probe.ProbePack;
import dev.stannismod.stellurgy.probe.ProbeRecord;
import dev.stannismod.stellurgy.satellite.DoseReadings;
import dev.stannismod.stellurgy.satellite.Downlink;
import dev.stannismod.stellurgy.satellite.FailureJournal;
import dev.stannismod.stellurgy.satellite.HeldModel;
import dev.stannismod.stellurgy.satellite.DifferentialReadings;
import net.minecraft.nbt.NBTTagCompound;
import net.minecraft.nbt.NBTTagList;

import javax.annotation.Nullable;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.Deque;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.OptionalDouble;
import java.util.Set;

/**
 * What a ground terminal has downloaded from its satellite: the failure journal's entries and the
 * dosimeter's readings, each a row of time, place on the orbit and value, and what its last contact
 * brought. Readings, never a conclusion.
 *
 * <p>Each reading is held TWO ways, and only one of them slides. The per-region aggregates — count, sum and
 * sum of squares, per source and per mode — never slide: once a reading is folded in, no later contact
 * unfolds it, so a region's expectation and its standard error survive every contact after the one that
 * brought them (an inclined orbit's map fills in instead of sliding away). The raw tail — the rows
 * themselves, newest kept — is bounded by the capacity the terminal's owner states at each contact, and
 * serves the recent detail: the log beside the picture and a tooltip's rows. A capacity of zero holds the
 * aggregates only.</p>
 *
 * <p>The terminal remembers how far into its satellite's journal and readings it has read, by entry
 * number, so each contact takes only what was recorded since the one before. A satellite that held fewer
 * than were recorded since — its journal is bounded — has lost the rest, and the contact says how many.</p>
 */
public final class TerminalReadout {

    /** The mode a reading was taken in: the instrument controller's plan states — quiet measurement,
     *  calibration, transfer. A failure row carries none: it is not a reading. */
    public enum Mode {
        /** The observing state: a field reading. Only these enter an expectation. */
        MEASUREMENT,
        /** A control reading against a known reference; visible wherever readings are, never an input to an expectation. */
        CALIBRATION,
        /** Telemetering, not observing. */
        TRANSFER
    }

    /** The mode enum's own length: the width an aggregate map's key packs region and mode into. An
     *  instance field, not a static: the value is the enum's, and nothing of this store outlives the
     *  terminal that owns it. */
    private final int modes = Mode.values().length;

    /** What a row records. */
    public enum Kind {
        DATA_LOST,
        PART_FAILED,
        DATA_OVERFLOWED,
        DOSE_RATE,
        DIFFERENTIAL
    }

    /** One downloaded row. Immutable. */
    public static final class Row {
        public final long tick;
        /** Angle from the ascending node at {@link #tick}, radians. */
        public final double phaseRad;
        public final Kind kind;
        /** The mode a reading was taken in; null on a failure, which is not a reading. */
        @Nullable
        public final Mode mode;
        /** Points for the data kinds; 1 for a part; 0 for a reading. */
        public final int count;
        /** The chassis slot of a failed part; -1 otherwise. */
        public final int slot;
        /** Whether the row is the first probe's, read off its flight recorder, rather than the satellite's. */
        public final boolean fromProbe;
        private final double gyPerS;
        private final double protonGyPerS;
        private final double electronGyPerS;
        private final double northRad;
        private final double eastRad;
        private final double residualS2;
        private final double rangeLimitS2;
        private final double uncertaintyS2;
        private final double xGS4PerM2;
        private final double xET2PerM2;
        private final boolean overrange;
        private final boolean rescued;

        Row(long tick, double phaseRad, Kind kind, @Nullable Mode mode, int count, int slot, double gyPerS,
            double northRad, double eastRad, boolean fromProbe, double protonGyPerS, double electronGyPerS) {
            this(tick, phaseRad, kind, mode, count, slot, gyPerS, northRad, eastRad, fromProbe, protonGyPerS, electronGyPerS,
                    Double.NaN, Double.NaN, Double.NaN, Double.NaN, Double.NaN, false, false);
        }

        Row(long tick, double phaseRad, Kind kind, @Nullable Mode mode, int count, int slot, double gyPerS,
            double northRad, double eastRad, boolean fromProbe, double protonGyPerS, double electronGyPerS,
            double residualS2, double rangeLimitS2, double uncertaintyS2, double xGS4PerM2, double xET2PerM2,
            boolean overrange, boolean rescued) {
            this.tick = tick;
            this.phaseRad = phaseRad;
            this.kind = kind;
            this.mode = mode;
            this.count = count;
            this.slot = slot;
            this.protonGyPerS = protonGyPerS;
            this.electronGyPerS = electronGyPerS;
            this.gyPerS = !Double.isNaN(protonGyPerS) && !Double.isNaN(electronGyPerS)
                    ? protonGyPerS + electronGyPerS : gyPerS;
            this.northRad = northRad;
            this.eastRad = eastRad;
            this.fromProbe = fromProbe;
            this.residualS2 = residualS2;
            this.rangeLimitS2 = rangeLimitS2;
            this.uncertaintyS2 = uncertaintyS2;
            this.xGS4PerM2 = xGS4PerM2;
            this.xET2PerM2 = xET2PerM2;
            this.overrange = overrange;
            this.rescued = rescued;
        }

        /** A reading's dose rate, Gy/s; empty for a failure, and for a reading that found none here. */
        public OptionalDouble gyPerS() {
            return Double.isNaN(gyPerS) ? OptionalDouble.empty() : OptionalDouble.of(gyPerS);
        }

        /** Proton contribution actually measured; a total-only probe record cannot supply it. */
        public OptionalDouble protonGyPerS() {
            return Double.isNaN(protonGyPerS) ? OptionalDouble.empty() : OptionalDouble.of(protonGyPerS);
        }

        /** Electron contribution actually measured; a total-only probe record cannot supply it. */
        public OptionalDouble electronGyPerS() {
            return Double.isNaN(electronGyPerS) ? OptionalDouble.empty() : OptionalDouble.of(electronGyPerS);
        }

        /** Differential residual gradient yPhi, s^-2; empty when this row is not a differential row or carries none. */
        public OptionalDouble residualS2() {
            return Double.isNaN(residualS2) ? OptionalDouble.empty() : OptionalDouble.of(residualS2);
        }

        /** Installed differential range limit, s^-2; empty when absent. */
        public OptionalDouble rangeLimitS2() {
            return Double.isNaN(rangeLimitS2) ? OptionalDouble.empty() : OptionalDouble.of(rangeLimitS2);
        }

        /** Stated differential uncertainty over the window, s^-2; empty when absent. */
        public OptionalDouble uncertaintyS2() {
            return Double.isNaN(uncertaintyS2) ? OptionalDouble.empty() : OptionalDouble.of(uncertaintyS2);
        }

        /** Measured axial gravity-tidal regressor, s^-4 m^-2; empty when absent. */
        public OptionalDouble xGS4PerM2() {
            return Double.isNaN(xGS4PerM2) ? OptionalDouble.empty() : OptionalDouble.of(xGS4PerM2);
        }

        /** Measured axial Maxwell regressor, T^2 m^-2; empty when absent. */
        public OptionalDouble xET2PerM2() {
            return Double.isNaN(xET2PerM2) ? OptionalDouble.empty() : OptionalDouble.of(xET2PerM2);
        }

        /** Whether this differential row saturated the installed range limit. */
        public boolean overrange() {
            return overrange;
        }

        /** Whether this row came from a proximity-rescued flight-recorder copy. */
        public boolean rescued() {
            return rescued;
        }

        /** The differential residual formatted with its unit, s^-2, locale-independent. */
        public String valueText() {
            double residual = residualS2().getAsDouble();
            return String.format(java.util.Locale.ROOT, "%.2e %s", residual, dev.stannismod.stellurgy.environment.ComparatorModel.UNIT_GRADIENT_S2);
        }

        /** The region under the satellite at {@link #tick}. */
        public HeldModel.Region region() {
            return HeldModel.regionOf(new Downlink.GroundPoint(northRad, eastRad));
        }
    }

    /** The place under a satellite on its body at a tick. */
    @FunctionalInterface
    public interface GroundTrack {
        Downlink.GroundPoint at(long tick);

        /** Under a satellite flying {@code orbit} about a body turning by {@code turn} (INV-SAT-41). */
        static GroundTrack under(SatelliteOrbit orbit, BodyRotation turn) {
            return tick -> Downlink.under(orbit.positionAt(tick), turn, tick);
        }
    }

    /** What one contact brought. Immutable. */
    public static final class Contact {
        /** Data points that arrived. */
        public final int received;
        /** Points the satellite recorded as lost aboard since the contact before: upsets and overflow. */
        public final int lostAboard;
        public final int partsFailed;
        public final int readings;
        /** Journal entries and readings recorded since the contact before that the satellite no longer held. */
        public final long missed;
        /** The satellite's telemetry as sent: its power generation, and the points still aboard of its capacity. */
        public final int powerPerTick;
        public final int aboard;
        public final int capacity;

        Contact(int received, int lostAboard, int partsFailed, int readings, long missed,
                int powerPerTick, int aboard, int capacity) {
            this.received = received;
            this.lostAboard = lostAboard;
            this.partsFailed = partsFailed;
            this.readings = readings;
            this.missed = missed;
            this.powerPerTick = powerPerTick;
            this.aboard = aboard;
            this.capacity = capacity;
        }

        /** Whether anything at all came: points, a row, or word that rows were missed. */
        public boolean broughtAnything() {
            return received > 0 || lostAboard > 0 || partsFailed > 0 || readings > 0 || missed > 0;
        }
    }

    /** The satellite's raw rows, newest kept, oldest dropped. Bounded at each contact by the capacity stated. */
    private final Deque<Row> rows = new ArrayDeque<>();
    /** The first probe's record, from the flight recorder in the data slot; empty while none is there. Held
     *  whole: the record is already bounded, by its own journal's and readings' capacities. */
    private final Deque<Row> probeRows = new ArrayDeque<>();
    /** The satellite's per-region aggregates: region index and mode packed into the key. Never slide. */
    private final Map<Integer, HeldModel.Tally> satelliteAggregates = new HashMap<>();
    /** The first probe's, the same shape. Rebuilt whole each time a record is held. */
    private final Map<Integer, HeldModel.Tally> probeAggregates = new HashMap<>();
    /** Each source's aggregates folded over every region, per mode: the orbit-wide field. Never slide. */
    private final HeldModel.Tally[] satelliteTotals = new HeldModel.Tally[modes];
    private final HeldModel.Tally[] probeTotals = new HeldModel.Tally[modes];
    private long droppedRows;
    private long satelliteId = -1L;
    private long journalNext;
    private long readingsNext;
    private long differentialNext;
    private Contact last = new Contact(0, 0, 0, 0, 0L, 0, 0, 0);

    /**
     * Take what satellite {@code satelliteId} recorded since this terminal last read it, with
     * {@code received} data points that arrived and the telemetry it sent; {@code track} places each row
     * under the satellite. {@code tailCapacity} is how many raw rows this contact may hold — a bound on
     * storage, not a physical quantity; zero holds the aggregates only. Another satellite than the last one
     * read starts afresh: its rows AND its aggregates replace the old ones, since a table mixing two orbits
     * correlates nothing. Differential entries from the satellite's differential stream (when non-null)
     * join the satellite's rows and the reading count of this contact; {@code missed} sums journal, dose and
     * differential dropped-before-fetch deltas.
     */
    public Contact take(long satelliteId, FailureJournal journal, @Nullable DoseReadings readings, int received,
                        int powerPerTick, int aboard, int capacity, GroundTrack track, int tailCapacity,
                        @Nullable DifferentialReadings differential) {
        if (satelliteId != this.satelliteId) {
            this.satelliteId = satelliteId;
            journalNext = 0L;
            readingsNext = 0L;
            differentialNext = 0L;
            rows.clear();
            satelliteAggregates.clear();
            java.util.Arrays.fill(satelliteTotals, HeldModel.Tally.EMPTY);
            droppedRows = 0L;
        }
        List<Row> fresh = new ArrayList<>();
        long missed = Math.max(0L, journal.dropped() - journalNext);
        int lost = 0;
        int parts = 0;
        for (FailureJournal.Entry e : journal.since(journalNext)) {
            if (e.kind == FailureJournal.Kind.PART_FAILED) {
                parts++;
            } else {
                lost += e.count;
            }
            fresh.add(placed(track, e.tick, e.phaseRad, kindOf(e.kind), e.count, e.slot, Double.NaN));
        }
        journalNext = journal.recorded();
        int read = 0;
        if (readings != null) {
            missed += Math.max(0L, readings.dropped() - readingsNext);
            for (DoseReadings.Reading r : readings.since(readingsNext)) {
                fresh.add(placedReading(track, r, false));
                read++;
            }
            readingsNext = readings.recorded();
        }
        if (differential != null) {
            missed += Math.max(0L, differential.dropped() - differentialNext);
            for (DifferentialReadings.Entry d : differential.since(differentialNext)) {
                fresh.add(placedDifferential(track, d, false, false));
                read++;
            }
            differentialNext = differential.recorded();
        }
        // A contact's failures and readings interleave in time; the tail is read by time.
        fresh.sort(Comparator.comparingLong(row -> row.tick));
        for (Row row : fresh) {
            hold(row, tailCapacity);
        }
        last = new Contact(received, lost, parts, read, missed, powerPerTick, aboard, capacity);
        return last;
    }

    /**
     * Hold the first probe's record beside the satellite's rows — {@code record} read off a flight recorder, or
     * empty when the recorder is taken out — and what {@code pack} adds to it. Its rows replace the last
     * record's and are placed under the probe on its own orbit; its aggregates are rebuilt with them.
     */
    public void holdRecord(Optional<ProbeRecord> record, ProbePack pack) {
        probeRows.clear();
        probeAggregates.clear();
        java.util.Arrays.fill(probeTotals, HeldModel.Tally.EMPTY);
        if (!record.isPresent() || !record.get().orbit().isPresent()) {
            return;
        }
        SatelliteOrbit orbit = record.get().orbit().get();
        GroundTrack track = GroundTrack.under(orbit, record.get().turn().get());
        List<Row> held = new ArrayList<>();
        // What a pack adds stands beside the core record as more readings of the same probe, never in place of one.
        for (ProbePack.Reading r : pack.readings()) {
            held.add(placed(track, r.tick, orbit.phaseAt(r.tick), Kind.DOSE_RATE, Mode.MEASUREMENT, 0, -1,
                    r.gyPerS, true));
        }
        for (FailureJournal.Entry e : record.get().journal().entries()) {
            held.add(placed(track, e.tick, e.phaseRad, kindOf(e.kind), null, e.count, e.slot, Double.NaN, true));
        }
        for (DoseReadings.Reading r : record.get().readings().readings()) {
            held.add(placedReading(track, r, true));
        }

        if (record.get().differential() != null) {
            for (DifferentialReadings.Entry d : record.get().differential().entries()) {
                held.add(placedDifferential(track, d, true, record.get().rescued()));
            }
        }
        held.sort(Comparator.comparingLong(row -> row.tick));
        // Held whole: the record is already bounded, by its own journal's and readings' capacities.
        for (Row row : held) {
            probeRows.addLast(row);
            fold(row);
        }
    }

    private static Row placed(GroundTrack track, long tick, double phaseRad, Kind kind, int count, int slot,
                              double gyPerS) {
        return placed(track, tick, phaseRad, kind, null, count, slot, gyPerS, false);
    }

    private static Row placed(GroundTrack track, long tick, double phaseRad, Kind kind, @Nullable Mode mode,
                              int count, int slot, double gyPerS, boolean fromProbe) {
        Downlink.GroundPoint under = track.at(tick);
        return new Row(tick, phaseRad, kind, mode, count, slot, gyPerS, under.northRad, under.eastRad, fromProbe,
                Double.NaN, Double.NaN);
    }

    private static Row placedReading(GroundTrack track, DoseReadings.Reading reading, boolean fromProbe) {
        // The dosimeter has one state, so every reading it sends is a quiet measurement; an instrument with
        // a plan will state the mode of its own readings here.
        Downlink.GroundPoint under = track.at(reading.tick);
        return new Row(reading.tick, reading.phaseRad, Kind.DOSE_RATE, Mode.MEASUREMENT, 0, -1,
                reading.gyPerS().orElse(Double.NaN), under.northRad, under.eastRad, fromProbe,
                reading.protonGyPerS().orElse(Double.NaN), reading.electronGyPerS().orElse(Double.NaN));
    }

    private static Row placedDifferential(GroundTrack track, DifferentialReadings.Entry d, boolean fromProbe, boolean rescued) {
        Downlink.GroundPoint under = track.at(d.tick);
        return new Row(d.tick, d.phaseRad, Kind.DIFFERENTIAL, Mode.MEASUREMENT, 0, -1, Double.NaN, under.northRad, under.eastRad,
                fromProbe, Double.NaN, Double.NaN, d.residualS2, d.rangeLimitS2, d.uncertaintyS2, d.xGS4PerM2, d.xET2PerM2,
                d.overrange, rescued);
    }

    /**
     * What the readings held expect of {@code row}, a reading held here: from the other measurement readings
     * of its region and its source, or of that source's whole hold while its region holds none
     * ({@link HeldModel#expect}). Empty for a failure, for a reading that found no dose, for a reading taken
     * in calibration or transfer, and when no other measurement reading is held.
     */
    public Optional<HeldModel.Expectation> expectationOf(Row row) {
        if (row.kind != Kind.DOSE_RATE || !row.gyPerS().isPresent() || row.mode != Mode.MEASUREMENT) {
            return Optional.empty();
        }
        // A reading is expected from its own source's readings: the probe's and the satellite's flew different paths.
        return HeldModel.expect(row.region(), row.gyPerS().getAsDouble(),
                aggregateOf(row.region(), row.fromProbe, Mode.MEASUREMENT),
                totalOf(row.fromProbe, Mode.MEASUREMENT));
    }

    private static Kind kindOf(FailureJournal.Kind kind) {
        switch (kind) {
            case PART_FAILED:
                return Kind.PART_FAILED;
            case DATA_OVERFLOWED:
                return Kind.DATA_OVERFLOWED;
            default:
                return Kind.DATA_LOST;
        }
    }

    /** A row this contact brought: its reading folded into the aggregates, which never slide, and the row
     *  itself kept in the raw tail, oldest dropped past the capacity. */
    private void hold(Row row, int tailCapacity) {
        fold(row);
        while (rows.size() >= Math.max(tailCapacity, 1)) {
            rows.removeFirst();
            droppedRows++;
        }
        if (tailCapacity <= 0) {
            droppedRows++;
            return;
        }
        rows.addLast(row);
    }

    /** Folds a reading row's value into its source's aggregates; failures and readings that found no value
     *  hold nothing to fold. */
    private void fold(Row row) {
        if (row.kind != Kind.DOSE_RATE || !row.gyPerS().isPresent() || row.mode == null) {
            return;
        }
        Map<Integer, HeldModel.Tally> into = row.fromProbe ? probeAggregates : satelliteAggregates;
        HeldModel.Tally[] totalsInto = row.fromProbe ? probeTotals : satelliteTotals;
        int mode = row.mode.ordinal();
        int key = row.region().index() * modes + mode;
        HeldModel.Tally tally = into.get(key);
        into.put(key, (tally == null ? HeldModel.Tally.EMPTY : tally).plus(row.gyPerS().getAsDouble()));
        totalsInto[mode] = (totalsInto[mode] == null ? HeldModel.Tally.EMPTY : totalsInto[mode])
                .plus(row.gyPerS().getAsDouble());
    }

    /** The aggregate of one region's readings of one source in one mode; {@link HeldModel.Tally#EMPTY} when
     *  none is held. Never slides: what a contact folded in, no later contact unfolds. */
    public HeldModel.Tally aggregateOf(HeldModel.Region region, boolean fromProbe, Mode mode) {
        HeldModel.Tally tally = (fromProbe ? probeAggregates : satelliteAggregates)
                .get(region.index() * modes + mode.ordinal());
        return tally == null ? HeldModel.Tally.EMPTY : tally;
    }

    /** Every region holding a reading of any source in any mode: the band the satellite has crossed. The
     *  picture's extent is drawn from this and nothing else. */
    public Set<HeldModel.Region> crossedRegions() {
        Set<HeldModel.Region> crossed = new HashSet<>();
        for (int key : satelliteAggregates.keySet()) {
            crossed.add(HeldModel.Region.atIndex(key / modes));
        }
        for (int key : probeAggregates.keySet()) {
            crossed.add(HeldModel.Region.atIndex(key / modes));
        }
        return crossed;
    }

    /** One source's readings of one mode folded over every region: the orbit-wide field its unmeasured cells
     *  are tinted by. */
    public HeldModel.Tally totalOf(boolean fromProbe, Mode mode) {
        HeldModel.Tally tally = (fromProbe ? probeTotals : satelliteTotals)[mode.ordinal()];
        return tally == null ? HeldModel.Tally.EMPTY : tally;
    }

    /** The rows held — the satellite's raw tail and the probe's whole record, on one time axis — oldest first. */
    public List<Row> rows() {
        return Collections.unmodifiableList(merged());
    }

    private List<Row> merged() {
        List<Row> all = new ArrayList<>(rows.size() + probeRows.size());
        all.addAll(probeRows);
        all.addAll(rows);
        all.sort(Comparator.comparingLong(row -> row.tick));
        return all;
    }

    /** How many of the oldest rows were dropped to keep within the capacity. */
    public long droppedRows() {
        return droppedRows;
    }

    /** What the last contact brought. */
    /** Identity of the satellite whose active records are held here, not the chip currently inserted. */
    public long satelliteId() {
        return satelliteId;
    }

    /** Snapshot only this satellite's records; the separately supplied first probe is another source. */
    public void writeActiveToNBT(NBTTagCompound nbt) {
        writeToNBT(nbt);
        nbt.removeTag("probeRows");
        nbt.removeTag("probeAggregates");
    }

    public Contact last() {
        return last;
    }

    public void writeToNBT(NBTTagCompound nbt) {
        nbt.setLong("satellite", satelliteId);
        nbt.setLong("journalNext", journalNext);
        nbt.setLong("readingsNext", readingsNext);
        nbt.setLong("differentialNext", differentialNext);
        nbt.setLong("dropped", droppedRows);
        nbt.setTag("rows", writeRows(rows));
        nbt.setTag("probeRows", writeRows(probeRows));
        nbt.setTag("aggregates", writeAggregates(satelliteAggregates));
        nbt.setTag("probeAggregates", writeAggregates(probeAggregates));
        NBTTagCompound contact = new NBTTagCompound();
        contact.setInteger("received", last.received);
        contact.setInteger("lost", last.lostAboard);
        contact.setInteger("parts", last.partsFailed);
        contact.setInteger("readings", last.readings);
        contact.setLong("missed", last.missed);
        contact.setInteger("power", last.powerPerTick);
        contact.setInteger("aboard", last.aboard);
        contact.setInteger("capacity", last.capacity);
        nbt.setTag("last", contact);
    }

    private static NBTTagList writeRows(Deque<Row> from) {
        NBTTagList list = new NBTTagList();
        for (Row r : from) {
            NBTTagCompound tag = new NBTTagCompound();
            tag.setLong("tick", r.tick);
            tag.setDouble("phase", r.phaseRad);
            tag.setByte("kind", (byte) r.kind.ordinal());
            if (r.mode != null) {
                tag.setByte("mode", (byte) r.mode.ordinal());
            }
            tag.setInteger("count", r.count);
            tag.setByte("slot", (byte) r.slot);
            if (!Double.isNaN(r.gyPerS)) {
                tag.setDouble("rate", r.gyPerS);
            }
            if (r.protonGyPerS().isPresent() && r.electronGyPerS().isPresent()) {
                tag.setDouble("protonRate", r.protonGyPerS);
                tag.setDouble("electronRate", r.electronGyPerS);
            }
            tag.setDouble("north", r.northRad);
            tag.setDouble("east", r.eastRad);
            if (r.kind == Kind.DIFFERENTIAL) {
                tag.setDouble("residual", r.residualS2);
                tag.setDouble("rangeLimit", r.rangeLimitS2);
                tag.setDouble("uncertainty", r.uncertaintyS2);
                tag.setDouble("xG", r.xGS4PerM2);
                tag.setDouble("xE", r.xET2PerM2);
                tag.setBoolean("overrange", r.overrange);
                tag.setBoolean("rescued", r.rescued);
            }
            list.appendTag(tag);
        }
        return list;
    }

    private static void readRows(NBTTagList list, Deque<Row> into, boolean fromProbe) {
        into.clear();
        for (int i = 0; i < list.tagCount(); i++) {
            NBTTagCompound tag = list.getCompoundTagAt(i);
            into.addLast(rowFromTag(tag, fromProbe));
        }
    }

    private static Row rowFromTag(NBTTagCompound tag, boolean fromProbe) {
        return new Row(tag.getLong("tick"), tag.getDouble("phase"), Kind.values()[tag.getByte("kind")],
                tag.hasKey("mode") ? Mode.values()[tag.getByte("mode")] : null,
                tag.getInteger("count"), tag.getByte("slot"), tag.hasKey("rate") ? tag.getDouble("rate") : Double.NaN,
                tag.getDouble("north"), tag.getDouble("east"), fromProbe,
                tag.hasKey("protonRate") ? tag.getDouble("protonRate") : Double.NaN,
                tag.hasKey("electronRate") ? tag.getDouble("electronRate") : Double.NaN,
                tag.hasKey("residual") ? tag.getDouble("residual") : Double.NaN,
                tag.hasKey("rangeLimit") ? tag.getDouble("rangeLimit") : Double.NaN,
                tag.hasKey("uncertainty") ? tag.getDouble("uncertainty") : Double.NaN,
                tag.hasKey("xG") ? tag.getDouble("xG") : Double.NaN,
                tag.hasKey("xE") ? tag.getDouble("xE") : Double.NaN,
                tag.getBoolean("overrange"), tag.getBoolean("rescued"));
    }

    /** One aggregate entry: the region, the mode, and the fold itself. A region absent from the list holds
     *  nothing; absence is never a zero. */
    private NBTTagList writeAggregates(Map<Integer, HeldModel.Tally> from) {
        NBTTagList list = new NBTTagList();
        for (Map.Entry<Integer, HeldModel.Tally> entry : from.entrySet()) {
            NBTTagCompound tag = new NBTTagCompound();
            tag.setInteger("region", entry.getKey() / modes);
            tag.setByte("mode", (byte) (entry.getKey() % modes));
            tag.setInteger("n", entry.getValue().n);
            tag.setDouble("sum", entry.getValue().sum);
            tag.setDouble("squares", entry.getValue().sumSq);
            list.appendTag(tag);
        }
        return list;
    }

    private void readAggregates(NBTTagList list, Map<Integer, HeldModel.Tally> into,
                                       HeldModel.Tally[] totalsInto) {
        into.clear();
        java.util.Arrays.fill(totalsInto, HeldModel.Tally.EMPTY);
        for (int i = 0; i < list.tagCount(); i++) {
            NBTTagCompound tag = list.getCompoundTagAt(i);
            HeldModel.Tally tally = new HeldModel.Tally(tag.getInteger("n"), tag.getDouble("sum"),
                    tag.getDouble("squares"));
            int mode = tag.getByte("mode");
            if (mode < 0 || mode >= modes) {
                continue;
            }
            int key = tag.getInteger("region") * modes + mode;
            into.put(key, tally);
            totalsInto[mode] = totalsInto[mode].plus(tally);
        }
    }

    public void readFromNBT(NBTTagCompound nbt) {
        satelliteId = nbt.hasKey("satellite") ? nbt.getLong("satellite") : -1L;
        journalNext = nbt.getLong("journalNext");
        readingsNext = nbt.getLong("readingsNext");
        differentialNext = nbt.getLong("differentialNext");
        droppedRows = nbt.getLong("dropped");
        readRows(nbt.getTagList("rows", 10), rows, false);
        readRows(nbt.getTagList("probeRows", 10), probeRows, true);
        readAggregates(nbt.getTagList("aggregates", 10), satelliteAggregates, satelliteTotals);
        readAggregates(nbt.getTagList("probeAggregates", 10), probeAggregates, probeTotals);
        NBTTagCompound contact = nbt.getCompoundTag("last");
        last = new Contact(contact.getInteger("received"), contact.getInteger("lost"), contact.getInteger("parts"),
                contact.getInteger("readings"), contact.getLong("missed"), contact.getInteger("power"),
                contact.getInteger("aboard"), contact.getInteger("capacity"));
    }
}
