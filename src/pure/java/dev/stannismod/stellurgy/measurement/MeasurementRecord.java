package dev.stannismod.stellurgy.measurement;

import net.minecraft.nbt.NBTTagCompound;
import net.minecraft.nbt.NBTTagList;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

/**
 * One measurement a holder carries: <b>what</b> was measured (the quantity, with its unit), <b>how
 * well</b> (the uncertainty), <b>under which conditions</b>, <b>when</b> (the observation tick),
 * <b>whether it is raw or a derived coefficient</b>, and <b>what produced it</b> (the provenance — the
 * instrument class for a reading, the processing origin for a coefficient).
 *
 * <p>A record is a physical reading, never a count of survey data and never a navigation address. The
 * value and its uncertainty are stated in the quantity's own unit; a consumer that compares two
 * records compares uncertainties in that unit, so precision travels with the number.</p>
 *
 * <p>Immutable. The NBT shape is a same-version wire/save contract: the record travels inside an item
 * between client and server, and between players.</p>
 */
public final class MeasurementRecord {

    /** Whether this record is an instrument's raw reading or a coefficient derived by reduction. */
    public enum Kind {
        RAW_READING, DERIVED_COEFFICIENT
    }

    private final MeasuredQuantity quantity;
    private final Kind kind;
    private final double value;
    private final double uncertainty;
    private final long observedTick;
    private final String origin;
    private final List<MeasurementCondition> conditions;

    /**
     * @param quantity      what was measured, with its unit and staleness class
     * @param kind          raw reading or derived coefficient
     * @param value         the measured value, in the quantity's unit
     * @param uncertainty   the stated uncertainty of {@code value}, ≥ 0 — the record's precision
     * @param observedTick  the tick of the observation this record describes
     * @param origin        what produced this record: the instrument class for a raw reading, the
     *                      processing origin for a derived coefficient
     * @param conditions    the conditions the measurement was taken under, in the producer's order;
     *                      may be empty
     */
    public MeasurementRecord(MeasuredQuantity quantity, Kind kind, double value, double uncertainty,
                             long observedTick, String origin, List<MeasurementCondition> conditions) {
        this.quantity = quantity;
        this.kind = kind == null ? Kind.RAW_READING : kind;
        if (Double.isNaN(value)) {
            throw new IllegalArgumentException("a measured value may not be NaN: " + quantity);
        }
        if (Double.isNaN(uncertainty) || uncertainty < 0d) {
            throw new IllegalArgumentException("a stated uncertainty is ≥ 0: " + quantity);
        }
        this.value = value;
        this.uncertainty = uncertainty;
        this.observedTick = observedTick;
        this.origin = origin == null ? "" : origin;
        this.conditions = Collections.unmodifiableList(new ArrayList<>(conditions));
    }

    /** What was measured, with its unit and staleness class. */
    public MeasuredQuantity quantity() {
        return quantity;
    }

    /** Raw reading or derived coefficient. */
    public Kind kind() {
        return kind;
    }

    /** The measured value, in the quantity's unit. */
    public double value() {
        return value;
    }

    /** The stated uncertainty of the value — the record's precision. Smaller is better. */
    public double uncertainty() {
        return uncertainty;
    }

    /** The tick of the observation this record describes. */
    public long observedTick() {
        return observedTick;
    }

    /** What produced this record; empty when the producer stated none. */
    public String origin() {
        return origin;
    }

    /** The conditions the measurement was taken under; unmodifiable, may be empty. */
    public List<MeasurementCondition> conditions() {
        return conditions;
    }

    @Override
    public boolean equals(Object o) {
        if (this == o) {
            return true;
        }
        if (!(o instanceof MeasurementRecord)) {
            return false;
        }
        MeasurementRecord other = (MeasurementRecord) o;
        return quantity.equals(other.quantity)
                && kind == other.kind
                && Double.compare(value, other.value) == 0
                && Double.compare(uncertainty, other.uncertainty) == 0
                && observedTick == other.observedTick
                && origin.equals(other.origin)
                && conditions.equals(other.conditions);
    }

    @Override
    public int hashCode() {
        int h = quantity.hashCode();
        h = 31 * h + kind.hashCode();
        h = 31 * h + Double.hashCode(value);
        h = 31 * h + Double.hashCode(uncertainty);
        h = 31 * h + Long.hashCode(observedTick);
        h = 31 * h + origin.hashCode();
        return 31 * h + conditions.hashCode();
    }

    @Override
    public String toString() {
        return kind + " " + quantity.key() + " = " + value + " ± " + uncertainty + " " + quantity.unit()
                + " @" + observedTick + " from " + origin + " under " + conditions;
    }

    /** Write this record into {@code tag} under its own keys. */
    public void writeToNBT(NBTTagCompound tag) {
        tag.setString("quantity", quantity.key());
        tag.setString("unit", quantity.unit());
        tag.setString("staleness", quantity.staleness().name());
        tag.setString("kind", kind.name());
        tag.setDouble("value", value);
        tag.setDouble("uncertainty", uncertainty);
        tag.setLong("observedTick", observedTick);
        if (!origin.isEmpty()) {
            tag.setString("origin", origin);
        }
        if (!conditions.isEmpty()) {
            NBTTagList list = new NBTTagList();
            for (MeasurementCondition condition : conditions) {
                NBTTagCompound conditionTag = new NBTTagCompound();
                condition.writeToNBT(conditionTag);
                list.appendTag(conditionTag);
            }
            tag.setTag("conditions", list);
        }
    }

    /**
     * Read a record written by {@link #writeToNBT}. An unreadable staleness class falls back to
     * STOCHASTIC — the class that retains every sample — so a record written by a build that knows one
     * more class is never collapsed into a deduplicated constant; an unreadable kind falls back to
     * RAW_READING, which errs toward re-reduction rather than toward trusting a derived value. A tag
     * without a quantity key or unit is not a record and reads as {@code null}; an unreadable
     * condition is skipped rather than failing the whole record.
     */
    public static MeasurementRecord readFromNBT(NBTTagCompound tag) {
        if (tag == null || !tag.hasKey("quantity") || !tag.hasKey("unit")) {
            return null;
        }
        List<MeasurementCondition> conditions = new ArrayList<>();
        NBTTagList list = tag.getTagList("conditions", 10);
        for (int i = 0; i < list.tagCount(); i++) {
            MeasurementCondition condition = MeasurementCondition.readFromNBT(list.getCompoundTagAt(i));
            if (condition != null) {
                conditions.add(condition);
            }
        }
        return new MeasurementRecord(
                MeasuredQuantity.of(tag.getString("quantity"), tag.getString("unit"), parseStaleness(tag)),
                parseKind(tag.getString("kind")),
                tag.getDouble("value"),
                tag.getDouble("uncertainty"),
                tag.getLong("observedTick"),
                tag.getString("origin"),
                conditions);
    }

    private static MeasuredQuantity.Staleness parseStaleness(NBTTagCompound tag) {
        if (tag.hasKey("staleness")) {
            String raw = tag.getString("staleness");
            for (MeasuredQuantity.Staleness s : MeasuredQuantity.Staleness.values()) {
                if (s.name().equals(raw)) {
                    return s;
                }
            }
        }
        return MeasuredQuantity.Staleness.STOCHASTIC;
    }

    private static Kind parseKind(String raw) {
        for (Kind k : Kind.values()) {
            if (k.name().equals(raw)) {
                return k;
            }
        }
        return Kind.RAW_READING;
    }
}
