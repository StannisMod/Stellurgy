package dev.stannismod.stellurgy.tile.satellite;

import dev.stannismod.stellurgy.satellite.RadiationWear;
import dev.stannismod.stellurgy.util.AstronomicalBodyHelper;
import net.minecraft.nbt.CompressedStreamTools;
import net.minecraft.nbt.NBTSizeTracker;
import net.minecraft.nbt.NBTTagCompound;
import net.minecraft.nbt.NBTTagList;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.DataInputStream;
import java.io.DataOutputStream;
import java.io.IOException;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Optional;

/** Explicit, bounded snapshots of observations already held by one ground terminal. */
public final class SatelliteSeriesArchive {
    public enum Result { SAVED, NO_CONTACT, FULL, INVALID, DELETED, NOT_FOUND, STALE }

    /** An immutable archived observation; callers receive copies of its structured data. */
    public static final class Series {
        private final NBTTagCompound record;

        private Series(NBTTagCompound record) {
            this.record = record.copy();
        }

        public long id() { return record.getLong("id"); }
        public long savedAt() { return record.getLong("savedAt"); }
        public long satelliteId() { return record.getLong("satellite"); }
        public NBTTagCompound equipment() { return record.getCompoundTag("equipment").copy(); }

        public TerminalReadout readout() {
            TerminalReadout view = new TerminalReadout();
            view.readFromNBT(record.getCompoundTag("readout"));
            return view;
        }

        /** Only intervals supported by adjacent observations of the confirmed equipment are covered. */
        public Optional<Exposure> exposure() {
            NBTTagCompound equipment = equipment();
            if (!equipment.hasKey("since") || !equipment.hasKey("shielded") || !equipment.hasKey("stepTicks")) {
                return Optional.empty();
            }
            long since = equipment.getLong("since");
            long step = equipment.getLong("stepTicks");
            if (since < 0L || step <= 0L) {
                return Optional.empty();
            }
            TerminalReadout.Row previous = null;
            long covered = 0L;
            double protons = 0d;
            double electrons = 0d;
            for (TerminalReadout.Row row : readout().rows()) {
                if (row.kind != TerminalReadout.Kind.DOSE_RATE) {
                    continue;
                }
                if (row.tick < since || !row.protonGyPerS().isPresent() || !row.electronGyPerS().isPresent()) {
                    previous = null;
                    continue;
                }
                if (previous != null) {
                    long ticks = row.tick - previous.tick;
                    if (ticks > 0L && ticks <= step) {
                        double seconds = ticks * AstronomicalBodyHelper.SECONDS_PER_TICK;
                        protons += (previous.protonGyPerS().getAsDouble() + row.protonGyPerS().getAsDouble()) * 0.5d * seconds;
                        electrons += (previous.electronGyPerS().getAsDouble() + row.electronGyPerS().getAsDouble()) * 0.5d * seconds;
                        covered += ticks;
                    }
                }
                previous = row;
            }
            if (covered == 0L) {
                return Optional.empty();
            }
            boolean shielded = equipment.getBoolean("shielded");
            double inside = RadiationWear.insideProtons(protons, shielded)
                    + RadiationWear.insideElectrons(electrons, shielded);
            return Optional.of(new Exposure(covered, protons, electrons, inside));
        }
    }

    /** Estimated dose over the covered interval, not damage telemetry or a future lifetime. */
    public static final class Exposure {
        public final long coveredTicks;
        public final double protonGy;
        public final double electronGy;
        public final double internalGy;

        private Exposure(long coveredTicks, double protonGy, double electronGy, double internalGy) {
            this.coveredTicks = coveredTicks;
            this.protonGy = protonGy;
            this.electronGy = electronGy;
            this.internalGy = internalGy;
        }
    }

    private final long capacityBytes;
    private final List<Series> series = new ArrayList<>();
    private java.util.UUID identity = java.util.UUID.randomUUID();
    private long nextId = 1L;
    private long version;
    private long usedBytes;

    public SatelliteSeriesArchive(long capacityBytes) {
        if (capacityBytes < 0L) {
            throw new IllegalArgumentException("Negative archive capacity");
        }
        this.capacityBytes = capacityBytes;
        this.usedBytes = footprint(state(series, nextId, version, identity), Long.MAX_VALUE);
    }

    public long version() { return version; }
    public java.util.UUID identity() { return identity; }
    public long usedBytes() { return usedBytes; }
    public long capacityBytes() { return capacityBytes; }
    public List<Series> series() { return Collections.unmodifiableList(new ArrayList<>(series)); }

    public Optional<Series> find(long id) {
        for (Series entry : series) {
            if (entry.id() == id) {
                return Optional.of(entry);
            }
        }
        return Optional.empty();
    }

    /** Admission is atomic: a full archive does not advance identity or evict any saved observation. */
    public Result save(TerminalReadout current, NBTTagCompound equipment, long now) {
        if (current.satelliteId() < 0L || equipment == null || !equipment.hasKey("confirmed")
                || equipment.getLong("satellite") != current.satelliteId()) {
            return Result.NO_CONTACT;
        }
        NBTTagCompound frozen = new NBTTagCompound();
        current.writeActiveToNBT(frozen);
        NBTTagCompound record = new NBTTagCompound();
        record.setLong("id", nextId);
        record.setLong("savedAt", now);
        record.setLong("satellite", current.satelliteId());
        record.setTag("readout", frozen);
        record.setTag("equipment", equipment.copy());
        List<Series> candidate = new ArrayList<>(series);
        candidate.add(new Series(record));
        final long candidateBytes;
        try {
            candidateBytes = footprint(state(candidate, nextId + 1L, version + 1L, identity), capacityBytes);
        } catch (CapacityExceeded full) {
            return Result.FULL;
        } catch (IllegalStateException invalid) {
            return Result.INVALID;
        }
        series.add(candidate.get(candidate.size() - 1));
        nextId++;
        version++;
        usedBytes = candidateBytes;
        return Result.SAVED;
    }

    public Result remove(long id) {
        for (int i = 0; i < series.size(); i++) {
            if (series.get(i).id() == id) {
                series.remove(i);
                version++;
                usedBytes = footprint(state(series, nextId, version, identity), Long.MAX_VALUE);
                return Result.DELETED;
            }
        }
        return Result.NOT_FOUND;
    }

    public void writeToNBT(NBTTagCompound tag) {
        tag.merge(state(series, nextId, version, identity));
    }

    public void readFromNBT(NBTTagCompound tag) {
        series.clear();
        nextId = tag.getLong("nextId");
        version = tag.getLong("version");
        if (nextId < 1L || version < 0L || !tag.hasUniqueId("identity")) {
            throw new IllegalArgumentException("Invalid archive identity state");
        }
        identity = tag.getUniqueId("identity");
        NBTTagList entries = tag.getTagList("series", 10);
        for (int i = 0; i < entries.tagCount(); i++) {
            series.add(new Series(entries.getCompoundTagAt(i)));
        }
        usedBytes = footprint(state(series, nextId, version, identity), Long.MAX_VALUE);
    }

    private static NBTTagCompound state(List<Series> records, long nextId, long version, java.util.UUID identity) {
        NBTTagCompound tag = new NBTTagCompound();
        tag.setLong("nextId", nextId);
        tag.setLong("version", version);
        tag.setUniqueId("identity", identity);
        NBTTagList entries = new NBTTagList();
        for (Series entry : records) {
            entries.appendTag(entry.record.copy());
        }
        tag.setTag("series", entries);
        return tag;
    }

    /** Bytes charged by the vanilla NBT reader, including object/key overhead; not compressed file size. */
    private static long footprint(NBTTagCompound tag, long capacity) {
        try {
            ByteArrayOutputStream bytes = new ByteArrayOutputStream();
            CompressedStreamTools.write(tag, new DataOutputStream(bytes));
            Footprint tracker = new Footprint(capacity);
            CompressedStreamTools.read(new DataInputStream(new ByteArrayInputStream(bytes.toByteArray())), tracker);
            return tracker.charged;
        } catch (IOException invalid) {
            throw new IllegalStateException("Archive cannot be encoded", invalid);
        }
    }

    /** Holder-owned budget over the standard decoder's allocation requests. */
    private static final class Footprint extends NBTSizeTracker {
        private final long capacity;
        private long charged;

        private Footprint(long capacity) {
            super(Long.MAX_VALUE);
            this.capacity = capacity;
        }

        @Override
        public void read(long bits) {
            charged += bits / 8L;
            if (charged > capacity) {
                throw new CapacityExceeded();
            }
        }
    }

    private static final class CapacityExceeded extends RuntimeException { }
}
