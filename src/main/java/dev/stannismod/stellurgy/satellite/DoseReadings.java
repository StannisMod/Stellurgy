package dev.stannismod.stellurgy.satellite;

import net.minecraft.nbt.NBTTagCompound;
import net.minecraft.nbt.NBTTagList;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Deque;
import java.util.List;
import java.util.OptionalDouble;
import java.util.Optional;
import dev.stannismod.stellurgy.environment.TrappedDose;

/**
 * A dosimeter's readings: the dose rate at the satellite's point, each with the tick and the place along
 * the orbit it was read at. Over a body with no field a reading is "absent here" — the quantity is not
 * present there, which is a fact found, not a failed reading.
 *
 * <p>Bounded: past {@link #CAPACITY} readings the oldest are dropped and counted.</p>
 */
public final class DoseReadings {

    /** Readings kept. A bound on storage, not a physical quantity. */
    public static final int CAPACITY = 1024;

    /** One reading. Immutable. */
    public static final class Reading {
        public final long tick;
        /** Angle from the ascending node at {@link #tick}, radians. */
        public final double phaseRad;
        private final double gyPerS;
        private final double protonGyPerS;
        private final double electronGyPerS;

        Reading(long tick, double phaseRad, double gyPerS, double protonGyPerS, double electronGyPerS) {
            this.tick = tick;
            this.phaseRad = phaseRad;
            this.protonGyPerS = protonGyPerS;
            this.electronGyPerS = electronGyPerS;
            this.gyPerS = !Double.isNaN(protonGyPerS) && !Double.isNaN(electronGyPerS)
                    ? protonGyPerS + electronGyPerS : gyPerS;
        }

        /** The dose rate read, Gy/s in silicon behind the reference shield; empty where it is absent here. */
        public OptionalDouble gyPerS() {
            return Double.isNaN(gyPerS) ? OptionalDouble.empty() : OptionalDouble.of(gyPerS);
        }

        /** Measured proton contribution; absent for an observation that only reports a total. */
        public OptionalDouble protonGyPerS() {
            return Double.isNaN(protonGyPerS) ? OptionalDouble.empty() : OptionalDouble.of(protonGyPerS);
        }

        /** Measured electron contribution; absent for an observation that only reports a total. */
        public OptionalDouble electronGyPerS() {
            return Double.isNaN(electronGyPerS) ? OptionalDouble.empty() : OptionalDouble.of(electronGyPerS);
        }
    }

    private final Deque<Reading> readings = new ArrayDeque<>();
    private long dropped;

    /** Record the measured components; an empty sample records "absent here". */
    void record(long tick, double phaseRad, Optional<TrappedDose> dose) {
        if (readings.size() == CAPACITY) {
            readings.removeFirst();
            dropped++;
        }
        readings.addLast(new Reading(tick, phaseRad, Double.NaN,
                dose.isPresent() ? dose.get().protonGyPerS() : Double.NaN,
                dose.isPresent() ? dose.get().electronGyPerS() : Double.NaN));
    }

    /** The readings held, oldest first. */
    public List<Reading> readings() {
        return Collections.unmodifiableList(new ArrayList<>(readings));
    }

    /** How many of the oldest readings were dropped to keep within the capacity. */
    public long dropped() {
        return dropped;
    }

    /** How many readings were ever recorded, the dropped ones included: the number the next one will have. */
    public long recorded() {
        return dropped + readings.size();
    }

    /** The readings held whose number — counting every reading ever recorded from zero — is {@code first} or later, oldest first. */
    public List<Reading> since(long first) {
        List<Reading> held = new ArrayList<>(readings);
        int skip = (int) Math.max(0L, Math.min(held.size(), first - dropped));
        return Collections.unmodifiableList(held.subList(skip, held.size()));
    }

    public void writeToNBT(NBTTagCompound nbt) {
        NBTTagList list = new NBTTagList();
        for (Reading r : readings) {
            NBTTagCompound tag = new NBTTagCompound();
            tag.setLong("tick", r.tick);
            tag.setDouble("phase", r.phaseRad);
            if (!Double.isNaN(r.gyPerS)) {
                tag.setDouble("rate", r.gyPerS);
            }
            if (r.protonGyPerS().isPresent() && r.electronGyPerS().isPresent()) {
                tag.setDouble("protonRate", r.protonGyPerS);
                tag.setDouble("electronRate", r.electronGyPerS);
            }
            list.appendTag(tag);
        }
        nbt.setTag("readings", list);
        nbt.setLong("dropped", dropped);
    }

    public void readFromNBT(NBTTagCompound nbt) {
        readings.clear();
        NBTTagList list = nbt.getTagList("readings", 10);
        for (int i = 0; i < list.tagCount(); i++) {
            NBTTagCompound tag = list.getCompoundTagAt(i);
            readings.addLast(new Reading(tag.getLong("tick"), tag.getDouble("phase"),
                    tag.hasKey("rate") ? tag.getDouble("rate") : Double.NaN,
                    tag.hasKey("protonRate") ? tag.getDouble("protonRate") : Double.NaN,
                    tag.hasKey("electronRate") ? tag.getDouble("electronRate") : Double.NaN));
        }
        dropped = nbt.getLong("dropped");
    }
}
